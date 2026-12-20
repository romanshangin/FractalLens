#import <AVFoundation/AVFoundation.h>
#import <CoreVideo/CoreVideo.h>
#import <jni.h>
#import <stdint.h>

// Limit waits so Java can observe cooperative cancellation or interruption
// even when AVFoundation does not signal (for example after a writer failure).
static const int64_t cancellationInterval = 25 * NSEC_PER_MSEC;
static NSString *const inputReadinessKey = @"readyForMoreMediaData";
static char inputReadinessContext;

@interface FractalMp4Session : NSObject
- (void)observeInputReadiness;
- (void)stopObservingInputReadiness;
- (void)awaitInputReadiness;
@property(nonatomic, strong) AVAssetWriter *writer;
@property(nonatomic, strong) AVAssetWriterInput *input;
@property(nonatomic, strong) AVAssetWriterInputPixelBufferAdaptor *adaptor;
@property(nonatomic, strong) dispatch_group_t finishing;
// Owned by the session and released with it.
@property(nonatomic) CVPixelBufferPoolRef pixelBufferPool;
@property(nonatomic) jint width;
@property(nonatomic) jint height;
@property(nonatomic) jint fps;
@end

@implementation FractalMp4Session {
    NSCondition *_readinessChanged;
    NSUInteger _readinessGeneration;
}

- (void)observeInputReadiness {
    _readinessChanged = [NSCondition new];
    [self.input addObserver:self forKeyPath:inputReadinessKey options:0 context:&inputReadinessContext];
}

- (void)stopObservingInputReadiness {
    [self.input removeObserver:self forKeyPath:inputReadinessKey context:&inputReadinessContext];
}

- (void)observeValueForKeyPath:(NSString *)keyPath ofObject:(id)object
                       change:(NSDictionary<NSKeyValueChangeKey, id> *)change context:(void *)context {
    if (context != &inputReadinessContext) {
        [super observeValueForKeyPath:keyPath ofObject:object change:change context:context];
        return;
    }
    [_readinessChanged lock];
    _readinessGeneration++;
    [_readinessChanged signal];
    [_readinessChanged unlock];
}

- (void)awaitInputReadiness {
    [_readinessChanged lock];
    NSUInteger generation = _readinessGeneration;
    [_readinessChanged unlock];

    // AVFoundation can notify under its own locks. Read its properties outside our condition lock.
    if (self.input.readyForMoreMediaData || self.writer.status != AVAssetWriterStatusWriting) return;

    [_readinessChanged lock];
    if (_readinessGeneration == generation) {
        [_readinessChanged waitUntilDate:[NSDate dateWithTimeIntervalSinceNow:
                (double)cancellationInterval / NSEC_PER_SEC]];
    }
    [_readinessChanged unlock];
}

- (void)dealloc {
    CVPixelBufferPoolRelease(_pixelBufferPool);
}

@end

static NSString *nativeString(JNIEnv *env, jstring string) {
    const jchar *chars = (*env)->GetStringChars(env, string, NULL);
    if (!chars) return nil;
    NSString *result = [[NSString alloc] initWithCharacters:chars length:(NSUInteger)(*env)->GetStringLength(env, string)];
    (*env)->ReleaseStringChars(env, string, chars);
    return result;
}

static void fail(JNIEnv *env, NSString *message, NSError *error) {
    if ((*env)->ExceptionCheck(env)) return;
    if (error) {
        NSError *cause = error.userInfo[NSUnderlyingErrorKey];
        message = cause ? [message stringByAppendingFormat:@" (%@; %@ %ld)",
                error.localizedDescription, cause.domain, (long)cause.code]
                : [message stringByAppendingFormat:@" (%@)", error.localizedDescription];
    }
    jclass type = (*env)->FindClass(env, "java/io/IOException");
    if (!type) return;
    jmethodID constructor = (*env)->GetMethodID(env, type, "<init>", "(Ljava/lang/String;)V");
    if (!constructor) return;
    NSUInteger length = message.length;
    jchar chars[length];
    [message getCharacters:chars range:NSMakeRange(0, length)];
    jstring text = (*env)->NewString(env, chars, (jsize)length);
    if (!text) return;
    jthrowable exception = (*env)->NewObject(env, type, constructor, text);
    if (exception) (*env)->Throw(env, exception);
}

static FractalMp4Session *sessionFor(jlong handle) {
    return (__bridge FractalMp4Session *)(void *)(intptr_t)handle;
}

JNIEXPORT jint JNICALL Java_com_shangin_fractal_export_MacMp4Writer_bridgeVersion
(JNIEnv *env, jclass type) {
    (void)env;
    (void)type;
    return 2;
}

JNIEXPORT jlong JNICALL Java_com_shangin_fractal_export_MacMp4Writer_openNative
(JNIEnv *env, jclass type, jstring path, jboolean hevc, jint width, jint height, jint fps,
 jint bitrate, jstring manifest) {
    (void)type;
    @autoreleasepool {
        NSString *file = nativeString(env, path);
        NSString *json = nativeString(env, manifest);
        if (!file || !json) return 0;
        NSError *error = nil;
        AVAssetWriter *writer = [[AVAssetWriter alloc] initWithURL:[NSURL fileURLWithPath:file]
                fileType:AVFileTypeMPEG4 error:&error];
        if (!writer) {
            fail(env, @"Could not open the MP4 staging file", error);
            return 0;
        }
        NSDictionary *settings = @{
            AVVideoCodecKey: hevc ? AVVideoCodecTypeHEVC : AVVideoCodecTypeH264,
            AVVideoWidthKey: @(width),
            AVVideoHeightKey: @(height),
            AVVideoCompressionPropertiesKey: @{
                AVVideoAverageBitRateKey: @(bitrate),
                AVVideoExpectedSourceFrameRateKey: @(fps),
                AVVideoAllowFrameReorderingKey: @NO
            },
            AVVideoColorPropertiesKey: @{
                AVVideoColorPrimariesKey: AVVideoColorPrimaries_ITU_R_709_2,
                AVVideoTransferFunctionKey: AVVideoTransferFunction_ITU_R_709_2,
                AVVideoYCbCrMatrixKey: AVVideoYCbCrMatrix_ITU_R_709_2
            }
        };
        if (![writer canApplyOutputSettings:settings forMediaType:AVMediaTypeVideo]) {
            fail(env, @"The chosen codec does not accept this frame size, rate or bitrate for MP4", nil);
            return 0;
        }
        AVAssetWriterInput *input = [AVAssetWriterInput assetWriterInputWithMediaType:AVMediaTypeVideo
                outputSettings:settings];
        input.mediaTimeScale = fps;
        if (![writer canAddInput:input]) {
            fail(env, @"Could not add the configured video track to the MP4 file", nil);
            return 0;
        }
        [writer addInput:input];
        writer.movieTimeScale = fps;
        AVAssetWriterInputPixelBufferAdaptor *adaptor =
                [AVAssetWriterInputPixelBufferAdaptor assetWriterInputPixelBufferAdaptorWithAssetWriterInput:input
                sourcePixelBufferAttributes:@{
                    (id)kCVPixelBufferPixelFormatTypeKey: @(kCVPixelFormatType_32BGRA),
                    (id)kCVPixelBufferWidthKey: @(width),
                    (id)kCVPixelBufferHeightKey: @(height)
                }];
        AVMutableMetadataItem *item = [AVMutableMetadataItem metadataItem];
        item.identifier = AVMetadataIdentifieriTunesMetadataUserComment;
        item.value = json;
        writer.metadata = @[item];
        FractalMp4Session *session = [FractalMp4Session new];
        // The adaptor's own pool belongs to the compression session, which can replace and free it on
        // an encoder thread at any time, even before the caller could retain it. Never allocate from it.
        CVPixelBufferPoolRef pool = NULL;
        if (CVPixelBufferPoolCreate(kCFAllocatorDefault, NULL, (__bridge CFDictionaryRef)@{
                    (id)kCVPixelBufferPixelFormatTypeKey: @(kCVPixelFormatType_32BGRA),
                    (id)kCVPixelBufferWidthKey: @(width),
                    (id)kCVPixelBufferHeightKey: @(height),
                    (id)kCVPixelBufferIOSurfacePropertiesKey: @{}
                }, &pool) != kCVReturnSuccess) {
            fail(env, @"Could not create the MP4 encoder pixel buffers", nil);
            return 0;
        }
        session.pixelBufferPool = pool;
        if (![writer startWriting]) {
            fail(env, @"Could not start the selected MP4 encoder", writer.error);
            return 0;
        }
        [writer startSessionAtSourceTime:kCMTimeZero];
        session.writer = writer;
        session.input = input;
        session.adaptor = adaptor;
        session.width = width;
        session.height = height;
        session.fps = fps;
        [session observeInputReadiness];
        return (jlong)(intptr_t)(__bridge_retained void *)session;
    }
}

JNIEXPORT jboolean JNICALL Java_com_shangin_fractal_export_MacMp4Writer_appendOrAwaitInput
(JNIEnv *env, jclass type, jlong handle, jint frame, jintArray pixels) {
    (void)type;
    @autoreleasepool {
        FractalMp4Session *session = sessionFor(handle);
        if (session.writer.status != AVAssetWriterStatusWriting) {
            fail(env, @"The MP4 encoder stopped while writing a frame", session.writer.error);
            return JNI_FALSE;
        }
        if (!session.input.readyForMoreMediaData) {
            [session awaitInputReadiness];
            return JNI_FALSE;
        }
        if ((*env)->GetArrayLength(env, pixels) != session.width * session.height) {
            fail(env, @"The rendered frame does not match the MP4 dimensions", nil);
            return JNI_FALSE;
        }
        CVPixelBufferRef pixel = NULL;
        if (CVPixelBufferPoolCreatePixelBuffer(kCFAllocatorDefault, session.pixelBufferPool, &pixel)
                != kCVReturnSuccess) {
            fail(env, @"Could not allocate an MP4 encoder pixel buffer", session.writer.error);
            return JNI_FALSE;
        }
        if (CVPixelBufferLockBaseAddress(pixel, 0) != kCVReturnSuccess) {
            CVPixelBufferRelease(pixel);
            fail(env, @"Could not access the MP4 encoder pixel buffer", nil);
            return JNI_FALSE;
        }
        // Both macOS architectures are little-endian, so Java ARGB ints occupy BGRA bytes.
        uint8_t *base = CVPixelBufferGetBaseAddress(pixel);
        size_t stride = CVPixelBufferGetBytesPerRow(pixel);
        for (jint y = 0; y < session.height; y++) {
            (*env)->GetIntArrayRegion(env, pixels, y * session.width, session.width, (jint *)(base + (size_t)y * stride));
            if ((*env)->ExceptionCheck(env)) break;
        }
        CVPixelBufferUnlockBaseAddress(pixel, 0);
        BOOL appended = !(*env)->ExceptionCheck(env) && [session.adaptor appendPixelBuffer:pixel
                withPresentationTime:CMTimeMake(frame, session.fps)];
        CVPixelBufferRelease(pixel);
        if (!appended) fail(env, @"Could not encode the MP4 frame", session.writer.error);
        return appended ? JNI_TRUE : JNI_FALSE;
    }
}

JNIEXPORT void JNICALL Java_com_shangin_fractal_export_MacMp4Writer_finishNative
(JNIEnv *env, jclass type, jlong handle, jint frames) {
    (void)type;
    @autoreleasepool {
        FractalMp4Session *session = sessionFor(handle);
        if (session.writer.status != AVAssetWriterStatusWriting) {
            fail(env, @"The MP4 encoder stopped before finalizing", session.writer.error);
            return;
        }
        [session.writer endSessionAtSourceTime:CMTimeMake(frames, session.fps)];
        [session.input markAsFinished];
        dispatch_group_t finishing = dispatch_group_create();
        session.finishing = finishing;
        dispatch_group_enter(finishing);
        [session.writer finishWritingWithCompletionHandler:^{ dispatch_group_leave(finishing); }];
    }
}

JNIEXPORT jboolean JNICALL Java_com_shangin_fractal_export_MacMp4Writer_awaitFinished
(JNIEnv *env, jclass type, jlong handle) {
    (void)type;
    @autoreleasepool {
        FractalMp4Session *session = sessionFor(handle);
        if (dispatch_group_wait(session.finishing, dispatch_time(DISPATCH_TIME_NOW, cancellationInterval)) != 0) {
            return JNI_FALSE;
        }
        if (session.writer.status != AVAssetWriterStatusCompleted) {
            fail(env, @"Could not finalize the MP4 file", session.writer.error);
            return JNI_FALSE;
        }
        return JNI_TRUE;
    }
}

JNIEXPORT void JNICALL Java_com_shangin_fractal_export_MacMp4Writer_closeNative
(JNIEnv *env, jclass type, jlong handle) {
    (void)env;
    (void)type;
    @autoreleasepool {
        FractalMp4Session *session = (__bridge_transfer FractalMp4Session *)(void *)(intptr_t)handle;
        [session stopObservingInputReadiness];
        if (session.finishing) {
            // Cancelling after finishWriting can prevent its completion handler from running.
            // Drain the in-flight finish before the caller removes the staging file.
            dispatch_group_wait(session.finishing, DISPATCH_TIME_FOREVER);
        } else if (session.writer.status == AVAssetWriterStatusWriting) {
            [session.writer cancelWriting];
        }
    }
}

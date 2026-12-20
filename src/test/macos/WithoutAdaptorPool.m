#import <AVFoundation/AVFoundation.h>
#import <objc/runtime.h>

// Loading this library leaves every pixel buffer adaptor in the process without a pool.
__attribute__((constructor)) static void removeAdaptorPool(void) {
    Method getter = class_getInstanceMethod(AVAssetWriterInputPixelBufferAdaptor.class, @selector(pixelBufferPool));
    if (!getter) abort();
    method_setImplementation(getter, imp_implementationWithBlock(^CVPixelBufferPoolRef(id adaptor) {
        (void)adaptor;
        return NULL;
    }));
}

#import <AVFoundation/AVFoundation.h>
#import <CoreVideo/CoreVideo.h>

static void require(BOOL condition, NSString *message) {
    if (!condition) {
        fprintf(stderr, "%s\n", message.UTF8String);
        exit(1);
    }
}

int main(int argc, const char *argv[]) {
    @autoreleasepool {
        if (argc != 4) return 2;
        AVURLAsset *asset = [AVURLAsset URLAssetWithURL:[NSURL fileURLWithPath:@(argv[1])] options:nil];
        NSArray<AVAssetTrack *> *tracks = [asset tracksWithMediaType:AVMediaTypeVideo];
        require(tracks.count == 1, @"Expected exactly one video track");
        AVAssetTrack *track = tracks.firstObject;
        FourCharCode codec = CMFormatDescriptionGetMediaSubType((__bridge CMFormatDescriptionRef)
                track.formatDescriptions.firstObject);
        printf("%u %lld %d\n", codec, asset.duration.value, asset.duration.timescale);
        NSArray<AVMetadataItem *> *metadata = [AVMetadataItem metadataItemsFromArray:asset.metadata
                filteredByIdentifier:AVMetadataIdentifieriTunesMetadataUserComment];
        require(metadata.count == 1, [NSString stringWithFormat:@"Missing job manifest; found %@", asset.metadata]);
        NSError *error = nil;
        require([metadata.firstObject.stringValue writeToFile:@(argv[2]) atomically:YES
                encoding:NSUTF8StringEncoding error:&error], error.description);
        AVAssetReader *reader = [AVAssetReader assetReaderWithAsset:asset error:&error];
        require(reader != nil, error.description);
        AVAssetReaderTrackOutput *output = [AVAssetReaderTrackOutput assetReaderTrackOutputWithTrack:track
                outputSettings:@{(id)kCVPixelBufferPixelFormatTypeKey: @(kCVPixelFormatType_32BGRA)}];
        [reader addOutput:output];
        require([reader startReading], reader.error.description);
        FILE *pixels = fopen(argv[3], "wb");
        require(pixels != NULL, @"Could not open decoded pixel dump");
        CMSampleBufferRef sample;
        while ((sample = [output copyNextSampleBuffer]) != NULL) {
            CVPixelBufferRef image = CMSampleBufferGetImageBuffer(sample);
            CMTime timestamp = CMSampleBufferGetPresentationTimeStamp(sample);
            size_t width = CVPixelBufferGetWidth(image);
            size_t height = CVPixelBufferGetHeight(image);
            printf("%zu %zu %lld %d\n", width, height, timestamp.value, timestamp.timescale);
            CVPixelBufferLockBaseAddress(image, kCVPixelBufferLock_ReadOnly);
            const uint8_t *base = CVPixelBufferGetBaseAddress(image);
            size_t stride = CVPixelBufferGetBytesPerRow(image);
            for (size_t y = 0; y < height; y++) {
                require(fwrite(base + y * stride, 4, width, pixels) == width, @"Could not dump decoded pixels");
            }
            CVPixelBufferUnlockBaseAddress(image, kCVPixelBufferLock_ReadOnly);
            CFRelease(sample);
        }
        require(fclose(pixels) == 0, @"Could not close decoded pixel dump");
        require(reader.status == AVAssetReaderStatusCompleted, reader.error.description);
        return 0;
    }
}

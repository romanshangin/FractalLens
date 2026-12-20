#import <AVFoundation/AVFoundation.h>
#import <objc/runtime.h>
#import <unistd.h>

static void waitWhileHeld(void) {
    while (access(HOLD_FILE, F_OK) == 0) usleep(5000);
}

// Loading this library makes AVAssetWriter's cancellation and its finalization signal wait while HOLD_FILE exists.
__attribute__((constructor)) static void stallWriter(void) {
    SEL cancel = @selector(cancelWriting);
    Method cancelMethod = class_getInstanceMethod(AVAssetWriter.class, cancel);
    SEL finish = @selector(finishWritingWithCompletionHandler:);
    Method finishMethod = class_getInstanceMethod(AVAssetWriter.class, finish);
    if (!cancelMethod || !finishMethod) abort();

    void (*originalCancel)(id, SEL) = (void (*)(id, SEL))method_getImplementation(cancelMethod);
    method_setImplementation(cancelMethod, imp_implementationWithBlock(^(id writer) {
        waitWhileHeld();
        originalCancel(writer, cancel);
    }));
    void (*originalFinish)(id, SEL, void (^)(void)) =
            (void (*)(id, SEL, void (^)(void)))method_getImplementation(finishMethod);
    method_setImplementation(finishMethod, imp_implementationWithBlock(^(id writer, void (^handler)(void)) {
        originalFinish(writer, finish, ^{
            waitWhileHeld();
            handler();
        });
    }));
}

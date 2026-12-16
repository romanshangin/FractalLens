# Julia video export on Apple M3 Pro

## Scope and setup

2026-12-13, production revision `4a72cfd`, macOS 27.2.1 arm64, Apple M3 Pro
(12 CPU cores, 18 GiB unified memory, Vulkan 1.1.350), Oracle JDK 26.0.1,
JavaFX 26.0.2 and LWJGL 3.4.2. Headless export with the native MP4 bridge.
No interactive timings or optimization decision. The short clips exercise
the entire export including finalization. They cannot predict sustained
throughput, long-job memory growth or file sizes at other frame rates.

The campaign ran under `caffeinate -di`. Both idle assertions were present
at each of the 36 case starts and released after the run. The campaign
process reported battery power throughout. No thermal warning was recorded
in the pre/post checks. Temperature and CPU clocks were not sampled.

All cases use Julia, the default viewport, Ice, fixed iterations, interactive
AA off and the four constants from `JuliaVideoGpuDraftNativeTest`. One way,
uniform timing, six frames at 10 fps (0.6 s), bright-point filter on for
Fast GPU draft. Both MP4 codecs target 20 Mbps. File size varies with the
content and encoder, especially for a clip this short.

Each combination runs in a fresh JVM. Discard export 0 for warm-up. Report
the median of exports 1–3 from entry into the export API through return
after publication, including rendering, encoding and file I/O. Runtime
creation and the initial GPU capability query precede timing. RSS is the
maximum resident set size from macOS `/usr/bin/time -l` for that whole JVM
including warm-up, in MiB. This includes JVM overhead and excludes separate
service processes. It does not isolate GPU allocations. Storage is the
median final file size in KiB, excluding staging. Raw logs and media are private.

Peak RSS did not reproduce reliably. Each value comes from a single JVM per
case and can depend heavily on heap sizing and garbage-collection behavior.
An independent rerun of the same probe on the same Mac agreed with the median
file sizes below within 1 KiB and with the times within a few percent. Peak
RSS agreed within about 20% in 30 of 36 cases. All six other cases were higher
in the rerun, four of them GIF: 1080p 1000 iterations Base GIF 1392 MiB
instead of 243 MiB (5.7x), 1080p 300 iterations Antialiased GIF 1529 instead
of 485 (3.2x), 4K 1000 iterations Antialiased H.264 3185 instead of 1580
(2.0x), 4K 300 iterations Antialiased GIF 2649 instead of 1456 (1.8x), 4K
1000 iterations Base HEVC 565 instead of 352 (1.6x) and 1080p 1000 iterations
Antialiased GIF 473 instead of 340 (1.4x). Rerun decreases were at most about
18%. The cause was not established. The RSS values below
are kept as recorded in this campaign. They are single-run values: do not use
them to compare cases or as a memory budget.

## Results

Each cell gives seconds / peak RSS (MiB, single run, not reproducible) / output (KiB).

| Size | Iterations | Quality | GIF | H.264 | HEVC |
| --- | ---: | --- | ---: | ---: | ---: |
| 1920×1080 | 300 | Base | 1.405 / 243 / 1419 | 0.354 / 355 / 786 | 0.344 / 391 / 825 |
| 1920×1080 | 300 | Antialiased | 3.710 / 485 / 2124 | 3.301 / 275 / 572 | 3.332 / 265 / 738 |
| 1920×1080 | 300 | GPU draft | 1.268 / 363 / 1268 | 0.102 / 265 / 783 | 0.099 / 267 / 825 |
| 1920×1080 | 1000 | Base | 1.511 / 243 / 1458 | 0.703 / 390 / 759 | 0.751 / 331 / 814 |
| 1920×1080 | 1000 | Antialiased | 6.489 / 340 / 2116 | 6.112 / 267 / 541 | 6.309 / 265 / 707 |
| 1920×1080 | 1000 | GPU draft | 1.288 / 365 / 1308 | 0.106 / 264 / 755 | 0.098 / 266 / 801 |
| 3840×2160 | 300 | Base | 5.574 / 1753 / 4756 | 1.274 / 352 / 1449 | 1.238 / 348 / 1618 |
| 3840×2160 | 300 | Antialiased | 13.297 / 1456 / 7684 | 12.527 / 651 / 1048 | 12.158 / 659 / 1261 |
| 3840×2160 | 300 | GPU draft | 4.863 / 582 / 3799 | 0.231 / 491 / 1444 | 0.220 / 557 / 1615 |
| 3840×2160 | 1000 | Base | 6.186 / 2120 / 4940 | 2.756 / 346 / 1393 | 2.824 / 352 / 1585 |
| 3840×2160 | 1000 | Antialiased | 24.227 / 2914 / 7703 | 23.468 / 1580 / 988 | 23.350 / 2129 / 1217 |
| 3840×2160 | 1000 | GPU draft | 4.882 / 649 / 3882 | 0.232 / 493 / 1388 | 0.233 / 494 / 1580 |

## Reproduction on macOS

Use an unlocked development Mac with command-line developer tools, working
H.264 and HEVC encoders and a supported Vulkan device. Run from the repository
root. Keep the same JDK for Maven, javac and java. Check power, thermal state
and both assertions as in [Long runs](../docs/development/LONG_RUNS.md).
Run the portable and codec checks separately from the measurement. The GPU
smoke run supplies the class and module paths for this standalone probe.
Do not run other builds during the campaign.

```sh
caffeinate -di ./mvnw -Pgpu-smoke test
d=$(mktemp -d)
report=benchmarks/JULIA_VIDEO_EXPORT_RESULTS.md
awk '/^```java$/{p=1;next} /^```$/{p=0} p' "$report" > "$d/Clip.java"
awk '/^```bash$/{p=1;next} /^```$/{p=0} p' "$report" > "$d/run"
caffeinate -di bash "$d/run" "$d"
```

The three columns in each case's `data` file before the resource report
are export index, elapsed nanoseconds and file bytes. The last export of
each case remains in its directory for playback.

```bash
set -eu
d=$1
cp=$(python3 -c 'import glob,xml.etree.ElementTree as t
p=t.parse(glob.glob("target/surefire-reports/TEST-*JuliaVideoGpuDraftNativeTest.xml")[0])
print(":".join(p.find(".//property[@name=\""+k+"\"]").get("value") for k in ["jdk.module.path","java.class.path"]))')
javac -cp "$cp" "$d/Clip.java"
for w in 1920 3840; do
 for n in 300 1000; do
  for q in FAST_GPU_DRAFT BASE ANTIALIASED; do
   for f in MP4_H264 GIF MP4_HEVC; do
    dir="$d/$w-$n-$q-$f"
    mkdir "$dir"
    pmset -g assertions | grep 'caffeinate).*PreventUserIdleSystemSleep'
    pmset -g assertions | grep 'caffeinate).*PreventUserIdleDisplaySleep'
    pmset -g batt | head -1
    echo "$dir"
    /usr/bin/time -l java --enable-native-access=ALL-UNNAMED -Dfractal.gpu.enabled=true -cp "$d:$cp" Clip "$w" "$n" "$q" "$f" "$dir" > "$dir/data" 2>&1
   done
  done
 done
done
```

```java
import com.shangin.fractal.coloring.PalettePreset;
import com.shangin.fractal.formula.FractalPreset;
import com.shangin.fractal.export.*;
import com.shangin.fractal.gpu.*;
import com.shangin.fractal.scene.*;
import java.util.*;
import java.math.BigDecimal;
import java.nio.file.*;

class Clip {
    public static void main(String[] args) throws Exception {
        int width = Integer.parseInt(args[0]);
        int limit = Integer.parseInt(args[1]);
        var quality = VideoRenderQuality.valueOf(args[2]);
        var format = VideoFormat.valueOf(args[3]);
        var scene = FractalScene.create(FractalPreset.JULIA, PalettePreset.ICE)
                .withAntialiasing(new AntialiasSettings(InteractiveRenderMode.BASE_ONLY))
                .withIterations(new IterationSettings(limit, 0));
        var path = new JuliaVideoPath(List.of(new JuliaParameters(-0.8, 0.156),
                new JuliaParameters(-0.75, 0.05), new JuliaParameters(-0.123, 0.745),
                new JuliaParameters(0.285, 0.01)));
        var video = new JuliaVideo(scene, path, JuliaVideoTiming.uniform(), new BigDecimal("0.6"),
                10, width, width * 9 / 16, quality, format);
        boolean gif = format == VideoFormat.GIF;
        try (var runtime = quality == VideoRenderQuality.FAST_GPU_DRAFT ? GpuRuntimeFactory.createDefault() : null) {
            if (runtime != null && !runtime.isUsableFor(GpuNumericCapability.FLOAT32))
                throw new IllegalStateException(runtime.capabilityReport().toString());
            var draft = runtime == null ? null : new JuliaVideoGpuDraft(gpu(runtime), true);
            for (int i = 0; i <= 3; i++) {
                Path file = Path.of(args[4], i + (gif ? ".gif" : ".mp4"));
                long start = System.nanoTime();
                if (gif) new JuliaVideoGifExport().export(video, draft, file, () -> false, p -> {});
                else JuliaVideoMp4Export.export(video, draft, file, 20_000_000, () -> false, p -> {});
                long elapsed = System.nanoTime() - start;
                System.out.println(i + " " + elapsed + " " + Files.size(file));
                if (i < 3) Files.delete(file);
            }
        }
    }
    private static JuliaVideoGpuDraft.Gpu gpu(GpuRuntime runtime) {
        return new JuliaVideoGpuDraft.Gpu() {
            @Override public boolean isAvailableSnapshot() {
                return runtime.isUsableSnapshotFor(GpuNumericCapability.FLOAT32);
            }
            @Override public GpuCapabilityReport capabilityReport() { return runtime.capabilityReport(); }
            @Override public Optional<GpuJuliaPreviewResult> render(GpuJuliaPreviewRequest request)
                    throws InterruptedException {
                return runtime.renderJuliaPreview(request);
            }
        };
    }
}
```

## Playback check

All 36 retained clips passed in a separate run. ImageIO delivered two
cycles of indices 0–5 at the expected dimensions for each GIF. AVPlayer
reached the end of each MP4 with six video buffers of the requested size,
presentation times i/10 and duration 6/10 s. This checks system playback
without a visible window. A busy host can miss a buffer in the polling loop.
For decoded color and order checks on the smaller reference fixtures, see
[Julia video acceptance](../docs/roadmap/COMPLETED.md#julia-video-acceptance).

Run after the export campaign with the same shell variables. The alarm bounds
each clip individually. The probe exits on the first mismatch.

```sh
awk '/^```objc$/{p=1;next} /^```$/{p=0} p' "$report" > "$d/Play.m"
xcrun --sdk macosx clang -mmacosx-version-min=11.0 -fobjc-arc -framework Foundation \
  -framework AVFoundation -framework CoreMedia -framework CoreVideo \
  -framework ImageIO -framework CoreGraphics "$d/Play.m" -o "$d/play"
caffeinate -di "$d/play" "$d"/*/3.*
```

```objc
#import <AVFoundation/AVFoundation.h>
#import <ImageIO/ImageIO.h>

int main(int argc, char **argv) {
    for (int i = 1; i < argc; i++) @autoreleasepool {
        NSURL *url = [NSURL fileURLWithPath:@(argv[i])];
        int width = url.URLByDeletingLastPathComponent.lastPathComponent.intValue;
        int height = width * 9 / 16;
        printf("%s ", url.URLByDeletingLastPathComponent.lastPathComponent.UTF8String);
        fflush(stdout);
        alarm(12);
        if ([url.pathExtension isEqualToString:@"gif"]) {
            __block int frames = 0;
            OSStatus result = CGAnimateImageAtURLWithBlock((__bridge CFURLRef)url, NULL,
                ^(size_t index, CGImageRef image, bool *stop) {
                    if (index != frames % 6 || CGImageGetWidth(image) != width ||
                        CGImageGetHeight(image) != height) exit(2);
                    *stop = ++frames == 12;
                });
            if (result) { fprintf(stderr,"status %d\n", result); return 3; }
            while (frames < 12) [NSRunLoop.currentRunLoop runUntilDate:[NSDate dateWithTimeIntervalSinceNow:0.01]];
        } else {
            AVPlayerItem *item = [AVPlayerItem playerItemWithURL:url];
            AVPlayerItemVideoOutput *output = [[AVPlayerItemVideoOutput alloc]
                initWithPixelBufferAttributes:nil];
            [item addOutput:output];
            AVPlayer *player = [AVPlayer playerWithPlayerItem:item];
            __block BOOL done = NO;
            NSNotificationCenter *center = NSNotificationCenter.defaultCenter;
            id token = [center addObserverForName:AVPlayerItemDidPlayToEndTimeNotification
                object:item queue:NSOperationQueue.mainQueue usingBlock:^(NSNotification *note) { done = YES; }];
            [player play];
            int frames = 0;
            while (!done) @autoreleasepool {
                [NSRunLoop.currentRunLoop runUntilDate:[NSDate dateWithTimeIntervalSinceNow:0.005]];
                if (item.status == AVPlayerItemStatusFailed) return 4;
                CMTime time = player.currentTime;
                if (![output hasNewPixelBufferForItemTime:time]) continue;
                CMTime pts;
                CVPixelBufferRef pixel = [output copyPixelBufferForItemTime:time itemTimeForDisplay:&pts];
                if (!pixel) continue;
                if (CVPixelBufferGetWidth(pixel) != width || CVPixelBufferGetHeight(pixel) != height ||
                    CMTimeCompare(pts, CMTimeMake(frames, 10))) {
                    fprintf(stderr, "Frame %d at %f\n", frames, CMTimeGetSeconds(pts));
                    return 5;
                }
                CVPixelBufferRelease(pixel);
                frames++;
            }
            [center removeObserver:token];
            if (frames != 6 || CMTimeCompare(item.duration, CMTimeMake(6, 10))) return 6;
        }
        alarm(0);
        puts("OK");
    }
}
```

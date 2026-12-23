# Julia parameter video: timeline and job manifest

See the [Julia video requirements](../roadmap/COMPLETED.md#julia-parameter-video-from-explore-julia-parameters)
and [remaining acceptance checks](../roadmap/ACCEPTANCE.md#julia-video-acceptance). This document records the implemented model: the
immutable video description, deterministic timeline, versioned job manifest,
offline CPU export to an animated GIF, macOS MP4 and the Fast GPU draft. The
[parameter map and export dialog](../platform/MACOS_UI.md#export-a-julia-parameter-video)
use this pipeline for GIF and macOS MP4.

## Video description

`scene/JuliaVideo` is immutable and validated before any rendering:

- the base scene must be a Julia scene; its view, formula, palette, interior
  color and iteration settings stay fixed and only the binary64 constant `c`
  moves. The stored base
  scene carries the path's first point as its constant;
- histogram coloring is rejected, because each frame would normalize its colors
  separately (an orbit trap overrides the histogram flag, so it is accepted);
- the duration is a decimal (more than 0, at most 3600 s, at most 9 decimal
  places), kept exactly as entered after removing trailing zeros; the frame rate is an integer from 1 to
  120 frames per second for MP4 and 1 to 50 for GIF, whose frame delays are whole
  hundredths of a second (players slow down shorter delays);
- the output size is 16 to 8192 pixels per side; MP4 formats need an even width
  and height. The export memory budget is checked again before rendering;
- render quality is `FAST_GPU_DRAFT`, `BASE` or `ANTIALIASED`; the format is
  `GIF`, `MP4_H264` or `MP4_HEVC`.

The frame count is `round(duration × fps)`, half up on the decimal value, and at
least 2. Frame `i` has timestamp `i / fps`; the actual duration is
`frameCount / fps` (5 s at 30 fps gives 150 frames and 5 s; 1.05 s at 30 fps gives
32 frames and about 1.067 s).

`JuliaVideoGifExport.estimatedBytes` bounds GIF storage: at most 12 LZW bits per
pixel, one length byte per 255-byte data sub-block, 1 KiB per frame for its
descriptors and local color table, and 2 MiB for the header, trailer and manifest.
MP4 storage depends on encoder settings and is estimated by the MP4 writer. Both
exports refuse a job whose estimate exceeds the destination folder's usable space.
Before each frame write, the coordinator rechecks the same volume for the
remaining frames, including the current one. GIF uses the per-frame bound
above. MP4 uses the target bitrate times the remaining playback duration,
rounded up to whole bytes. Both retain a 2 MiB file allowance. Frames already
accepted by the encoder no longer count toward the estimate, regardless of
how well they compressed. The previous destination remains in place.
This check cannot reserve space or predict encoder
buffering, bitrate overshoot or concurrent writes. A failed check or write
discards the staged output and returns the user to the submitted settings.

## Path

`scene/JuliaVideoPath` holds up to 1024 keyframe points. Consecutive coincident
points (numerically equal, so `+0.0` and `-0.0` coincide) are merged, signed zero
is stored as `+0.0`, and a path that collapses to one point is rejected. Points may
lie anywhere in the finite binary64 range, also outside the map.

The interpolation is a centripetal Catmull-Rom spline (knot spacing by the square
root of chord length) through every point, with mirrored phantom end points for open curves
`P0 + (P0 - P1)` and `Pn-1 + (Pn-1 - Pn-2)`. Two points give a straight segment.
Before any spline or length arithmetic the coordinates are divided by the power of
two that brings the largest one below 2 (exact, apart from coordinates far below the
path's own size; a coordinate shared by every point is kept exactly), and the spline
is evaluated with normalized weights. Each interpolation step adds one rounded,
weighted difference, so a straight segment's frames move monotonically and never
leave it, even across a single ulp. Lengths stay
in these units and boundary-field midpoints are formed in them, so a curve that stays
finite is timed in both modes without overflow. When the timeline is built, every
coordinate of every segment is checked at its extrema (the cubic's ends and the
zeros of its slope), with a relative margin of 1e-9, so no frame between table
samples can leave the finite range. A path whose
curve leaves the finite range, or whose points are too close together relative to
their magnitude to give distinct knots, is rejected when the timeline is built.

## Timeline

`scene/JuliaVideoTimeline` maps a frame index to `c` without rendering:

1. the spline is sampled at 256 points per segment to build a cumulative
   travel-time table: chord length, divided by the relative speed at the chord's
   midpoint for boundary slowdown;
2. in One way, frame `i` of `N` targets the fraction `ease(i / (N - 1))` of the total travel
   time. `ease` accelerates with a smoothstep speed ramp over the first 15 % of the
   motion, cruises, and brakes symmetrically over the last 15 %;
3. the table is inverted by linear interpolation between samples and the spline is
   evaluated there (Barry-Goldman form). In One way, frame 0 and frame `N - 1` return the
   first and last keyframe exactly.

Duration covers one cycle. The two cyclic modes sample the half-open interval
`[0, N)` so the next cycle starts at the first point without a duplicated hold.

- **Ping-pong** reaches the last point exactly at `k = floor(N / 2)`.
  The outbound leg uses `ease(i / k)` and the return uses
  `ease((N - i) / (N - k))` on the same travel table. Odd cycles give the
  extra interval to the return. At the minimum of two frames only the two
  endpoints are sampled.
- **Closed path** merges a repeated final copy of the first point in the job,
  preserving the editor draft. With two remaining points it uses Ping-pong.
  Otherwise the last-to-first segment participates in the travel table,
  including boundary slowdown. The control sequence wraps as
  `last, first, second, ..., last, first, second` so the incoming and outgoing
  segments share the tangent at the first point. The travel fraction is
  `i / N` without endpoint easing, keeping motion through the seam.

A Linear override uses the bounded straight interpolation between adjacent
controls in both the outline and travel table. Adjacent curves keep their
original controls, so a join can have a corner. The last member of a run of
coincident points supplies outgoing settings. A repeated closing point and
unused terminal settings are ignored in the job.

With any active hold or non-AUTO pace, use the same leg fractions without
global easing. CONSTANT uses chord length even with boundary slowdown.
Other segments keep the selected boundary weighting. Locate the segment
in cumulative travel time and divide by its own time to obtain local
progress. For hold fraction `h`, stay at the exact starting point through
`h`, then use `(progress - h) / (1 - h)`. EASE applies the same 15% ramp
to that result. AUTO and CONSTANT use it directly. Invert the resulting
travel time as above. The reverse leg retraces holds as well as motion.
A hold shorter than the frame interval may not appear in sampled frames.

Only `+`, `-`, `*`, `/`, power-of-two scaling and `StrictMath` (`hypot`, `sqrt`) are used, so a job gives
bit-identical constants on every platform for the same boundary field. The
algorithm identifier `JuliaVideoTimeline.algorithmFor(video)` changes whenever a frame's
constant could change.

The editor draws samples of the same spline before timing is applied. Live preview
builds the same job timeline from the duration, frame rate and timing mode
that Path shares with the export settings, so it plays the export's frames.
Its clock is `JuliaVideoPlaybackClock`: frame `i` is due at `i / fps` (the MP4
presentation time) and playback ends at the actual duration `frameCount / fps`;
the map's move speed does not affect it. The live renderer can skip
intermediate frames when it falls behind, while preserving the first and last samples
and the exact reversal frame. This does not affect offline frame count or ordering.

### Boundary slowdown

Boundary slowdown reads a Mandelbrot boundary field computed for the job, never the
explorer's asynchronously loaded thumbnail. `render/JuliaVideoBoundaryField`
renders the Mandelbrot home view on the job's recorded grid
(`BoundaryFieldSettings`: width, height, iterations, range, minimum speed; default
560 × 384, 1000 iterations, range 16, minimum 0.1; the range is at most 64
pixels, and the grid is at least 1.1 times as wide as high so it covers the whole
set) with the CPU preview backends and
builds `MandelbrotBoundaryDistance` from it, using the same iteration count for the
exterior distance estimate. Where that estimate is unavailable, a point beyond the
grid adds its distance from the grid's edge, so points far outside the set are never
slowed. The relative speed is `distance / range`, clamped to
`[minimumSpeed, 1]`. The timeline is built only from a field whose settings equal
the job's; uniform timing takes no field. Computing the field blocks its thread
and must run off the JavaFX Application Thread. It returns `null` on cancellation,
which is checked during the map render, once the map completes, and in the distance
pass after at most 65,536 neighbor tests (or one search row, if longer).

## Editable projects

The Path editor saves a separate binary file with extension `.fljp`.
Versions 1 and 2 use big-endian Java data streams. The header contains ASCII
`FLJP` and a 32-bit version. A length-prefixed UTF-8 scene from
`FractalSceneJson` precedes the ordered binary64 point pairs, selection,
optional pending coordinate strings, playback name, boundary slowdown,
selected format and GIF and MP4 drafts. Choice indices follow the version 1
export form order. Changes to that order require migration. Text fields use
`writeUTF` (at most 65,535 modified UTF-8 bytes each). Version 2 appends one record per draft point
after both forms (linear flag, UTF pace name and unsigned hold percentage
from 0 through 99). Version 1 loads as curved, AUTO and zero hold.
A trailing CRC32
covers all preceding bytes. The total limit is 2 MiB.

Incomplete paths and invalid duration or coordinate text are editable.
The reader checks the checksum, version, structure, bounds and export choices
before applying the scene through the main view's render and map checks.
The export dialog still checks local GPU and encoder availability.
The writer checks a round trip before atomic replacement. No output location,
rendered frame or job progress is saved. The recovery file `last-julia.fljp`
beside the last session uses the same format and is written once, on normal
close of the main window.
Both explicit saves and recovery writes run on non-daemon threads so normal
JVM shutdown waits for atomic replacement even after the last window closes.

## Job manifest

`scene/JuliaVideoJobManifest` is written with every job as UTF-8 JSON. Schema
version 3 for a GIF:

```json
{
  "schemaVersion": 3,
  "kind": "juliaParameterVideoJob",
  "timelineAlgorithm": "centripetal-catmull-rom/arc-length-256/ease-0.15/v1",
  "scene": { "schemaVersion": 2, "fractal": "JULIA", "...": "scene format" },
  "path": {
    "interpolation": "CENTRIPETAL_CATMULL_ROM",
    "points": [{"real": -0.8, "imaginary": 0.156}, {"real": 0.285, "imaginary": 0.01}]
  },
  "timing": {
    "mode": "BOUNDARY_SLOWDOWN",
    "boundaryField": {"width": 560, "height": 384, "iterations": 1000, "range": 16, "minimumSpeed": 0.1}
  },
  "timeline": {"durationSeconds": "1.05", "framesPerSecond": 30, "frameCount": 32},
  "output": {
    "width": 1920,
    "height": 1080,
    "renderQuality": "ANTIALIASED",
    "antialiasAlgorithm": "adaptive-regular-2x2-8x8/v1",
    "format": "GIF"
  }
}
```

- `scene` is the [scene format](SESSION_FORMAT.md#schema-contract) snapshot of the
  base scene;
- path constants and the minimum speed are written with `Double.toString`, so they
  read back bit for bit (negative zero, which JSON decimals cannot carry, is
  written as `0.0`); the duration is a decimal string;
- `boundaryField` is present only for `BOUNDARY_SLOWDOWN`;
- `frameCount` is derived and written for inspection; a reader rejects a manifest
  whose value disagrees with its duration and frame rate;
- algorithm identifiers must be non-blank text that UTF-8 can encode (no lone
  surrogates), checked when a manifest is created or read;
- `antialiasAlgorithm` is `AdaptivePngExportService.ALGORITHM_VERSION` for
  `ANTIALIASED` and `null` otherwise;
- Custom segment motion uses schema 6, explicit playback in every mode,
  timeline `segment-motion/arc-length-256/v3` and three fields on every
  point: boolean `linear`, `pace` (AUTO, CONSTANT or EASE) and integer
  `holdPercent` (0–99). The following rules describe default motion.
- Cyclic playback uses version 5 for every format and quality, with
  `path.playback` set to `PING_PONG` or `CLOSED_PATH` and timeline identifier
  `centripetal-catmull-rom/arc-length-256/cycle/v2`. Output fields still
  follow the format and quality. Versions 2–4 imply One way, omit `playback`
  and retain the original v1 timeline. The following version rules apply to One way.
- MP4 with the black interior uses schema version 2. The `format` identifies the
  codec and the output object also records `averageBitrate` in bits per second.
- GIF, and a scene of either format whose interior color is not black, use schema
  version 3 (MP4 still records `averageBitrate`). Readers of versions 1 and 2
  would render that interior black and do not know GIF, so they must reject the
  job. A reader rejects a manifest whose version does not match its format,
  quality and interior color.
- A Fast GPU draft uses schema version 4 for any format and interior color. Its
  output object adds `"gpuDraft": {"algorithm": ..., "brightPointFilter": ...,
  "device": ..., "deviceIdentity": ...}` after `antialiasAlgorithm` (which is
  `null`): the preview kernel's `GpuJuliaPreviewRequest.ALGORITHM`, the
  bright-point filter's `JuliaBrightPointFilter.ALGORITHM` or `null` when
  isolated bright points are kept, the GPU name with its Vulkan version, and
  `vendor=0x…;device=0x…;driver=0x…;vulkan=…` from the Vulkan vendor and device
  IDs, driver version and API version, so the job records which GPU and driver
  drew it even when names coincide. The IDs describe a GPU model and driver, not
  one computer. `renderQuality` `FAST_GPU_DRAFT` labels the frames as
  approximate. Readers of earlier versions reject the job; version 4 requires
  the object, and other qualities never carry it.
- Schema version 1 described PNG sequences. GIF replaced them, and version 1 is
  no longer written or read.

Readers reject other schema versions and kinds, missing fields, invalid values,
and manifests over 1 MiB of UTF-8. Unknown fields are ignored. A manifest is refused
when it is created if its UTF-8 text would be longer than 1 MiB, or if its scene would not read back to
the same scene text (for example a palette with more stops than the scene reader
accepts), so every manifest reads back as the job it was written with. Every
field that can change a frame belongs to the schema; adding one needs a new schema
version, which older readers reject. Both formats are written whole and every
export starts from the first frame; there is no resume.

## Offline CPU export and GIF files

`export/JuliaVideoGifExport` consumes a `JuliaVideo` on a background caller.
One dedicated producer computes CPU frames using the standalone
[PNG export pipeline](PNG_EXPORT.md#contract). The same scene-to-grid mapping
keeps the exact center and decimal vertical span, with square pixel spacing.
The iteration limit follows the captured scene and is constant across the
sequence. Base colors the completed base pass. Antialiased also applies the
standalone adaptive 2×2–8×8 pass, regardless of the scene's interactive AA mode.

The caller encodes frames in order while the producer can render one frame
ahead. Admission uses the standalone full-frame memory check with an extra
eight bytes per pixel for that additional ARGB output and the encoder's indexed
copy. Progress counts encoded frames. Once a frame completes, the average
elapsed time per frame estimates the remaining time. Cancellation signals the
renderer and encoder and drains active render tasks before discarding the
staged file.

`export/JuliaVideoFramePreview` renders one frame with the job's own timeline,
size check, whole-timeline draft check and frame renderer, and returns the pixels
the encoder would receive, with alpha forced opaque (encoders ignore it). It writes
no file and checks neither storage nor the encoder. The
[frame preview window](../platform/MACOS_UI.md#julia-export-frame-preview) runs one
such render at a time, and an export waits for a cancelled one to drain, because each
render's memory admission assumes no other. `ui/JuliaVideoJobs` enforces this for all
views of the main window: one export and one frame preview at a time.

`export/GifSequenceWriter` encodes with the JDK GIF writer (`java.desktop`), so
no dependency or native code is needed on any platform. The rendered
premultiplied ARGB frames are opaque and are passed as RGB without copying. The
JDK writer reduces each frame to its own local palette of at most 256 colors
(octree quantization without dithering); a frame with at most 256 colors is
stored exactly. Every frame covers the full canvas with disposal `none`. Frame
`i` starts at `round(i × 100 / fps)` hundredths of a second, so each delay is
the difference of two such starts: rounding never accumulates, the total equals
the actual duration to the nearest hundredth, and the 50 fps limit keeps every
delay at least 2. `JuliaVideoGifExport.playbackSeconds` is that total, and the
export dialog shows it for GIF to hundredths of a second (1.05 s at 30 fps:
32 frames, 1.07 s, while the timeline lasts about 1.067 s). The first frame
carries a `NETSCAPE2.0` application extension with loop count 0 (forever) and a
comment extension holding the UTF-8 manifest.

Cancellation aborts the JDK writer from its progress callbacks and is also
checked before and after each frame. The JDK writer builds a frame's palette and
indexed copy before its first callback, which cannot be interrupted, so a
cancellation during that step takes effect when it completes: about 0.7 s for a
synthetic 3840×2160 frame and 1.4 s for 4096×4096 on an Apple Silicon Mac
(review diagnostics, 2026-12-04). Once aborted, the writer adds no bytes for the
frame. A write failure of a frame or of the trailer ends the job with its
`IOException`.

A unique staging directory sits beside the chosen destination, which must be a
regular file or missing, in an existing folder. Failures and cancellation
discard staging and preserve any existing destination; the atomic move after
the GIF trailer is the publication point.

## Fast GPU draft

`export/JuliaVideoGpuDraft` supplies the frames of `FAST_GPU_DRAFT` jobs to the
same pipeline, GIF and MP4 writers. `JuliaVideoGifExport` and
`JuliaVideoMp4Export` take it as an extra argument, required exactly for that
quality. It renders each frame with the
[approximate Julia GPU kernel](../platform/GPU_RUNTIME.md#julia-gpu-paths) on the
main window's runtime, with the CPU job's grid (same center, vertical span and
square spacing) and the scene's iteration limit and smooth palette coloring;
the frames need not match Base. The optional bright-point filter is the one of
Explore Julia Parameters.

The job manifest records the GPU device, so the device is read before the
destination is opened. Orbit traps, smooth gradient palette, at most 10,000
iterations, the single-precision grid, the kernel's memory budget and the
device's storage buffer range are the same in every frame and are checked once.
Then the constant of every frame of the timeline must lie within ±4; the pass
stops on cancellation. The first unsupported frame refuses the job before any
frame renders, and its staging file is removed. The dialog runs the same checks at the keyframes without
waiting for GPU work. The draft never falls back to the CPU: an empty kernel
result stops the job with an error naming the runtime's state, and both GIF and
MP4 preserve an existing destination. A frame that finishes after
cancellation is discarded.

## macOS MP4 encoding

`export/JuliaVideoMp4Export` uses the same bounded CPU producer as GIF.
The separate native bridge uses the system AVFoundation encoder.
It checks the selected settings and starts the writer before building the
timeline. A missing or unloadable bridge disables MP4 in the dialog. An
encoder that refuses an individual job reports a job error. The pre-render
admission check includes the estimated storage and the BGRA staging buffer.

The writer appends frames in order at rational presentation times `i / fps`
and ends the session at `frameCount / fps`. It waits for AVFoundation to
signal input readiness and finalization. Bounded waits let the export worker
check cancellation even if no signal arrives. Frames are allocated from a pixel
buffer pool that the writer owns. The adaptor's `pixelBufferPool` is not used:
it belongs to the compression session, which can replace and free it on an
encoder thread while a frame is being allocated. Once finalization has started,
cancellation waits for it to finish before discarding the staged file.
The versioned JSON manifest is
embedded as the MP4 user comment, so the job description and video publish in
one atomic replacement. A unique staging directory sits beside the chosen
destination; failures and cancellation drain the writer, discard staging and
preserve any existing destination. The atomic move is the publication point.

Closing the writer can block while the system encoder stalls, both in
`cancelWriting` and while draining a started finalization. `EncoderRelease`
therefore closes it on a daemon thread, and the export worker waits at most
10 seconds. After that the export ends without publishing, so the dialog closes
and the application can quit. The release continues in the background and owns
the native session; `StagedFile` removes the staging folder only when the
release returns. Until then further MP4 exports are refused, so stalled encoders
cannot accumulate. If the application exits first, the hidden
`.fractallens-mp4-*` folder stays beside the destination and can be deleted by
hand. The wait in `appendPixelBuffer` is not bounded: a stall inside that call
still blocks the worker.

Run the opt-in codec test on macOS with the command-line developer tools and
working H.264 and HEVC encoders:

```shell
caffeinate -di ./mvnw -Dfractal.mp4.tests=true -Dtest=JuliaVideoMp4ExportTest test
```

The test decodes both formats with AVFoundation and checks codec, dimensions,
frame order, timestamps, duration, manifest and decoded color error against
the CPU frames. It also exercises cancellation, staging cleanup and an encoder
whose cancellation or finalization does not complete.

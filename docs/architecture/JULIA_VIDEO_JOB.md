# Julia parameter video: timeline and job manifest

`ROADMAP.md`, "Julia parameter video from Explore Julia Parameters", owns the
requirements and acceptance. This document records the implemented model: the
immutable video description, deterministic timeline, versioned job manifest,
offline CPU export to a PNG sequence, macOS MP4 and the Fast GPU draft. The
[parameter map and export dialog](../platform/MACOS_UI.md#export-a-julia-parameter-video)
use this pipeline for PNG and macOS MP4.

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
  120 frames per second;
- the output size is 16 to 8192 pixels per side; MP4 formats need an even width
  and height. The export memory budget is checked again before rendering;
- render quality is `FAST_GPU_DRAFT`, `BASE` or `ANTIALIASED`; the format is
  `PNG_SEQUENCE`, `MP4_H264` or `MP4_HEVC`.

The frame count is `round(duration × fps)`, half up on the decimal value, and at
least 2. Frame `i` has timestamp `i / fps`; the actual duration is
`frameCount / fps` (5 s at 30 fps gives 150 frames and 5 s; 1.05 s at 30 fps gives
32 frames and about 1.067 s).

PNG sequence storage is estimated conservatively as uncompressed RGBA pixels plus
per-row filter bytes and 4 KiB overhead per frame; `requireStorage` rejects a job
that may not fit. MP4 storage depends on encoder settings and is estimated by the
MP4 writer.

## Path

`scene/JuliaVideoPath` holds up to 1024 keyframe points. Consecutive coincident
points (numerically equal, so `+0.0` and `-0.0` coincide) are merged, signed zero
is stored as `+0.0`, and a path that collapses to one point is rejected. Points may
lie anywhere in the finite binary64 range, also outside the map.

The interpolation is a centripetal Catmull-Rom spline (knot spacing by the square
root of chord length) through every point, with mirrored phantom end points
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
2. frame `i` of `N` targets the fraction `ease(i / (N - 1))` of the total travel
   time. `ease` accelerates with a smoothstep speed ramp over the first 15 % of the
   motion, cruises, and brakes symmetrically over the last 15 %;
3. the table is inverted by linear interpolation between samples and the spline is
   evaluated there (Barry-Goldman form). Frame 0 and frame `N - 1` return the
   first and last keyframe exactly.

Only `+`, `-`, `*`, `/`, power-of-two scaling and `StrictMath` (`hypot`, `sqrt`) are used, so a job gives
bit-identical constants on every platform for the same boundary field. The
algorithm identifier `JuliaVideoTimeline.ALGORITHM` changes whenever a frame's
constant could change.

The editor draws samples of the same spline before timing is applied. Live preview
evaluates the timeline with its preview duration and frame rate. The map's move
speed scales the playback clock. The live renderer can
skip intermediate frames when it falls behind, while showing both exact
endpoint parameters. This does not affect offline frame count or ordering.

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

## Job manifest

`scene/JuliaVideoJobManifest` is written with every job as UTF-8 JSON. Schema
version 1:

```json
{
  "schemaVersion": 1,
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
    "format": "PNG_SEQUENCE"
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
- MP4 uses schema version 2. The `format` identifies the codec and the output
  object also records `averageBitrate` in bits per second. PNG keeps schema
  version 1 so existing sequences still resume.
- A scene whose interior color is not black uses schema version 3 for either
  format (MP4 still records `averageBitrate`). Readers of versions 1 and 2 would
  render that interior black and mix colors in a resumed sequence, so they must
  reject the job. Black-interior jobs keep versions 1 and 2, and a reader rejects
  a manifest whose version does not match its format and interior color.
- A Fast GPU draft uses schema version 4 for any format and interior color. Its
  output object adds `"gpuDraft": {"algorithm": ..., "brightPointFilter": ...,
  "device": ..., "deviceIdentity": ...}` after `antialiasAlgorithm` (which is
  `null`): the preview kernel's `GpuJuliaPreviewRequest.ALGORITHM`, the
  bright-point filter's `JuliaBrightPointFilter.ALGORITHM` or `null` when
  isolated bright points are kept, the GPU name with its Vulkan version, and
  `vendor=0x…;device=0x…;driver=0x…;vulkan=…` from the Vulkan vendor and device
  IDs, driver version and API version. Resume compares the identity, so another
  GPU or driver with the same name starts a new job. The IDs describe a GPU model
  and driver, not one computer. `renderQuality`
  `FAST_GPU_DRAFT` labels the frames as approximate. Readers of earlier versions
  reject the job; version 4 requires the object, and other qualities never
  carry it.

Readers reject other schema versions and kinds, missing fields, invalid values,
and manifests over 1 MiB of UTF-8. Unknown fields are ignored. A manifest is refused
when it is created if its UTF-8 text would be longer than 1 MiB, or if its scene would not read back to
the same scene text (for example a palette with more stops than the scene reader
accepts), so every job can resume from its own manifest.

Resume compatibility is strict: a job may keep the frames of an earlier job only
for a PNG sequence whose canonical manifest is identical, including both algorithm
identifiers. The existing file is read and written again in canonical form, so its
formatting and fields the schema version does not define are not compared. Every
field that can change a frame belongs to the schema; adding one needs a new schema
version, which older readers reject. Any difference, also a change of frame rate or
size, means a new job.
MP4 export always restarts.

## Offline CPU export and PNG sequences

`export/JuliaVideoPngExport` consumes a `JuliaVideo` on a background caller.
One dedicated producer computes CPU frames using the standalone
[PNG export pipeline](PNG_EXPORT.md#contract). The same scene-to-grid mapping
keeps the exact center and decimal vertical span, with square pixel spacing.
The iteration limit follows the captured scene and is constant across the
sequence. Base colors the completed base pass. Antialiased also applies the
standalone adaptive 2×2–8×8 pass, regardless of the scene's interactive AA mode.

The caller writes frames in order while the producer can render one frame
ahead. Admission uses the standalone full-frame memory check with an extra
four bytes per pixel for that additional ARGB output. Progress counts published
frames and frames retained on resume. Once a new frame completes, the average
elapsed time per newly written frame estimates the remaining time. Cancellation
signals the renderer and encoder and drains active render tasks before releasing
the destination. A frame already committed by its atomic move remains usable.

The destination has a `manifest.json` file and zero-based names
`frame-000000.png`, `frame-000001.png`, and so on. Frame rate and playback
duration come from the manifest. A new job requires a directory that is empty
apart from recognized OS metadata. Use explicit resume with a compatible
manifest to reuse previous work. Resume checks each expected frame's PNG
signature, dimensions, chunk checksums and end marker. Missing or damaged
frames are rendered again. Both new jobs and resume ignore and preserve
regular metadata files named `.DS_Store`, `._*` (AppleDouble), `Thumbs.db` and
`desktop.ini`. Other unexpected entries cause the export to fail. Storage
admission uses the estimate for the remaining frames.

The writer locks `.fractallens.lock` for the duration of each export. The file
stays with the manifest so later runs can acquire the same lock. Manifest and
frames are staged in the destination and published by atomic moves. A file
system without locking or atomic moves reports an error. Cancellation and
failure remove the current staging file and keep completed frames. Resume also
removes recognized staging files left by an interrupted process.

## Fast GPU draft

`export/JuliaVideoGpuDraft` supplies the frames of `FAST_GPU_DRAFT` jobs to the
same pipeline, PNG sequence and MP4 writers. `JuliaVideoPngExport` and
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
stops on cancellation. The first unsupported frame refuses the job. For a PNG
sequence the timeline is built and checked before the writer creates the
directory or its lock file, so a refused job leaves no trace. The dialog runs the same checks at the keyframes without
waiting for GPU work. The draft never falls back to the CPU: an empty kernel
result stops the job with an error naming the runtime's state. The PNG sequence
keeps completed frames for resume on the same device and driver with the same filter, and
MP4 preserves an existing destination. A frame that finishes after
cancellation is discarded.

## macOS MP4 encoding

`export/JuliaVideoMp4Export` uses the same bounded CPU producer as PNG.
The separate native bridge uses the system AVFoundation encoder.
It checks the selected settings and starts the writer before building the
timeline. A missing or unloadable bridge disables MP4 in the dialog. An
encoder that refuses an individual job reports a job error. The pre-render
admission check includes the estimated storage and the BGRA staging buffer.

The writer appends frames in order at rational presentation times `i / fps`
and ends the session at `frameCount / fps`. It waits for AVFoundation to
signal input readiness and finalization. Bounded waits let the export worker
check cancellation even if no signal arrives. Once finalization has started,
cancellation waits for it to finish before discarding the staged file.
The version 2 JSON manifest is
embedded as the MP4 user comment, so the job description and video publish in
one atomic replacement. A unique staging directory sits beside the chosen
destination; failures and cancellation drain the writer, discard staging and
preserve any existing destination. The atomic move is the publication point.

Run the opt-in codec test on macOS with the command-line developer tools and
working H.264 and HEVC encoders:

```shell
caffeinate -di ./mvnw -Dfractal.mp4.tests=true -Dtest=JuliaVideoMp4ExportTest test
```

The test decodes both formats with AVFoundation and checks codec, dimensions,
frame order, timestamps, duration, manifest and decoded color error against
the CPU frames. It also exercises cancellation and staging cleanup.

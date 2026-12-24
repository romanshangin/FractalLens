# Explore Julia Parameters: latency and smoothness on a Retina Mac

Date: 2026-11-23 (UTC). Goal: measure the gesture-to-visible latency, frame
cadence and per-frame cost of **Render > Explore Julia Parameters…** as
delivered in PR #87, and decide whether direct GPU texture presentation is
worth prototyping. Protocol: [JULIA_EXPLORER_LATENCY.md](JULIA_EXPLORER_LATENCY.md).
Selected numbers: [summary CSV](JULIA_EXPLORER_LATENCY_SUMMARY.csv). A
[follow-up](#follow-up-bright-point-filter-on-the-gpu) moved the bright-point
filter to the GPU and was retained; the measurements before it describe the
code state of PR #87. A [second follow-up](#follow-up-map-pacing) made
the map point's speed independent of the distance and slower near the set's boundary. A
[later follow-up](#follow-up-kernel-warm-up-after-the-julia-view-renders) warms the
kernel once the Julia view has rendered and was retained.

## Environment and code state

Apple M3 Pro, 12 logical processors, built-in Liquid Retina XDR display at the
default scaling (1728x1117 logical points, output scale 2.0, JavaFX pulses at
about 8 ms), macOS 27.2.1 (as reported by Java), ARM64 Java 26.0.1, JavaFX
26.0.2 (requested pipeline `mtl,es2,sw`), MoltenVK, 2 GiB heap, AC power. No
thermal or performance warning was recorded before or after the campaign.
`caffeinate -di` held the system and display assertions for the whole
controller script and no `caffeinate` process or assertion remained afterwards.
No other test or benchmark ran during the campaign.

Code: branch `chore/julia-explorer-latency` on base and merge base `ceb0dd7`
(PR #87 merged), with the uncommitted recording points and driver described in
the protocol. The map's behavior is unchanged from `main`. Raw CSVs, logs, the
candidate diff and power snapshots are in a private archive
(`benchmarks/julia-explorer-latency-private-20261122/`), not in the public
checkout.

Runs, in this order:

| Run | JVMs | Content |
| --- | ---: | --- |
| cold-open | 5 | First map opening in a fresh JVM, 1680x1000, 300 iterations |
| cold-drag | 5 | Drag started in the same FX event as the first opening |
| control | 1 | 1200x760 and 1680x1000 × 300 and 1000 iterations × click and drag; 2 warmup + 10 measured rounds each; no screen capture |
| pulse | 4 | JavaFX pulse logger, drag only, 1 warmup + 3 rounds per size and limit |
| screen | 1 | Robot screen capture, 1200x760, 300 iterations, 1 warmup + 3 rounds |

Every trial committed exactly the target constant. Every published frame of
the control run reached a post-layout pulse (0% superseded).

## First launch and kernel warm-up

| Measure (1680x1000, 300 iterations, 5 cold JVMs) | Median | Max |
| --- | ---: | ---: |
| Map opened → first frame submitted | 22.3 | 25.0 |
| First runtime call (kernel creation included) | 123.6 | 130.3 |
| of which outside the kernel (shader compilation, pipeline) | 98.3 | 104.6 |
| First bright-point filter (cold JIT; warm ≈ 3.5) | 12.0 | 14.1 |
| Map opened → first frame published | 167.4 | 173.2 |
| Map opened → first frame at a pulse | 168.0 | 176.3 |

A warm reopening of the map takes 49–58 ms to its first frame. The kernel is
not warm until the first frame has been published, about 170 ms after the map
opens. When the drag starts in the same event as the opening, the opening frame
is superseded but its native call cannot be interrupted: the first drag frame
waits for it. Drag input → first published frame is then 21.4 ms median but
108.8 ms p95 and 131.2 ms at most (240 inputs), against 20.5 / 29.9 / 40.9 ms
in warm drags. Whether warm-up finishes before the first gesture therefore
depends on the user: a gesture that starts more than about 170 ms after the
window appears meets a warm kernel; a faster one sees up to about 130 ms of
extra delay on its first frames.

## Input response, frame cadence and release

Milliseconds, control run, medians with nearest-rank p95 in parentheses.
"Response" is the first frame whose render started at or after the input; the
pulse column is the main scene's post-layout pulse that carries that frame.

| Size (physical) | Limit | Drag input → frame | → pulse | Drag frame interval | Click frame interval | Release → first frame, drag / click |
| --- | ---: | ---: | ---: | ---: | ---: | ---: |
| 2400x1520 | 300 | 14.3 (25.9) | 17.3 (32.4) | 14.7 (18.6) | 9.9 (18.3) | 13.6 / 32.0 |
| 2400x1520 | 1000 | 12.3 (25.5) | 15.1 (30.9) | 14.9 (18.6) | 9.8 (18.1) | 19.7 / 46.0 |
| 3360x2000 | 300 | 20.5 (29.9) | 25.4 (33.6) | 16.6 (19.2) | 16.6 (19.1) | 19.2 / 44.3 |
| 3360x2000 | 1000 | 16.2 (32.1) | 20.4 (35.5) | 17.0 (25.6) | 16.6 (25.4) | 27.0 / 45.8 |

480 drag inputs and 5,000–7,200 frames per row. The largest frame interval in
any row is 37 ms. A click's first frame comes later than a drag's because the
map's animation timer only records a time origin on its first tick after
release and submits on the second.

Arrival at the selected point is governed by the map's pacing, not by
rendering:

| Size | Limit | Release → final frame, drag | Release → final frame, click | Frames per click |
| --- | ---: | ---: | ---: | ---: |
| 2400x1520 | 300 | 6,719 (6,935) | 8,492 (8,682) | 712 |
| 2400x1520 | 1000 | 6,880 (7,212) | 8,557 (8,880) | 720 |
| 3360x2000 | 300 | 7,742 (7,953) | 9,526 (9,874) | 590 |
| 3360x2000 | 1000 | 8,282 (8,588) | 9,951 (10,253) | 610 |

The map commits 2–7 ms after the final frame. The 72-point path between the
two constants takes 7–10 s although frames keep arriving every 10–17 ms:
near changing edges the pacing cuts the per-frame step to its minimum budget,
so motion slows to a few map points per second. The time grows by about 1 s on
the larger canvas because each frame takes longer while the step budget is
time-based. This is the dominant visible delay of the feature and a product
question, not a rendering cost; this measurement does not change the pacing.

## Where a frame's time goes

Medians in milliseconds over all drag frames (1200x760: 5,796 frames at 300;
1680x1000: 5,340 at 300 and 5,155 at 1000).

| Stage | 2400x1520, 300 | 3360x2000, 300 | 3360x2000, 1000 |
| --- | ---: | ---: | ---: |
| Submit → worker start | 0.46 | 0.36 | 0.37 |
| GPU dispatch (kernel, submission, fence) | 5.08 | 6.54 | 6.96 |
| ARGB readback into `int[]` | 0.79 | 1.09 | 1.02 |
| Setup, upload, runtime overhead | < 0.05 | < 0.05 | < 0.05 |
| CPU bright-point filter | 2.62 | 3.56 | 3.80 |
| FX queue wait | 0.03 | 0.02 | 0.02 |
| Copy into `PixelBuffer` and `updateBuffer` | 1.01 | 0.84 | 0.69 |
| **Submit → published** | **10.02** | **12.51** | **13.07** |
| Published → post-layout pulse | 3.73 | 4.34 | 4.48 |
| Prism painting of the main window (pulse logger, 1 ms resolution, mean) | 0.09 | 1.97 | 1.91 |
| Prism presenting (mean) | 0.00 | 0.00 | 0.00 |

p95 values: dispatch 8.5 / 8.4 / 14.9 ms, filter 3.3 / 4.0 / 5.1 ms, readback
1.0 / 1.5 / 1.4 ms, copy 1.2 / 1.3 / 1.1 ms. Click frames show the same split.
At 1000 iterations the dispatch grows only slightly on this path, unlike the
19.23 ms spiral scene of the [GPU Julia benchmark](GPU_JULIA_RESULTS.md): the
two endpoints and the path between them contain fewer slow-escaping pixels.

At 3360x2000 the GPU kernel is about half of the 12.5 ms software frame. The
CPU image path after it, readback, bright-point filter and `PixelBuffer` copy,
is 5.5 ms; with Prism's texture upload and drawing it is about 7.5 ms. The
bright-point filter alone is the largest CPU stage. The frame does not fit one
8.3 ms pulse, so frames land on every second pulse (16.6 ms cadence); at
2400x1520 the 10 ms frame alternates between one and two pulses during clicks.

## Screen-capture proxy (perturbed)

The screen run is not a latency result. Robot capture of the 64x16-point strip
runs on the FX thread and took 14.0–15.8 s of each 17–20 s trial, so frame
intervals rose from 10–15 ms to 34 ms, release → final screen observation took
17.1–20.5 s and drag input → screen observation was 98.8 ms median. Publication → screen
observation was 48.6 ms median, which includes the capture period. The run does
show that frames reach the composited window in order: at most 0.37% of frames
went unobserved, and the screen identified the expected final frame in every
trial. No unperturbed compositor or panel timestamp was measured.

## Decisions

- **Gesture-to-visible latency on the measured Mac: measured, not a gate.**
  Warm drag input reaches a published frame in 12–21 ms median and 26–32 ms
  p95, and a post-layout pulse in 15–25 ms median and 31–36 ms p95. Software
  frames arrive every 10–17 ms, p95 at most 26 ms, with no superseded frame.
  No predeclared threshold existed, so this is evidence for the open roadmap
  item, not acceptance.
- **Kernel warm-up: measured.** The first frame after opening takes about
  170 ms, 100 ms of it kernel creation. A gesture within that window waits up to
  about 130 ms. Warming the kernel earlier (for example when Julia GPU becomes
  available) would hide it; not implemented here.
- **Direct GPU texture presentation: inconclusive, not prototyped.**
  Readback, copy and Prism painting together cost about 4 ms of a 12.5 ms frame
  at 3360x2000 (about 2 ms at 2400x1520). That is material, but it is neither
  the largest stage nor the visible bottleneck: the CPU bright-point filter
  costs about 3.5 ms by itself, and arrival at the target is limited by pacing
  for seconds. Direct presentation would also need a JavaFX external-texture
  path that has no public API. Measure a GPU-side bright-point filter first: it
  would remove the largest CPU stage while keeping the current image path, and
  bring the 3360x2000 frame close to one pulse. Reconsider direct presentation
  only if readback and publication then dominate the frame.
- **Pacing: reported for an owner decision.** Clicks and drags across
  dendrite-like regions take 7–10 s to settle at the selected point. Whether
  that is the intended visual continuity is a product question outside this
  measurement. The owner later chose a speed independent of the distance; see
  [map pacing](#follow-up-map-pacing).

## Not covered

Physical input-device and OS input-delivery latency (synthetic JavaFX events),
unperturbed compositor and panel scanout timing, ProMotion refresh behavior
beyond the observed 8 ms pulses, external displays and other scales, other
Julia constants and paths, Windows/Linux and Intel/AMD Macs, the CPU fallback
(none exists for the map), sustained thermal behavior beyond this campaign, and
memory growth over long sessions.

## Follow-up: bright-point filter on the GPU

Candidate: run the bright-point filter as a second compute pass in the same
command buffer as the Julia preview kernel and read back only the filtered
frame, removing the CPU filter from the map's frame path. Control: the code
state measured above (CPU filter on the Julia GPU worker), frozen as a separate
build before the candidate was written.

Declared before the candidate was implemented or measured:

- **Correctness:** for every tested frame, the GPU-filtered colors equal the CPU
  `JuliaBrightPointFilter` applied to the unfiltered GPU colors of the same
  request, bit for bit, including the one-pixel border, odd sizes and frames
  with dimmed pixels. Any mismatch rejects the candidate.
- **Workload:** the control-run matrix (1200x760 and 1680x1000 × 300 and 1000
  iterations), drag only, 1 warmup and 6 measured drags per configuration.
  Three JVM pairs alternating control and candidate (ABBA BA order: control,
  candidate, candidate, control, control, candidate), all without screen
  capture, under one `caffeinate -di` controller.
- **Retain:** pooled median render start → published frame at least 15% shorter
  at 3360x2000 for both limits, and in every configuration the pooled median and
  p95 of drag input → first post-layout pulse no more than 5% worse than control.
- **Reject:** render start → published frame less than 5% shorter at 3360x2000
  for either limit, or any configuration with drag input → first post-layout
  pulse median or p95 more than 10% worse.
- Otherwise **inconclusive**. Arrival time after release is reported but not
  gated: it is set by the pacing.

### Results

Campaign 2026-11-23 02:40–03:05 UTC, same machine and conditions as above
(AC power, no thermal or performance warning before or after, `caffeinate -di`
around the controller, nothing else running). Control: the frozen build of the
code state measured above; candidate: the same code with the GPU pass. Both
builds compiled from the same base `ceb0dd7`. Six JVMs in the declared order,
each with 1 warmup and 6 measured drags per configuration; 18 measured drags
and 864 drag inputs per configuration and build.

**Correctness.** The native check (`GpuJuliaNativeTest`, `-Pgpu-smoke`) renders
five constants, two colorings, 300 and 1000 iterations at 193x129, 2x2, 2x3,
3x3 and 641x401, then 193x129 again, unfiltered and filtered alternately, and
requires the GPU-filtered frame to equal the CPU reference applied to the
unfiltered GPU frame, with at least one dimmed pixel overall. It passes; with
the retained contrast changed from 16 to 17 in the shader it fails at the
first dendrite frame.

Pooled medians in milliseconds, p95 in parentheses, control → candidate:

| Size | Limit | Render start → published | Drag input → pulse | Frame interval at pulse |
| --- | ---: | ---: | ---: | ---: |
| 2400x1520 | 300 | 9.01 (13.95) → 7.03 (11.31), −21.9% | 15.95 (31.48) → 14.82 (28.40), −7.1% | 14.65 → 8.42 |
| 2400x1520 | 1000 | 8.30 (14.53) → 7.17 (12.81), −13.7% | 13.91 (29.53) → 13.94 (27.15), +0.2% | 10.31 → 8.51 |
| 3360x2000 | 300 | 12.35 (14.73) → 6.57 (9.67), −46.8% | 24.22 (34.33) → 13.07 (26.95), −46.0% | 16.65 → 8.34 |
| 3360x2000 | 1000 | 11.90 (21.35) → 6.29 (18.58), −47.1% | 20.31 (37.71) → 13.25 (26.41), −34.7% | 16.65 → 8.39 |

The CPU filter's 2.3–3.6 ms disappears from every frame. The candidate's
dispatch includes the second pass and still takes 4.3–4.7 ms median, against
4.0–6.4 ms in the control; the GPU pass is therefore cheap, but this
host-timed split cannot separate it from clock or contention effects. At
3360x2000 the frame now fits one 8.3 ms pulse, so the frame interval halves.
Because the pacing step budget is time-based, release → final frame also
shortened, by 8–32% (for example 7,951 → 5,433 ms at 3360x2000 and 300
iterations), with 5–23% more frames per drag.

**Exception: the first frame after opening the map is slower.** The first open
in each JVM (1200x760, 300 iterations, n = 3) took 161 → 257 ms median to its
first frame (runtime call 121 → 168 ms; the candidate compiles a second shader
and allocates the filtered buffer). Reopening the map, n = 3 per
configuration, took 47.5–58.0 → 56.1–56.4 ms: the filtered buffer is freed while
the map is closed and its first readback after reallocation takes 2.5–5.4 ms
instead of 0.4–0.9 ms. The gates did not cover opening; this cost is recorded,
not waived silently.

**Memory budget (found in review).** The filtered output is a second ARGB
buffer in the 128 MiB `fractal.gpu.juliaPreview.maxBytes` budget, which would
have halved the largest map frame to about 16.8 megapixels (below a full-screen
6K window or a 5K display at More Space). The retained version allocates it
only when it fits and otherwise filters that frame on the CPU as before; a
native test covers a frame that fits only unfiltered. No measured frame here
(at most 3360x2000, about 54 MB for both buffers) reaches that limit, so the
numbers above are unaffected; frames above it keep the control's CPU cost.

**Decision: retain.** Both 3360x2000 limits improve by at least 15% (46.8% and
47.1%), and no configuration's drag input → pulse median or p95 is more than 5%
worse (largest change +0.2% median, 2400x1520 at 1000 iterations). The CPU
filter is no longer in the frame path; `JuliaBrightPointFilter` remains as the
CPU reference for the native check and the hardware-independent test runtime.

**Direct GPU presentation after this change.** At 3360x2000 the frame is now
about 6.5 ms from submission to publication, of which readback (0.9 ms) and the
`PixelBuffer` copy (0.7–0.8 ms) are about 1.7 ms, plus about 2 ms of Prism
painting after the pulse. It already fits one 120 Hz pulse; direct presentation
could shorten input → pulse by at most a few milliseconds and stays
inconclusive and not prototyped.

## Follow-up: map pacing

Date: 2026-11-23 (UTC). Candidate: branch `feature/julia-explorer-pacing` on
base and merge base `2a33d4f`. Control: `main` at `2a33d4f` (the code state of
the GPU-filter follow-up), built in a separate worktree. Environment as above
(Apple M3 Pro, macOS 27.2.1, Java 26.0.1, JavaFX 26.0.2, AC power). Each run is
one JVM with the full default matrix (2 warmup and 10 measured rounds of click
and drag per size and limit, no screen capture) under `caffeinate -di`, with
nothing else running; every trial committed exactly its target constant. Raw
CSVs and logs are in a private archive
(`benchmarks/julia-explorer-pacing-private-20261122/`). No paired-process gate
was declared: the change is a decided product behavior, not an optimization.

**Rejected first candidate: ease-out to a deadline.** The owner first asked for
a click to arrive within about 0.6 s and a drag to settle within 0.5 s of
release. That candidate eased out (cubic, bent toward quadratic near changing
edges) to 0.55 s after a click and 0.45 s after each drag event. Measured
against the control in one controller script (control first): release → final
frame 6.9–8.0 s → 563–570 ms median for clicks and 5.4–6.5 s → 202–208 ms for
drags. On inspection the owner found that long moves changed frames too fast,
because the speed grew with the distance, and asked for one constant speed
instead, with no slowdown near edges.

**Rejected second candidate: constant 130 points per second.** One cruise speed
with no edge sample, reached in 50 ms (2,600 points/s²) and braked at the same
rate, measured in its own JVM against the same control run: release → final
frame 593–600 ms median for the 72-point click. On inspection the owner found it
visually too fast.

**Rejected third candidate: 100 points per second** (2,000 points/s²), measured
the same way: release → final frame 758–768 ms median for the 72-point click;
the workload's drag (about 94 points per second) settled before release. The
owner found it still too fast.

**Rejected fourth candidate: 70 points per second** (1,400 points/s²), measured
the same way: release → final frame 1,068–1,078 ms median for the 72-point
click and 77–81 ms for the drag. The owner found it still too fast.

**Rejected fifth candidate: 50 points per second** (1,000 points/s²), measured
the same way: release → final frame 1,483–1,495 ms median for the 72-point
click and 490–498 ms for the drag. The owner found it still too fast, especially
where detailed Julia sets change quickly, and asked to bring back a speed that
depends on the area.

**Rejected sixth candidate: 40 points per second, slowing to 10 on changing frames.**
`JuliaFramePacing` keeps the speed independent of the distance but restores the
64x40 edge sample: where consecutive published frames change on more than 2.5% of
the sampled edges, the cruise speed drops toward 10 logical map points per second
(within about 0.1 s) and recovers toward 40 points per second in quiet areas
(over about 0.4 s). The point reaches cruise speed in 50 ms (800 points/s²) and
brakes at the same rate to stop exactly at the target; a frame longer than 50 ms
advances only as far as a 50 ms frame. Unlike the original pacing, the speed
cannot fall below 10 points per second and does not grow with the distance.
Measured in its own JVM against the same control run:

| Size | Limit | Release → final frame, click | Release → final frame, drag | Frames after release, click / drag |
| --- | ---: | ---: | ---: | ---: |
| 2400x1520 | 300 | 7,645 → 2,783 (p95 2,823) | 5,829 → 1,624 (p95 1,650) | 764 → 239 / 536 → 146 |
| 2400x1520 | 1000 | 8,005 → 2,739 (p95 2,811) | 6,497 → 1,650 (p95 1,695) | 753 → 252 / 523 → 163 |
| 3360x2000 | 300 | 6,908 → 2,677 (p95 2,706) | 5,422 → 1,567 (p95 1,594) | 730 → 240 / 546 → 134 |
| 3360x2000 | 1000 | 8,031 → 2,699 (p95 2,778) | 6,340 → 1,619 (p95 1,656) | 711 → 221 / 478 → 147 |

Medians in ms, control → candidate. At 40 points per second the 72-point click
would take about 1.85 s; edge adaptation adds about 0.9 s on this path between a
dendrite and the rabbit (at most 7.2 s if every frame of the path changed
heavily). The workload's drag moves about 94 points per second, faster than the
cruise speed, so the point trails the pointer and finishes about 1.6 s after
release. Frame cadence is unchanged (publication interval median 8.8–9.7 ms
against 8.4–10.6 ms).

Drag input → first published frame changed from 11.2 / 11.6 to 16.0 / 14.0 ms
median at 2400x1520 (1000 / 300 iterations) and from 9.3 / 10.6 to 21.2 /
12.6 ms at 3360x2000; p95 at 3360x2000 from 23.0 / 20.9 to 39.2 / 23.2 ms. The
GPU call during drags is up to 1.1 ms longer in the median at 3360x2000. All
rejected candidates showed the same direction with smaller medians at 1000
iterations. The edge sample costs the same per frame as in the control. The
likely cause is the workload: the control's point trails far behind the pointer
and renders constants near the start of the path, while the candidates render
constants along the whole path, where frames at 1000 iterations cost more. The
recording does not log each frame's constant, so this attribution is not proven;
no input-latency threshold exists, and the change is recorded, not waived.

On inspection the owner found it still too fast at the Mandelbrot set's
boundary.

**Retained candidate: the sixth candidate plus a boundary slowdown.** Close to
the set's boundary the cruise speed also falls in proportion to the distance from
it, from 40 points per second at 8 map points to 3 points per second on the
boundary, whichever of the two limits is lower. The slowdown is predictive: it
does not wait for frames to change. Outside the set the distance is the exterior
distance estimate (1,000 iterations, one orbit per frame on the FX thread);
inside it is the distance to the nearest escaping sample of a 280x192,
1,000-iteration render of the map grid, built once with the thumbnail (about
3 ms to render and 10 ms to build on this Mac). Interior distances are accurate to
about a map point; a dent thinner than that, such as the main cardioid's cusp, is
not resolved. Measured in its own JVM (`boundary3-1`), compared with the sixth
candidate's run:

| Size | Limit | Release → final frame, click | Release → final frame, drag | Frames after release, click / drag |
| --- | ---: | ---: | ---: | ---: |
| 2400x1520 | 300 | 2,783 → 9,710 (p95 9,721) | 1,624 → 8,684 (p95 16,822) | 239 → 881 / 146 → 789 |
| 2400x1520 | 1000 | 2,739 → 9,707 (p95 10,727) | 1,650 → 8,684 (p95 9,765) | 252 → 823 / 163 → 727 |
| 3360x2000 | 300 | 2,677 → 9,704 (p95 18,769) | 1,567 → 8,689 (p95 10,587) | 240 → 972 / 134 → 913 |
| 3360x2000 | 1000 | 2,699 → 9,707 (p95 10,841) | 1,619 → 8,692 (p95 8,701) | 221 → 793 / 147 → 698 |

Medians in ms. The measured path from Seahorse Valley to the period-3 bulb runs
along the main cardioid's boundary: the point is within one map point of it for
most of the way, so the 72-point click takes about 9.7 s, the same as a
simulation of the pacing over the boundary distance alone (9.69 s). The
changing-frame limit did not add measurable time on this path. A path through
quiet areas still moves at 40 points per second. The drag's point trails the
pointer and finishes about 8.7 s after release.

Nine of the 80 measured trials took more than 0.3 s longer than the median and
set the p95 values above. In four of them (one click and three drags, all at
300 iterations) published frames arrived every 70–150 ms for part of the motion
while each GPU call still took 7–12 ms: the click took 18.9 s, the drags
9.7–16.9 s. In the other five (two clicks, three drags) a single gap of
1.1–1.2 s between published frames added about 1 s (9.8–10.8 s). The pacing
advances at most 50 ms per frame, so such gaps stretch the motion. These data do
not show where the delays arose; their cause remains open, and a repeat run is
needed to tell whether they recur.
Drag input → first published frame: 13.3 / 15.8 ms median
at 2400x1520 (300 / 1000 iterations) and 12.6 / 16.3 ms at 3360x2000.

**Decision: retain** the boundary-aware pacing as the owner's requested
behavior. Not covered: physical pointer input, other hardware, frame rates other
than the display's 120 Hz (the changed-sample count, and so the frame-based
slowdown, grows with the step per frame), moves longer than the measured
72 points, and the cause of the slow-frame episodes.

## Experiment: 5% of the remaining Julia-parameter distance per frame

On 2026-11-26 UTC, the control was local `main` at `2a33d4f` and the candidate
was the uncommitted `feature/julia-explorer-five-percent` diff on that base.
Both used the same Ice palette, GPU bright-point filter, 256 iterations and
900x600 logical (1800x1200 physical) canvas. The Julia GPU diagnostic ran on
macOS arm64 with Java 26.0.1, JavaFX 26.0.2 and the requested `mtl,es2,sw`
pipeline. Each variant and path ran in its own JVM, with one warmup and four
measured clicks in alternating directions. Inputs were synthetic JavaFX
events, and screen capture was disabled. Both algorithms committed the exact
target in every trial. `caffeinate -di` held both assertions throughout the
campaign. The assertions were released on exit.

| Path | Release to final publication, median | Published frames per click, median | Post-layout frame interval, p95 |
| --- | ---: | ---: | ---: |
| Short, -0.38 + 0.61i to -0.44 + 0.61i | 2429 to 1060 ms | 282 to 122 | 9.55 to 9.50 ms |
| Standard, dendrite to rabbit (72 map points) | 6738 to 1586 ms | 733 to 175 | 16.45 to 16.01 ms |

The candidate advances 5% on each submitted animation frame. It renders the
exact target once the remaining distance is within 0.01 map points (using the
gesture's scale). The shorter time comes from using fewer intermediate frames,
with a larger initial step on longer paths. The experiment is inconclusive for
adopting this behavior as a product default. It sampled two click paths on one
machine. Drag timing, other displays, and physical presentation were outside
this campaign.

### Follow-up: separate drag and click motion

The same branch then limited the 5% step to drag, including the motion after
release. Clicks use the boundary distance and changes in the published Julia
image to limit their speed. A fresh diagnostic on the standard 72-point path
used the same canvas, iteration count, palette and GPU filter as above.
The driver alternated gesture order between rounds so that both click and drag
were measured twice in each direction, after one warmup round. All eight
measured gestures committed the exact target.

| Gesture | Release to final publication, median | Post-layout frame interval, p95 |
| --- | ---: | ---: |
| Click, adaptive speed | 9700 ms | 16.78 ms |
| Drag, 5% per frame | 1050 ms | 16.58 ms |

These durations describe the scripted path and gesture timing. The drag events
already cover part of the distance before release. No physical pointer or
display timing was measured. The session stayed active under `caffeinate -di`
and the owned assertions were released afterwards.

### Follow-up: gentler click start and finish

After updating the branch to `53ff62b`, an A/B run compared adaptive clicks
with the previous 50 ms acceleration and with the 140 ms eased start and
distance-based braking. Both variants used the short path above, the Ice
palette and 256 iterations on a 900x600 logical canvas. Each variant ran in its
own JVM with one warmup and four measured clicks. All eight clicks committed
the exact target. The elapsed time from release to the final publication was
1594 ms before and 1723 ms after (medians). The post-layout frame interval was
9.40 ms p95 in both. The driver used synthetic input on macOS arm64 with
`caffeinate -di`. The owned sleep assertions were released on exit.

## Follow-up: kernel warm-up after the Julia view renders

Candidate: when a CPU render of a Julia view that the GPU kernel supports
completes, the Julia GPU worker renders one 16x16 filtered frame of that view
and discards it. This compiles both shaders and creates their pipelines before
the map opens; see [GPU runtime](../docs/platform/GPU_RUNTIME.md#julia-gpu-paths).
Control: a frozen build of `main` at `34db3c9`. The candidate is the
uncommitted `feature/julia-kernel-warm-up` diff on the same base.

Declared before the candidate was written:

- **Workload:** `fractal.juliaLatency.sizes=1680x1000` (3360x2000 physical),
  300 iterations, `samples=0`, `warmup=0`, no screen capture, one JVM per trial.
  `cold=open` ran 5 JVM pairs in the order control, candidate, candidate,
  control, control, candidate, candidate, control, control, candidate.
  `cold=drag` ran 3 pairs in the order control, candidate, candidate, control,
  control, candidate. The driver lets the main view settle before it opens the map.
- **Correctness:** every trial commits exactly the target constant, and
  `GpuJuliaNativeTest` (`-Pgpu-smoke`) passes. It includes a warm-up followed
  by frames that must be bit-identical to those of a runtime without one.
- **Retain:** median map opened → first published frame (`cold=open`) at least
  50% shorter, and pooled p95 drag input → first published frame (`cold=drag`)
  no more than 5% worse.
- **Reject:** the median less than 20% shorter, or that p95 more than 10% worse.
  Otherwise **inconclusive**.

### Results

The campaign ran on 2026-11-27 from 00:37 to 00:41 UTC on the machine described
above, with Java 26.0.1, JavaFX 26.0.2 and LWJGL 3.4.2. Power was AC, with no
thermal or performance warning before or after, under one `caffeinate -di`
controller with nothing else running. After the campaign no `caffeinate`
process or assertion remained. All 16 JVMs committed the exact target constant.
The native check passed on the same machine.

Medians, with p95 and the maximum in parentheses, in milliseconds, control →
candidate:

| Measure | Control | Candidate |
| --- | ---: | ---: |
| Map opened → first frame published (`cold=open`, 5 JVMs each) | 208.1 (241.7) | 52.3 (65.2) |
| First frame's runtime call | 179.4 (210.4) | 22.6 (32.3) |
| of which outside the kernel (shader compilation, pipelines) | 148.4 (165.7) | 1.7 (4.7) |
| Map opened → first frame published (`cold=drag`, 3 JVMs each) | 203.1 (204.2) | 64.8 (68.2) |
| Drag input → first published frame (`cold=drag`, 144 inputs each) | 20.2 (132.2, 159.0) | 16.6 (25.3, 27.7) |
| Drag input → first post-layout pulse | 26.4 (134.2, 160.9) | 22.5 (32.4, 34.0) |

The first frame after opening the map is 74.9% shorter. It still includes about
22 ms from opening to the first submitted frame and the first full-size
allocation and readback. A drag started in the same event as the opening no
longer waits for kernel creation: its p95 fell by 80.8%. That puts it within
the warm-drag range measured above.

**Decision: retain.** Both retain conditions hold. The warm-up runs only after
the view's render has completed, so the measured renders do not include it. A map
opened while the first Julia render or the warm-up is still running waits for
the kernel; this campaign does not measure that case.

After this campaign, independent review led to two changes. The warm-up
pixels now come from the center of the view's own grid, which the precision
gate accepts whenever it accepts the frame. A 16x16 grid of the same viewport
could leave the FP32 range in some portrait views. The worker also no longer
skips the warm-up for a frame that is waiting, because that frame can still be
cancelled. Neither change affects the measured path. The landscape initial view
passed the gate either way. The settled main view queued the warm-up long
before the map opened, with no frame waiting, and it still renders one 16x16
frame. The measurements were not repeated. Not covered: other sizes and
iteration limits, warm reopening (unchanged), physical input, other hardware.

## Follow-up: CPU parameter map without the GPU

Candidate: the uncommitted `feature/julia-explorer-cpu-fallback` diff on
`0551747`. Where the GPU kernel cannot render the view, the map renders its
frames with the CPU preview: binary64 samples on a grid `s` times coarser
(`s` = 1–8, the finest predicted to cost at most 25 ms from the previous frame),
the same bright-point filter at that resolution, enlarged to the canvas; the
settled point then renders exactly through the normal CPU pipeline (see
[CPU parameter map](../docs/platform/MACOS_UI.md#cpu-parameter-map)). There is no
CPU control: the map did not open without the GPU before this change. GPU rows
earlier in this report are a different engine and code state, quoted only for
orientation.

The campaign ran on 2026-11-28 from 02:11 UTC on the machine described above
(Apple M3 Pro, 12 cores, 18 GiB), Java 26.0.1, JavaFX 26.0.2, AC power, under one
`caffeinate -di` controller with nothing else running. No thermal or performance
warning was recorded afterwards, and no `caffeinate` process remained. The
default workload ran (1200x760 and 1680x1000 logical, 2400x1520 and 3360x2000
physical; 300 and 1000 iterations; 2 warmup and 10 sample rounds of click and
drag), with `-Dfractal.gpu.enabled=false` and no screen capture. Every
configuration reported `mapEngine=cpu`, and every trial committed the exact
target constant. The raw CSV, log and summary are in a private archive
(`benchmarks/julia-explorer-cpu-private-20261127/`), not in the public checkout.

Medians, with p95 in parentheses, in milliseconds, of the sample rounds (frames
of click and drag pooled for the frame rows):

| Physical size, iterations | 2400x1520, 300 | 2400x1520, 1000 | 3360x2000, 300 | 3360x2000, 1000 |
| --- | ---: | ---: | ---: | ---: |
| Frame scale `s` | 2 (3) | 3 (4) | 3 (3) | 4 (5) |
| CPU preview frame (worker) | 13.2–16.0 (25.2) | 16.1–17.8 (23.4) | 18.1–19.7 (24.8) | 20.0–20.4 (25.8) |
| Frame interval at publication | 17.4–19.4 (33.0) | 19.6–24.6 (26.4) | 24.3–24.9 (28.2) | 24.9–25.0 (30.9) |
| Drag input → first published frame | 31.6 (51.2) | 33.6 (48.8) | 32.6 (46.9) | 36.5 (57.0) |
| Drag release → commit | 3107 (3198) | 3223 (3269) | 3252 (3389) | 3661 (4929) |
| Click release → commit | 9973 (9999) | 9964 (9976) | 9956 (9972) | 9970 (9999) |
| Commit → exact frame complete, drag | 34.4 (44.3) | 31.6 (38.9) | 554 (571) | 1325 (1403) |

Ranges are the click and drag medians. The CPU preview frame includes the copy
to the canvas size; its samples (calculation, coloring, filter) take 0.6–1.5 ms
less. `approximate_copy` on the FX thread is 0.3 ms at 2400x1520 and 0.6 ms at
3360x2000. One FX stall of about 0.9 s (a single frame interval and FX queue
wait) occurred in a 3360x2000, 1000-iteration drag; its cause was not
identified.

Observations:

- **Frame cost stays bounded.** The scale grows with canvas size and iteration
  limit, keeping frames at 40–60 per second; p95 frame cost stays near the
  25 ms budget. Frames are coarser than the GPU's full-resolution frames by
  design.
- **Drag settles about three times slower than on the GPU.** A drag advances 5%
  of the remaining distance per frame, so at about 40 frames per second it
  reaches the drop point 3.1–3.7 s after release, against about 1.05 s on the
  GPU at 120 Hz. Clicks use time-based pacing and arrive at the same time as on
  the GPU (about 10 s on this path along the main cardioid's boundary).
- **Exact frame after the commit.** At 3360x2000 the settled point renders
  fresh: in an inspected 300-iteration trial its base frame completed 118 ms
  after the commit, and the whole frame with antialiasing completes at about
  0.55 s (300 iterations) and 1.3 s (1000 iterations). At 2400x1520 the
  alternating endpoints were served from the completed-frame cache (base reused
  in about 8 ms), so those rows do not measure a fresh exact render.

Decision: the CPU map is functional within its frame budget. Its slow drag
settling led to time-based drag pacing, measured below; no acceptance
threshold is defined. Not covered: physical input and display timing, the screen-capture
proxy, Windows and Linux (the path is portable Java, but not run there), other
hardware, deep views near the direct-precision limit.

### Follow-up: time-based drag pacing

Per the owner's decision (2026-11-28), a drag closes 5% of the remaining
distance per 8.33 ms (one 120 Hz frame), compounded over each frame's time,
instead of 5% per frame; the first frame of a motion counts as one step and a
frame longer than 50 ms as 50 ms. Control: a frozen build of `main` at
`0551747` (5% per frame, GPU only). Candidate: the uncommitted
`feature/julia-explorer-cpu-fallback` diff with this change.

The campaign ran on 2026-11-28 from 02:50 UTC on the same machine and software,
AC power, under one `caffeinate -di` controller in the order control (GPU),
candidate (GPU), candidate (CPU, `-Dfractal.gpu.enabled=false`), with
`gestures=drag`, the default sizes and limits, 2 warmup and 10 sample rounds and
no screen capture. No thermal or performance warning was recorded and no
`caffeinate` process remained. Every trial committed the exact target.

Medians, with p95 in parentheses, in milliseconds:

| Physical size, iterations | 2400x1520, 300 | 2400x1520, 1000 | 3360x2000, 300 | 3360x2000, 1000 |
| --- | ---: | ---: | ---: | ---: |
| Drag release → commit, GPU control | 1151 (1328) | 1342 (1761) | 982 (1221) | 1528 (1883) |
| Drag release → commit, GPU candidate | 949 (964) | 957 (973) | 950 (967) | 957 (978) |
| Drag release → commit, CPU candidate | 984 (993) | 986 (995) | 964 (975) | 999 (1034) |
| Drag input → first frame, GPU control | 12.9 (23.9) | 12.9 (23.8) | 13.2 (24.8) | 16.5 (34.0) |
| Drag input → first frame, GPU candidate | 13.3 (24.8) | 12.1 (25.8) | 13.3 (23.7) | 15.4 (32.9) |
| Drag input → first frame, CPU candidate | 29.1 (52.2) | 30.3 (57.6) | 33.2 (46.9) | 35.6 (99.8) |
| Frame interval, CPU candidate | 23.8 (32.7) | 24.6 (27.8) | 23.6 (27.7) | 25.0 (33.3) |

With per-frame pacing the GPU's settling time depended on its frame rate
(0.98–1.53 s across configurations, p95 up to 1.88 s); time-based pacing
settles in 0.95–0.96 s on the GPU and 0.96–1.00 s on the CPU at about 40 frames
per second, with a p95 within 4% of the median. Drag input response on the GPU
is unchanged. The CPU's 3360x2000, 1000-iteration p95 input response (99.8 ms)
is higher than in the first CPU campaign (57.0 ms); both runs show occasional
frames far above the 25 ms budget whose cause was not identified.

**Decision: retain.** Not covered: physical input, the screen-capture proxy,
displays other than this 120 Hz Retina panel, other hardware.

## Exploration acceptance at 1000 iterations

2026-12-14 UTC, production sources at `46e5a25`. Apple M3 Pro, macOS 27.2.1
arm64, Java 26.0.1, JavaFX 26.0.2, requested Prism order `mtl,es2,sw`, 2x
Retina, AC power, 2 GiB heap. No thermal or performance warnings before or
after. Both sleep assertions held under one command-scoped `caffeinate -di`
and cleared after the runs. Raw traces remain private.

[Standard driver](JULIA_EXPLORER_LATENCY.md), 360 × 247 map, default sizes,
`iterations=1000`, `gestures=drag`, `noScreen=true`, GPU then CPU in separate
JVMs (`fractal.gpu.enabled=true` then `false`). Each size and engine had two
warmups and ten measured drags with 480 input events. The driver checked
each delivered target and waited for an exportable CPU frame on CPU.
Release to commit excludes the subsequent exact CPU render.

Provisional local limits set before this run, based on the preceding
time-based pacing measurements: for each size, p95 input to publication
at most 40 ms on GPU or 100 ms on CPU, and p95 publication interval at most
25 ms on GPU or 40 ms on CPU. Both limits must hold independently.
These are software regression criteria for this workload only.

| Engine | Physical pixels | Drag input → publication, median / p95 (ms) | Publication interval, median / p95 / max (ms) | Release → commit, median (ms) |
| --- | --- | ---: | ---: | ---: |
| GPU | 2400×1520 | 12.5 / 24.7 | 8.5 / 17.2 / 24.8 | 961 |
| GPU | 3360×2000 | 15.8 / 32.9 | 8.6 / 18.7 / 27.6 | 962 |
| CPU | 2400×1520 | 31.2 / 50.5 | 24.7 / 30.4 / 86.2 | 988 |
| CPU | 3360×2000 | 35.5 / 83.2 | 24.9 / 29.7 / 116.3 | 995 |

All four cases met both p95 limits. Long CPU gaps remain possible. Keep
the 1000-iteration limit on both engines and full resolution on GPU.
CPU preview varied its grid (median scale 3 and 4 respectively) before
the exact render. The GPU commits the exact constant but keeps approximate
pixels. For production, use the existing exact CPU settlement after the
last GPU preview, preserving that preview until replacement, with one history
entry and cancellation on the next gesture. This is a proposal for a separate
change, pending owner agreement. Explicit Julia GPU mode currently keeps
the GPU image.

On 2026-12-23 the project owner approved these limits unchanged and the
exact settlement. The [change](../docs/roadmap/ACCEPTANCE.md#exact-frame-after-gpu-motion)
was not implemented at that point.

A separate Robot screen probe at 2400×1520 and 1000 iterations (one
warmup, three drags per engine, 144 events each) saw the final markers.
Median / p95 from FX drag input to the first captured response was
128.7 / 157.1 ms on GPU and 141.1 / 196.9 ms on CPU. Capture on the FX
thread perturbed cadence to roughly 50 ms median on both engines. These
values describe the instrumented compositor capture only.

On 2026-12-19, the project owner decided to replace the mandatory M1
physical latency check with a software measurement from input to the
first captured response and move physical timing to
[optional research](../docs/roadmap/PERFORMANCE.md#optional-live-julia-panel-timing).
The single-size Robot probe above starts at the FX handler and does not
satisfy the [M1 capture protocol](JULIA_EXPLORER_LATENCY.md#m1-captured-response).

## M1 captured response on the development Mac

2026-12-19 UTC, Apple M3 Pro, macOS 27.2.1 arm64, JDK 26.0.1,
JavaFX 26.0.2, LWJGL 3.4.2, requested Prism order `mtl,es2,sw`, 2 GiB
heap, 2× Retina (adaptive, 120 Hz maximum), AC power. Each campaign ran
under command-scoped `caffeinate -di` with both assertions checked.
The probe checked the active console, lock and display state at press
and release. No thermal or performance warnings at campaign boundaries.

An isolated copy of `fdb07dd` used unchanged production renderers and
map handlers with a private adaptation of the [latency driver](JULIA_EXPLORER_LATENCY.md#m1-captured-response).
For each size and engine, a fresh JVM without capture preceded a fresh JVM
with capture. Each ran two warmups then ten 48-event drags at 1000 iterations
(16 ms target spacing, 250 ms hold). The trace confirmed the requested
engine and physical dimensions. Each trial checked the committed constant
at the delivered release point and waited for settlement.

The original protocol called for an OS event timestamp. This run deviated
from that requirement. The revised M1 protocol accepts the synthetic
AppKit source used here. The driver assigned the start timestamp when
creating each left-button NSEvent and queued it with `[NSApp postEvent:atStart:]`.
This bypassed device input and WindowServer input delivery. Waiting for
each drag's FX event filter before sending the next prevented a backlog
of injected drag events. The run does not test sustained input queueing.

Analysis checked order, counts and screen coordinates within one logical
point per axis and matched each handler input ID to the first captured
publication carrying that or a later input ID. Multiple events can share
one response.

ScreenCaptureKit streamed the benchmark window's bottom-left 80×32 region
at a requested 120 Hz, excluding the cursor. A serial callback decoded
the magenta sentinel and 12-bit publication number. The end time was
the sample presentation timestamp in host nanoseconds, independent of
callback delay. The driver used CLOCK_UPTIME_RAW. Minimum-round-trip
samples across 100 clock reads at JVM run boundaries checked the offset
to System.nanoTime. Analysis required offsets below 1 µs, increasing
timestamps, a zero marker before motion, nondecreasing codes and no
capture before its publication.

### Capture results

Times in ms from AppKit input to the first matching captured marker.
Median and nearest-rank tail percentiles pool the 480 drag events per
configuration. Rate is the median complete samples per second over the
ten trials, including repeated codes. Unseen counts published frames
without a captured marker, including frames superseded before presentation.
The trace cannot distinguish those from capture drops.

| Engine | Pixels | Matched / missing | p50 | p95 | p99 | Max | Hz | Unseen / published |
| --- | --- | ---: | ---: | ---: | ---: | ---: | ---: | ---: |
| GPU | 2400×1520 | 480 / 0 | 39.6 | 54.7 | 62.7 | 70.0 | 99.3 | 107 / 1937 |
| GPU | 3360×2000 | 480 / 0 | 50.1 | 70.8 | 79.7 | 109.4 | 95.5 | 147 / 1759 |
| CPU | 2400×1520 | 480 / 0 | 53.2 | 83.2 | 103.7 | 110.4 | 62.1 | 0 / 880 |
| CPU | 3360×2000 | 480 / 0 | 61.4 | 102.5 | 149.4 | 163.3 | 77.7 | 5 / 777 |

At 3360×2000 three measured drags contained one unreadable sample
each. Both pairs were repeated. For each zero-based drag index we took
the first trace with no unreadable markers, together with its matched
control, regardless of latency. GPU indices 1 and 7 and CPU index 8
came from the repeat. The repeat GPU trace also had two unreadable
samples at index 3, where the first trace was complete. The selected
40 drags had zero unreadable markers and no unmatched events.

### Capture overhead

Paired p95 values in ms, measured from FX handler entry to publication
and between consecutive publications within each drag. The difference
includes normal run-to-run variation. The capture endpoint has no
approved numeric limit.

| Engine | Pixels | Publication off → on | Interval off → on |
| --- | --- | ---: | ---: |
| GPU | 2400×1520 | 25.17 → 25.25 | 17.20 → 17.20 |
| GPU | 3360×2000 | 33.22 → 33.88 | 18.24 → 18.63 |
| CPU | 2400×1520 | 60.16 → 57.03 | 27.35 → 26.84 |
| CPU | 3360×2000 | 77.19 → 74.37 | 32.30 → 32.35 |

These measurements cover software delivery and compositor capture only.
They exclude hardware input, display scanout and pixel response. The
earlier Robot measurement used another time origin and capture method.
This campaign tests no renderer optimization.

### Full repeats at 3360x2000

Each row includes all ten measured drags in the repeat, with the same
units and definitions as the selected results above. The GPU repeat
includes two unreadable samples in drag 3. Its first decodable response
may be late. These rows show run variability and overlap with the
selected sample.

| Engine | Matched / missing | p50 | p95 | p99 | Max | Hz | Unseen / published |
| --- | ---: | ---: | ---: | ---: | ---: | ---: | ---: |
| GPU | 480 / 0 | 47.2 | 68.0 | 75.7 | 83.4 | 95.8 | 147 / 1786 |
| CPU | 480 / 0 | 62.8 | 125.3 | 167.3 | 192.2 | 75.1 | 6 / 765 |

| Engine | Publication p95 off → on (ms) | Interval p95 off → on (ms) |
| --- | ---: | ---: |
| GPU | 32.17 → 32.73 | 18.42 → 18.62 |
| CPU | 62.48 → 90.08 | 33.44 → 32.97 |

CPU capture overhead at 3360×2000 is inconclusive. Publication p95
changed by −2.82 ms in the selected pairs and +27.60 ms in the full
repeat. The latter reached 90.1 ms against the provisional 100 ms
publication limit. Capture p95 rose from 102.5 to 125.3 ms between
summaries. The publication limit does not apply to capture latency.

### Local replay

Private archive on the development Mac: `benchmarks/explore-capture-private-20261219/`.
It contains the probe, driver patch, build and run scripts, analyzers and
raw traces. The raw files are excluded from publication. In a fresh
`git archive fdb07dd` extraction copy the archived tools to the root,
apply `driver.patch` with `git apply`, run `bash build`, then
`caffeinate -di ./run m1` and `caffeinate -di ./repeat retry` on the
unlocked Mac. Use `python3 analyze.py m1*.csv retry*.csv` to validate
individual runs and `python3 pairs.py` for paired summaries. The driver
disables the original Robot probe in both arms. The filename's first
boolean selects GPU and the last selects ScreenCaptureKit.

## Exact frame after GPU motion

2026-12-24 UTC, EXPLORE-SETTLE. Change: the uncommitted
`feature/explorer-exact-settle` diff on `4dcbc1d`. Control: `4dcbc1d`, which
keeps the last GPU frame. Apple M3 Pro, macOS 27.2.1 arm64, Java 26.0.1,
JavaFX 26.0.2, requested Prism order `mtl,es2,sw`, 2x Retina, AC power, 2 GiB
heap. No thermal or performance warnings before or after. Each run held its
sleep assertions under a command-scoped `caffeinate -di`, which cleared
afterwards. Raw traces remain private.

[Standard driver](JULIA_EXPLORER_LATENCY.md), default sizes, `iterations=1000`,
`gestures=drag`, `noScreen=true`, `fractal.gpu.enabled=true`, one JVM per run in
the order change, control, control, change, change. Each run and size had two
warmups and ten measured drags with 480 input events. The table gives the range
of the per-run values in milliseconds.

| Build | Physical pixels | Drag input → publication, p95 | Publication interval, p95 | Longest interval | Release → commit, median |
| --- | --- | ---: | ---: | ---: | ---: |
| Change (3 runs) | 2400×1520 | 24.5–26.0 | 17.1–17.5 | 45.7 | 961–963 |
| Control (2 runs) | 2400×1520 | 23.4–23.7 | 17.2–17.3 | 28.0 | 960–962 |
| Change (3 runs) | 3360×2000 | 33.5–34.1 | 18.1–19.6 | 26.8 | 956–960 |
| Control (2 runs) | 3360×2000 | 34.4–34.5 | 18.3–18.4 | 27.5 | 959–960 |

Every run met the approved GPU limits (p95 input to publication at most 40 ms,
p95 publication interval at most 25 ms).

Time from release to the exact frame, which the limits do not cover:

| Physical pixels | Exact frame | Release → exact frame (ms) | Commit → exact frame (ms) |
| --- | --- | ---: | ---: |
| 2400×1520 | First visit of each endpoint, 6 warmup drags | 1593–1774 | 637–796 |
| 2400×1520 | Repeated endpoint, median / p95 per run | 1009–1012 / 1039–1042 | 47–50 / 65–70 |
| 3360×2000 | Measured drags, median / p95 per run | 2101–2111 / 2270–2294 | 1140–1151 / 1303–1320 |

About 0.96 s of each release time is the drag motion finishing. At 2400×1520 the
completed-frame cache served repeated endpoints; at 3360×2000 every visit took as
long as the first.

Earlier runs of the same builds on battery power with a video playing were not
protocol runs and are not used for acceptance. Both builds then exceeded the
limits, and two of three runs of the change had one gap of 563 and 769 ms early
in a drag, against none in two control runs. The cause was not identified;
garbage collection pauses did not exceed 17 ms. No gap above 46 ms occurred in
the AC-power runs.

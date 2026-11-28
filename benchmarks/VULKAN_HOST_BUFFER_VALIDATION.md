# Vulkan host-visible buffer consolidation: validation (2026-11-28)

Roadmap item: "Consolidate repeated Vulkan host-visible buffer management"
(Codebase maintenance). The four kernels (`VulkanMandelbrotKernel`,
`VulkanPaletteKernel`, `VulkanJuliaPreviewKernel`,
`VulkanResidentMandelbrotKernel`) now share `VulkanHostBuffer` in place of four
copies of an inner `Buffer` class. This is a maintenance refactor, not an
optimization. The latency check below looks for a regression and was not used to
claim a speedup.

## Environment

- Apple M3 Pro (12 processors), macOS 27.2.1, ARM64, Java 26.0.1, LWJGL 3.4.2
  with its bundled MoltenVK (Vulkan 1.1.350 reported), JavaFX Prism `mtl`.
- Power: **battery**, discharging from 71%. No thermal or performance warning was
  recorded before or after the campaign. Both builds ran under the same power
  state, but AC results may differ.
- Sleep inhibition: the whole campaign controller ran under `caffeinate -di`.
  The desktop session was unlocked and the display active. No `caffeinate`
  process was left afterwards.
- Control: `main` at `0b94e64`, in a separate detached worktree. Candidate: the
  task branch working tree containing this change.

## Correctness

- `./mvnw -Pgpu-smoke test` at the base `main` (`0b94e64`, before the change): the
  profile's 10 tests pass. On the candidate: 11 tests pass with none skipped. The
  eleventh is the new budget-refusal case described below. The resident
  conformance lines are identical before and after:
  overview/exterior/seahorse differ from the CPU reference on 274/439/250 pixels,
  with a maximum channel error of 1. The Julia preview, palette and integrated
  Mandelbrot native checks also pass.
- New native case `budgetRefusalAfterPartialAllocationFallsBackAndLeavesTheDeviceUsable`.
  It sets a 64 KiB resident budget, which admits the axis buffer and refuses the
  sample buffer. The test first checks that FP32 is usable. After the request it
  checks that the frame falls back to CPU, that the runtime reports
  `UNAVAILABLE`, and that its detail names `Resident allocation budget exceeded`.
  A fresh runtime then renders a frame that matches the CPU reference (fewer than
  1% of pixels differ). In the GPU-unavailable runs, the test is reported as
  skipped.
- `./mvnw -Pfp32-native test`: `MandelbrotPrecisionNativeTest` passes.
- Missing-MoltenVK and `-P!gpu-macos` unavailable-runtime checks: 10 tests pass
  in each, with CPU fallback. The budget-refusal case is skipped in both because
  it needs a GPU.
- Portable `VulkanHostBufferTest` (fake Vulkan API) injects a failure at each
  step: create, requirements, budget, memory type, allocate, bind and map. It
  checks that every created handle is released exactly once, memory is unmapped
  before it is freed, `close` is idempotent, the budget accepts an exact fit,
  memory-type preference works, and flush/invalidate run only for non-coherent
  memory.
- In the A/B campaign, the benchmark conformance columns (`differing_colors`,
  `max_channel_error` per scene and size) were identical between control and
  candidate for the resident and Julia preview kernels.

## Latency A/B

There were three alternating pairs: control→candidate, then candidate→control,
then control→candidate. Each run was a fresh JVM for each of the four
JavaFX-launched drivers, with `-Xmx2g -Dfractal.gpu.enabled=true`:

| Driver | Settings | Metric |
| --- | --- | --- |
| `gpu-render-benchmark` (Mandelbrot batch kernel) | warmup 3, samples 10, overview/exterior/seahorse, default sizes | `total_frame_ms` |
| `gpu-resident-benchmark` | warmup 3, samples 10, default sizes and scenes | `total_ms` |
| `gpu-julia-benchmark` (preview kernel) | 1512x982 and 3024x1964, warmup 3, samples 20, 300 iterations | `total_ms` |
| `palette-benchmark` | 1512x982 and 3024x1964, warmup 10, samples 40 | `total_ns` |

The table shows medians of the GPU `sample` rows pooled over the three pairs, in
ms. The candidate change is in parentheses.

| Kernel | Fixture | Control | Candidate |
| --- | --- | ---: | ---: |
| Mandelbrot | overview 1512x982 | 79.79 | 78.44 (−1.7%) |
| Mandelbrot | exterior 1512x982 | 61.05 | 51.99 (−14.8%) |
| Mandelbrot | seahorse 1512x982 | 98.48 | 94.56 (−4.0%) |
| Mandelbrot | overview 3024x1964 | 231.01 | 227.93 (−1.3%) |
| Mandelbrot | exterior 3024x1964 | 162.14 | 160.45 (−1.0%) |
| Mandelbrot | seahorse 3024x1964 | 341.14 | 342.12 (+0.3%) |
| Resident | overview 1512x982 | 12.28 | 13.22 (+7.7%) |
| Resident | exterior 1512x982 | 5.42 | 5.26 (−3.0%) |
| Resident | seahorse 1512x982 | 55.47 | 56.98 (+2.7%) |
| Resident | overview 3024x1964 | 34.09 | 35.30 (+3.5%) |
| Resident | exterior 3024x1964 | 10.06 | 9.17 (−8.8%) |
| Resident | seahorse 3024x1964 | 195.77 | 200.94 (+2.6%) |
| Julia preview | 1512x982, five constants | 1.74–3.60 | 1.85–4.00 (−3.7% to +11.6%) |
| Julia preview | 3024x1964, five constants | 3.98–9.77 | 4.11–8.22 (−15.9% to +9.6%) |
| Palette | 1512x982 base / AA | 2.46 / 2.38 | 2.41 / 2.46 (−2.0% / +3.3%) |
| Palette | 3024x1964 base / AA | 2.90 / 3.92 | 2.62 / 3.80 (−9.5% / −3.1%) |

### Resident allocation stage (`allocation_ms`, `cold` rows)

Each fresh JVM renders scenes in the order overview, exterior, seahorse at
1512x982, then the same scenes at 3024x1964. The first cold row is therefore the
first buffer allocation in the JVM. The first 3024x1964 row reallocates the
resized buffers. Every other cold row only changes the scene, with the buffers
reused. Values are per pair, pairs 1/2/3, with the median in bold:

| Allocation case | Control (ms) | Candidate (ms) |
| --- | --- | --- |
| First allocation in the JVM (overview 1512x982) | 3.97 / 3.53 / 3.57, **3.57** | 5.18 / 4.95 / 5.42, **5.18** (+45%) |
| Resize to 3024x1964 (overview) | 5.08 / 4.57 / 4.30, **4.57** | 8.86 / 4.32 / 4.53, **4.53** (−1%) |
| Scene change, buffers reused (other four rows per JVM, 12 pooled) | **0.23** | **0.23** |
| Total of the first frame in the JVM (overview 1512x982 `total_ms`) | 263.2 / 178.1 / 182.2, **182.2** | 182.2 / 169.1 / 176.9, **176.9** (−3%) |

The first allocation in a JVM is about 1.6 ms slower with the candidate, in all
three pairs. The cause was not measured. A likely explanation is one-time loading
and linking of the new classes (`VulkanHostBuffer`, its `Api` implementation and
the `Requirements` record) on the first call. The resize case does not show this
increase. The cost is about 1% of the first resident frame, and that frame's
total was not slower in these runs. The campaign cannot resolve a 1.6 ms
difference on a frame that varies by up to 85 ms between JVM starts. This
one-time allocation increase is recorded as a measured regression of the
allocation stage alone. It is not a regression of time to first frame.

**Interpretation of the steady-state table:** the deltas go in both directions. Every per-pair median of the
candidate lies inside or next to the control's pair-to-pair range. For example,
resident seahorse 3024x1964 ranged from 190.6 to 215.4 ms in control pairs and
from 192.4 to 213.3 ms in candidate pairs. Sub-5 ms Julia and palette frames vary
by about 1 ms between JVM starts. In steady state the buffers are reused, and the
per-frame path changed only from field access to accessor calls on the same
mapped `ByteBuffer`. No regression was detected at this resolution. The campaign
was not powered to resolve differences of a few percent.

**Decision:** retain as a maintenance refactor. GPU output is unchanged, and no
regression was detected in steady-state frame latency or in the total time of
the first frame. The first resident allocation in a JVM is about 1.6 ms slower
(see above). No performance gain is claimed.

## Not verified

- Non-coherent host-visible heaps: Apple Silicon exposes coherent memory, so the
  flush/invalidate path is covered only by the fake-API test.
- Windows Vulkan (roadmap 8.7) and Intel/AMD Macs (roadmap 8.8).
- Measurements on AC power, and a campaign with a predeclared policy and enough
  pairs to resolve few-percent differences.

Raw CSV and logs are archived privately and are not part of this checkout.

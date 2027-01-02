# Benchmark protocols and selected evidence

Selected historical protocols/evidence preserve measurements/decisions. Most raw
observations/logs/exploration stay private; not every analysis replays publicly.
[Provenance/replay limits](../docs/development/PUBLICATION.md).

## Protocols for fresh measurements

- [Canonical workload matrix and headless protocol](BASELINE_BENCHMARK.md),
  [fixture definitions](BASELINE_FIXTURES.csv) and [initial validation](BASELINE_VALIDATION.md).
- [JavaFX publication](BASELINE_FX_BENCHMARK.md),
  [input/navigation](BASELINE_INPUT_BENCHMARK.md) and
  [scheduling](BASELINE_SCHEDULING_BENCHMARK.md).
- [Paired decision gates](BASELINE_PAIRS_BENCHMARK.md) and
  [allocation/sustained memory](BASELINE_MEMORY_BENCHMARK.md).
- [Comparison mode workload, single-view control and limits](COMPARISON_BUDGET.md).
- [Wide navigation preview policy](WIDE_PREVIEW_VALIDATION.md).
- [AA retained-memory accounting and rejected sampling experiment](AA_MEMORY_VALIDATION.md).
- [Calibrated process-memory gate v2](MEMORY_GATE_V2.md).
- [A/A-calibrated timing gate v2 (owner limits: averages 13%, groups 25%)](TIMING_GATE_V2.md).
- [Formula benchmarks](FORMULA_BENCHMARK.md) and [basic benchmark entry point](BENCHMARK.md).
- [Prism pipeline comparison (ES2 and Metal)](PRISM_PIPELINE_BENCHMARK.md);
  [results](PRISM_PIPELINE_RESULTS.md),
  [sample/GC correlation diagnosis](PRISM_PIPELINE_RESULTS.md#desktop-sample-to-gc-correlation-diagnostic-2026-10-29),
  [fresh-frame decomposition](PRISM_PIPELINE_RESULTS.md#fresh-frame-planning-decomposition-diagnostic-2026-10-29),
  [rejected worker preparation experiment](PRISM_PIPELINE_RESULTS.md#bounded-worker-preparation-experiment-2026-10-29) and
  [Spaces presentation validation](SPACE_SWITCH_VALIDATION.md).

Graphical benchmark drivers (`com.shangin.fractal.ui.*Benchmark`, launched by the
`javafx:run` profiles such as `-Pinteraction-latency`) are compiled only by those
profiles or `-Pgraphical-benchmarks` (`-Dfractal.graphicalBenchmarks=true`); the
default application module omits them. Entry points, profile ids and commands are
unchanged, and `prepare_baseline_build.py` frozen builds still contain them.

Fresh outputs/current `scripts/benchmarks/` drivers:
[scripts/validation](../scripts/README.md). Recorded paths/hashes stay historical.
Select `policies/` intentionally: rejected candidates coexist with final gates;
none implies accepted optimization. Required raw analysis output is not automatically
publishable.

## Graphics startup for new runs

`palette-benchmark`, `interaction-latency`, `gpu-render-benchmark` and cold startup
share production pre-toolkit bootstrap: macOS absent `prism.order` →`mtl,es2,sw`;
explicit/empty overrides win, other OSs keep defaults. Resident GPU is offscreen,
no FX. Current cold probe subclasses `FractalFxApplication`: both frozen builds
must contain it. Across old `FractalApplication` split use compatible probe/new
campaign, never current bytecode against incompatible build.

New `definition.json` records relative `ColdStartupBenchmark.class`/
`ColdStartupBenchmark$*.class` SHA-256 map `probe_files`.
`probe_hash_scope=class-family-v1`; `probe_sha256` hashes UTF-8 sorted-key JSON
(`json.dumps(probe_files, sort_keys=True)`). Check complete map before summary;
reject changed/added/deleted classes. Historical single-class hashes are never
relabeled/recomputed.

Historical ES2 comparisons require `-Dprism.order=es2`; paired Prism explicitly
selects both. `prism.verbose` proves actual initialization; requests/CSV do not.
Direct-FX tests/probes also select explicitly. Startup change reran/reclassified
no measurements. [Policy](../docs/platform/MACOS_RUN.md#javafx-startup-and-prism-selection).

## Final decisions and selected campaigns

| Decision | Report | Selected machine-readable evidence |
| --- | --- | --- |
| AA sampling experiment rejected on RSS; retained-graph cache accounting corrected; default budget recalculated to 512 MiB | [Evidence](AA_MEMORY_VALIDATION.md) | Selected numerical tables in report |
| CPU wide-preview candidate rejected on peak RSS under the v1 per-pair rule (later superseded); disabled by default | [Decision](WIDE_PREVIEW_VALIDATION.md) | [Descriptive summary](WIDE_PREVIEW_SUMMARY.csv) |
| Memory gate v2: wide preview memory passes, timing inconclusive; AA distance-only inconclusive | [Evidence](MEMORY_GATE_V2.md) | Selected numerical tables in report |
| Wide-preview timing extension TE1: no failing group; timing and memory tail inconclusive; disabled by default | [Evidence](WIDE_PREVIEW_VALIDATION.md#follow-up-timing-extension-te1) | Selected numerical tables in report |
| Wide-preview TG2-1: A/A passes timing v2 and memory v2, but memory power at the planned 18 pairs is 0.671 < 0.80; candidate stage not run; disabled by default | [Evidence](WIDE_PREVIEW_VALIDATION.md#follow-up-timing-gate-v2-campaign-tg2-1) | Selected numerical tables in report |
| Wide-preview TG2-2 (36 pairs): memory v2, availability and thermal pass; timing inconclusive on 3024x1964 REFINED first zoom-out preview (1.381, not a confirmed fail); disabled by default | [Evidence](WIDE_PREVIEW_VALIDATION.md#follow-up-campaign-tg2-2-36-pairs) | Selected numerical tables in report |
| Wide-preview TG2-3 aborted by external pointer input in its A/A stage (no decision); TG2-4 (12 pairs) passes timing v2 (56 of 56 groups), memory v2, availability, thermal and exact controls; retained, enabled by default | [Evidence](WIDE_PREVIEW_VALIDATION.md#follow-up-campaigns-tg2-3-aborted-and-tg2-4-retain) | Selected numerical tables in report |
| P0.3 bounded validity-mask candidate rejected | [Decision](VALIDITY_MASK_OPTIMIZATION.md) | [Headless analysis](baseline-p0-3-validity-headless-20260921/analysis.json), [JavaFX analysis](baseline-p0-3-validity-fx-desktop-20260921/analysis.json) |
| Histogram colors during a pan, 640×480 progressive buffers before and after the fix | [Results and replay](HISTOGRAM_AA_REUSE_RESULTS.md#progressive-pan-captures) | Counts and probe recipe. PNGs are private. |
| Histogram AA sample reuse across pans retained (two ABBA pairs, bit-exact controls; completion after a pan about 75% faster than the branch's full histogram AA pass, still about 100 ms slower than `main`, which keeps the pan seam; owner accepted; timing and memory gates not run) | [Results](HISTOGRAM_AA_REUSE_RESULTS.md) | Selected numerical table in report |
| P2.7 complete-mask fast path for retained-frame returns retained (isolated scans; partial masks unchanged; end-to-end return left to Stage A verification) | [Results](RETAINED_RETURN_SCAN_RESULTS.md) | Selected numerical table in report |
| P2.7 Stage A switch validation: the 320 MiB rerun after PR #70 passes exactness and screening; first recolor after a colors-only restore remains slower | [Validation](STAGE_A_RETENTION_VALIDATION.md) | Selected numerical tables in report |
| P2.7 Stage B restart validation (macOS): disk hits pass the predeclared limits with no base or AA work and exact ARGB; warm memory hits, disk hits and cold misses compared on the same scenarios; uniform Deflate compression rejected; 1 GiB disk budget retained | [Validation](STAGE_B_PERSISTENCE_VALIDATION.md) | Selected numerical tables in report |
| P1.2 on-demand snapshot preparation rejected | [Decision](RETAINED_SNAPSHOT_PREPARATION.md) | [Matched samples](RETAINED_SNAPSHOT_PREPARATION_SAMPLES.csv) |
| P1.3 queued publication rejected | [Decision](FX_PUBLICATION_P1_3.md) | [Analysis](p1-3-publication-20260924/coalescing-pairs/analysis.json), [probe 1](p1-3-publication-20260924/probe-1.csv), [probe 2](p1-3-publication-20260924/probe-2.csv), [probe 3](p1-3-publication-20260924/probe-3.csv) |
| P1.4 allocation attribution; no optimization promoted | [Profile](ALLOCATION_PROFILE_9_4.md) | [Summary](p1-4-allocation-profile-20260924/summary.json), [allocation groups](p1-4-allocation-profile-20260924/allocations.json) |
| P1.5 retained CPU AA accepted with recorded first-tile exception | [Assessment](P1_5_PROMOTION_VALIDATION.md) | [Sustained summary](p1-5-aa-sustained-20260924/summary.json), [headless](p1-5-retained-vs-pre-headless-20260927/analysis.json), [JavaFX](p1-5-retained-vs-pre-fx-retry-20260927/analysis.json), [base confirmation](p1-5-retained-vs-pre-fx-base-confirm-20260928/analysis.json), [AC cold startup](p1-5-retained-vs-pre-cold-ac-20260928/summary.json) |
| Preview byte-budget QB1: exact controls and numerical memory/availability/thermal gates pass; pan-preview timing inconclusive, active-desktop conditions unverified; no promotion | [Evidence](WIDE_PREVIEW_VALIDATION.md#byte-budget-comparison-qb1-2026-11-09) | Selected numerical table in report |
| Preview byte-budget QB2 retained at defaults on the measured Apple Silicon matrix: all timing, memory, availability, thermal and exact gates pass; active session and inhibitor cleanup verified | [Decision](WIDE_PREVIEW_VALIDATION.md#byte-budget-comparison-qb2-with-sleep-inhibition-2026-11-0910) | Selected numerical table in report |
| Spare frame storage retained: 3024x1964 zoom-out preview after layout about 32% faster; SF1 inconclusive on one pan family, predeclared confirmatory SF2 passes with a ~2–3% pan cost inside the limits; ~77 MB extra live memory while a spare waits | [Results](SPARE_FRAME_STORAGE_RESULTS.md) | Selected numerical tables in report |
| PR #51 viewport working-precision fix: no render speedup; camera arithmetic stops growing with session history; guard cost inconclusive | [Results](VIEWPORT_PRECISION_RESULTS.md) | [Paired summary](VIEWPORT_PRECISION_SUMMARY.csv), [policy](policies/viewport-precision-pr51.json) |
| 9.4 cached reference conversions rejected | [Results](REFERENCE_CONVERSIONS.md) | [Paired policy](policies/9-4-reference-conversions.json) |
| 9.4 deep AA coordinate reuse rejected under v1 | [Results](DEEP_AA_COORDINATES.md) | [Paired policy](policies/9-4-deep-aa-coordinates.json) |
| 9.4 deep AA reuse under v2 passed headless, JavaFX inconclusive | [Results](DEEP_AA_V2.md) | [Headless](policies/9-4-deep-aa-v2.json), [JavaFX](policies/9-4-deep-aa-v2-fx.json) |
| 9.4 precise sampler delta attribution, no change promoted | [Profile](PRECISE_SAMPLER_PROFILE.md) | Headless baseline and three JFR summaries in report |
| 9.4 pixel-step conversion rejected at the headless AA gate | [Results](DEEP_PIXEL_STEP.md) | [Policy](policies/9-4-pixel-step.json) |
| 9.4 deep scalar loop: error tracking closed as a target (3.0% of AA time), recurrence not selected, no change promoted | [Profile](DEEP_SCALAR_LOOP_PROFILE.md) | [Ablation policy](policies/9-4-tracking-ablation.json), selected tables in report |
| 9.3 interleaved deep orbits: bit-identical 4-lane test kernel passes its screen (`glitch-aa` sampling pass 0.66–0.67 of scalar), production candidate justified but not implemented, cold first tile later | [Screen](DEEP_INTERLEAVED_ORBIT_SCREEN.md) | [Policy](policies/9-3-deep-interleave-screen.json), selected tables in report |
| 9.3 interleaved deep AA candidate inconclusive and removed: `aa_ms` 0.73–0.74 of control at both sizes, cold first AA tile at 480×270 missed its limit | [Results](DEEP_INTERLEAVED_AA.md) | [Main](policies/9-3-interleaved-aa.json), [large](policies/9-3-interleaved-aa-large.json), [disabled, not completed](policies/9-3-interleaved-aa-off.json) |
| P2.7 deterministic deep Mandelbrot base and scalar escape check retained as correctness fixes: tile-order-independent samples; non-inferiority C3 passes 5 of 6 controls, `deep-glitch` first region inconclusive (+2% median); JavaFX completion passes on `deep-bla`/`deep-glitch`, first visible equal medians with inconclusive intervals; `main` renders the recovery-heavy antenna differently every time (exploratory only) | [Results](DEEP_BASE_DETERMINISM_RESULTS.md) | Selected numerical tables in report, [headless policy](policies/p27-deterministic-deep-base.json), [FX policy](policies/p27-deterministic-deep-base-fx.json) |
| P2.7 uncertain deep Mandelbrot escapes retained as correctness fixes: exact reference margins, continued escaped references, BLA error bounds and near-radius refusal, margin-based decisions; complete frames match exact iteration off chaotic orbits; paired completion passes on `deep-glitch`, inconclusive on `deep-bla`; first region inconclusive, about 0.1 ms later on `deep-bla`; exploratory antenna about 5x faster | [Results](UNCERTAIN_DEEP_ESCAPES_RESULTS.md) | Selected numerical tables in report, [headless policy](policies/p27-uncertain-deep-escapes.json) |
| Julia video export on Apple M3 Pro, 1080p and 4K at 300 and 1000 iterations, GIF and both MP4 codecs | [Results and reproduction](JULIA_VIDEO_EXPORT_RESULTS.md) | Selected time and storage measurements; single-run peak RSS did not reproduce and is not comparable |
| GPU Julia: certified FP32 base pass rejected and removed (exact, but 1.45–2.90x slower than CPU in every 300-iteration case on M3 Pro); approximate FP32 preview kernel retained as a preview capability at 300 iterations (3024x1964 median 2.75–12.87 ms, 5.3–42x faster than CPU, ≤1.36% of pixels off by more than one channel level, ≤2.61% differing at all), inconclusive at 1000 iterations | [Results](GPU_JULIA_RESULTS.md) | Selected numerical tables in report |
| Live Julia on the development Mac, synthetic AppKit event to captured marker at both Retina sizes | [M1 capture results](JULIA_EXPLORER_LATENCY_RESULTS.md#m1-captured-response-on-the-development-mac) | Paired controls and selected distributions |
| Explore Julia at 1000 iterations on the development Mac, CPU and GPU drag publication and continuity | [Local acceptance measurements](JULIA_EXPLORER_LATENCY_RESULTS.md#exploration-acceptance-at-1000-iterations) | Selected results in report |
| Explore Julia Parameters latency on M3 Pro Retina: warm drag input → published frame 12–21 ms median (26–32 ms p95), frames every 10–17 ms; first frame after opening ~170 ms (kernel creation ~100 ms); click/drag arrival 7–10 s limited by pacing; per frame at 3360x2000 GPU dispatch 6.5 ms, CPU bright-point filter 3.6 ms, readback + copy + Prism paint ~4 ms; follow-up GPU bright-point pass retained (bit-exact; 3360x2000 frame 12.4 → 6.6 ms, one 120 Hz pulse; first frame after opening slower); direct GPU presentation inconclusive, not prototyped | [Results](JULIA_EXPLORER_LATENCY_RESULTS.md) | [Summary](JULIA_EXPLORER_LATENCY_SUMMARY.csv) |
| Concurrent CPU views on M3 Pro met all latency, worker and memory limits | [COMPARE-CHECK](COMPARISON_CHECK_RESULTS.md) | Paired p95, resource measurements and resize samples |
| Comparison mode budget on M3 Pro: two unmodified views run up to 24 calculation threads against 13 for one and complete 1.2–1.9x slower; limits set before implementation | [Results and limits](COMPARISON_BUDGET.md#results-on-the-development-mac) | Selected numerical tables in report |
| Test suite baseline of 606.6 s on M3 Pro. Faster setup glides in four JavaFX test methods save a median 24.86 s on their 13 cases (control range 1.01 s). Retained. Over three full runs per version the median total fell from 606.6 s to 580.1 s (larger range 4.5 s). Running 22 JavaFX classes in three JVMs lowers the median JavaFX suite from 476.6 s to 272.6 s | [Results](TEST_SUITE_RUNTIME.md) | Selected numerical tables in report |
| Vulkan host-visible buffer consolidation (maintenance): GPU output unchanged against the CPU reference; three alternating A/B pairs on M3 Pro (battery power) show no detected steady-state or first-frame latency regression for the Mandelbrot, resident, Julia preview and palette kernels (deltas in both directions, within pair-to-pair spread); the first resident allocation in a JVM is about 1.6 ms slower (3.57 → 5.18 ms median, all three pairs); no speedup claimed | [Validation](VULKAN_HOST_BUFFER_VALIDATION.md) | Selected numerical table in report |

Selected campaigns contain retained summaries/provenance only; omitted-input
references do not imply availability. Historical failures/rejected candidates/
incomplete platform gates remain recorded.

## Other retained numerical evidence

- [FP32 precision results](GPU_FP32_PRECISION_RESULTS.csv) and
  [native FP32 results](GPU_FP32_NATIVE_RESULTS.csv).
- Interaction [pan summary](INTERACTION_LATENCY_PAN_CONTROL_SUMMARY.csv),
  [screen summary](INTERACTION_LATENCY_SCREEN_SUMMARY.csv),
  [zoom summary](INTERACTION_LATENCY_ZOOM_CONTROL_SUMMARY.csv) and
  [validity-scan measurements](INTERACTION_LATENCY_VALIDITY_SCAN.csv).
- [Canonical executed manifest](baseline-9-1-validation/manifest.csv),
  [baseline summary](baseline-9-1-validation/summary.csv) and
  [fixed JavaFX summary](baseline-9-1-fx-fixed-20260907/summary.csv).

## Retained file inventory

The inventory lists the 140 selected evidence/protocol files, excluding this index. No
raw log file is included.

- [AA_MEMORY_VALIDATION.md](AA_MEMORY_VALIDATION.md)
- [ALLOCATION_PROFILE_9_4.md](ALLOCATION_PROFILE_9_4.md)
- [BASELINE_BENCHMARK.md](BASELINE_BENCHMARK.md)
- [BASELINE_FIXTURES.csv](BASELINE_FIXTURES.csv)
- [BASELINE_FX_BENCHMARK.md](BASELINE_FX_BENCHMARK.md)
- [BASELINE_FX_VALIDATION.md](BASELINE_FX_VALIDATION.md)
- [BASELINE_INPUT_BENCHMARK.md](BASELINE_INPUT_BENCHMARK.md)
- [BASELINE_INPUT_VALIDATION.md](BASELINE_INPUT_VALIDATION.md)
- [BASELINE_MEMORY_BENCHMARK.md](BASELINE_MEMORY_BENCHMARK.md)
- [BASELINE_MEMORY_VALIDATION.md](BASELINE_MEMORY_VALIDATION.md)
- [BASELINE_PAIRS_BENCHMARK.md](BASELINE_PAIRS_BENCHMARK.md)
- [BASELINE_PAIRS_VALIDATION.md](BASELINE_PAIRS_VALIDATION.md)
- [BASELINE_SCHEDULING_BENCHMARK.md](BASELINE_SCHEDULING_BENCHMARK.md)
- [BASELINE_SCHEDULING_VALIDATION.md](BASELINE_SCHEDULING_VALIDATION.md)
- [BASELINE_VALIDATION.md](BASELINE_VALIDATION.md)
- [BENCHMARK.md](BENCHMARK.md)
- [BENCHMARK_RESULTS.md](BENCHMARK_RESULTS.md)
- [CPU_AA_OPTIMIZATION_RESULTS.md](CPU_AA_OPTIMIZATION_RESULTS.md)
- [REFERENCE_CONVERSIONS.md](REFERENCE_CONVERSIONS.md)
- [DEEP_AA_COORDINATES.md](DEEP_AA_COORDINATES.md)
- [DEEP_AA_V2.md](DEEP_AA_V2.md)
- [DEEP_BASE_DETERMINISM_RESULTS.md](DEEP_BASE_DETERMINISM_RESULTS.md)
- [DEEP_INTERLEAVED_AA.md](DEEP_INTERLEAVED_AA.md)
- [DEEP_INTERLEAVED_ORBIT_SCREEN.md](DEEP_INTERLEAVED_ORBIT_SCREEN.md)
- [DEEP_PIXEL_STEP.md](DEEP_PIXEL_STEP.md)
- [DEEP_SCALAR_LOOP_PROFILE.md](DEEP_SCALAR_LOOP_PROFILE.md)
- [CPU_GPU_OPTIMIZATION_ANALYSIS.md](CPU_GPU_OPTIMIZATION_ANALYSIS.md)
- [FORMULA_BENCHMARK.md](FORMULA_BENCHMARK.md)
- [FORMULA_BENCHMARK_RESULTS.md](FORMULA_BENCHMARK_RESULTS.md)
- [FX_PUBLICATION_P1_3.md](FX_PUBLICATION_P1_3.md)
- [GPU_FP32_NATIVE.md](GPU_FP32_NATIVE.md)
- [GPU_FP32_NATIVE_RESULTS.csv](GPU_FP32_NATIVE_RESULTS.csv)
- [GPU_FP32_PRECISION.md](GPU_FP32_PRECISION.md)
- [GPU_FP32_PRECISION_RESULTS.csv](GPU_FP32_PRECISION_RESULTS.csv)
- [GPU_JULIA_RESULTS.md](GPU_JULIA_RESULTS.md)
- [GPU_RENDER_BENCHMARK_8_5_RESULTS.md](GPU_RENDER_BENCHMARK_8_5_RESULTS.md)
- [GPU_RENDER_BENCHMARK_RESULTS.md](GPU_RENDER_BENCHMARK_RESULTS.md)
- [GPU_RESIDENCY_8_6_DECISION.md](GPU_RESIDENCY_8_6_DECISION.md)
- [GPU_RESIDENT_SPIKE_RESULTS.md](GPU_RESIDENT_SPIKE_RESULTS.md)
- [INTERACTION_LATENCY.md](INTERACTION_LATENCY.md)
- [INTERACTION_LATENCY_PAN_CONTROL_SUMMARY.csv](INTERACTION_LATENCY_PAN_CONTROL_SUMMARY.csv)
- [INTERACTION_LATENCY_RESULTS.md](INTERACTION_LATENCY_RESULTS.md)
- [INTERACTION_LATENCY_SCREEN_SUMMARY.csv](INTERACTION_LATENCY_SCREEN_SUMMARY.csv)
- [INTERACTION_LATENCY_VALIDITY_SCAN.csv](INTERACTION_LATENCY_VALIDITY_SCAN.csv)
- [INTERACTION_LATENCY_ZOOM_CONTROL_SUMMARY.csv](INTERACTION_LATENCY_ZOOM_CONTROL_SUMMARY.csv)
- [JULIA_EXPLORER_LATENCY.md](JULIA_EXPLORER_LATENCY.md)
- [JULIA_EXPLORER_LATENCY_RESULTS.md](JULIA_EXPLORER_LATENCY_RESULTS.md)
- [JULIA_EXPLORER_LATENCY_SUMMARY.csv](JULIA_EXPLORER_LATENCY_SUMMARY.csv)
- [MEMORY_GATE_V2.md](MEMORY_GATE_V2.md)
- [P1_5_PROMOTION_VALIDATION.md](P1_5_PROMOTION_VALIDATION.md)
- [PALETTE_BENCHMARK_RESULTS.md](PALETTE_BENCHMARK_RESULTS.md)
- [PRECISE_SAMPLER_PROFILE.md](PRECISE_SAMPLER_PROFILE.md)
- [PRISM_PIPELINE_BENCHMARK.md](PRISM_PIPELINE_BENCHMARK.md)
- [PRISM_PIPELINE_RESULTS.md](PRISM_PIPELINE_RESULTS.md)
- [RETAINED_RETURN_SCAN_RESULTS.md](RETAINED_RETURN_SCAN_RESULTS.md)
- [RETAINED_SNAPSHOT_PREPARATION.md](RETAINED_SNAPSHOT_PREPARATION.md)
- [RETAINED_SNAPSHOT_PREPARATION_SAMPLES.csv](RETAINED_SNAPSHOT_PREPARATION_SAMPLES.csv)
- [SERIES_APPROXIMATION_RESULTS.md](SERIES_APPROXIMATION_RESULTS.md)
- [SPACE_SWITCH_VALIDATION.md](SPACE_SWITCH_VALIDATION.md)
- [TEST_SUITE_RUNTIME.md](TEST_SUITE_RUNTIME.md)
- [UNCERTAIN_DEEP_ESCAPES_RESULTS.md](UNCERTAIN_DEEP_ESCAPES_RESULTS.md)
- [VALIDITY_MASK_OPTIMIZATION.md](VALIDITY_MASK_OPTIMIZATION.md)
- [VIEWPORT_PRECISION_RESULTS.md](VIEWPORT_PRECISION_RESULTS.md)
- [VIEWPORT_PRECISION_SUMMARY.csv](VIEWPORT_PRECISION_SUMMARY.csv)
- [WIDE_PREVIEW_SUMMARY.csv](WIDE_PREVIEW_SUMMARY.csv)
- [WIDE_PREVIEW_VALIDATION.md](WIDE_PREVIEW_VALIDATION.md)
- [baseline-9-1-fx-fixed-20260907/summary.csv](baseline-9-1-fx-fixed-20260907/summary.csv)
- [baseline-9-1-validation/manifest.csv](baseline-9-1-validation/manifest.csv)
- [baseline-9-1-validation/summary.csv](baseline-9-1-validation/summary.csv)
- [baseline-p0-3-validity-fx-desktop-20260921/analysis.json](baseline-p0-3-validity-fx-desktop-20260921/analysis.json)
- [baseline-p0-3-validity-fx-desktop-20260921/build-A.json](baseline-p0-3-validity-fx-desktop-20260921/build-A.json)
- [baseline-p0-3-validity-fx-desktop-20260921/build-B.json](baseline-p0-3-validity-fx-desktop-20260921/build-B.json)
- [baseline-p0-3-validity-fx-desktop-20260921/environment.json](baseline-p0-3-validity-fx-desktop-20260921/environment.json)
- [baseline-p0-3-validity-fx-desktop-20260921/policy.json](baseline-p0-3-validity-fx-desktop-20260921/policy.json)
- [baseline-p0-3-validity-headless-20260921/analysis.json](baseline-p0-3-validity-headless-20260921/analysis.json)
- [baseline-p0-3-validity-headless-20260921/build-A.json](baseline-p0-3-validity-headless-20260921/build-A.json)
- [baseline-p0-3-validity-headless-20260921/build-B.json](baseline-p0-3-validity-headless-20260921/build-B.json)
- [baseline-p0-3-validity-headless-20260921/environment.json](baseline-p0-3-validity-headless-20260921/environment.json)
- [baseline-p0-3-validity-headless-20260921/policy.json](baseline-p0-3-validity-headless-20260921/policy.json)
- [p1-3-publication-20260924/coalescing-pairs/analysis.json](p1-3-publication-20260924/coalescing-pairs/analysis.json)
- [p1-3-publication-20260924/coalescing-pairs/build-A.json](p1-3-publication-20260924/coalescing-pairs/build-A.json)
- [p1-3-publication-20260924/coalescing-pairs/build-B.json](p1-3-publication-20260924/coalescing-pairs/build-B.json)
- [p1-3-publication-20260924/coalescing-pairs/environment.json](p1-3-publication-20260924/coalescing-pairs/environment.json)
- [p1-3-publication-20260924/coalescing-pairs/policy.json](p1-3-publication-20260924/coalescing-pairs/policy.json)
- [p1-3-publication-20260924/probe-1.csv](p1-3-publication-20260924/probe-1.csv)
- [p1-3-publication-20260924/probe-2.csv](p1-3-publication-20260924/probe-2.csv)
- [p1-3-publication-20260924/probe-3.csv](p1-3-publication-20260924/probe-3.csv)
- [p1-4-allocation-profile-20260924/allocations.json](p1-4-allocation-profile-20260924/allocations.json)
- [p1-4-allocation-profile-20260924/environment.json](p1-4-allocation-profile-20260924/environment.json)
- [p1-4-allocation-profile-20260924/source-sha256.json](p1-4-allocation-profile-20260924/source-sha256.json)
- [p1-4-allocation-profile-20260924/summary.json](p1-4-allocation-profile-20260924/summary.json)
- [p1-5-aa-sustained-20260924/environment.json](p1-5-aa-sustained-20260924/environment.json)
- [p1-5-aa-sustained-20260924/source-sha256.json](p1-5-aa-sustained-20260924/source-sha256.json)
- [p1-5-aa-sustained-20260924/summary.json](p1-5-aa-sustained-20260924/summary.json)
- [p1-5-retained-vs-pre-cold-ac-20260928/definition.json](p1-5-retained-vs-pre-cold-ac-20260928/definition.json)
- [p1-5-retained-vs-pre-cold-ac-20260928/summary.json](p1-5-retained-vs-pre-cold-ac-20260928/summary.json)
- [p1-5-retained-vs-pre-fx-base-confirm-20260928/analysis.json](p1-5-retained-vs-pre-fx-base-confirm-20260928/analysis.json)
- [p1-5-retained-vs-pre-fx-base-confirm-20260928/build-A.json](p1-5-retained-vs-pre-fx-base-confirm-20260928/build-A.json)
- [p1-5-retained-vs-pre-fx-base-confirm-20260928/build-B.json](p1-5-retained-vs-pre-fx-base-confirm-20260928/build-B.json)
- [p1-5-retained-vs-pre-fx-base-confirm-20260928/environment.json](p1-5-retained-vs-pre-fx-base-confirm-20260928/environment.json)
- [p1-5-retained-vs-pre-fx-base-confirm-20260928/policy.json](p1-5-retained-vs-pre-fx-base-confirm-20260928/policy.json)
- [p1-5-retained-vs-pre-fx-retry-20260927/analysis.json](p1-5-retained-vs-pre-fx-retry-20260927/analysis.json)
- [p1-5-retained-vs-pre-fx-retry-20260927/build-A.json](p1-5-retained-vs-pre-fx-retry-20260927/build-A.json)
- [p1-5-retained-vs-pre-fx-retry-20260927/build-B.json](p1-5-retained-vs-pre-fx-retry-20260927/build-B.json)
- [p1-5-retained-vs-pre-fx-retry-20260927/environment.json](p1-5-retained-vs-pre-fx-retry-20260927/environment.json)
- [p1-5-retained-vs-pre-fx-retry-20260927/policy.json](p1-5-retained-vs-pre-fx-retry-20260927/policy.json)
- [p1-5-retained-vs-pre-headless-20260927/analysis.json](p1-5-retained-vs-pre-headless-20260927/analysis.json)
- [p1-5-retained-vs-pre-headless-20260927/build-A.json](p1-5-retained-vs-pre-headless-20260927/build-A.json)
- [p1-5-retained-vs-pre-headless-20260927/build-B.json](p1-5-retained-vs-pre-headless-20260927/build-B.json)
- [p1-5-retained-vs-pre-headless-20260927/environment.json](p1-5-retained-vs-pre-headless-20260927/environment.json)
- [p1-5-retained-vs-pre-headless-20260927/policy.json](p1-5-retained-vs-pre-headless-20260927/policy.json)
- [policies/9-1-pairs-fx-calibration.json](policies/9-1-pairs-fx-calibration.json)
- [policies/9-1-validity-headless-calibration.json](policies/9-1-validity-headless-calibration.json)
- [policies/9-3-publication-coalescing-fx.json](policies/9-3-publication-coalescing-fx.json)
- [policies/9-3-validity-fx-candidate.json](policies/9-3-validity-fx-candidate.json)
- [policies/9-3-validity-fx-p0-3.json](policies/9-3-validity-fx-p0-3.json)
- [policies/9-3-validity-headless-candidate.json](policies/9-3-validity-headless-candidate.json)
- [policies/9-3-validity-headless-p0-3.json](policies/9-3-validity-headless-p0-3.json)
- [policies/p1-5-aa-retained-b2-fx.json](policies/p1-5-aa-retained-b2-fx.json)
- [policies/p1-5-aa-retained-b2-headless.json](policies/p1-5-aa-retained-b2-headless.json)
- [policies/p1-5-aa-retained-c-fx.json](policies/p1-5-aa-retained-c-fx.json)
- [policies/p1-5-aa-retained-c-headless.json](policies/p1-5-aa-retained-c-headless.json)
- [policies/p1-5-aa-retained-d-confirm-fx.json](policies/p1-5-aa-retained-d-confirm-fx.json)
- [policies/p1-5-aa-retained-d-fx.json](policies/p1-5-aa-retained-d-fx.json)
- [policies/p1-5-aa-retained-d-headless.json](policies/p1-5-aa-retained-d-headless.json)
- [policies/p1-5-aa-retained-e-fx-confirm.json](policies/p1-5-aa-retained-e-fx-confirm.json)
- [policies/p1-5-aa-retained-e-fx-screen.json](policies/p1-5-aa-retained-e-fx-screen.json)
- [policies/p1-5-aa-retained-e-headless.json](policies/p1-5-aa-retained-e-headless.json)
- [policies/p1-5-aa-retained-f-fx-confirm.json](policies/p1-5-aa-retained-f-fx-confirm.json)
- [policies/p1-5-aa-retained-f-fx-screen.json](policies/p1-5-aa-retained-f-fx-screen.json)
- [policies/p1-5-aa-retained-f-headless.json](policies/p1-5-aa-retained-f-headless.json)
- [policies/p1-5-aa-retained-fx.json](policies/p1-5-aa-retained-fx.json)
- [policies/p1-5-aa-retained-g-fx-confirm.json](policies/p1-5-aa-retained-g-fx-confirm.json)
- [policies/p1-5-aa-retained-g-fx-screen.json](policies/p1-5-aa-retained-g-fx-screen.json)
- [policies/p1-5-aa-retained-g-headless.json](policies/p1-5-aa-retained-g-headless.json)
- [policies/p1-5-aa-retained-headless.json](policies/p1-5-aa-retained-headless.json)
- [policies/p1-5-retained-vs-pre-fx-base-confirm.json](policies/p1-5-retained-vs-pre-fx-base-confirm.json)
- [policies/p1-5-retained-vs-pre-fx.json](policies/p1-5-retained-vs-pre-fx.json)
- [policies/p1-5-retained-vs-pre-headless.json](policies/p1-5-retained-vs-pre-headless.json)
- [policies/p17-fresh-frame-preparation.json](policies/p17-fresh-frame-preparation.json)
- [policies/p27-deterministic-deep-base-fx.json](policies/p27-deterministic-deep-base-fx.json)
- [policies/p27-deterministic-deep-base.json](policies/p27-deterministic-deep-base.json)
- [policies/p27-uncertain-deep-escapes.json](policies/p27-uncertain-deep-escapes.json)
- [policies/prism-pipeline-fx-confirm.json](policies/prism-pipeline-fx-confirm.json)
- [policies/prism-pipeline-fx.json](policies/prism-pipeline-fx.json)
- [policies/prism-pipeline-latency-confirm.json](policies/prism-pipeline-latency-confirm.json)
- [policies/prism-pipeline-latency.json](policies/prism-pipeline-latency.json)
- [policies/viewport-precision-pr51.json](policies/viewport-precision-pr51.json)

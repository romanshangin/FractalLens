# Histogram AA sample reuse across pans

Decision (2026-11-18): **retain**, with the limits below. This is a two-pair
ABBA comparison with four JVM starts, not a timing gate v2 campaign. The measured
effect is far beyond any gate threshold used in this repository, but neither the
memory gate nor the timing gate was run.

## Problem

With Histogram Coloring, the completed frame of a pan maps its samples through its
own histogram, so the AA pixels shifted from the previous frame are antialiased
again (roadmap item "Histogram-consistent colors during interaction"). Without
reuse, that pass sampled every candidate of the frame: on a 2400x1520 seahorse
frame, about 411,000 candidates at 16 samples each. An exploratory profile showed
sampling at about 75% of the AA workers' time and the distance-estimate candidate
test at about 25%.

## Candidate

`HistogramSampleStore` (in `export`) keeps the coloring-independent work of
standard-zoom histogram passes for the bound frame: the subpixel samples of each
sampled candidate (smooth iterations and escape flags, the only values
`HistogramPaletteColoring` reads) and each tested pixel's distance-estimate
result. Frame reuse records the pixel shift in constant time on the FX thread, and
the next pass moves the values on the AA coordinator without the service lock. A
reused frame keeps the origin of its source grid, so the same pixel has
bit-identical subpixel coordinates there. The pass therefore publishes exactly
what a pass sampling everything again would publish. Shifts that move the grid
origin, change the iteration limit or bind another frame clear the store, as do
deep-zoom frames, whose samples depend on the reference orbit. The store has a
byte budget (`fractal.aaHistogramCache.maxBytes`, default 256 MiB): samples that
do not fit are calculated again.

## Method

- Control: the branch candidate without the store, that is, with
  `InteractiveAntialiasService` and `AdaptivePngExportService` at the base
  revision. Candidate: the branch with the store. Both were compiled from
  uncommitted copies of the same working tree (base revision `f778166`), which
  differ only in these files.
- Driver: `BaselineInputBenchmark` with `baseline.fixtures=mandelbrot-histogram-aa`,
  `baseline.sizes=2400x1520`, `baseline.fx.modes=FAST,REFINED`,
  `baseline.input.gestures=drag,trackpad`, 2 warmups and 10 runs per case.
  The order was control, candidate, candidate, control, in separate JVMs.
- Correctness: every trial passed the driver's bit-exact ARGB control, 52
  verifications per run. Control and candidate share the same control, a fresh
  AA pass of the target frame.
- Environment: macOS 27.2.1, Apple Silicon (aarch64, 12 processors), JDK 26.0.1,
  JavaFX 26.0.2. Active graphical session, under `caffeinate -di`.

Three candidate builds were measured against the same control, each with its own
ABBA series. The first moved the values on the FX thread inside frame reuse and
delayed the first FAST base publication by 6 to 9 ms (drag 23.4 to 31.3–33.3 ms).
The second deferred the move to the AA pass, which removed that delay. The third,
the final implementation, also charges the budget for every per-pixel array and
whole tiles, and marks charged tiles with a per-move stamp instead of a hash set,
whose lookups had added several milliseconds to the move. Only the third build is
reported below.

## Results

Medians in milliseconds from the last input, per run (control 1 / candidate 1 /
candidate 2 / control 2):

| Gesture, mode | Completion | Base publish | First AA publish |
| --- | --- | --- | --- |
| drag, FAST | 631 / 159 / 156 / 617 | 25.6 / 22.8 / 23.8 / 23.5 | 79.5 / 81.0 / 82.1 / 75.6 |
| drag, REFINED | 573 / 133 / 128 / 610 | — | 50.8 / 54.2 / 52.8 / 49.9 |
| trackpad, FAST | 630 / 144 / 144 / 628 | 11.2 / 8.6 / 9.1 / 10.2 | 65.9 / 64.6 / 68.3 / 66.9 |
| trackpad, REFINED | 599 / 133 / 131 / 616 | — | 53.6 / 52.7 / 52.6 / 53.3 |

Completion after a pan drops by about 75% in every case. Base publication is
unchanged. The first AA tile arrives up to about 6 ms later in drag, which is
the time spent moving the values before the pass starts; trackpad shows no
consistent difference.

## Comparison with `main`

The control above already recalculates shifted histogram AA, so the 75% is
relative to that implementation, not to `main`. `main` keeps shifted AA pixels in
the previous frame's mapping and shows a seam at the pan border. An independent
verification (2026-11-18, same machine class, 2400x1520, screen-observed, 10
repeats per build) measured the time from the last pan event to the completed
frame as 151 → 252 ms in FAST, 161 → 252 ms in REFINED and 149 → 150 ms in
Base only (`main` → this branch). The remaining cost is the full-frame histogram
AA pass that the completed frame needs for consistent colors.

## Limits

- Two pairs on one Apple Silicon machine. Timing gate v2 and memory gate v2 were
  not run, and no other platform was measured.
- Memory was not measured. The budget charges 13 bytes per pixel for three
  frame-sized arrays (a block reference counted as uncompressed, an entry index
  and a distance flag), about 47 MB at 2400x1520. Each committed tile is charged
  whole, with about 8 bytes per sample of each sampled candidate (about 53 MB for
  the measured frame), while any of its entries remains in the frame. With the
  default 256 MiB budget, frames whose per-pixel arrays alone exceed it (above
  about 20 megapixels) keep no values and antialias as before; a pan or resize to
  such a frame clears the store before allocating anything for it.
- Deep-zoom histogram passes and Orbit Trap passes are unchanged.
- Raw outputs stay private. This report is the selected summary.

## Progressive pan captures

Separate correctness diagnostic, 2026-12-14 UTC. Apple M3 Pro, macOS
27.2.1 arm64, JDK 26.0.1, JavaFX 26.0.2, graphical session using the FX
wrapper with sleep inhibition. This comparison uses Base only and measures
neither AA nor latency. The November AA results above are unchanged.

The private probe `PanProbeFxTest` adapted the gated backend and pixel
readers of `HistogramInteractionColorsFxTest` at `46e5a25`. The checked-in
test uses 80×60, center (−0.75, 0.1), span 0.6 and a 20-pixel pan.
The probe used 640×480, center (−1.1, 0.38), span 0.6 and a 160-pixel pan
to the right. Both used Mandelbrot, ICE, Histogram Coloring and disabled
wide preview. The probe held back completion after calculating the panned
frame and saved the progressive image's ARGB pixels before releasing the
backend. These are buffer captures, not screen photographs.

| Production revision | Overlap matching shifted source / 230,400 | Revealed matching plain palette / 76,800 | Revealed matching previous histogram / 76,800 |
| --- | ---: | ---: | ---: |
| `f778166` | 45,054 | 76,800 | 46,729 |
| `46e5a25` | 230,400 | 46,729 | 76,800 |

The two mappings agree on 46,729 revealed pixels. The remaining 30,071
distinguish them. The later build preserved every overlap pixel and used
the prior histogram throughout the revealed strip. This supports retaining
the progressive mapping. Visible seam removal and preview timing remain
separate historical observations in the [roadmap](../docs/roadmap/COMPLETED.md#implemented-exploration-features-and-evidence).

Private archive on the development Mac: `benchmarks/histogram-pan-private-20261214/`
contains the original generator `probe.py`, generated `PanProbeFxTest.java`
and `f778166.png` and `46e5a25.png`. The following replay needs only Git
history and the normal macOS build environment. From the repository root
prepare fresh copies with the same probe and the wrapper from `46e5a25`.
The generated Java source should have SHA-256
`a1718cb57c2171e734ae60f5593c1a8d0f9ad4181bc62e826363b0212de527ee`.

```sh
work=$(mktemp -d)
python3 - "$work" <<'PYTHON'
from pathlib import Path
import subprocess
import sys

source=Path("src/test/java/com/shangin/fractal/ui/HistogramInteractionColorsFxTest.java")
s = subprocess.check_output(["git", "show", f"46e5a25:{source}"], text=True)
s=s[:s.index('            int[] expected = colors(second')] + """
            awaitCondition(() -> {
                int[] image = progressive(surface);
                return image.length == WIDTH * HEIGHT && image[WIDTH - 1] != 0 && image[image.length-1] != 0;
            });
            int[] shown = progressive(surface);
            var out = new java.awt.image.BufferedImage(WIDTH, HEIGHT, java.awt.image.BufferedImage.TYPE_INT_ARGB);
            out.setRGB(0, 0, WIDTH, HEIGHT, shown, 0, WIDTH);
            javax.imageio.ImageIO.write(out,"png",new java.io.File("pan.png"));
            int[] plain = colors(second.samplePlane(), HISTOGRAM.createStrategy());
            int[] ref = colors(second.samplePlane(), reference);
            int same = 0, flat = 0, prior = 0;
            for (int i=0;i<shown.length;i++) {
                if (i%WIDTH < WIDTH-PAN_PIXELS) {
                    if (shown[i] == firstShown[i+PAN_PIXELS]) same++;
                } else {
                    if (shown[i] == plain[i]) flat++;
                    if (shown[i] == ref[i]) prior++;
                }
            }
            System.out.println("Matching overlap " + same + " plain " + flat + " reference " + prior);
        } finally {
            backend.release.countDown();
            fx(() -> { controller.close(); return null; });
        }
    }
""" + s[s.index('    private static ColoringSettings histogram()'):]
s=s.replace('WIDTH = 80;', 'WIDTH = 640;').replace('HEIGHT = 60;', 'HEIGHT = 480;').replace('PAN_PIXELS = 20;', 'PAN_PIXELS = 160;').replace('HistogramInteractionColorsFxTest','PanProbeFxTest')
s=s.replace('"-0.75", "0.1"','"-1.1", "0.38"')
for rev in ("f778166", "46e5a25"):
    dest = Path(sys.argv[1]) / rev
    dest.mkdir()
    data = subprocess.check_output(["git", "archive", rev, "src", "pom.xml", ".mvn", "mvnw", "scripts"])
    subprocess.run(["tar", "-x", "-C", dest], input=data, check=True)
    (dest / source.parent / "PanProbeFxTest.java").write_text(s)
    wrapper = dest / "scripts/ci/run-fx-tests"
    wrapper.write_bytes(subprocess.check_output(["git", "show", "46e5a25:scripts/ci/run-fx-tests"]))
    wrapper.chmod(0o755)
PYTHON
shasum -a 256 "$work"/*/src/test/java/com/shangin/fractal/ui/PanProbeFxTest.java
```

In each of `$work/f778166` and `$work/46e5a25`, run the following directly
in an unlocked graphical session outside the sandbox.

```sh
scripts/ci/run-fx-tests PanProbeFxTest
```

Compare the printed `Matching overlap`, `plain` and `reference` counts in
table order and inspect each build's `pan.png`. A successful exit alone
does not check the counts. The original probe waits for two nonzero edge
pixels, so it does not guarantee every queued tile has published. Treat
a mismatch as needing investigation. The regular test waits for the whole
expected progressive image on its own fixture.

# Go to destinations

Go to lists bookmarks for the selected Fractal. Each replaces center/vertical span
in one render using decimal-string coordinates and explicit spans for reproducible
framing. Displayed zoom = fitted home height / bookmark span, so aspect ratio matters;
source magnifications are not universally interchangeable.

## Sources (accessed 2026-09-11)

- Mandelbrot: [The Mandelbrot Map, coordinate data](https://jolinton.co.uk/Books/The_Mandelbrot_Map/Text.pdf)
  supplies Elephant Valley (0.271787, -0.005557), 1150×, and Seahorse
  (-0.741444, 0.168525), 150×. Spans adapted to 2.4 / magnification.
  [Institute for Figuring](https://theiff.org/about/mset.html) describes Seahorse Valley;
  its wider overview is framed at (-0.75, 0.1), height 0.15.
- Julia: [The Delta Epsilon, volume 8, Figure 9](https://thedeltaepsilonmcgill.github.io/pdfs/DE8.pdf)
  uses exactly our c = -0.8 + 0.156i. Centers and spans are read from panels b–d:
  (0, -0.6), 0.4; (-0.1, -0.45), 0.14; (-0.035, -0.493), 0.014.
  Last two heights include framing margin for wider source panels. Names describe the views.
- Cubic Multibrot: [Russell Cottrell's Multibrot explorer](https://www.russellcottrell.com/fractalsEtc/multibrot.htm)
  recommends cusp regions and supports degree 3. It does not publish these bookmarks:
  these are locally derived views, not claimed as published named destinations.
  Right cusp is c = 2/(3 sqrt(3)); the period-2 center c = i satisfies
  0 → i → 0; upper antenna framing uses (0, 1.08). Spans are locally selected.
- Burning Ship: [Ice Fractal](https://icefractal.com/articles/secrets-of-the-burning-ship/)
  identifies the little ship near -1.75 and explains orientation conventions.
  [Josh Brew's explorer](https://codepen.io/joshbrew/pen/dPoZqpa) supplies
  (-1.7443359375, -0.017451171875).
  [Theory.org](https://theory.org/fracdyn/burningship/) supplies (-0.75, -1.15).
  All imaginary coordinates are reflected for BurningShipFormula's upright convention.
  Heights 0.09, 0.008, and 0.3 are locally chosen framing.
- Tricorn: [Paul Bourke](https://paulbourke.net/fractals/tricorn/) lists
  (-1.25, 0), 4×; (-1.756, 0), 25×; (-1.9412, 0), 300×;
  (-0.85, 0.145), 30×. Heights use 2.5 / magnification, adapted to our home scale.

- Newton: Central Junction frames the pole at zero. Western Junction and
  Upper Junction frame two solutions of 2z³ + 1 = 0, which land on the pole
  after one step. Spans are local framing choices.

Regressions check each bookmark for non-uniform iteration counts against its
formula and render the catalog as a contact sheet.

## Burning Ship Julia

Each pixel starts at its mathematical coordinate `z₀ = x + iy`. Each step
computes `zₙ₊₁ = (|Re zₙ| + i |Im zₙ|)² + c`. The imaginary component of
the constant is entered directly. Render → Edit Julia Parameters changes
the constant for this family independently of ordinary Julia. Reset View
restores the fitted home viewport and keeps the edited constant.
The imaginary axis points up, as for Julia. The parameter plane of the Burning
Ship preset is reflected, so its point `x + iy` corresponds to `c = x − iy` here.

Folding preserves modulus. For |c| ≤ 2 the escape radius is 2. Larger
constants use 1 + √|c|, which also guarantees subsequent growth outside
the radius. The initial point and each completed step are tested for escape.
Orbit traps measure the iterated points. Direct binary64 CPU rendering
supports palette, histogram, AA and PNG output. Navigation, including pan,
stops at the direct precision limit. The limit is stricter near z = 0, where
the first step no longer separates neighboring pixels. When a wider window or
a restored scene would cross the limit, the view zooms out around its center
just enough to render, or returns to the home view when the center is too far
away for the home scale. Zooming out near z = 0 likewise continues to the first
scale that can be rendered. Explore Julia Parameters, Julia GPU, Julia video and the Open Julia Set Here actions
remain specific to ordinary Julia. Deep perturbation and GPU formula rendering are
unsupported. Frame and AA cache identities include the family and both
components of its active constant.

Central Cross, Upper Wreath and Diamond Window were framed locally at the
default c = −0.75 − 1.1i, chosen by eye for detail at the home view. Go to changes the viewport using the current c.
The gallery shows the home view and the last two, and restores that constant.

## Nova

The pixel is the parameter c. Every orbit starts at the fixed value `z₀ = 1`
and follows `zₙ₊₁ = zₙ − R(zₙ³ − 1)/(3zₙ²) + c`. The derivative of the map there
is 1 − R, so z₀ is a critical point only at the default R = 1. The relaxation R is real,
1 by default and accepts 0.1 to 3. Render → Edit Nova Parameters changes it.
Reset View restores the fitted home viewport and keeps R. At R = 3 the map is
`1/z² + c`. The preset is versioned as `NOVA_CUBIC_V1`.

The fixed points depend on c, so samples have no root identity. After at least
two steps an orbit is converged when the squared step length divided by
max(1, |z|²) is at most 1e−16 and does not exceed that of the step before.
The second condition keeps a short first step near c = 0 from counting as
convergence where the fixed point repels (R > 2). The stored smooth value is
n − 1 plus the log-linear position at which the step length crossed the
tolerance, so colors stay continuous between step counts. Attracting cycles,
slow convergence beyond the iteration limit and orbits that reach the pole
(|z|² ≤ 1e−300) use the interior color. Very slow orbits near a parabolic
boundary may meet the tolerance before they settle.

Within 0.5 of z = 1 the step is computed from z − 1. Elsewhere the new value is
computed as `(1 − R/3)z + R/(3z²) + c`. The first form keeps short steps exact
enough to tell attracting from repelling orbits, the second keeps c after an
orbit passes next to the pole.

Orbit traps measure iterated points without `z₀`, which is the same for every
pixel and lies on the unit circle. Real R makes the image symmetric about the
real axis. Direct binary64 CPU rendering supports palette, histogram, AA and
PNG output. The precision limit also uses the spacing of doubles at 1, because
the orbit adds c to values near 1. Deep zoom and GPU rendering are unsupported.
Frame and AA cache identities include R. Journey Video interpolates R between
Nova scenes. The Julia variant of Nova is not implemented.

Central Disc, Upper Chain and Western Antenna were framed locally at R = 1.
Go to changes the viewport using the current R. The gallery shows the home view
and the first two, and restores R = 1.

## Magnet Type I

The [Type I map](https://www.paulbourke.net/fractals/magnet/) uses each pixel
as c, starts at zero and iterates `z ← ((z² + c − 1)/(2z + c − 2))²`.
There are no editable constants. Reset View fits a 4.5 by 4.5 region centered
at (1.3, 0). This leaves room around both domes (|Im c| ≈ 2.17) and the
side boundaries (Re c ≈ −0.46 to 3.06). The preset and cache key is `MAGNET_I_V1`.

Track w = z − 1 directly. With q = w²/(2w + c), the next w is q(2 + q).
This preserves small distances to the fixed point. Stop at |w| ≤ 1e−8
or |z| ≥ R = max(16, 2|c| + 4), including the last allowed step.
The latter guarantees escape. For r = |z| ≥ R the numerator has magnitude
at least r² − r/2 and the denominator at most 2.5r, so the next magnitude
is at least ((r − 0.5)/2.5)² > 2r. A denominator with both components
below four ULPs at 2 in magnitude is numerically singular. This allows for
grid rounding at c = 2. Stop before dividing.
Singular and undecided pixels use the interior color.

Both terminal outcomes use the palette. Interpolate the last step in log
distance to 1 for convergence or log radius (starting at least at 1) for
escape. For fractional step count t, map convergence to 48t/(t + 12)
and escape to 72 + 48t/(t + 12). The smooth-value bands [0, 48) and
[72, 120) stay separate at every iteration limit and occupy distinct
parts of the default gradient. Custom colors, scale, offset, histogram
and orbit traps can still produce similar colors across basins.
Traps sample each completed iterate, excluding the common start. The real
coefficients and start allow conjugate reflection. The CPU path supports
palette changes, histogram, AA and PNG. In addition to the viewport check,
require 16 ULPs at 2 per pixel for the first denominator c − 2. No GPU
or deep zoom. Link navigation with other compatible parameter planes.

Upper Crown, Eastern Islands and Western Rim are local selections along
the boundaries of the two basins. The gallery includes the fitted region
at vertical span 4.5 and the first two destinations.

## Lyapunov

The [Markus–Lyapunov plane](https://en.wikipedia.org/wiki/Lyapunov_fractal) of the
logistic map `x ← r·x(1 − x)`, started at its critical point `x₀ = 1/2`. The rate r
follows a repeating sequence of the letters A and B. A is the horizontal
coordinate (Real in Go to Coordinates) and B the vertical one (Imaginary).
The preset and cache key is `LYAPUNOV_V1`. Reset View fits the square from 2 to 4 on
both axes and keeps the parameters.

Render → Edit Lyapunov Parameters changes three values:

- **Sequence:** 2 to 32 letters, using both A and B, `AB` by default.
- **Warm-up iterations:** 1 to 10000 discarded steps, 200 by default. Zero is
  excluded because the multiplier at x₀ is zero for every pixel.
- **Measured iterations:** 1 to 10000 steps, 400 by default, rounded up to whole
  sequences. Surplus letters would bias the exponent and shift region boundaries.

These counts replace the scene's iteration settings, so the iteration limit does
not grow with zoom and Settings has no effect on the image. The badge shows the total.

The exponent λ is the mean of `ln|r(1 − 2x)|` over the measured steps. The
multipliers are collected in a product. Binary exponents of extreme rates and
of the product are split off before a multiplication leaves the binary64 range,
with one `StrictMath` logarithm per pixel, so results do not depend on the
platform. Pixels fall into three classes:

- **Stable,** λ < −1e−12: palette value `120·2|λ|/(1 + 2|λ|)`. It is 0 at
  the neutral boundary, 60 at λ = −1/2 and 120 for superstable orbits (λ = −∞).
- **Neutral or chaotic,** λ ≥ −1e−12: interior color. Rounding could decide the sign
  of smaller exponents.
- **Unbounded:** interior color. Once |x| exceeds 1 + 2/min(|A|, |B|), every further
  step at least doubles it. If a rate is zero, the orbit ends at 0 and is superstable.

For rates from 0 to 4 rounding keeps x within [0, 1]. A chaotic transient can
outlast the warm-up near region boundaries. Such pixels may change class with a
longer warm-up. The start selects one attractor where several coexist.

Direct binary64 CPU rendering supports palette, histogram, AA and PNG output.
Navigation stops at the direct precision limit. The orbit is a single real number,
so orbit traps are unsupported: they are disabled in the Color menu, choosing
Lyapunov turns the trap off, and a scene read with one is shown without it. The
trap stays off after switching to another fractal. Undo restores it. Deep zoom and
GPU rendering are unsupported. The coordinate plane differs from those of all
other presets, so navigation links only two Lyapunov views. Frame and AA cache
identities include all three parameters. Journey Video keeps the parameters of a
keyframe until the next one.

Upper Swallow, Eastern Swallow and Leaf were framed locally for `AB`. Go to changes
the viewport using the current sequence. The gallery shows the home view, Upper
Swallow and Zircon City, a view of the well-known sequence `BBBBBBAAAAAA` framed locally.

## Barnsley Fern

The [fern](https://en.wikipedia.org/wiki/Barnsley_fern) is the attractor of four
affine maps. Random points move by one of them at a time:

| Map | x | y | Probability |
| --- | --- | --- | --- |
| Stem | 0 | 0.16y | 0.01 |
| Smaller copy above | 0.85x + 0.04y | −0.04x + 0.85y + 1.6 | 0.85 |
| Left frond | 0.2x − 0.26y | 0.23x + 0.22y + 1.6 | 0.07 |
| Right frond | −0.15x + 0.28y | 0.26x + 0.24y + 0.44 | 0.07 |

The preset and cache key is `BARNSLEY_FERN_V1`. Reset View fits the fern and keeps
the parameters. Render → Edit Barnsley Fern Parameters changes two values:

- **Points:** 1 to 10^15, 10^12 by default. `1e12` notation is accepted.
- **Seed:** 0 to 2147483647, 1 by default. Another seed draws another cloud.

The points are never stored or generated one by one. Each composition of maps owns
a whole number of points and splits them among its four children by probability.
One number from a generator seeded by the composition's path rounds all four shares,
so they add up exactly and the same seed gives the same cloud on every platform.
The shares have less random spread than independent points would.

A pixel counts the points within its edges. The count descends only into compositions
that cross an edge and stops when one is smaller than a quarter of the pixel, so a
point is drawn within a quarter of a pixel of its place and counted exactly once.
Neighboring pixels share one value of their common edge, and all pixels of a grid stop
at the same nominal size. An edge is the double nearest to its decimal position, and
exactly zero within 2^-40 of a pixel of an axis, because the stem is a line at x = 0. It
therefore does not depend on earlier pans or resizes. A frame is reused only if its
decimal pixel positions agree with the new view except for rounding.
Tiles and panned frames therefore fit together, and memory does not grow with the
number of points. An antialiasing sample counts a full pixel around its position.

The palette value is `120·r/(1 + r)`. Here r is the density relative to the same
number of points spread evenly over the fern's bounds, so it is 60 at r = 1. Brightness
does not depend on the point count. A pixel without points has the interior color. At
high zoom the fern breaks up into single points; more points fill it again and take
longer to count.

The parameters replace the scene's iteration settings, so Settings has no effect on
the image, and the badge shows the points instead of iterations. Direct binary64 CPU
rendering supports palette, histogram, AA and PNG output. Navigation stops at the
direct precision limit. There is no orbit per pixel, so orbit traps are unsupported and
behave as for [Lyapunov](#lyapunov). Deep zoom and GPU rendering are unsupported.
Navigation links only two fern views. Frame and AA cache identities include both
parameters. Journey Video keeps the parameters of a keyframe until the next one.

Right Frond, Nested Fronds and Tip were framed locally. Go to changes the viewport
and keeps the parameters. The gallery shows the home view, Right Frond and Nested Fronds.

## L-system

An [L-system](https://en.wikipedia.org/wiki/L-system) starts with a text, the axiom,
and replaces all its letters by their rules at once, a fixed number of times. A turtle
then reads the result:

| Symbol | Action |
| --- | --- |
| `F`, `G` | Draw a line of length 1 |
| `f` | Move by 1 without drawing |
| `+`, `-` | Turn left, right by the turn angle |
| `[`, `]` | Remember the position and heading, return to them |
| Other letters | None; they only take part in the rules |

The preset and cache key is `L_SYSTEM_V1`. Reset View fits the figure and keeps the
parameters. Render → Edit L-system Parameters changes five values:

- **Axiom:** 1 to 100 symbols, `F` by default.
- **Rules:** one per letter, separated by commas, up to 500 characters without spaces.
  The default is `F=F+G, G=F-G`, the dragon curve. A letter without a rule stays, and an
  empty rule such as `X=` erases it. Upper and lower case differ. Brackets must be paired
  within the axiom and within each rule.
- **Generations:** 0 to 50, 20 by default.
- **Turn angle:** above 0 and up to 180 degrees, 90 by default.
- **Start angle:** from 0 to below 360 degrees, counterclockwise from the right, 0 by default.

The path must draw at least one line and have at most 2,000,000 lines and moves. No pixel,
at any place and zoom, may have to examine more than 32,768 of its nodes, described below.
This counts nodes that are split and those that do not reach the pixel, so neither a long
tail nor deep nesting hides a place that takes long to draw. Curves that do not retrace
themselves need a few hundred. To check it, squares twice as wide as the pixels are searched,
from the whole figure down to a few lines, and only where smaller pixels could exceed the
limit. The count for a square is an upper bound, so a system just below the limit for its
pixels can be rejected. The editor rejects such systems at the Generations field.

The text is never expanded. A letter with a number of generations left is one node, shared
by all its occurrences. It knows its children and a circle around its part of the path, so
memory depends on the rules and generations and not on the length of the path. The circles
come from convex outlines that exist only while the figure is built. An outline keeps at
most 32 corners and the largest distance by which it may miss the path, so a long arc
does not keep every step. The turns within a rule add up as exact decimals, and positions
add up with about 106 bits. The figure is scaled so that the longer side of its bounds,
including moves, spans −1 to 1. The bounds do not include the error of the outlines.

A pixel shows the first line of the path that crosses it. Its left and bottom edges belong
to it. The search descends only into nodes whose circle reaches the pixel, and stops at the
first line. A render can be cancelled every eight pixels. A node no larger than a quarter of a pixel is
drawn as the center of its bounds, which moves a line by no more than that. Neighboring pixels share their edges as for the
[fern](#barnsley-fern), so lines have no gaps and tiles and panned frames fit together.

The palette value is `60 + 70·n/N` for line n of N, so colors follow the path from its
start to its end. A pixel without lines has the interior color. Lines stay about one
pixel wide at every zoom.

The parameters replace the scene's iteration settings, so Settings has no effect on
the image, and the badge shows the number of lines. Direct binary64 CPU rendering
supports palette, histogram, AA and PNG output. Navigation stops at 2^16 units in the last
place of 1 per pixel, or a pixel of about 1.5e-11. Rounding moves a line by less than 2^14
of them, a quarter of the smallest pixel, for every accepted system: the rotations of up
to 51 nested levels are rounded, and so are the bounds that place the figure. The shortest
possible step, 1e-6, is still far larger than the whole view. Orbit traps are unsupported and behave as for [Lyapunov](#lyapunov).
Deep zoom and GPU rendering are unsupported. Navigation links only two L-system views.
Frame and AA cache identities include all five parameters. Journey Video keeps the
parameters of a keyframe until the next one.

Last Curls, Inlets and Single Lines were framed locally for the dragon curve. Go to
changes the viewport and keeps the parameters. The gallery shows the home views of the
dragon curve, the Koch snowflake and a branching plant.

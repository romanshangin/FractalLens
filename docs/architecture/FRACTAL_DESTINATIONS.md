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

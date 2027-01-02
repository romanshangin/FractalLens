# Journey video v1

File → Journey Video… captures ordered scene snapshots from the main camera.
Navigate, choose a formula, change Julia parameters or edit colors in the main
window between captures. Keep the palette unchanged for a fixed-palette move.
Transient preview pixels are never inputs. Remove deletes the selected capture.
Closing the idle editor retains its draft until the main window closes.
Open replaces the draft after parsing. Save As writes a versioned JSON project
(`.flj`, 1 MiB maximum) atomically. Save before a long run to reproduce it later.

## Timeline

* 2–256 full scenes, positive decimal seconds up to 3600 (9 fractional digits),
  1–50 fps, 16–8192 pixels per side subject to the CPU memory budget. Base and
  Antialiased use the standalone CPU PNG passes. Histogram normalization is
  rejected. Export checks every frame of a fractal without deep zoom against
  its precision limit before writing anything: the camera path between two
  valid keyframes can still cross it. Other unsupported precision fails the job.
* Frame count N is seconds times fps rounded half up, minimum two. Require
  N at least the number of scenes K. Anchor i is round-half-up of
  i × (N − 1) / (K − 1). Every anchor uses the original scene verbatim.
* Equal spans pan linearly. Otherwise interpolate vertical span geometrically
  via fractional powers in decimal arithmetic. Center displacement follows
  the fraction of span change from the tighter end. Decimal precision and
  absolute scale of each input component are bounded at 8192. Intermediate
  calculations use the larger viewport context plus ten guard digits and
  extra precision for nearly equal spans. Interpolated coordinates carry the
  bound of their rounding and of the keyframe errors, like navigated ones in
  [SESSION_FORMAT.md](SESSION_FORMAT.md), so a center on an axis stays an
  exact zero; a component that does not move keeps its own error. Dimensions
  change the horizontal field of view using the standalone sample grid.
* Within one formula, interpolate Julia c, Nova R and palette scale/offset linearly.
  Palette stops, interior color, orbit trap, iteration policy, Lyapunov,
  Barnsley Fern and L-system parameters change at the destination anchor. A different formula holds the previous scene until a cut.
  No morph between unrelated formulas is implied.

## Encoding and restart

The initial container is an infinitely looping GIF using the JDK ImageIO GIF
writer on all platforms. No external codec, download or native library is
needed. The first comment contains the project. Up to 256 colors per frame,
with cumulative presentation times rounded to hundredths of a second.
An unavailable writer or a failure before atomic replacement preserves the
old destination. As for Julia, palette construction can delay cancellation.

One background coordinator encodes while one worker renders at most one
frame ahead. Each output folder retains a **Journey-<hash>.frames** file,
including after success. Budget four bytes per pixel per frame plus 32 bytes
per frame and the header, in addition to GIF space. Delete the cache when
finished. Reopen the same project and export to the same folder to resume.
The GIF is always encoded from frame zero. The locked cache header holds the
CPU journey algorithm version, adaptive AA revision and canonical project.
Bump the algorithm version on any incompatible renderer or timeline change.
Version 2 keeps smooth values finite when the squared modulus of an escaped
orbit overflows. Version 3 rounds the coordinates of pixels next to the axes
correctly, also between keyframes. Frames of earlier versions are not reused
and can be deleted.
The filename hashes the header. Each record stores big-endian ARGB followed
by SHA-256 over header, big-endian frame index and pixels. Missing, partial
or corrupt records render again. Move an invalid header aside before retrying.
Checksums detect damage, not malicious changes. Treat projects, GIF comments
and caches as containing the captured coordinates.

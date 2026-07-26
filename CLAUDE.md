# CLAUDE.md — project context for Claude Code sessions

This is a small pure-static web app for planning solar/lunar plane transits
near Göttingen (51.5413° N, 9.9158° E). Two viewers share math; both are
deployed to GitHub Pages via the workflow in `.github/workflows/pages.yml`.

- **Repo**: https://github.com/ItsNiklas/goetransit
- **Live URL**: https://itsniklas.github.io/goetransit/

## Architecture

```
index.html       Live ADS-B transit predictor (polls api.airplanes.live).
                 This is the main page.
planner.html     Static LUXUX→WERRA airway planner (date/time/FL slider).
live.html        Redirect stub → index.html (the predictor's old URL).
transit_math.js  Shared helpers exposed as window.TransitMath.
live_adsb.js     ADS-B poller + ribbon math, exposed as window.LiveADSB.
data/
  waypoints.geojson  openAIP DE navaids + reporting points + X-Plane fixes
                     (LUXUX, WERRA, …). Committed.
  airways.geojson    DFS airway segments touching the Göttingen bbox.
                     Committed.
fetch_waypoints.py   Regenerates the two GeoJSON files from openAIP + the
                     der-On/X-Plane-Flight-Planner GitHub mirror.
```

Both pages carry a `.appnav` pill (top centre) to switch between them.

No bundler, no backend, no build step. Open `index.html` / `planner.html`
via `python -m http.server 8000` for development.

`credentials.json` (in `.gitignore`) holds the openAIP key and OpenSky OAuth
client — only needed if you regenerate the data files.

## Math conventions

- **Coordinates**: local east-north-up tangent plane around the bbox. The
  bbox is small enough (~80 km) that flat-earth is fine; haversine is used
  for ground distances where it costs nothing extra.
- **Azimuth**: north-clockwise (radians). SunCalc returns south-clockwise;
  `TransitMath.bodyDir()` adds π and wraps.
- **Body angular radii** (`index.html` `BODY_R_RAD`): sun 16.0′, moon 15.5′
  (mean; lunar distance varies). Anything < 1 R is "on disc".
- **Ground shift formula**: observer position = aircraft ground point −
  `(h − z_obs) · cot(elevation) · (sin A, cos A)`. Implemented in
  `TransitMath.shift()` / `observerFor()`. The body direction must be
  evaluated **at the observer**, not the aircraft (Earth curvature ≈
  0.06°/7 km ⇒ ~15–20 m ground bias): `ribbon()` and the planner's
  `transitLine()` do one fixed-point refinement per point.
- **On-sky angular miss** (`index.html::computeMiss()`): project the ground
  offset (foot→user) and the ground velocity into the sky frame at the body
  (x → increasing azimuth, y → zenith; along-azimuth components foreshorten
  by sin el). Image offset `O = −δ⊥/slant`, apparent velocity `V`; miss =
  `|O × V̂|` (perpendicular distance from disc centre to the apparent path).
  The old flat `d/slant` overestimated by up to `1/sin(el)`. The result is
  shared via `m.sky` with the disc preview so text and drawing agree.
- **Chord-crossing duration** (`transitDuration()`): `2·√(R² − miss²) ·
  slant / |V_sky|`. The static planner instead derives its sky rate
  numerically (already exact).
- **Forward prediction** (`live_adsb.js::predict()`): coordinated-turn model
  with constant gs and constant `track_rate`. Reduces to straight line in
  the `ω → 0` limit.

Whenever you change one of these formulas, write a tiny Python sanity check
into the shell and verify against expected values for a sample case — the
user expects this rigour.

## Live-page invariants

There is **one source of truth** for whether a plane is currently a transit
candidate: `index.html::isActiveNow(s, userPt, reachM)`. It returns the
`computeMiss()` result or `null`. The sidebar list and the ribbon layers on
the map both consume it. Do not duplicate the logic.

`tick()` runs every animation frame and is the single sync point:
- dead-reckons each plane (curve-aware) and rotates its triangle icon,
- lerps every plane's `displayed.ribbon` toward `target.ribbon + (drLat,drLon)`,
- calls `isActiveNow()` once per plane,
- on transition out → hides the sidebar row and clears the ribbon layers,
- on transition in → unhides the row (layers are seeded by the next poll).

`render()` runs per ADS-B poll (every 6 s). It is responsible for the heavy
math: `buildTarget()` → ribbon shape via `LiveADSB.ribbon()` → SunCalc per
step. It also builds the sidebar HTML structure and calls `ensureLayers()`.
Per-frame work stays in `tick()`.

GPS is a live follow (`watchPosition`), not a one-shot: while active the
user marker tracks the phone and `tick()` picks the new position up every
frame, so miss/T-minus/preview update as you walk. Dragging the marker,
`🏠 Göttingen`, or a manual set stops the follow (`stopGps()`).

The on-disc preview (`updateDiskViz()`, bottom-left card) draws the
selected plane's silhouette on the body's disc at true relative scale
(`TYPE_DIMS` length/span ÷ slant). It consumes `computeMiss()`'s `m.sky`
vectors directly — silhouette at the chord's closest approach `O − (O·v̂)v̂`
(so its distance from centre *is* `missRad`), chord along `V̂`, never
clamped: a far-off pass honestly leaves the view (caption keeps an 8-way
arrow). Sky frame: x = increasing azimuth, y = zenith, 100 SVG px = 1 body
radius.

Plane icons are **always** shown for every ADS-B return — independent of
any filter. Past attempts to gate them caused flicker. Icons are per-class
silhouettes (`SHAPES` + `typeCategory()`; Commons CC BY-SA set by Peter
James Lowden, credited in README — unit box, nose +x, `len` = length
fraction); the disc preview injects the same markup for its shadow, scaled
uniformly so length is true to type.

## Smoothing rules (`effectiveState()`)

ADS-B `track_rate` is noisy. To avoid spurious "curve mode":
1. If the trailing 90 s of positions has `chord/path ≥ 0.998` → trust the
   long window: average `track` over those samples (unit-vector mean), set
   `track_rate = 0`.
2. Otherwise short-window: median of the last 5 `track_rate` samples; a
   3-of-3 adaptive override picks up fresh maneuver onset.
3. Hard gate: anything below 1.0 °/s after smoothing is treated as 0.

Adaptive sample step (`buildTarget()`): when `ω > 0.5°/s`, `stepSec =
round(15/ω)` clamped to [5, 30] so each ribbon segment covers ≤ ~15° of
arc — keeps the polyline visually a smooth curve.

## Confidence band (`live_adsb.js::sigmaPerp()`)

Per ribbon step we estimate a perpendicular sigma in metres, then draw a
translucent polygon around the ribbon. The band is the quadrature sum of:

- 10 m position floor
- `seen_pos · gs · 0.5`     (staleness)
- `½ · gs · σ_θ · Δt`        (crosstrack from track-rate uncertainty)
- `0.3 · |vertical| · Δt · cot(e)`  (altitude error projected through sun)

Capped at 5 km so a misbehaving turn doesn't paint the entire map.

## Tooling preferences

- Don't `git push` unless asked. The user explicitly says "push" or
  "publish" when they want a deploy.
- Don't run development servers casually; one is usually already up. Check
  with `ps aux | grep http.server`.
- When you edit math, follow it with a small `.venv/bin/python` sanity
  check that prints the relevant values for a known case.
- The user dislikes verbose summaries — keep replies tight.

## Common pitfalls

- `api.adsb.lol` does *not* send CORS headers; use `api.airplanes.live`.
- airplanes.live sometimes returns `alt_baro: "ground"` (string).
  `Number.isFinite()` checks are mandatory.
- SunCalc's azimuth needs the +π conversion described above.
- `L.polygon([[NaN,NaN], ...])` throws; sanity-check every ribbon/band
  vertex before constructing layers.
- The PASS_GRACE_S threshold lives in **one** const at the top of
  `index.html`: planes stay active until 20 s *after* their pass (the foot's
  `dt_raw` goes negative once the transit point is behind the plane) — never
  gate on time-to-transit or planes vanish at T-0 mid-shoot. Anything else
  duplicating that value should be eliminated.

## Build / deploy

`.github/workflows/pages.yml` uses
`actions/upload-pages-artifact@v3` + `actions/deploy-pages@v4`, uploads
the repo root, runs on push to `main` or manual dispatch. Settings →
Pages was set once to "GitHub Actions". `.nojekyll` prevents Jekyll from
mangling the static files.

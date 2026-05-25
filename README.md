# goetransit — solar/lunar plane-transit planner near Göttingen

Two static viewers for photographing planes that cross the sun or moon disc:

- **`index.html`** — static planner. Pick a date/time/FL/body, see where to
  stand for a transit on the published LUXUX→WERRA airway (N850). Flat-earth
  geometry, FL fan, manual observer-elevation slider.
- **`live.html`** — live predictor. Polls `api.airplanes.live` every 6 s for
  aircraft in the Göttingen bbox, extrapolates each plane's straight-line
  trajectory up to ~10 min into the future and draws the ground "ribbon" of
  observer positions for the chosen body, with a confidence band that grows
  with track-rate/age/vertical-rate uncertainty. Draggable / GPS-aware "you
  are here" marker, reach-radius filter, sorted upcoming-transits sidebar.

No backend. Pure browser HTML + JS. SunCalc + Leaflet via CDN.

## Hosted on GitHub Pages

The repo deploys itself via `.github/workflows/pages.yml` on every push to
`main`. To set it up the first time:

1. Create a new GitHub repo and push this directory:
   ```bash
   git init
   git add -A
   git commit -m "initial: goetransit"
   git branch -M main
   git remote add origin git@github.com:<you>/goetransit.git
   git push -u origin main
   ```
2. In the repo on github.com → **Settings → Pages → Build & deployment →
   Source: GitHub Actions**.
3. First push (or click Run workflow) triggers the deploy. URL will be
   `https://<you>.github.io/goetransit/`.

`credentials.json` is `.gitignore`d so secrets stay local.

## Local development

```bash
python -m venv .venv && source .venv/bin/activate
pip install -r requirements.txt          # only needed for fetch_*.py scripts
python -m http.server 8000
# open http://localhost:8000/             (static planner)
# open http://localhost:8000/live.html    (live predictor)
```

## Mobile

Both viewers have a 44 px round drawer toggle (⚙ for controls, ≡ for the
transit list on `live.html`) that appears below 700 px viewport width. The
panels become bottom sheets you can dismiss by tapping the map. Geolocation
("📍 GPS") requires HTTPS — GitHub Pages provides it.

## Refreshing the static data

The static planner needs `data/waypoints.geojson` and `data/airways.geojson`.
These are committed and only need regenerating if upstream data changes:

```bash
# openAIP DE navaids + reporting points + X-Plane enroute fixes
export OPENAIP_API_KEY=...                # or put `openaipKey` in credentials.json
python fetch_waypoints.py
```

The OpenSky tooling (`fetch_opensky.py`) is from earlier experimentation and
no longer needed for either viewer.

## Layout

| File | Purpose |
|---|---|
| `index.html` | Static LUXUX→WERRA planner. |
| `live.html` | Live ADS-B transit predictor. |
| `transit_math.js` | Pure helpers (sun direction, ground-shift solver, haversine). |
| `live_adsb.js` | airplanes.live poller + ribbon math + confidence sigma. |
| `data/waypoints.geojson` | openAIP + X-Plane fixes (committed). |
| `data/airways.geojson` | DFS airway segments touching bbox (committed). |
| `fetch_waypoints.py` | Regenerates the two GeoJSONs above. |
| `.github/workflows/pages.yml` | Auto-deploy to Pages on push to main. |

## Notes

- ADS-B feed is `api.airplanes.live` because it sends `Access-Control-Allow-Origin: *`;
  `api.adsb.lol` does not (same data, just no CORS).
- The straight-line extrapolation breaks on turning planes. The confidence band
  uses `track_rate` to widen accordingly, but a curved-prediction model would
  be a nice future improvement.

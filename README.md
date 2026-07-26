# goetransit — solar/lunar plane-transit tools near Göttingen

Two static viewers for photographing planes that cross the sun or moon disc,
switchable via the nav pill at the top of each page:

- **`index.html`** — live predictor (the main tool). Polls
  `api.airplanes.live` every 6 s for aircraft in the Göttingen bbox,
  extrapolates each plane (coordinated-turn model) up to ~10 min into the
  future and draws the ground "ribbon" of observer positions for the chosen
  body, with a confidence band that grows with track-rate/age/vertical-rate
  uncertainty. Draggable / GPS-aware "you are here" marker, reach-radius
  filter, sorted upcoming-transits sidebar, per-plane debug readout.
- **`planner.html`** — static what-if planner for the historical LUXUX→WERRA
  airway. Pick a date/time/FL/body, see where to stand. Flat-earth geometry,
  FL fan, manual observer-elevation slider.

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
pip install -r requirements.txt          # only needed for fetch_waypoints.py
python -m http.server 8000
# open http://localhost:8000/             (live predictor)
# open http://localhost:8000/planner.html (static planner)
```

## Mobile

Both viewers have a 44 px round drawer toggle (⚙ for controls, ≡ for the
transit list on the live page) that appears below 700 px viewport width. The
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

## Layout

| File | Purpose |
|---|---|
| `index.html` | Live ADS-B transit predictor (main page). |
| `planner.html` | Static LUXUX→WERRA planner. |
| `live.html` | Redirect stub for the old live-predictor URL. |
| `transit_math.js` | Pure helpers (sun direction, ground-shift solver, haversine). |
| `live_adsb.js` | airplanes.live poller + ribbon math + confidence sigma. |
| `data/waypoints.geojson` | openAIP + X-Plane fixes (committed). |
| `data/airways.geojson` | DFS airway segments touching bbox (committed). |
| `fetch_waypoints.py` | Regenerates the two GeoJSONs above. |
| `.github/workflows/pages.yml` | Auto-deploy to Pages on push to main. |

## Notes

- ADS-B feed is `api.airplanes.live` because it sends `Access-Control-Allow-Origin: *`;
  `api.adsb.lol` does not (same data, just no CORS).
- Aircraft silhouettes (`SHAPES` in `index.html`) are derived from the
  Wikimedia Commons set by Peter James Lowden, CC BY-SA 4.0:
  [Boeing 737-800](https://commons.wikimedia.org/wiki/File:Boeing_737-800_silhouette.svg),
  [757-200](https://commons.wikimedia.org/wiki/File:Boeing_757-200_silhouette.svg),
  [777-200](https://commons.wikimedia.org/wiki/File:Boeing_777-200_silhouette.svg),
  [747-400](https://commons.wikimedia.org/wiki/File:Boeing_747-400_silhouette.svg),
  [727-200](https://commons.wikimedia.org/wiki/File:Boeing_727-200_silhouette.svg) and
  [Cessna 172](https://commons.wikimedia.org/wiki/File:FlyingPete_Icons-Cessna172-withProp.svg).
  The helicopter icon is our own.

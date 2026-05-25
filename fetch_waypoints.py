#!/usr/bin/env python3
"""Build data/waypoints.geojson and data/airways.geojson.

Sources:
1. openAIP — navaids + VFR reporting points inside our bbox.
2. X-Plane navdata mirror (der-On/X-Plane-Flight-Planner) — enroute IFR
   fixes and navaids, sliced into 1°×1° tiles. openAIP's free tier does
   not expose enroute fixes; X-Plane covers them globally.
3. DFS airways list (sergej-singer/dfs-groundlayouts) — `LINE:A:B`
   pairs that we resolve to coords using the X-Plane lookup above.

Auth: openAIP key in credentials.json (`openaipKey`) or OPENAIP_API_KEY env.
"""

from __future__ import annotations

import json
import math
import os
import re
import sys
from collections import defaultdict
from pathlib import Path

import requests

# Bbox we render in the viewer (waypoints clipped to this).
LON_MIN, LAT_MIN, LON_MAX, LAT_MAX = 8.92, 50.85, 10.92, 52.23
BBOX = f"{LON_MIN},{LAT_MIN},{LON_MAX},{LAT_MAX}"

# Wider region we search for fixes/navaids so airway endpoints outside
# the viewer bbox still resolve (so we can render partial airway segments
# leaving the viewer area).
LOOKUP_LAT = range(47, 56)   # 47°N..55°N
LOOKUP_LON = range(5, 16)    # 5°E..15°E

BASE = "https://api.core.openaip.net/api"
XP_TILE = (
    "https://raw.githubusercontent.com/der-On/X-Plane-Flight-Planner/"
    "master/data/{lat}/{lon}/{kind}.json"
)
AIRWAYS_URL = (
    "https://raw.githubusercontent.com/sergej-singer/dfs-groundlayouts/"
    "main/mapbuilder/data/navdata/edyy_airways.txt"
)

ROOT = Path(__file__).resolve().parent
DATA = ROOT / "data"

# openAIP type codes.
NAVAID_TYPE = {0: "VOR", 1: "VOR-DME", 2: "VORTAC", 3: "TACAN", 4: "NDB", 5: "DME", 6: "ILS"}
RP_TYPE = {0: "compulsory", 1: "on-request"}


def load_credentials() -> dict:
    p = ROOT / "credentials.json"
    if not p.exists():
        return {}
    try:
        return json.loads(p.read_text())
    except json.JSONDecodeError:
        return {}


def in_bbox(lat: float, lon: float) -> bool:
    return LAT_MIN <= lat <= LAT_MAX and LON_MIN <= lon <= LON_MAX


# ---------- openAIP ----------

def openaip_fetch(session, endpoint, headers):
    items, page = [], 1
    while True:
        r = session.get(
            f"{BASE}/{endpoint}",
            params={"country": "DE", "bbox": BBOX, "page": page, "limit": 1000},
            headers=headers, timeout=60,
        )
        r.raise_for_status()
        body = r.json()
        chunk = body.get("items", [])
        items.extend(chunk)
        if page >= body.get("totalPages", 1) or not chunk:
            break
        page += 1
    return items


def openaip_feature(item, kind, type_map):
    geom = item.get("geometry") or {}
    coords = geom.get("coordinates")
    if not coords:
        return None
    return {
        "type": "Feature",
        "geometry": {"type": "Point", "coordinates": coords[:2]},
        "properties": {
            "kind": kind,
            "ident": item.get("identifier") or item.get("name"),
            "name": item.get("name"),
            "type": type_map.get(item.get("type"), str(item.get("type"))),
        },
    }


# ---------- X-Plane lookup ----------

def fetch_xplane_lookup(session) -> dict[str, tuple[float, float]]:
    """ident -> (lon, lat) over LOOKUP_LAT × LOOKUP_LON, fixes + navaids."""
    lookup: dict[str, tuple[float, float]] = {}
    for kind in ("fixes", "navaids"):
        for lat in LOOKUP_LAT:
            for lon in LOOKUP_LON:
                url = XP_TILE.format(lat=lat, lon=lon, kind=kind)
                try:
                    r = session.get(url, timeout=30)
                except requests.RequestException:
                    continue
                if r.status_code != 200:
                    continue
                for row in r.json():
                    la, lo = row.get("lat"), row.get("lon")
                    if la is None or lo is None:
                        continue
                    if kind == "fixes":
                        ident = (row.get("name") or "").split()[:1]
                        ident = ident[0] if ident else None
                    else:
                        ident = row.get("identifier")
                    if ident and ident not in lookup:
                        lookup[ident] = (lo, la)
    return lookup


# ---------- airways ----------

def fetch_airways(session, lookup: dict[str, tuple[float, float]]) -> tuple[list[dict], dict]:
    """Parse DFS airway file, group LINE:A:B by airway name, return GeoJSON
    LineString features + a stats dict."""
    r = session.get(AIRWAYS_URL, timeout=30)
    r.raise_for_status()
    text = r.text

    # Group consecutive LINE: entries under preceding //L<name> comment.
    aw_segments: dict[str, list[tuple[str, str]]] = defaultdict(list)
    current = "?"
    for line in text.splitlines():
        line = line.strip()
        if not line:
            continue
        m = re.match(r"^//\s*L?(\S+)", line)
        if m and not line.lower().startswith("// edyy"):
            current = m.group(1)
            continue
        m = re.match(r"^LINE:([^:]+):([^:]+)$", line)
        if m:
            aw_segments[current].append((m.group(1), m.group(2)))

    features: list[dict] = []
    missing: set[str] = set()
    kept = 0
    dropped = 0
    for aw, segs in aw_segments.items():
        for a, b in segs:
            pa, pb = lookup.get(a), lookup.get(b)
            if not pa:
                missing.add(a)
            if not pb:
                missing.add(b)
            if not (pa and pb):
                dropped += 1
                continue
            # Keep segments where at least one endpoint is inside the
            # viewer bbox (so cross-border airways still appear partially).
            if not (in_bbox(pa[1], pa[0]) or in_bbox(pb[1], pb[0])):
                continue
            features.append({
                "type": "Feature",
                "geometry": {"type": "LineString", "coordinates": [list(pa), list(pb)]},
                "properties": {"airway": aw, "from": a, "to": b},
            })
            kept += 1

    return features, {"kept": kept, "dropped": dropped, "unresolved_idents": len(missing)}


# ---------- main ----------

def main() -> int:
    creds = load_credentials()
    key = os.environ.get("OPENAIP_API_KEY") or creds.get("openaipKey") or creds.get("openAIPKey")
    if not key:
        print("error: openAIP key not found (set OPENAIP_API_KEY or add 'openaipKey' to credentials.json)", file=sys.stderr)
        return 1
    DATA.mkdir(exist_ok=True)
    headers = {"x-openaip-api-key": key}
    session = requests.Session()

    # 1. openAIP layers (bbox)
    wp: list[dict] = []
    for endpoint, kind, tmap in [
        ("navaids", "navaid", NAVAID_TYPE),
        ("reporting-points", "reporting-point", RP_TYPE),
    ]:
        try:
            items = openaip_fetch(session, endpoint, headers)
        except requests.HTTPError as e:
            print(f"[err] {endpoint}: {e}", file=sys.stderr)
            continue
        for it in items:
            f = openaip_feature(it, kind, tmap)
            if f:
                wp.append(f)
        print(f"[ok] openAIP {endpoint}: {len(items)}", file=sys.stderr)

    # 2. X-Plane lookup over the wider region (used for both bbox fixes
    #    and airway endpoint resolution)
    lookup = fetch_xplane_lookup(session)
    print(f"[ok] xplane lookup: {len(lookup)} idents over {len(LOOKUP_LAT)}×{len(LOOKUP_LON)} tiles", file=sys.stderr)

    for ident, (lo, la) in lookup.items():
        if in_bbox(la, lo):
            wp.append({
                "type": "Feature",
                "geometry": {"type": "Point", "coordinates": [lo, la]},
                "properties": {"kind": "enroute-fix", "ident": ident, "name": ident, "type": "fix"},
            })

    (DATA / "waypoints.geojson").write_text(
        json.dumps({"type": "FeatureCollection", "features": wp})
    )
    print(f"[done] waypoints={len(wp)}", file=sys.stderr)

    # 3. Airways
    aw_features, stats = fetch_airways(session, lookup)
    (DATA / "airways.geojson").write_text(
        json.dumps({"type": "FeatureCollection", "features": aw_features})
    )
    print(f"[done] airways segments={stats['kept']} (dropped {stats['dropped']} unresolved, {stats['unresolved_idents']} idents missing)", file=sys.stderr)
    return 0


if __name__ == "__main__":
    raise SystemExit(main())

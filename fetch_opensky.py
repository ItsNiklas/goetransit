#!/usr/bin/env python3
"""Live-poll OpenSky /states/all for a bbox around Göttingen and accumulate.

Why polling instead of historical backfill?
    OpenSky's free OAuth2 tier returns 403 on /states/all with `time=`
    (historical state vectors are a paid/contributor-tier feature) and
    /flights/all has no bbox filter, so backfilling 7 days for free is
    not practical. Polling current state every ~30 s gives us a
    real heatmap that fills in as it runs.

Modes:
    poll   – append /states/all snapshots to data/log.jsonl (loop forever)
    build  – read log.jsonl, emit data/points.json + data/tracks.geojson
    run    – poll once and build once (good for cron) — DEFAULT every loop
             of `poll` also rebuilds outputs so the viewer is always fresh.

Auth: credentials.json next to this file, or OPENSKY_CLIENT_ID/SECRET env.
"""

from __future__ import annotations

import argparse
import json
import math
import os
import signal
import sys
import time
from collections import defaultdict
from pathlib import Path

import requests

GOE_LAT, GOE_LON = 51.5413, 9.9158
BBOX = dict(lamin=50.85, lomin=8.92, lamax=52.23, lomax=10.92)
QUANTISE = 0.002  # ~150 m

TOKEN_URL = "https://auth.opensky-network.org/auth/realms/opensky-network/protocol/openid-connect/token"
API = "https://opensky-network.org/api"

ROOT = Path(__file__).resolve().parent
DATA = ROOT / "data"
LOG = DATA / "log.jsonl"


def load_credentials() -> dict:
    p = ROOT / "credentials.json"
    if not p.exists():
        return {}
    try:
        return json.loads(p.read_text())
    except json.JSONDecodeError as e:
        print(f"[warn] credentials.json: {e}", file=sys.stderr)
        return {}


class TokenCache:
    def __init__(self, cid: str, sec: str):
        self.cid, self.sec = cid, sec
        self.tok: str | None = None
        self.exp: float = 0.0

    def get(self) -> str:
        if self.tok and time.time() < self.exp - 30:
            return self.tok
        r = requests.post(
            TOKEN_URL,
            data={"grant_type": "client_credentials", "client_id": self.cid, "client_secret": self.sec},
            timeout=20,
        )
        r.raise_for_status()
        j = r.json()
        self.tok = j["access_token"]
        self.exp = time.time() + j.get("expires_in", 600)
        return self.tok


def auth_headers(tc: TokenCache | None) -> dict:
    return {"Authorization": f"Bearer {tc.get()}"} if tc else {}


# OpenSky state vector indices (extended=1)
SV_ICAO, SV_CS, SV_ORIG, SV_TIME_POS, SV_TIME_CONTACT = 0, 1, 2, 3, 4
SV_LON, SV_LAT, SV_BARO, SV_GROUND, SV_VEL, SV_TRACK = 5, 6, 7, 8, 9, 10
SV_VRATE, SV_SENSORS, SV_GEO, SV_SQUAWK, SV_SPI, SV_CAT = 11, 12, 13, 14, 15, 16


def poll_once(tc: TokenCache | None) -> tuple[int, list]:
    r = requests.get(
        f"{API}/states/all",
        params={**BBOX, "extended": 1},
        headers=auth_headers(tc),
        timeout=60,
    )
    if r.status_code == 429:
        return -1, []
    r.raise_for_status()
    j = r.json() or {}
    return j.get("time") or int(time.time()), j.get("states") or []


def append_log(t: int, states: list) -> int:
    DATA.mkdir(exist_ok=True)
    n = 0
    with LOG.open("a") as f:
        for s in states:
            lat, lon = s[SV_LAT], s[SV_LON]
            if lat is None or lon is None:
                continue
            if s[SV_GROUND]:
                continue
            row = {
                "t": s[SV_TIME_POS] or t,
                "icao": s[SV_ICAO],
                "cs": (s[SV_CS] or "").strip() or None,
                "lat": lat,
                "lon": lon,
                "alt_m": s[SV_BARO] if s[SV_BARO] is not None else s[SV_GEO],
                "vel": s[SV_VEL],
                "trk": s[SV_TRACK],
            }
            f.write(json.dumps(row, separators=(",", ":")) + "\n")
            n += 1
    return n


def m_to_ft(m: float | None) -> int | None:
    return None if m is None else round(m * 3.28084)


def build_outputs() -> tuple[int, int]:
    if not LOG.exists():
        return 0, 0
    bucket: dict[tuple[int, int], int] = defaultdict(int)
    by_icao: dict[str, list[dict]] = defaultdict(list)

    with LOG.open() as f:
        for line in f:
            try:
                r = json.loads(line)
            except json.JSONDecodeError:
                continue
            key = (round(r["lat"] / QUANTISE), round(r["lon"] / QUANTISE))
            bucket[key] += 1
            by_icao[r["icao"]].append(r)

    points = [
        [round(ky * QUANTISE, 5), round(kx * QUANTISE, 5), w]
        for (ky, kx), w in bucket.items()
    ]

    GAP = 600  # seconds between observations → new track segment
    features: list[dict] = []
    for icao, rows in by_icao.items():
        rows.sort(key=lambda x: x["t"])
        seg: list[dict] = []
        segs: list[list[dict]] = []
        last_t = None
        for r in rows:
            if last_t is not None and r["t"] - last_t > GAP:
                if len(seg) >= 2:
                    segs.append(seg)
                seg = []
            seg.append(r)
            last_t = r["t"]
        if len(seg) >= 2:
            segs.append(seg)
        for s in segs:
            coords = [[r["lon"], r["lat"]] for r in s]
            alts = [r["alt_m"] for r in s if r["alt_m"] is not None]
            mean_alt_m = sum(alts) / len(alts) if alts else None
            features.append({
                "type": "Feature",
                "geometry": {"type": "LineString", "coordinates": coords},
                "properties": {
                    "icao24": icao,
                    "callsign": next((r["cs"] for r in s if r["cs"]), None),
                    "mean_alt_ft": m_to_ft(mean_alt_m),
                    "t_start": s[0]["t"],
                    "t_end": s[-1]["t"],
                },
            })

    (DATA / "points.json").write_text(json.dumps(points))
    (DATA / "tracks.geojson").write_text(json.dumps(
        {"type": "FeatureCollection", "features": features}
    ))
    return len(points), len(features)


def make_token_cache() -> TokenCache | None:
    creds = load_credentials()
    cid = os.environ.get("OPENSKY_CLIENT_ID") or creds.get("clientId")
    sec = os.environ.get("OPENSKY_CLIENT_SECRET") or creds.get("clientSecret")
    if not (cid and sec):
        print("[warn] no OpenSky credentials — anonymous (very limited)", file=sys.stderr)
        return None
    return TokenCache(cid, sec)


_running = True


def _sigterm(_s, _f):
    global _running
    _running = False
    print("[info] shutting down…", file=sys.stderr)


def cmd_poll(interval: int):
    signal.signal(signal.SIGTERM, _sigterm)
    signal.signal(signal.SIGINT, _sigterm)
    tc = make_token_cache()
    DATA.mkdir(exist_ok=True)
    last_build = 0.0
    while _running:
        t0 = time.time()
        try:
            t, states = poll_once(tc)
            if t == -1:
                print("[warn] 429 rate limit, backing off 60s", file=sys.stderr)
                time.sleep(60)
                continue
            added = append_log(t, states)
            print(f"[poll] t={t} states={len(states)} added={added}", file=sys.stderr)
        except requests.RequestException as e:
            print(f"[err] {e}", file=sys.stderr)
            time.sleep(10)
            continue
        # rebuild outputs at most every 60 s
        if time.time() - last_build > 60:
            n_pts, n_tr = build_outputs()
            last_build = time.time()
            print(f"[build] points={n_pts} tracks={n_tr}", file=sys.stderr)
        # sleep remainder of interval
        dt = time.time() - t0
        time.sleep(max(1.0, interval - dt))
    # final build
    build_outputs()


def cmd_build():
    n_pts, n_tr = build_outputs()
    print(f"[build] points={n_pts} tracks={n_tr}", file=sys.stderr)


def main() -> int:
    ap = argparse.ArgumentParser()
    sub = ap.add_subparsers(dest="cmd")
    p_poll = sub.add_parser("poll", help="loop forever, polling /states/all")
    p_poll.add_argument("--interval", type=int, default=30, help="seconds between polls (default 30)")
    sub.add_parser("build", help="rebuild outputs from data/log.jsonl")
    args = ap.parse_args()
    if args.cmd == "build":
        cmd_build()
    else:
        cmd_poll(getattr(args, "interval", 30))
    return 0


if __name__ == "__main__":
    raise SystemExit(main())

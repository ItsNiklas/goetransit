// airplanes.live poller + per-aircraft transit-ribbon math.
// Depends on window.TransitMath (transit_math.js) and SunCalc.

(function () {
  const { bodyDir, observerFor, haversine } = TransitMath;

  // api.airplanes.live sends Access-Control-Allow-Origin: * (adsb.lol does not).
  const ADSB_URL = (lat, lon, nm) =>
    `https://api.airplanes.live/v2/point/${lat.toFixed(4)}/${lon.toFixed(4)}/${nm}`;

  const KT_TO_MS = 0.514444;
  const FPM_TO_MS = 0.00508;
  const FT_TO_M = 0.3048;
  const DEG_TO_RAD = Math.PI / 180;
  const SIGMA_PERP_CAP_M = 5000;

  // Forward-predict a single aircraft Δ seconds from its sample time using
  // a coordinated-turn model: constant ground speed, constant track_rate.
  //
  //   omega = track_rate (rad/s, signed; +ve = right turn)
  //   r     = v / omega                          (signed turn radius, m)
  //   θ(t)  = θ₀ + omega · t
  //   ΔE(t) = r · (cos θ₀  − cos θ(t))
  //   ΔN(t) = r · (sin θ(t) − sin θ₀)
  //
  // For omega → 0 this reduces (Taylor) to v·t·(sin θ₀, cos θ₀) — straight line.
  function predict(a, dt_s) {
    const v = (a.gs || 0) * KT_TO_MS;
    const vs = (a.baro_rate || 0) * FPM_TO_MS;
    const omega = (a.track_rate || 0) * DEG_TO_RAD;
    const theta0 = (a.track || 0) * DEG_TO_RAD;

    let dE, dN;
    if (Math.abs(omega) < 1e-4 || v < 1e-3) {
      dE = v * Math.sin(theta0) * dt_s;
      dN = v * Math.cos(theta0) * dt_s;
    } else {
      const r = v / omega;                            // signed radius
      const theta_t = theta0 + omega * dt_s;
      dE = r * (Math.cos(theta0) - Math.cos(theta_t));
      dN = r * (Math.sin(theta_t) - Math.sin(theta0));
    }

    const lat = a.lat + dN / 111320;
    const lon = a.lon + dE / (111320 * Math.cos(a.lat * Math.PI / 180));
    const alt_m = (a.alt_baro || 0) * FT_TO_M + vs * dt_s;
    return { lat, lon, alt_m, track_deg: (a.track || 0) + (a.track_rate || 0) * dt_s };
  }

  // Per-step perpendicular sigma for the confidence band.
  // Inputs in SI; returns metres.
  function sigmaPerp(a, dt_s, e) {
    const v_ms = (a.gs || 0) * KT_TO_MS;
    const trackRate_dps = Math.max(Math.abs(a.track_rate || 0), 0.05);   // °/s
    const sigma_theta_rad = trackRate_dps * dt_s * DEG_TO_RAD;
    const sigma_crosstrack_m = v_ms * sigma_theta_rad * dt_s / 2;        // ~½ v σθ Δt

    const baroRate_ms = Math.max(Math.abs((a.baro_rate || 0) * FPM_TO_MS), 1);
    const sigma_alt_m = baroRate_ms * dt_s * 0.3;
    const cotE = 1 / Math.tan(e);
    const sigma_alt_proj_m = sigma_alt_m * cotE;

    const sigma_age_m = (a.seen_pos || 0) * v_ms * 0.5;
    const sigma_pos_m = 10;

    const sigma = Math.sqrt(
      sigma_pos_m * sigma_pos_m +
      sigma_age_m * sigma_age_m +
      sigma_crosstrack_m * sigma_crosstrack_m +
      sigma_alt_proj_m * sigma_alt_proj_m
    );
    return Math.min(sigma, SIGMA_PERP_CAP_M);
  }

  // Build the transit ribbon for one aircraft.
  // window starts at dt=0 (current position), step every `stepSec`.
  // Returns:
  //   { ribbon: [[lat,lon], ...],
  //     track:  [[lat,lon], ...] (predicted ground track over same window),
  //     steps:  [{dt_s, lat, lon, alt_m, az, el, obs, sigma_m}, ...],
  //     belowHorizonAll: bool }
  function ribbon(a, t0_ms, body, windowSec, stepSec, zObs) {
    const ribbonPts = [];
    const trackPts = [];
    const steps = [];
    let aboveAny = false;
    for (let dt = 0; dt <= windowSec; dt += stepSec) {
      const pred = predict(a, dt);
      if (!Number.isFinite(pred.lat) || !Number.isFinite(pred.lon) || !Number.isFinite(pred.alt_m)) continue;
      const t = new Date(t0_ms + dt * 1000);
      // First guess evaluates the body at the aircraft; the observer stands
      // several km away where the elevation differs by ~0.06°/7 km (Earth
      // curvature), which would bias the ribbon by ~15-20 m on the ground.
      // One fixed-point refinement at the guessed observer position leaves
      // a residual in the centimetres.
      let { A, e } = bodyDir(t, body, pred.lat, pred.lon);
      if (!Number.isFinite(e) || e <= 0.02) continue;
      let g = observerFor(pred.lat, pred.lon, pred.alt_m, A, e, zObs);
      if (!Number.isFinite(g[0]) || !Number.isFinite(g[1])) continue;
      ({ A, e } = bodyDir(t, body, g[1], g[0]));
      if (!Number.isFinite(e) || e <= 0.02) continue;
      aboveAny = true;
      g = observerFor(pred.lat, pred.lon, pred.alt_m, A, e, zObs);
      if (!Number.isFinite(g[0]) || !Number.isFinite(g[1])) continue;
      const sigma_m = sigmaPerp(a, dt, e);
      if (!Number.isFinite(sigma_m)) continue;
      ribbonPts.push([g[1], g[0]]);
      trackPts.push([pred.lat, pred.lon]);
      steps.push({ dt_s: dt, lat: pred.lat, lon: pred.lon, alt_m: pred.alt_m, az: A, el: e, obs: [g[1], g[0]], sigma_m });
    }
    return { ribbon: ribbonPts, track: trackPts, steps, belowHorizonAll: !aboveAny };
  }

  function minDist(pt, line) {
    let best = Infinity;
    for (const p of line) {
      const d = haversine(pt, p);
      if (d < best) best = d;
    }
    return best;
  }

  function hexColor(hex) {
    let h = 0;
    for (let i = 0; i < hex.length; i++) h = (h * 31 + hex.charCodeAt(i)) >>> 0;
    return `hsl(${h % 360}, 75%, 45%)`;
  }

  async function pollAdsb(lat, lon, nm) {
    const r = await fetch(ADSB_URL(lat, lon, nm));
    if (!r.ok) throw new Error(`adsb HTTP ${r.status}`);
    const j = await r.json();
    return { now_ms: j.now || Date.now(), ac: j.ac || [] };
  }

  function passes(a) {
    // Strict numeric checks — airplanes.live sometimes returns alt_baro:"ground"
    // for on-ground aircraft, which sneaks through loose null comparisons.
    if (!Number.isFinite(a.lat) || !Number.isFinite(a.lon)) return false;
    if (!Number.isFinite(a.gs) || a.gs < 100) return false;
    if (!Number.isFinite(a.alt_baro) || a.alt_baro < 5000) return false;
    if (!Number.isFinite(a.track)) return false;
    if ((a.seen_pos ?? 0) > 30) return false;
    return true;
  }

  const api = {
    pollAdsb, passes, predict, ribbon, hexColor, minDist, sigmaPerp,
  };

  // Dual export — see the note in transit_math.js. The harness must assign
  // globalThis.TransitMath before requiring this file, because the destructure at
  // the top of the IIFE runs at load time.
  if (typeof module !== 'undefined' && typeof module.exports === 'object') module.exports = api;
  if (typeof window !== 'undefined') window.LiveADSB = api;
})();

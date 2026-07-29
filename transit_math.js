// Shared transit geometry. Consumed by planner.html as a browser global, and by the
// Node parity harness under tools/ as a CommonJS module (see the footer).
// In the browser, load this before any consumer script.

(function () {
  const FT_PER_M = 3.28084;

  // ---- sun/moon direction ----

  // SunCalc azimuth is measured from south, clockwise. Convert to "from north".
  function bodyDir(t, body, lat, lon) {
    const p = body === 'moon'
      ? SunCalc.getMoonPosition(t, lat, lon)
      : SunCalc.getPosition(t, lat, lon);
    let A = p.azimuth + Math.PI;
    A = ((A % (2 * Math.PI)) + 2 * Math.PI) % (2 * Math.PI);
    return { A, e: p.altitude };
  }

  // Ground shift (m, ENU) such that observer at (point + shift) sees the
  // aircraft in line with the body. dh = aircraft altitude − observer (m).
  function shift(dh_m, A, e) {
    const k = dh_m / Math.tan(e);
    return { dE: -k * Math.sin(A), dN: -k * Math.cos(A) };
  }

  function offsetLL(lonlat, dE, dN) {
    const dLat = dN / 111320;
    const dLon = dE / (111320 * Math.cos(lonlat[1] * Math.PI / 180));
    return [lonlat[0] + dLon, lonlat[1] + dLat];
  }

  function flToMeters(fl) { return fl * 100 / FT_PER_M; }

  // Haversine, returns metres.
  function haversine(latlng1, latlng2) {
    const R = 6371000;
    const lat1 = latlng1[0] * Math.PI / 180;
    const lat2 = latlng2[0] * Math.PI / 180;
    const dlat = (latlng2[0] - latlng1[0]) * Math.PI / 180;
    const dlon = (latlng2[1] - latlng1[1]) * Math.PI / 180;
    const a = Math.sin(dlat / 2) ** 2 + Math.cos(lat1) * Math.cos(lat2) * Math.sin(dlon / 2) ** 2;
    return 2 * R * Math.asin(Math.sqrt(a));
  }

  // Given an aircraft point (latA, lonA, altA m MSL), body direction (A, e),
  // and a fixed observer elevation, return [lon, lat] of the observer.
  function observerFor(latA, lonA, altA_m, A, e, zObs) {
    const { dE, dN } = shift(altA_m - zObs, A, e);
    return offsetLL([lonA, latA], dE, dN);
  }

  const api = {
    FT_PER_M,
    bodyDir, shift, offsetLL, flToMeters, haversine, observerFor,
  };

  // Dual export. planner.html loads this as a plain browser global; the Node parity
  // harness requires it. `bodyDir`'s bare `SunCalc` reference resolves off the
  // global scope in both environments, so the harness only has to assign
  // globalThis.SunCalc before calling in.
  if (typeof module !== 'undefined' && typeof module.exports === 'object') module.exports = api;
  if (typeof window !== 'undefined') window.TransitMath = api;
})();

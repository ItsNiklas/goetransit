package io.github.itsniklas.transit.core

/**
 * THE single source of truth for "is this aircraft currently a transit candidate".
 *
 * Returns the [MissResult] so callers can read miss and foot without recomputing, or
 * null when the aircraft is not a candidate. The sidebar list and every map overlay
 * must consume this one function — do not reimplement the predicate anywhere.
 *
 * Rejects when:
 *  - the displayed observer line has fewer than two points,
 *  - the closest approach to the user is not finite, or is beyond [reachM],
 *  - the miss cannot be computed or is not finite,
 *  - the pass is more than [PASS_GRACE_S] in the past.
 *
 * That last clause is why the plane survives its own transit: `dtRaw` goes negative
 * once the transit point is behind the aircraft, and the aircraft stays active for
 * another 20 s. Gating on time-to-transit instead makes planes vanish at T-0, which is
 * exactly when you are shooting.
 */
fun isActiveNow(
    displayedObservers: List<LatLon>,
    steps: List<RibbonStep>,
    dMin: Double,
    userPt: LatLon,
    reachM: Double,
    trackForVelocity: Double,
    trackRateForVelocity: Double,
    gsKt: Double,
    baroRateFpm: Double,
): MissResult? {
    if (displayedObservers.size < 2) return null
    if (!dMin.isFinite() || dMin > reachM) return null
    val m = computeMiss(
        displayedObservers, steps, userPt,
        trackForVelocity, trackRateForVelocity, gsKt, baroRateFpm,
    ) ?: return null
    if (!m.missRad.isFinite()) return null
    if (m.foot.dtRaw < -PASS_GRACE_S) return null
    return m
}

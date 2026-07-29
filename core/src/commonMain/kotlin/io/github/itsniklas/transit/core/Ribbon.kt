package io.github.itsniklas.transit.core

/** One sampled point along the prediction window. */
data class RibbonStep(
    val dtS: Double,
    /** Predicted aircraft position. */
    val acLat: Double,
    val acLon: Double,
    val altM: Double,
    /** Body azimuth (north-clockwise) and elevation, radians, AT THE OBSERVER. */
    val az: Double,
    val el: Double,
    /** Where you must stand. */
    val obs: LatLon,
    val sigmaM: Double,
)

/**
 * The transit ribbon.
 *
 * Holds only [steps]; the observer line and the predicted ground track are derived
 * views. In the original these were three parallel arrays kept in step by hand, and a
 * `continue` that skipped one but not the others would have silently misaligned them.
 * Here the alignment is structural.
 */
class Ribbon(
    val steps: List<RibbonStep>,
    /** True when no step survived the refined elevation gate. */
    val belowHorizonAll: Boolean,
) {
    /** The ground line of observer positions — this is what the photographer stands on. */
    val observers: List<LatLon> get() = steps.map { it.obs }

    /** The predicted ground track of the aircraft itself. */
    val track: List<LatLon> get() = steps.map { LatLon(it.acLat, it.acLon) }

    val size: Int get() = steps.size
    val isEmpty: Boolean get() = steps.isEmpty()
}

/** Elevation gate, radians (~1.15 deg). Strictly greater-than: e == 0.02 is rejected. */
private const val EL_GATE_RAD = 0.02

/**
 * Build the transit ribbon for one aircraft over [windowSec], sampled every [stepSec].
 *
 * The two-stage body evaluation is load-bearing (commit d817421): stage 1 evaluates
 * the body at the AIRCRAFT, but the observer stands several km away where the
 * elevation differs by ~0.06 deg / 7 km through Earth curvature. One fixed-point
 * refinement at the guessed observer removes ~21 m of ground bias and leaves a
 * residual of a few centimetres. Do not "simplify" it to a single pass.
 *
 * [belowHorizonAll] is driven off the SECOND gate only.
 */
fun buildRibbon(
    k: Kinematics,
    t0Ms: Double,
    body: Body,
    windowSec: Double,
    stepSec: Double,
    zObsM: Double,
): Ribbon {
    val steps = ArrayList<RibbonStep>()
    var aboveAny = false

    var dt = 0.0
    while (dt <= windowSec) {
        val step = stepFor(k, t0Ms, body, dt, zObsM) { aboveAny = true }
        if (step != null) steps.add(step)
        dt += stepSec
    }
    return Ribbon(steps, belowHorizonAll = !aboveAny)
}

private inline fun stepFor(
    k: Kinematics,
    t0Ms: Double,
    body: Body,
    dt: Double,
    zObsM: Double,
    onAboveHorizon: () -> Unit,
): RibbonStep? {
    val pred = predict(k, dt)
    if (!pred.lat.isFinite() || !pred.lon.isFinite() || !pred.altM.isFinite()) return null

    val t = t0Ms + dt * 1000.0

    // Stage 1: body at the aircraft.
    var dir = bodyDir(t, body, pred.lat, pred.lon)
    if (!dir.e.isFinite() || dir.e <= EL_GATE_RAD) return null

    var g = observerFor(pred.lat, pred.lon, pred.altM, dir.a, dir.e, zObsM)
    if (!g.isFinite) return null

    // Stage 2: re-evaluate at the guessed observer. This is the refinement.
    dir = bodyDir(t, body, g.lat, g.lon)
    if (!dir.e.isFinite() || dir.e <= EL_GATE_RAD) return null
    onAboveHorizon()

    g = observerFor(pred.lat, pred.lon, pred.altM, dir.a, dir.e, zObsM)
    if (!g.isFinite) return null

    val sigmaM = sigmaPerp(k, dt, dir.e)
    if (!sigmaM.isFinite()) return null

    return RibbonStep(
        dtS = dt,
        acLat = pred.lat,
        acLon = pred.lon,
        altM = pred.altM,
        az = dir.a,
        el = dir.e,
        obs = g,
        sigmaM = sigmaM,
    )
}

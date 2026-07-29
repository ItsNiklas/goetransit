package io.github.itsniklas.transit.core

/**
 * Confidence-band ring around the observer line: the upper edge followed by the lower
 * edge reversed, so it closes as a polygon.
 *
 * The vertex count is INDEPENDENT of the ribbon's. A non-finite edge pair skips one
 * index without shortening the ribbon, so the ring can be shorter than 2x the ribbon
 * and can legitimately be empty while the ribbon is fine. Anything that assumes
 * `band.size == 2 * ribbon.size` will desynchronise.
 *
 * Returns an empty list when there is nothing drawable (the caller must not build a
 * polygon from fewer than 4 vertices).
 */
fun bandPolygon(observers: List<LatLon>, steps: List<RibbonStep>): List<LatLon> {
    if (observers.size < 2) return emptyList()
    val upper = ArrayList<LatLon>(observers.size)
    val lower = ArrayList<LatLon>(observers.size)

    for (i in observers.indices) {
        val a = if (i == 0) observers[0] else observers[i - 1]
        val b = if (i == observers.size - 1) observers[i] else observers[i + 1]
        val p = Geo.unitPerp(a, b)
        val s = steps[i].sigmaM
        val up = LatLon(observers[i].lat + p.dLat * s, observers[i].lon + p.dLon * s)
        val lo = LatLon(observers[i].lat - p.dLat * s, observers[i].lon - p.dLon * s)
        if (!up.isFinite || !lo.isFinite) continue
        upper.add(up)
        lower.add(lo)
    }

    if (upper.size < 2) return emptyList()
    return upper + lower.asReversed()
}

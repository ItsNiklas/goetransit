package io.github.itsniklas.transit.android

import android.content.Context
import io.github.itsniklas.transit.core.LatLon
import io.github.itsniklas.transit.engine.UserPointStore

/**
 * The observer position is the only thing the original persisted, under the key
 * `goetransit-user-latlng`. Nothing else survived a reload — not the body choice, the
 * sliders, the selection or the map camera.
 */
class PrefsStore(context: Context) : UserPointStore {

    private val prefs = context.getSharedPreferences("transit", Context.MODE_PRIVATE)

    override fun load(): LatLon? {
        if (!prefs.contains(KEY_LAT) || !prefs.contains(KEY_LON)) return null
        val lat = prefs.getFloat(KEY_LAT, Float.NaN).toDouble()
        val lon = prefs.getFloat(KEY_LON, Float.NaN).toDouble()
        if (!lat.isFinite() || !lon.isFinite()) return null
        return LatLon(lat, lon)
    }

    override fun save(p: LatLon) = save(p, null)

    /** [elevationM] is kept so the last known height survives losing the GPS fix. */
    fun save(p: LatLon, elevationM: Double?) {
        prefs.edit()
            .putFloat(KEY_LAT, p.lat.toFloat())
            .putFloat(KEY_LON, p.lon.toFloat())
            .apply {
                if (elevationM != null && elevationM.isFinite()) {
                    putFloat(KEY_ELEV, elevationM.toFloat())
                }
            }
            .apply()
    }

    /** Last known observer height above sea level, if we ever had one. */
    fun loadElevation(): Double? =
        if (prefs.contains(KEY_ELEV)) prefs.getFloat(KEY_ELEV, 0f).toDouble() else null

    private companion object {
        const val KEY_LAT = "user_lat"
        const val KEY_LON = "user_lon"
        const val KEY_ELEV = "user_elev"
    }
}

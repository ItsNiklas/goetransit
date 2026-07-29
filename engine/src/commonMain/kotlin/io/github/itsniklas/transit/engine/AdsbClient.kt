package io.github.itsniklas.transit.engine

import io.github.itsniklas.transit.core.AdsbAircraft
import io.github.itsniklas.transit.core.AdsbResponse
import io.github.itsniklas.transit.core.adsbJson
import io.ktor.client.HttpClient
import io.ktor.client.request.get
import io.ktor.client.statement.bodyAsText
import io.ktor.http.isSuccess

/** One poll's worth of traffic. */
class AdsbSnapshot(
    /** Server sample epoch in milliseconds — the dead-reckoning origin. */
    val nowMs: Double,
    val aircraft: List<AdsbAircraft>,
)

/**
 * Where traffic comes from. Injected so the engine can be driven from a recorded
 * session with no network and no emulator.
 */
interface TrafficSource {
    suspend fun poll(lat: Double, lon: Double, radiusNm: Int): AdsbSnapshot

    /**
     * One aircraft by ICAO address, for refreshing the one you are locked onto between area
     * polls. Returns an empty snapshot once it drops off the feed.
     *
     * Default implementation for sources that cannot do this — a recorded session, say.
     */
    suspend fun pollHex(hex: String): AdsbSnapshot? = null
}

/**
 * api.airplanes.live is used rather than api.adsb.lol because it sends
 * `Access-Control-Allow-Origin: *`, which the web build needs. Same data.
 */
class AdsbClient(
    private val http: HttpClient,
    private val clock: () -> Double,
) : TrafficSource {
    override suspend fun poll(lat: Double, lon: Double, radiusNm: Int): AdsbSnapshot =
        fetch("https://api.airplanes.live/v2/point/${fixed4(lat)}/${fixed4(lon)}/$radiusNm")

    override suspend fun pollHex(hex: String): AdsbSnapshot =
        fetch("https://api.airplanes.live/v2/hex/$hex")

    private suspend fun fetch(url: String): AdsbSnapshot {
        val res = http.get(url)
        if (!res.status.isSuccess()) error("adsb HTTP ${res.status.value}")

        val parsed = adsbJson.decodeFromString(AdsbResponse.serializer(), res.bodyAsText())
        return AdsbSnapshot(
            nowMs = parsed.now ?: clock(),
            aircraft = parsed.ac,
        )
    }
}

/**
 * Four decimal places, matching the original's `toFixed(4)` in the request URL.
 * Locale-independent by construction — never use platform number formatting here.
 */
internal fun fixed4(v: Double): String {
    val scaled = kotlin.math.round(v * 10_000.0).toLong()
    val neg = scaled < 0
    val abs = if (neg) -scaled else scaled
    val whole = abs / 10_000
    val frac = abs % 10_000
    val fracStr = frac.toString().padStart(4, '0')
    return "${if (neg) "-" else ""}$whole.$fracStr"
}

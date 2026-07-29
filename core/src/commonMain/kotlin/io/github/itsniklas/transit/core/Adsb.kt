package io.github.itsniklas.transit.core

import kotlinx.serialization.KSerializer
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.descriptors.PrimitiveKind
import kotlinx.serialization.descriptors.PrimitiveSerialDescriptor
import kotlinx.serialization.descriptors.SerialDescriptor
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonDecoder
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.doubleOrNull

/**
 * `alt_baro` arrives either as a number of feet or as the STRING "ground".
 *
 * It decodes to NaN in the non-numeric case, deliberately — not 0.0. In JavaScript
 * `("ground" || 0)` evaluates to the truthy string, so `"ground" * 0.3048` is NaN,
 * which is exactly what the `Number.isFinite(alt_m)` guard inside the ribbon builder
 * catches. Mapping it to zero would make that guard permanently dead and quietly place
 * aircraft at sea level.
 */
internal object AltBaroSerializer : KSerializer<Double> {
    override val descriptor: SerialDescriptor =
        PrimitiveSerialDescriptor("AltBaro", PrimitiveKind.DOUBLE)

    override fun deserialize(decoder: Decoder): Double {
        val input = decoder as? JsonDecoder ?: return decoder.decodeDouble()
        val element = input.decodeJsonElement()
        val prim = element as? JsonPrimitive ?: return Double.NaN
        return if (prim.isString) Double.NaN else prim.doubleOrNull ?: Double.NaN
    }

    override fun serialize(encoder: Encoder, value: Double) {
        if (value.isFinite()) encoder.encodeDouble(value) else encoder.encodeString("ground")
    }
}

/**
 * One aircraft as api.airplanes.live reports it.
 *
 * Real records carry ~53 keys, so `ignoreUnknownKeys` is mandatory. Every numeric field
 * that the feed may omit defaults such that the filters below reject it: position,
 * speed and track default to NaN (so `isFinite` fails), while the rates default to 0
 * because that is what the original's `?? 0` produced.
 */
@Serializable
data class AdsbAircraft(
    val hex: String = "",
    val flight: String? = null,
    /** Registration; the callsign falls back to this. */
    val r: String? = null,
    val lat: Double = Double.NaN,
    val lon: Double = Double.NaN,
    @SerialName("alt_baro")
    @Serializable(with = AltBaroSerializer::class)
    val altBaroFt: Double = Double.NaN,
    /** Knots. */
    val gs: Double = Double.NaN,
    /** Degrees true. */
    val track: Double = Double.NaN,
    @SerialName("track_rate") val trackRate: Double = 0.0,
    @SerialName("baro_rate") val baroRate: Double = 0.0,
    @SerialName("seen_pos") val seenPos: Double = 0.0,
    /** ICAO type designator. */
    val t: String? = null,
    /** ADS-B emitter category, e.g. A1, A3, A7. */
    val category: String? = null,
) {
    /** `flight` is space-padded on essentially every record, so the trim is required. */
    val callsign: String
        get() = (flight?.takeIf { it.isNotBlank() } ?: r?.takeIf { it.isNotBlank() } ?: hex).trim()

    fun toKinematics(): Kinematics = Kinematics(
        lat = lat,
        lon = lon,
        altBaroFt = altBaroFt,
        gs = if (gs.isFinite()) gs else 0.0,
        track = if (track.isFinite()) track else 0.0,
        trackRate = trackRate,
        baroRate = baroRate,
        seenPos = seenPos,
    )

    /**
     * Coarse pre-filter: fast enough, high enough, and recent enough to be worth
     * predicting. The finiteness checks exist because `alt_baro` can be "ground".
     */
    fun passes(): Boolean =
        lat.isFinite() && lon.isFinite() &&
            gs.isFinite() && gs >= 100.0 &&
            altBaroFt.isFinite() && altBaroFt >= 5000.0 &&
            track.isFinite() &&
            seenPos <= 30.0
}

@Serializable
data class AdsbResponse(
    /** Server sample epoch, milliseconds. Fractional on readsb-derived feeds. */
    val now: Double? = null,
    val ac: List<AdsbAircraft> = emptyList(),
)

/** Lenient by necessity: the feed adds keys freely and the default would throw. */
val adsbJson: Json = Json {
    ignoreUnknownKeys = true
    isLenient = true
    coerceInputValues = true
}

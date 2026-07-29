package io.github.itsniklas.transit.engine

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/**
 * One aircraft you locked onto, remembered after the fact.
 *
 * The point is the aftermath: you get home with a card full of frames of a dot crossing the
 * sun and no idea what it was. The registration is what makes a photo identifiable, and it is
 * exactly the thing you cannot read off the picture.
 */
@Serializable
data class CaptureEntry(
    val hex: String,
    val callsign: String,
    /** Tail number. The whole reason this log exists. */
    val registration: String?,
    val typeCode: String?,
    val modelName: String?,
    /** When you locked on, epoch millis. */
    val lockedAtMs: Double,
    /**
     * Closest approach achieved while locked on, in body radii — smaller is a better shot.
     *
     * Null when the aircraft never had a transit from where you stood, which is the common
     * case for a lock made straight off the map. Nullable rather than NaN because JSON cannot
     * encode NaN and kotlinx.serialization throws rather than writing it, which took the app
     * down every time you locked onto an aircraft that was merely passing by.
     */
    val bestMissR: Double?,
    /** True if it actually crossed the disc at any point while you were locked on. */
    val crossedDisc: Boolean,
    /**
     * Both halves of a transit came together while you were watching: the geometry worked from
     * where you were standing, *and* the moment arrived.
     *
     * This is the entry worth going back to your card for. A pass that was on the disc but
     * still four minutes out only means you were in the right place; a pass whose time came
     * while you were two kilometres off the line only means you were late. Requiring both is
     * what makes the label mean "there is probably a frame of this".
     */
    val likelyCapture: Boolean = false,
    val flightLevel: String,
    /** Where you were standing, so you can find the spot again. */
    val observerLat: Double,
    val observerLon: Double,
)

/** Persistence for the capture log. Implemented per platform. */
interface CaptureStore {
    fun load(): List<CaptureEntry>
    fun save(entries: List<CaptureEntry>)
}

/**
 * Keeps the capture log, newest first, capped.
 *
 * While an aircraft stays locked the entry is updated in place rather than duplicated, and
 * [bestMissR] only ever improves — what matters afterwards is the best the pass got, not
 * whatever it happened to be when you last looked.
 */
class CaptureLog(private val store: CaptureStore, private val limit: Int = 60) {

    private val entries: MutableList<CaptureEntry> =
        store.load().sortedByDescending { it.lockedAtMs }.take(limit).toMutableList()

    val all: List<CaptureEntry> get() = entries

    /** Record or refine the entry for a locked aircraft. */
    fun record(entry: CaptureEntry) {
        val existing = entries.indexOfFirst { it.hex == entry.hex && it.lockedAtMs == entry.lockedAtMs }
        if (existing >= 0) {
            val prev = entries[existing]
            entries[existing] = entry.copy(
                // Keep the best the pass ever got, and keep it once it exists: a later poll
                // that no longer computes a miss must not erase what was already achieved.
                bestMissR = when {
                    prev.bestMissR == null -> entry.bestMissR
                    entry.bestMissR == null -> prev.bestMissR
                    else -> minOf(prev.bestMissR, entry.bestMissR)
                },
                crossedDisc = prev.crossedDisc || entry.crossedDisc,
                // Both are latched: they record that a thing happened at some point during the
                // lock, so a later poll where it is no longer true must not clear them.
                likelyCapture = prev.likelyCapture || entry.likelyCapture,
                // Registration and model often arrive a poll or two after the first sighting.
                registration = entry.registration ?: prev.registration,
                modelName = entry.modelName ?: prev.modelName,
            )
        } else {
            entries.add(0, entry)
            while (entries.size > limit) entries.removeAt(entries.size - 1)
        }
        store.save(entries)
    }

    fun clear() {
        entries.clear()
        store.save(entries)
    }

    companion object {
        val json: Json = Json { ignoreUnknownKeys = true }

        /**
         * How close to the transit instant still counts as "the moment arrived".
         *
         * Wider than it sounds like it should be, because this is only ever evaluated when a
         * poll happens to land. The locked aircraft is refreshed every two seconds, so a
         * five-second window either side gives two or three chances to notice; a tight window
         * would silently miss most real passes and the label would be worse than none.
         */
        const val NOW_WINDOW_S: Double = 5.0

        /** Did this sighting have both the geometry and the timing? */
        fun isLikelyCapture(onDisc: Boolean, secondsToTransit: Double?): Boolean =
            onDisc && secondsToTransit != null && secondsToTransit.isFinite() &&
                secondsToTransit > -NOW_WINDOW_S && secondsToTransit < NOW_WINDOW_S
    }
}

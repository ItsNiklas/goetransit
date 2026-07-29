package io.github.itsniklas.transit.android

import android.content.Context
import io.github.itsniklas.transit.engine.CaptureEntry
import io.github.itsniklas.transit.engine.CaptureLog
import io.github.itsniklas.transit.engine.CaptureStore
import kotlinx.serialization.builtins.ListSerializer

/**
 * The capture log, kept in preferences as one JSON blob.
 *
 * A few dozen entries is not a database problem, and keeping it in one value means the whole
 * log is written atomically — a half-written list would be worse than none.
 */
class PrefsCaptureStore(context: Context) : CaptureStore {

    private val prefs = context.getSharedPreferences("transit-captures", Context.MODE_PRIVATE)
    private val serializer = ListSerializer(CaptureEntry.serializer())

    override fun load(): List<CaptureEntry> {
        val raw = prefs.getString(KEY, null) ?: return emptyList()
        // A stored log that no longer parses is not worth crashing over; the entries are a
        // convenience, not data the user typed in.
        return runCatching { CaptureLog.json.decodeFromString(serializer, raw) }
            .getOrDefault(emptyList())
    }

    override fun save(entries: List<CaptureEntry>) {
        prefs.edit()
            .putString(KEY, CaptureLog.json.encodeToString(serializer, entries))
            .apply()
    }

    private companion object {
        const val KEY = "log"
    }
}

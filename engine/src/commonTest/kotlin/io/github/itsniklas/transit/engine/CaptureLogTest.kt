package io.github.itsniklas.transit.engine

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

private class MemoryStore : CaptureStore {
    var saved: List<CaptureEntry> = emptyList()
    override fun load(): List<CaptureEntry> = saved
    override fun save(entries: List<CaptureEntry>) {
        saved = entries.toList()
    }
}

private fun entry(
    hex: String = "abc123",
    lockedAtMs: Double = 1_000.0,
    bestMissR: Double? = null,
    crossedDisc: Boolean = false,
    likelyCapture: Boolean = false,
    registration: String? = null,
) = CaptureEntry(
    hex = hex,
    callsign = "TEST123",
    registration = registration,
    typeCode = "B738",
    modelName = "Boeing 737-800",
    lockedAtMs = lockedAtMs,
    bestMissR = bestMissR,
    crossedDisc = crossedDisc,
    likelyCapture = likelyCapture,
    flightLevel = "FL350",
    observerLat = 51.5,
    observerLon = 9.9,
)

class CaptureLogTest {

    /** Both halves of a transit, or it is not a capture. */
    @Test
    fun likelyCaptureNeedsGeometryAndTiming() {
        assertTrue(CaptureLog.isLikelyCapture(onDisc = true, secondsToTransit = 0.0))
        assertTrue(CaptureLog.isLikelyCapture(onDisc = true, secondsToTransit = -3.0))
        assertTrue(CaptureLog.isLikelyCapture(onDisc = true, secondsToTransit = 4.0))
        // Right place, wrong time — you were standing correctly four minutes early.
        assertTrue(!CaptureLog.isLikelyCapture(onDisc = true, secondsToTransit = 240.0))
        // Long past.
        assertTrue(!CaptureLog.isLikelyCapture(onDisc = true, secondsToTransit = -240.0))
        // Right time, wrong place.
        assertTrue(!CaptureLog.isLikelyCapture(onDisc = false, secondsToTransit = 0.0))
        // No transit at all.
        assertTrue(!CaptureLog.isLikelyCapture(onDisc = true, secondsToTransit = null))
        assertTrue(!CaptureLog.isLikelyCapture(onDisc = true, secondsToTransit = Double.NaN))
    }

    /**
     * The flags latch for the whole lock.
     *
     * Polls keep arriving after the pass, and by then the aircraft is neither on the disc nor
     * near its transit time — so a later poll must not erase what already happened.
     */
    @Test
    fun capturedFlagsSurviveLaterPolls() {
        val store = MemoryStore()
        val log = CaptureLog(store)
        log.record(entry(bestMissR = 4.0))
        log.record(entry(bestMissR = 0.4, crossedDisc = true, likelyCapture = true))
        log.record(entry(bestMissR = 9.0))

        assertEquals(1, log.all.size, "one lock should be one entry")
        val e = log.all.single()
        assertTrue(e.crossedDisc)
        assertTrue(e.likelyCapture)
        assertEquals(0.4, e.bestMissR)
    }

    /** A registration that arrives a poll or two late still gets recorded. */
    @Test
    fun registrationIsBackFilled() {
        val store = MemoryStore()
        val log = CaptureLog(store)
        log.record(entry(registration = null))
        log.record(entry(registration = "D-ABCD"))
        log.record(entry(registration = null))
        assertEquals("D-ABCD", log.all.single().registration)
    }

    /** Locking the same aircraft again later is a separate pass, not the same one. */
    @Test
    fun eachLockIsItsOwnEntry() {
        val store = MemoryStore()
        val log = CaptureLog(store)
        log.record(entry(lockedAtMs = 1_000.0, likelyCapture = true))
        log.record(entry(lockedAtMs = 500_000.0))
        assertEquals(2, log.all.size)
        assertTrue(log.all.any { it.likelyCapture })
        assertTrue(log.all.any { !it.likelyCapture })
    }

    @Test
    fun everythingIsPersistedAndReloads() {
        val store = MemoryStore()
        CaptureLog(store).record(entry(bestMissR = 0.2, crossedDisc = true, likelyCapture = true))
        val reloaded = CaptureLog(store).all.single()
        assertTrue(reloaded.likelyCapture)
        assertEquals(0.2, reloaded.bestMissR)
        // A null miss round-trips too — this is the field that used to be NaN and threw.
        val store2 = MemoryStore()
        CaptureLog(store2).record(entry(bestMissR = null))
        assertEquals(null, CaptureLog(store2).all.single().bestMissR)
    }
}

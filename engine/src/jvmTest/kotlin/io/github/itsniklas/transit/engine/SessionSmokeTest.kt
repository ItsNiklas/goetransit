package io.github.itsniklas.transit.engine

import io.github.itsniklas.transit.core.AdsbResponse
import io.github.itsniklas.transit.core.Body
import io.github.itsniklas.transit.core.LatLon
import io.github.itsniklas.transit.core.adsbJson
import java.io.File
import java.util.zip.GZIPInputStream
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.double
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlin.test.Test
import kotlin.test.assertTrue

/**
 * Drive the whole engine over the recorded session with no network and no emulator.
 *
 * This is the fast development loop: it catches wiring mistakes — a bad field mapping,
 * a broken filter, an empty sidebar — in about a second, instead of an install-and-look
 * round trip.
 */
class SessionSmokeTest {

    private fun sessionRecords(limit: Int): List<Pair<Double, AdsbResponse>> {
        val candidates = listOf(
            File("../tools/capture/session.jsonl.gz"),
            File("tools/capture/session.jsonl.gz"),
        )
        val f = candidates.firstOrNull { it.exists() }
        if (f == null) {
            println("capture not found; looked in ${candidates.map { it.absolutePath }}")
            return emptyList()
        }

        // Read line by line rather than readText(): a capture that is still recording
        // has a truncated gzip tail, and we want to keep everything decoded before it.
        val lines = ArrayList<String>()
        try {
            GZIPInputStream(f.inputStream()).bufferedReader().use { reader ->
                while (true) {
                    val line = reader.readLine() ?: break
                    lines.add(line)
                    if (lines.size >= limit * 2) break
                }
            }
        } catch (e: Exception) {
            println("capture tail truncated after ${lines.size} lines (${e::class.simpleName}) — using what decoded")
        }

        val out = ArrayList<Pair<Double, AdsbResponse>>()
        for (line in lines) {
            if (line.isBlank() || out.size >= limit) continue
            val obj = runCatching { Json.parseToJsonElement(line).jsonObject }.getOrNull() ?: continue
            val bodyEl = obj["body"] ?: continue
            val t = obj["t"]?.jsonPrimitive?.double ?: continue
            val parsed = runCatching {
                adsbJson.decodeFromJsonElement(AdsbResponse.serializer(), bodyEl as JsonObject)
            }.getOrNull() ?: continue
            out.add(t to parsed)
        }
        return out
    }

    @Test
    fun enginePollsRendersAndProducesRows() = runBlocking {
        val records = sessionRecords(20)
        if (records.isEmpty()) {
            println("no capture present — skipping (run tools/capture/record.js)")
            return@runBlocking
        }

        // The capture was recorded at night, so the sun sits below the horizon and every
        // ribbon step is (correctly) gated out. Replay the same real traffic against a
        // fixed midday epoch instead: the geometry is what we want to exercise, and this
        // keeps the test deterministic rather than dependent on when it runs.
        val middayUtc = 1_785_232_800_000.0 // 2026-07-28T10:00:00Z
        var cursor = 0
        var fakeNow = middayUtc

        val source = object : TrafficSource {
            override suspend fun poll(lat: Double, lon: Double, radiusNm: Int): AdsbSnapshot {
                val (_, body) = records[cursor.coerceAtMost(records.size - 1)]
                cursor++
                return AdsbSnapshot(fakeNow, body.ac)
            }
        }

        val engine = LiveEngine(client = source, clock = { fakeNow })
        // The observer sits well away from the query centre so the reach gate is
        // actually exercised rather than trivially satisfied.
        engine.setUserPoint(LatLon(51.5413, 9.9158))
        engine.updateConfig(Config(body = Body.SUN, reachM = 80_000.0, windowSec = 600.0))

        var sawAircraft = false
        var sawPass = false
        var maxRows = 0

        repeat(minOf(records.size, 12)) {
            engine.pollOnce()
            val snap = engine.render()
            if (snap.status.acTotal > 0) sawAircraft = true
            if (snap.status.nPass > 0) sawPass = true
            maxRows = maxOf(maxRows, snap.rows.size)
            fakeNow += Tuning.POLL_INTERVAL_MS
        }

        val last = engine.snapshot
        println(
            "funnel: ac=${last.status.acTotal} pass=${last.status.nPass} " +
                "reach=${last.status.nReach} active=${last.status.nActive} " +
                "| rows=${last.rows.size} maxRows=$maxRows " +
                "| body az=${"%.1f".format(last.status.bodyAzDeg)} el=${"%.1f".format(last.status.bodyElDeg)}",
        )
        for (r in last.rows.take(3)) {
            println(
                "  ${r.callsign.padEnd(9)} ${r.flightLevel.padEnd(6)} " +
                    "miss=${"%.3f".format(r.missDeg)}deg (${"%.2f".format(r.missR)}R) " +
                    "onDisc=${r.onDisc} slant=${"%.1f".format(r.slantKm)}km " +
                    "off=${"%.2f".format(r.offLineKm)}km cat=${r.cat}",
            )
        }

        assertTrue(sawAircraft, "engine ingested no aircraft at all")
        assertTrue(sawPass, "no aircraft survived passes() — check the field mapping")
        assertTrue(
            last.status.nReach > 0,
            "no aircraft was reachable at midday with an 80 km radius — the ribbon " +
                "builder or the reach gate is broken",
        )
        assertTrue(maxRows > 0, "the sidebar never produced a row")
        // Rows are sorted best-first by angular miss.
        val misses = last.rows.map { it.missDeg }
        assertTrue(misses == misses.sorted(), "candidate rows must be sorted by miss")
        assertTrue(last.rows.all { it.callsign.isNotBlank() }, "callsign must be trimmed, not blank")
        assertTrue(last.rows.count { it.isBest } <= 1, "at most one best row")
    }
}

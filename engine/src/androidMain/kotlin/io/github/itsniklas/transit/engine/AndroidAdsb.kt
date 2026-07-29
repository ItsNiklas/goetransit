package io.github.itsniklas.transit.engine

import io.ktor.client.HttpClient
import io.ktor.client.engine.okhttp.OkHttp
import io.ktor.client.plugins.HttpTimeout

/**
 * Build the Android traffic source.
 *
 * Returning [TrafficSource] rather than the client keeps Ktor out of the app module's
 * dependency graph entirely — the entry point only needs to know that traffic arrives
 * from somewhere.
 *
 * The timeout is a deliberate addition over the web original, which relied on the
 * browser's implicit one. Without it a hung request on bad signal stalls the poll loop
 * indefinitely, which in the field looks like the app freezing.
 */
fun createAdsbClient(clock: () -> Double): TrafficSource {
    val http = HttpClient(OkHttp) {
        install(HttpTimeout) {
            requestTimeoutMillis = Tuning.REQUEST_TIMEOUT_MS
            connectTimeoutMillis = Tuning.REQUEST_TIMEOUT_MS
        }
    }
    return AdsbClient(http, clock)
}

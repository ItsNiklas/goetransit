package io.github.itsniklas.transit.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class AircraftModelsTest {

    @Test
    fun spelledOutNamesForTheDesignatorsWeSeeMost() {
        assertEquals("Boeing 757-200", aircraftModelName("B752"))
        assertEquals("Airbus A320neo", aircraftModelName("A20N"))
        assertEquals("Airbus A321neo", aircraftModelName("A21N"))
        assertEquals("Airbus A220-300", aircraftModelName("BCS3"))
        assertEquals("Embraer E175 (long wing)", aircraftModelName("E75L"))
        assertEquals("Bombardier CRJ900", aircraftModelName("CRJ9"))
        assertEquals("De Havilland Canada Dash 8-400", aircraftModelName("DH8D"))
        assertEquals("ATR 72-600", aircraftModelName("AT76"))
        assertEquals("Cessna 172 Skyhawk", aircraftModelName("C172"))
        assertEquals("Airbus H135", aircraftModelName("EC35"))
        assertEquals("Gulfstream V", aircraftModelName("GLF5"))
        assertEquals("Boeing 777-300ER", aircraftModelName("B77W"))
        assertEquals("Airbus A380-800", aircraftModelName("A388"))
    }

    @Test
    fun inputIsTrimmedAndCaseInsensitive() {
        assertEquals("Airbus A320neo", aircraftModelName("a20n"))
        assertEquals("Airbus A320neo", aircraftModelName(" A20n "))
        assertEquals("Boeing 737 MAX 8", aircraftModelOrType("b38m"))
        assertEquals("Airbus", aircraftManufacturer("bcs1"))
    }

    /** A designator the table has not caught up with is still worth showing to the user. */
    @Test
    fun unknownDesignatorsFallBackToTheRawCode() {
        assertNull(aircraftModelName("ZZZZ"))
        assertNull(aircraftManufacturer("ZZZZ"))
        assertEquals("ZZZZ", aircraftModelOrType("zzzz"))
        assertEquals("X9", aircraftModelOrType(" x9 "))
    }

    @Test
    fun missingTypeIsAPlaceholderNotAnError() {
        assertEquals("Unknown aircraft", aircraftModelOrType(null))
        assertEquals("Unknown aircraft", aircraftModelOrType(""))
        assertEquals("Unknown aircraft", aircraftModelOrType("   "))
        assertNull(aircraftModelName(null))
        assertNull(aircraftModelName(""))
        assertNull(aircraftManufacturer(null))
    }

    @Test
    fun manufacturerIsThePrefixOfTheFullName() {
        assertEquals("De Havilland Canada", aircraftManufacturer("DH8D"))
        assertEquals("Boeing", aircraftManufacturer("B77W"))
        assertEquals("Leonardo", aircraftManufacturer("A139"))
    }

    /**
     * Keys cannot collide (the map would just keep the last one), so instead: the table is
     * big enough to be useful, every key is a plausible ICAO designator, and every row
     * yields a non-blank name whose manufacturer half is recoverable.
     */
    @Test
    fun tableIsWellFormed() {
        val codes = knownAircraftTypes
        assertTrue(codes.size >= 250, "table shrank to ${codes.size} entries")

        for (code in codes) {
            assertEquals(code.trim().uppercase(), code, "key must be trimmed upper-case: $code")
            assertTrue(code.length in 2..4, "not an ICAO designator: $code")

            val name = aircraftModelName(code)
            assertNotNull(name, "no name for $code")
            assertTrue(name.isNotBlank(), "blank name for $code")

            val maker = aircraftManufacturer(code)
            assertNotNull(maker, "no manufacturer for $code")
            assertTrue(maker.isNotBlank(), "blank manufacturer for $code")
            assertTrue(name.startsWith(maker), "$name does not start with $maker")
            assertTrue(name.length > maker.length + 1, "$code has no model part")
        }
    }
}

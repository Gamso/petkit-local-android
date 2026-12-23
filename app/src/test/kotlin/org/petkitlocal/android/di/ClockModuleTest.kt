package org.petkitlocal.android.di

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.util.TimeZone
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class ClockModuleTest {
    private val before = TimeZone.getDefault()

    @AfterEach
    fun putTheZoneBack() = TimeZone.setDefault(before)

    @Test
    fun `a clock kept since the app started follows the phone to its new time zone`() {
        TimeZone.setDefault(TimeZone.getTimeZone("Etc/GMT+12"))
        val kept = ClockModule.clock()
        assertEquals(ZoneId.of("Etc/GMT+12"), kept.zone)

        // 26 hours apart: whatever the time, the two are never on the same day.
        TimeZone.setDefault(TimeZone.getTimeZone("Pacific/Kiritimati"))

        assertEquals(ZoneId.of("Pacific/Kiritimati"), kept.zone)
        val now = Instant.now()
        assertEquals(LocalDate.ofInstant(now, ZoneId.of("Pacific/Kiritimati")), LocalDate.now(kept))
    }

    @Test
    fun `a clock asked for another zone stays in it`() {
        val paris = ClockModule.clock().withZone(ZoneId.of("Europe/Paris"))

        assertEquals(ZoneId.of("Europe/Paris"), paris.zone)
    }
}

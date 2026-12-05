package org.petkitlocal.feature.device.settings

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class TimezoneSettingTest {
    @Test
    fun `an offset reads in hours, with minutes only when it has some`() {
        assertEquals("UTC+0", offsetText(0.0))
        assertEquals("UTC+1", offsetText(1.0))
        assertEquals("UTC+5:45", offsetText(5.75))
        assertEquals("UTC−3:30", offsetText(-3.5))
        assertEquals("UTC−12", offsetText(-12.0))
        assertEquals("UTC+14", offsetText(14.0))
    }
}

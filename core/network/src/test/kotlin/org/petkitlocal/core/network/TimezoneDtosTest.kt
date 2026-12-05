package org.petkitlocal.core.network

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import org.petkitlocal.core.network.dto.TimezoneWriteRequestDto

class TimezoneDtosTest {
    @Test
    fun `automatic is sent as an explicit null, which explicitNulls false would drop`() {
        assertEquals(
            """{"override":null}""",
            PetkitJson.encodeToString(TimezoneWriteRequestDto.serializer(), TimezoneWriteRequestDto(null)),
        )
    }

    @Test
    fun `a fixed offset is sent as a number, and read back`() {
        val text = PetkitJson.encodeToString(TimezoneWriteRequestDto.serializer(), TimezoneWriteRequestDto(5.75))
        assertEquals("""{"override":5.75}""", text)
        assertEquals(
            TimezoneWriteRequestDto(5.75),
            PetkitJson.decodeFromString(TimezoneWriteRequestDto.serializer(), text),
        )
    }
}

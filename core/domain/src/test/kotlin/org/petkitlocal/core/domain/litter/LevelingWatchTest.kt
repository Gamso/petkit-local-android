package org.petkitlocal.core.domain.litter

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import org.petkitlocal.core.domain.devicepage.PageFixtures.at
import org.petkitlocal.core.domain.devicepage.PageFixtures.device
import org.petkitlocal.core.domain.devicepage.PageFixtures.sensor
import org.petkitlocal.core.domain.litter.LevelingWatch.State
import org.petkitlocal.core.domain.model.CycleResult
import org.petkitlocal.core.domain.model.Device
import org.petkitlocal.core.domain.model.DeviceFamily
import org.petkitlocal.core.domain.model.LitterCycleEnd
import org.petkitlocal.core.domain.model.LitterMode

class LevelingWatchTest {
    private val before = at(9, 0)
    private val box = device(1002, DeviceFamily.LitterBox)

    private fun ended(result: CycleResult, mode: String = LitterMode.LEVELING, hour: Int = 10) =
        box.copy(lastCycle = LitterCycleEnd(mode, result, null, at(hour, 0), null))

    private fun next(state: State, device: Device) = LevelingWatch.next(state, device, before.toEpochMilli())

    @Test
    fun `only a leveling ended since it was asked counts`() {
        assertEquals(State.Asked, next(State.Asked, ended(CycleResult.Completed, hour = 9)))
        assertEquals(State.Asked, next(State.Asked, ended(CycleResult.Completed, LitterMode.CLEANING)))
        assertEquals(State.Done, next(State.Asked, ended(CycleResult.Completed)))
        assertEquals(State.Stopped, next(State.Asked, ended(CycleResult.Canceled)))
        assertEquals(State.Stopped, next(State.Running, ended(CycleResult.Failed)))
    }

    @Test
    fun `an older server only says the box is leveling, then no longer`() {
        val leveling = device(1002, DeviceFamily.LitterBox, sensor("device_status", 9.0, display = "leveling"))
        assertEquals(State.Running, next(State.Asked, leveling))
        assertEquals(State.Asked, next(State.Asked, box))
        assertEquals(State.Done, next(State.Running, box))
        assertEquals(State.Done, next(State.Done, leveling), "another one is not this one")
    }
}

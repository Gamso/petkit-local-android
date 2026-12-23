package org.petkitlocal.core.domain.litter

import java.time.Duration
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.petkitlocal.core.domain.DomainError
import org.petkitlocal.core.domain.Outcome
import org.petkitlocal.core.domain.device.RunDeviceActionUseCase
import org.petkitlocal.core.domain.devicepage.PageFixtures.action
import org.petkitlocal.core.domain.devicepage.PageFixtures.at
import org.petkitlocal.core.domain.devicepage.PageFixtures.device
import org.petkitlocal.core.domain.model.CyclePhase
import org.petkitlocal.core.domain.model.Device
import org.petkitlocal.core.domain.model.DeviceFamily
import org.petkitlocal.core.domain.model.EntityValue
import org.petkitlocal.core.domain.model.LitterCycle
import org.petkitlocal.core.domain.model.LitterMode
import org.petkitlocal.core.domain.repository.CommandDelivery
import org.petkitlocal.core.domain.repository.DeviceCommandRepository
import org.petkitlocal.core.domain.repository.DeviceRepository

/** The reminder of a box left in maintenance, and its way out (issue #155). */
@OptIn(ExperimentalCoroutinesApi::class) // currentTime
class MaintenanceRemindersTest {
    private val start = at(10, 0)
    private val clock = MovingClock(start)
    private val box = device(1002, DeviceFamily.LitterBox, actions = listOf(action("maintenance_stop")), type = "t4")
    private val on = box.copy(cycle = LitterCycle(LitterMode.MAINTENANCE, startedAt = start))
    private val halfPast = start + Duration.ofMinutes(30)

    private val cache = InMemoryDevices(on)
    private var server: Outcome<Device> = Outcome.Success(on)
    private val devices = object : DeviceRepository by cache {
        override suspend fun refresh(): Outcome<Unit> = when (val answer = server) {
            is Outcome.Success -> Outcome.Success(cache.report(answer.value))
            is Outcome.Failure -> answer
        }
    }
    private val care = InMemoryLitterCare()
    private val requests = MaintenanceRequests(clock)
    private val plan = PlanMaintenanceReminderUseCase(devices, care, requests, clock)
    private val take = TakeMaintenanceRemindersUseCase(devices, care, clock)

    private suspend fun next() = plan().first()

    @Test
    fun `the reminder is planned from the maintenance's start, once, and dropped when it ends`() = runTest {
        assertEquals(MaintenanceReminderPlan(halfPast), next())

        clock += Duration.ofMinutes(31)
        assertEquals(listOf(MaintenanceReminder(on, start, checked = true)), take())
        assertEquals(MaintenanceReminderPlan(), next())
        assertEquals(emptyList<MaintenanceReminder>(), take())

        cache.report(box)
        assertEquals(MaintenanceReminderPlan(over = setOf(1002L)), next())
    }

    @Test
    fun `a request counts from when it was made, as the app may be closed before the box confirms`() = runTest {
        cache.report(box)
        requests.asked(1002, enter = true)
        assertEquals(halfPast, next().next)
        requests.asked(1002, enter = false)
        assertEquals(null, next().next)
    }

    @Test
    fun `nothing is said of a box that left meanwhile, and an unreachable server is owned up to`() = runTest {
        clock += Duration.ofMinutes(31)
        server = Outcome.Failure(DomainError.Network("timeout"))
        assertEquals(listOf(MaintenanceReminder(on, start, checked = false)), take())

        care.state.value = emptyMap()
        server = Outcome.Success(box)
        assertEquals(emptyList<MaintenanceReminder>(), take())
    }

    @Test
    fun `an alarm that rings much too early says nothing`() = runTest {
        clock += Duration.ofMinutes(20)
        assertEquals(emptyList<MaintenanceReminder>(), take())
        assertEquals(halfPast, next().next)
    }

    @Test
    fun `exiting from the reminder asks the server whether the box is on its way`() = runTest {
        val commands = object : DeviceCommandRepository {
            var result: Outcome<CommandDelivery> = Outcome.Success(CommandDelivery.Queued)

            override suspend fun runAction(deviceId: Long, key: String, confirm: Boolean) = result

            override suspend fun setEntity(deviceId: Long, key: String, value: EntityValue) = result
        }
        val exit = ExitMaintenanceUseCase(devices, RunDeviceActionUseCase(commands, followNothing(devices, clock)))

        assertEquals(MaintenanceExitResult.Unconfirmed, exit(1002))
        assertTrue(currentTime >= 10_000, "asked after the box had time to take it")
        server = Outcome.Success(on.copy(cycle = on.cycle?.copy(phase = CyclePhase.Resetting)))
        assertEquals(MaintenanceExitResult.Confirmed, exit(1002))

        commands.result = Outcome.Failure(DomainError.Network("timeout"))
        assertTrue(exit(1002) is MaintenanceExitResult.NotSent)
        assertEquals(MaintenanceExitResult.NotSent(null), exit(9))
    }
}

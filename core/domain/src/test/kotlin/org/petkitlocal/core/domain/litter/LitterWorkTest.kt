package org.petkitlocal.core.domain.litter

import java.time.Duration
import java.time.Instant
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test
import org.petkitlocal.core.domain.devicepage.PageFixtures.action
import org.petkitlocal.core.domain.devicepage.PageFixtures.at
import org.petkitlocal.core.domain.devicepage.PageFixtures.binary
import org.petkitlocal.core.domain.devicepage.PageFixtures.device
import org.petkitlocal.core.domain.devicepage.PageFixtures.sensor
import org.petkitlocal.core.domain.model.CyclePhase
import org.petkitlocal.core.domain.model.CycleResult
import org.petkitlocal.core.domain.model.Device
import org.petkitlocal.core.domain.model.DeviceFamily
import org.petkitlocal.core.domain.model.LitterCycle
import org.petkitlocal.core.domain.model.LitterCycleEnd
import org.petkitlocal.core.domain.model.LitterMode
import org.petkitlocal.core.domain.repository.DumpRun
import org.petkitlocal.core.domain.repository.LitterCare

/** What the box reports and what the phone remembers, together (issue #155). */
@OptIn(ExperimentalCoroutinesApi::class) // advanceTimeBy, runCurrent
class LitterWorkTest {
    private val now = at(10, 0)
    private val clock = MovingClock(now)
    private val puraMax = device(
        BOX,
        DeviceFamily.LitterBox,
        sensor("device_status", -1.0, display = "idle"),
        binary("waste_bin", false),
        actions = listOf(action("dump_litter", destructive = true), action("maintenance_start", destructive = true)),
        type = "t4",
    ).copy(generation = 2)
    private val devices = InMemoryDevices(puraMax)
    private val care = InMemoryLitterCare()
    private val requests = MaintenanceRequests(clock)
    private val follow = FollowLitterActionUseCase(devices, care, requests, clock)

    private fun dumping(start: Instant? = now, phase: CyclePhase = CyclePhase.Active, typical: Duration? = null) =
        puraMax.copy(cycle = LitterCycle(LitterMode.DUMPING, phase, startedAt = start, typicalDuration = typical))

    private fun ended(result: CycleResult, endedAt: Instant = now, mode: String = LitterMode.DUMPING) =
        LitterCycleEnd(mode, result, null, endedAt, Duration.ofSeconds(337))

    private fun Device.status(label: String) = copy(entities = listOf(sensor("device_status", 1.0, display = label)))

    // --- time -------------------------------------------------------------------------------------

    @Test
    fun `the time left is an estimate from the last cycle, and stops once it is past`() {
        val cycle = dumping(typical = Duration.ofSeconds(337)).cycle!!

        val underWay = LitterCycleRules.timing(cycle, now.plusSeconds(100))
        assertEquals(Duration.ofSeconds(100), underWay.elapsed)
        assertEquals(Duration.ofSeconds(237), underWay.left)
        assertEquals(100f / 337f, underWay.fraction!!, 0.001f)

        assertEquals(
            CycleTiming(Duration.ofSeconds(340)),
            LitterCycleRules.timing(cycle, now.plusSeconds(340)),
            "past the estimate, only the time it has run",
        )
        assertEquals(
            CycleTiming(Duration.ofSeconds(100)),
            LitterCycleRules.timing(cycle.copy(phase = CyclePhase.Paused), now.plusSeconds(100)),
            "paused, nothing is getting closer",
        )
    }

    @Test
    fun `without a usual length or a start there is less to say, and never a negative time`() {
        assertEquals(
            CycleTiming(Duration.ofSeconds(30)),
            LitterCycleRules.timing(dumping().cycle!!, now.plusSeconds(30)),
        )
        assertEquals(
            CycleTiming(null),
            LitterCycleRules.timing(dumping(start = null, typical = Duration.ofSeconds(337)).cycle!!, now),
        )
        // The server's clock is ahead of the phone's.
        assertEquals(Duration.ZERO, LitterCycleRules.timing(dumping().cycle!!, now.minusSeconds(90)).elapsed)
    }

    @Test
    fun `cleaning, emptying and leveling are followed, maintenance is not`() {
        fun followed(mode: String) = LitterCycleRules.followed(puraMax.copy(cycle = LitterCycle(mode)))?.mode
        assertEquals(LitterMode.CLEANING, followed(LitterMode.CLEANING))
        assertEquals(LitterMode.LEVELING, followed(LitterMode.LEVELING))
        assertNull(followed(LitterMode.MAINTENANCE))
        assertNull(followed("odor removal"))
        assertNull(LitterCycleRules.followed(puraMax.status("dumping")), "an older server sends no cycle")
    }

    // --- emptying ---------------------------------------------------------------------------------

    @Test
    fun `only the models whose manual was read have a procedure`() {
        fun of(type: String, generation: Int?) =
            DumpProcedures.of(puraMax.copy(type = type, generation = generation))?.clicks
        assertEquals(true, of("t4", 1))
        assertEquals(true, of("t4", null))
        assertEquals(false, of("t4", 2))
        assertNull(of("t4", 3))
        assertEquals(true, of("T5", null))
        listOf("t3", "t6", "t7").forEach { assertNull(of(it, null), it) }
        assertNull(DumpProcedures.of(puraMax.copy(actions = emptyList())), "nothing to press")
    }

    @Test
    fun `an emptying goes from asked to running to over, on the box's word only`() {
        val before = puraMax.copy(lastCycle = ended(CycleResult.Completed, now.minusSeconds(4000)))
        val run = DumpRun(askedAt = now, previousEnd = before.lastCycle!!.endedAt)

        assertEquals(DumpStage.Asked(unconfirmed = false), DumpRules.stage(before, run, now.plusSeconds(5)))
        assertEquals(DumpStage.Asked(unconfirmed = true), DumpRules.stage(before, run, now.plusSeconds(60)))
        // The server knows how cycles end: this one never started, however long ago it was asked.
        assertEquals(DumpStage.Asked(unconfirmed = true), DumpRules.stage(before, run, now.plusSeconds(6000)))

        val running = dumping()
        assertEquals(DumpStage.Running(running.cycle), DumpRules.stage(running, run, now.plusSeconds(20)))

        val over = puraMax.copy(lastCycle = ended(CycleResult.Completed))
        assertEquals(
            DumpStage.Ended(DumpOutcome.Emptied, Duration.ofSeconds(337)),
            DumpRules.stage(over, run, now.plusSeconds(340)),
        )
    }

    @Test
    fun `a full bin is said whether the box stopped on its way or had just completed`() {
        val run = DumpRun(askedAt = now)
        val full = listOf(binary("waste_bin", true))
        fun outcome(result: CycleResult, binFull: Boolean): DumpOutcome {
            val box = puraMax.copy(lastCycle = ended(result), entities = if (binFull) full else emptyList())
            return (DumpRules.stage(box, run, now) as DumpStage.Ended).outcome
        }
        assertEquals(DumpOutcome.BinFull, outcome(CycleResult.Failed, binFull = true))
        assertEquals(DumpOutcome.BinFull, outcome(CycleResult.Completed, binFull = true))
        assertEquals(DumpOutcome.Emptied, outcome(CycleResult.Completed, binFull = false))
        assertEquals(DumpOutcome.Stopped, outcome(CycleResult.Failed, binFull = false))
        assertEquals(DumpOutcome.Stopped, outcome(CycleResult.Canceled, binFull = false))
        assertEquals(DumpOutcome.Unknown, outcome(CycleResult.Unknown, binFull = false))
    }

    @Test
    fun `an older server is judged by the box having been seen emptying`() {
        val emptying = puraMax.status("dumping")
        assertEquals(DumpStage.Running(null), DumpRules.stage(emptying, DumpRun(now), now))
        val over = DumpStage.Ended(DumpOutcome.Unknown, null)
        assertEquals(over, DumpRules.stage(puraMax, DumpRun(now, seen = true), now.plusSeconds(1)))
        // Never seen: the app was closed. After a while it can only be over.
        assertEquals(DumpStage.Asked(true), DumpRules.stage(puraMax, DumpRun(now), now.plusSeconds(120)))
        assertEquals(over, DumpRules.stage(puraMax, DumpRun(now), now.plusSeconds(601)))
    }

    @Test
    fun `an emptying is remembered when sent, and until the remover is off`() = runTest {
        follow(BOX, "dump_litter")
        assertEquals(DumpRun(now, null), care.observe(BOX).first().dump)

        val finish = FinishDumpUseCase(care)
        finish(BOX, DumpStage.Ended(DumpOutcome.Stopped, null))
        assertEquals(LitterCare(dumpStepsKnown = false), care.observe(BOX).first())

        follow(BOX, "dump_litter")
        finish(BOX, DumpStage.Ended(DumpOutcome.BinFull, null))
        assertEquals(LitterCare(dumpStepsKnown = true), care.observe(BOX).first())
        // Known once, known for good, even after one that did not start.
        finish(BOX, DumpStage.Asked(unconfirmed = true))
        assertEquals(true, care.observe(BOX).first().dumpStepsKnown)
    }

    @Test
    fun `a model without verified steps has nothing to remember`() = runTest {
        devices.report(puraMax.copy(type = "t6"))
        follow(BOX, "dump_litter")
        assertNull(care.observe(BOX).first().dump)
    }

    @Test
    fun `an emptying asked from elsewhere needs the remover off too`() = runTest {
        val end = now.minusSeconds(4000)
        devices.report(puraMax.copy(lastCycle = ended(CycleResult.Completed, end)))
        backgroundScope.launch { TrackDumpUseCase(devices, care, clock)(BOX) }
        runCurrent()
        assertNull(care.observe(BOX).first().dump)

        devices.report(dumping().copy(lastCycle = ended(CycleResult.Completed, end)))
        runCurrent()
        assertEquals(DumpRun(now, end, seen = true), care.observe(BOX).first().dump)
    }

    // --- maintenance ------------------------------------------------------------------------------

    private fun maintenance(phase: CyclePhase = CyclePhase.Active, since: Instant? = now) =
        puraMax.copy(cycle = LitterCycle(LitterMode.MAINTENANCE, phase, startedAt = since))

    private suspend fun observed() = observeMaintenance().first()

    private fun observeMaintenance() = ObserveMaintenanceUseCase(requests)(devices.observeDevices()).map { it[BOX] }

    @Test
    fun `entering is only asked until the box confirms it`() = runTest {
        assertNull(observed())
        follow(BOX, "maintenance_start")
        assertEquals(Maintenance(MaintenanceStage.EnterAsked), observed())
        assertEquals(false, observed()!!.isOn)

        devices.report(maintenance())
        assertEquals(Maintenance(MaintenanceStage.On, now), observed())

        // Left from the box's own buttons: the request that brought it there is not pending again.
        devices.report(puraMax)
        assertNull(observed())
    }

    @Test
    fun `leaving is only asked until the drum goes back, then until the box is done`() = runTest {
        devices.report(maintenance())
        follow(BOX, "maintenance_stop")
        assertEquals(Maintenance(MaintenanceStage.ExitAsked, now), observed())

        devices.report(maintenance(CyclePhase.Resetting))
        assertEquals(Maintenance(MaintenanceStage.Leaving, now), observed())
        devices.report(puraMax)
        assertNull(observed())
    }

    @Test
    fun `a request the box does not confirm says so after a while, until it is given up`() = runTest {
        devices.report(maintenance())
        follow(BOX, "maintenance_stop")
        val seen = collect()
        runCurrent()
        assertEquals(MaintenanceStage.ExitAsked, seen.last()?.stage)
        advanceTimeBy(MaintenanceRules.CONFIRM_TIMEOUT.toMillis() + 1)
        assertEquals(Maintenance(MaintenanceStage.ExitUnconfirmed, now), seen.last())
        assertEquals(true, seen.last()!!.isOn)

        ForgetMaintenanceRequestUseCase(requests)(BOX)
        runCurrent()
        assertEquals(MaintenanceStage.On, seen.last()?.stage)
    }

    private fun TestScope.collect() = mutableListOf<Maintenance?>().also { seen ->
        backgroundScope.launch { observeMaintenance().collect { seen += it } }
    }

    @Test
    fun `an older server's status alone says maintenance, without a duration`() {
        assertEquals(
            Maintenance(MaintenanceStage.On, since = null),
            MaintenanceRules.reported(puraMax.status("maintenance")),
        )
        assertNull(MaintenanceRules.reported(puraMax.status("resetting")))
    }

    @Test
    fun `the reminder is due once per maintenance, thirty minutes after it started`() {
        val none = LitterCare()
        fun dueIn(device: Device, care: LitterCare = none, minutes: Long) =
            MaintenanceReminders.dueIn(device, care, now + Duration.ofMinutes(minutes))

        assertEquals(Duration.ofMinutes(20), dueIn(maintenance(), minutes = 10))
        assertEquals(Duration.ZERO, dueIn(maintenance(), minutes = 45))
        assertNull(dueIn(maintenance(), LitterCare(remindedMaintenance = now), minutes = 45))
        assertNull(dueIn(maintenance(since = null), minutes = 45), "nothing to count from")
        assertNull(dueIn(maintenance(CyclePhase.Resetting), minutes = 45), "on its way out")
        assertNull(dueIn(puraMax, minutes = 45))
    }

    // --- together ---------------------------------------------------------------------------------

    @Test
    fun `the work follows the clock while something counts`() = runTest {
        devices.report(dumping(typical = Duration.ofSeconds(337)))
        val observe = ObserveLitterWorkUseCase(
            devices,
            ObserveLitterCareUseCase(care),
            ObserveMaintenanceUseCase(requests),
            clock,
        )
        val seen = mutableListOf<LitterWork?>()
        backgroundScope.launch { observe(BOX).collect { seen += it } }
        runCurrent()
        assertEquals(Duration.ZERO, seen.last()?.timing?.elapsed)

        repeat(2) {
            clock += Duration.ofSeconds(1)
            advanceTimeBy(1_001)
        }
        assertEquals(listOf(0L, 1L, 2L), seen.map { it?.timing?.elapsed?.seconds })

        // Idle, nothing counts: no more emission.
        devices.report(puraMax)
        runCurrent()
        val count = seen.size
        clock += Duration.ofMinutes(5)
        advanceTimeBy(300_000)
        assertEquals(count, seen.size)

        devices.state.value = emptyList()
        runCurrent()
        assertNull(seen.last())
    }

    @Test
    fun `dumping opens the guide until its steps are known, and while one is under way`() {
        fun work(device: Device = puraMax, care: LitterCare = LitterCare()) =
            LitterWork.of(device, care, maintenance = null, now = now)
        assertEquals(true, work().opensDumpGuide("dump_litter"))
        assertEquals(false, work().opensDumpGuide("maintenance_start"))
        assertEquals(false, work(care = LitterCare(dumpStepsKnown = true)).opensDumpGuide("dump_litter"))
        assertEquals(true, work(care = LitterCare(true, DumpRun(now))).opensDumpGuide("dump_litter"))
        assertEquals(false, work(puraMax.copy(type = "t6")).opensDumpGuide("dump_litter"))
    }

    @Test
    fun `adding litter is guided only where the box has every button it takes`() {
        fun can(vararg keys: String) = LitterWork(puraMax.copy(actions = keys.map { action(it) })).canGuideAddingLitter
        assertEquals(true, can("maintenance_start", "maintenance_stop", "level_litter", "pause"))
        assertEquals(false, can("maintenance_start", "maintenance_stop"))
    }

    private companion object {
        const val BOX = 1002L
    }
}

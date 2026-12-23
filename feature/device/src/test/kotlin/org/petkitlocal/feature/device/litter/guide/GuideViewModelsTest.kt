package org.petkitlocal.feature.device.litter.guide

import androidx.lifecycle.SavedStateHandle
import java.time.Duration
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.RegisterExtension
import org.petkitlocal.core.domain.DomainError
import org.petkitlocal.core.domain.Outcome
import org.petkitlocal.core.domain.device.ObserveLiveUpdatesUseCase
import org.petkitlocal.core.domain.device.SetEntityValueUseCase
import org.petkitlocal.core.domain.litter.MaintenanceRequests
import org.petkitlocal.core.domain.litter.MaintenanceStage
import org.petkitlocal.core.domain.model.CycleResult
import org.petkitlocal.core.domain.model.Device
import org.petkitlocal.core.domain.model.LitterCycle
import org.petkitlocal.core.domain.model.LitterCycleEnd
import org.petkitlocal.core.domain.model.LitterMode
import org.petkitlocal.core.domain.repository.CommandDelivery
import org.petkitlocal.core.domain.repository.LitterCare
import org.petkitlocal.core.testing.FakeDeviceCommandRepository
import org.petkitlocal.core.testing.FakeDeviceRepository
import org.petkitlocal.core.testing.FakeLitterCareRepository
import org.petkitlocal.core.testing.FakeLiveUpdatesRepository
import org.petkitlocal.core.testing.Household
import org.petkitlocal.core.testing.MainDispatcherExtension
import org.petkitlocal.core.testing.litterWorkUseCases
import org.petkitlocal.core.testing.runDeviceAction
import org.petkitlocal.feature.device.DEVICE_ID_KEY
import org.petkitlocal.feature.device.common.CommandResult
import org.petkitlocal.feature.device.litter.LitterFixtures

/** The two guides, moved on by the user where only they know, and by the box everywhere else. */
@OptIn(ExperimentalCoroutinesApi::class)
class GuideViewModelsTest {
    @JvmField
    @RegisterExtension
    val main = MainDispatcherExtension(StandardTestDispatcher())

    private val devices = FakeDeviceRepository(listOf(LitterFixtures.pura))
    private val care = FakeLitterCareRepository()
    private val requests = MaintenanceRequests(Household.clock)
    private val commands = FakeDeviceCommandRepository().apply { result = Outcome.Success(CommandDelivery.Queued) }
    private val saved = SavedStateHandle(mapOf(DEVICE_ID_KEY to BOX))

    private fun dumpGuide() = DumpGuideViewModel(
        saved,
        litterWorkUseCases(devices, care, requests = requests),
        ObserveLiveUpdatesUseCase(FakeLiveUpdatesRepository()),
        runDeviceAction(commands, devices, care, requests = requests),
        SetEntityValueUseCase(commands),
    )

    private fun addLitter() = AddLitterViewModel(
        saved,
        litterWorkUseCases(devices, care, requests = requests),
        ObserveLiveUpdatesUseCase(FakeLiveUpdatesRepository()),
        runDeviceAction(commands, devices, care, requests = requests),
        SetEntityValueUseCase(commands),
    )

    private fun <T> TestScope.watch(state: StateFlow<T>) {
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { state.collect {} }
        runCurrent()
    }

    private fun TestScope.report(device: Device) {
        devices.devices.value = listOf(device)
        runCurrent()
    }

    /** The guides' flows tick for as long as the box works: a test ends by taking it away. */
    private fun TestScope.boxGone() {
        devices.devices.value = emptyList()
        runCurrent()
    }

    private fun ended(mode: String, result: CycleResult = CycleResult.Completed) = LitterFixtures.pura.copy(
        lastCycle = LitterCycleEnd(mode, result, null, Household.clock.instant(), Duration.ofSeconds(60)),
    )

    @Test
    fun `the emptying guide goes from the bag to the remover's removal, and is known then`() =
        runTest(main.dispatcher) {
            val viewModel = dumpGuide()
            watch(viewModel.uiState)
            fun step() = viewModel.uiState.value.step
            assertEquals(DumpGuideStep.Bag, step())
            viewModel.onPrepared()
            runCurrent()
            assertEquals(DumpGuideStep.Remover, step())
            viewModel.onPrepared()
            runCurrent()
            assertEquals(DumpGuideStep.Ready, step())
            assertTrue(viewModel.onStepBack())
            runCurrent()
            assertEquals(DumpGuideStep.Remover, step())
            viewModel.onPrepared()
            runCurrent()

            viewModel.onDump()
            runCurrent()
            assertEquals(listOf("dump_litter"), commands.actions.map { it.key })
            assertEquals(DumpGuideStep.Emptying, step())
            assertFalse(viewModel.onStepBack(), "Back leaves the guide while the drum turns")
            report(LitterFixtures.dumping)
            assertEquals(DumpGuideStep.Emptying, step())

            // Left and opened again: found where it was.
            val again = dumpGuide()
            watch(again.uiState)
            assertEquals(DumpGuideStep.Emptying, again.uiState.value.step)

            report(LitterFixtures.emptied)
            assertEquals(DumpGuideStep.TakeOff, step())
            var left = false
            viewModel.onDone { left = true }
            runCurrent()
            assertTrue(left)
            assertEquals(LitterCare(dumpStepsKnown = true), care.stored.value[BOX])
            boxGone()
        }

    @Test
    fun `a full bin offers to start again, from the step that says what is thrown away`() = runTest(main.dispatcher) {
        care.stored.value = mapOf(BOX to LitterCare(dump = LitterFixtures.asked()))
        devices.devices.value = listOf(LitterFixtures.binFull)
        val viewModel = dumpGuide()
        watch(viewModel.uiState)
        fun step() = viewModel.uiState.value.step
        assertEquals(DumpGuideStep.Interrupted, step())
        viewModel.onStartAgain()
        runCurrent()
        assertEquals(DumpGuideStep.Ready, step())
        viewModel.onDump()
        runCurrent()
        assertEquals(DumpGuideStep.Emptying, step())

        // Full again, and nothing left this time.
        report(
            LitterFixtures.binFull.let {
                it.copy(lastCycle = it.lastCycle?.copy(endedAt = it.lastCycle!!.endedAt.plusSeconds(300)))
            },
        )
        assertEquals(DumpGuideStep.Interrupted, step())
        viewModel.onTakeOff()
        runCurrent()
        assertEquals(DumpGuideStep.TakeOff, step())
        boxGone()
    }

    @Test
    fun `a refused emptying stays on its step and says why`() = runTest(main.dispatcher) {
        commands.result = Outcome.Failure(DomainError.Network("timeout"))
        saved["prepared"] = DumpGuideStep.Ready
        val viewModel = dumpGuide()
        watch(viewModel.uiState)
        viewModel.onDump()
        runCurrent()
        val state = viewModel.uiState.value
        assertEquals(DumpGuideStep.Ready, state.step)
        assertTrue(state.commands.feedback?.result is CommandResult.Failed)
        assertNull(care.stored.value[BOX]?.dump)
        boxGone()
    }

    @Test
    fun `adding litter ticks the box's steps on its word, and pouring on the user's`() = runTest(main.dispatcher) {
        val viewModel = addLitter()
        watch(viewModel.uiState)
        fun step() = viewModel.uiState.value.step
        assertEquals(AddLitterStep.Enter, step())
        viewModel.onEnter()
        runCurrent()
        assertEquals(AddLitterStep.Enter, step(), "asked is not entered")
        assertEquals(MaintenanceStage.EnterAsked, viewModel.uiState.value.work?.maintenance?.stage)

        report(LitterFixtures.inMaintenance)
        assertEquals(AddLitterStep.Pour, step())
        viewModel.onPoured()
        runCurrent()
        assertEquals(AddLitterStep.Exit, step())
        viewModel.onExit()
        runCurrent()
        assertEquals(AddLitterStep.Exit, step())

        report(LitterFixtures.pura)
        assertEquals(AddLitterStep.Level, step())
        viewModel.onLevel()
        runCurrent()
        report(LitterFixtures.pura.copy(cycle = LitterCycle(LitterMode.LEVELING)))
        assertEquals(AddLitterStep.Level, step())
        report(ended(LitterMode.LEVELING))
        assertEquals(AddLitterStep.Finished, step())
        assertEquals(
            listOf("maintenance_start", "maintenance_stop", "level_litter"),
            commands.actions.map { it.key },
        )
        boxGone()
    }

    @Test
    fun `leaving maintenance before the litter is in goes back to the first step`() = runTest(main.dispatcher) {
        devices.devices.value = listOf(LitterFixtures.inMaintenance)
        val viewModel = addLitter()
        watch(viewModel.uiState)
        assertEquals(AddLitterStep.Pour, viewModel.uiState.value.step)
        report(LitterFixtures.pura)
        assertEquals(AddLitterStep.Enter, viewModel.uiState.value.step)
        boxGone()
    }

    private companion object {
        const val BOX = 1002L
    }
}

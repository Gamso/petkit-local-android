package org.petkitlocal.feature.device.feeder

import androidx.lifecycle.SavedStateHandle
import java.time.DayOfWeek
import java.time.LocalTime
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.RegisterExtension
import org.petkitlocal.core.domain.DomainError
import org.petkitlocal.core.domain.Outcome
import org.petkitlocal.core.domain.device.ObserveLiveUpdatesUseCase
import org.petkitlocal.core.domain.device.RunDeviceActionUseCase
import org.petkitlocal.core.domain.device.SetEntityValueUseCase
import org.petkitlocal.core.domain.devicepage.DevicePart
import org.petkitlocal.core.domain.devicepage.RefreshDevicePageUseCase
import org.petkitlocal.core.domain.feeder.EatingEpisode
import org.petkitlocal.core.domain.feeder.EatingStats
import org.petkitlocal.core.domain.feeder.FeedProblem
import org.petkitlocal.core.domain.feeder.FeederDayFilter
import org.petkitlocal.core.domain.feeder.FeederDayKind
import org.petkitlocal.core.domain.feeder.MealState
import org.petkitlocal.core.domain.feeder.ObserveFeederUseCase
import org.petkitlocal.core.domain.home.TodayUseCase
import org.petkitlocal.core.domain.model.DeviceAction
import org.petkitlocal.core.domain.model.EntityValue
import org.petkitlocal.core.domain.model.Portions
import org.petkitlocal.core.domain.repository.CommandDelivery
import org.petkitlocal.core.testing.FakeDeviceCommandRepository
import org.petkitlocal.core.testing.FakeDeviceRepository
import org.petkitlocal.core.testing.FakeFeedingRepository
import org.petkitlocal.core.testing.FakeLiveUpdatesRepository
import org.petkitlocal.core.testing.FakePetRepository
import org.petkitlocal.core.testing.FakeTimelineRepository
import org.petkitlocal.core.testing.Household
import org.petkitlocal.core.testing.MainDispatcherExtension
import org.petkitlocal.feature.device.DEVICE_ID_KEY
import org.petkitlocal.feature.device.common.CommandResult
import org.petkitlocal.feature.device.common.CommandSubject

@OptIn(ExperimentalCoroutinesApi::class)
class FeederViewModelTest {
    @JvmField
    @RegisterExtension
    val main = MainDispatcherExtension(StandardTestDispatcher())

    private val devices = FakeDeviceRepository(listOf(FeederFixtures.solo, FeederFixtures.dual))
    private val timeline = FakeTimelineRepository().apply {
        days.value = mapOf(Household.today to FeederFixtures.todayItems)
    }
    private val feeding = FakeFeedingRepository().apply {
        serverPlans[2001] = FeederFixtures.soloPlan
        serverPlans[2004] = FeederFixtures.dualPlan
        serverFeeds[2001] = listOf(FeederFixtures.tomorrowFeed)
        serverFeeds[2004] = emptyList()
    }
    private val live = FakeLiveUpdatesRepository()
    private val commands = FakeDeviceCommandRepository().apply { result = Outcome.Success(CommandDelivery.Queued) }

    private fun viewModel(id: Long) = FeederViewModel(
        SavedStateHandle(mapOf(DEVICE_ID_KEY to id)),
        ObserveFeederUseCase(devices, feeding, FakePetRepository(Household.pets), timeline, Household.clock),
        ObserveLiveUpdatesUseCase(live),
        RefreshDevicePageUseCase(devices, FakePetRepository(), timeline),
        feeding,
        RunDeviceActionUseCase(commands),
        SetEntityValueUseCase(commands),
        TodayUseCase(Household.clock),
        Household.clock,
    )

    private val FeederViewModel.feedback get() = uiState.value.commands.feedback

    private fun TestScope.open(id: Long): FeederViewModel = viewModel(id).also { viewModel ->
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { viewModel.uiState.collect {} }
        advanceUntilIdle()
    }

    @Test
    fun `opening reads the devices, the day and the plan, and shows today's meals`() = runTest(main.dispatcher) {
        val viewModel = open(2001)

        val page = viewModel.uiState.value.page!!
        assertEquals(listOf(2001L), feeding.refreshed)
        assertEquals(1, devices.refreshCount)
        assertEquals(listOf(MealState.Served, MealState.Upcoming, MealState.Upcoming), page.today.map { it.state })
        assertEquals(LocalTime.of(12, 0), page.nextMeal?.at?.atZone(Household.zone)?.toLocalTime())
        assertEquals(listOf("d_1"), page.deferredFeeds?.map { it.id })
        assertFalse(viewModel.uiState.value.refreshing)
    }

    @Test
    fun `the food pill offers Food Replenished with what it really does`() = runTest(main.dispatcher) {
        val viewModel = open(2001)

        viewModel.onHotspot(DevicePart.Food)
        advanceUntilIdle()

        val replenished = viewModel.uiState.value.openHotspot!!.actions.single()
        assertEquals("food_replenished", replenished.key)
        assertEquals(FeederFixtures.FOOD_REPLENISHED_DESCRIPTION, replenished.description)
        // And still sent at once: it is not destructive.
        viewModel.onAction(replenished)
        advanceUntilIdle()
        assertEquals(listOf(FakeDeviceCommandRepository.Action(2001, "food_replenished", false)), commands.actions)
    }

    @Test
    fun `a change of the stored schedule, from anywhere, reads the plan again`() = runTest(main.dispatcher) {
        open(2001)
        val changed = FeederFixtures.solo.copy(
            entities = FeederFixtures.solo.entities.map {
                if (it.key == "feeding_schedule") it.copy(value = EntityValue.Text("v2")) else it
            },
        )

        devices.devices.value = listOf(changed, FeederFixtures.dual)
        advanceUntilIdle()

        assertEquals(listOf(2001L, 2001L), feeding.refreshed)
    }

    @Test
    fun `serving now on a single hopper presses feed and reports the delivery`() = runTest(main.dispatcher) {
        val viewModel = open(2001)

        viewModel.onServe(later = false)
        runCurrent()
        assertEquals(Portions.Single(1), viewModel.uiState.value.serveDraft?.portions)
        viewModel.onConfirmServe()
        runCurrent()

        assertNull(viewModel.uiState.value.serveDraft)
        assertEquals(CommandSubject.Action("feed", "Feed"), viewModel.feedback?.subject)
        assertEquals(CommandResult.Sent(CommandDelivery.Queued), viewModel.feedback?.result)
        assertEquals(listOf(FakeDeviceCommandRepository.Action(2001, "feed", false)), commands.actions)
        assertTrue(commands.writes.isEmpty())
    }

    @Test
    fun `the sheet's Feed feeds with the feeder's own settings, writing none`() = runTest(main.dispatcher) {
        val viewModel = open(2004)

        viewModel.onAction(DeviceAction("feed", "Feed", false))
        advanceUntilIdle()

        assertEquals(listOf("feed"), commands.actions.map { it.key })
        assertTrue(commands.writes.isEmpty())
    }

    @Test
    fun `serving now on a dual hopper writes the changed portions, within bounds, then the hopper's button`() =
        runTest(main.dispatcher) {
            val viewModel = open(2004)

            viewModel.onServe(later = false)
            advanceUntilIdle()
            val draft = viewModel.uiState.value.serveDraft!!
            // One portion from each hopper, as PetKit's app proposes.
            assertEquals(Portions.Dual(1, 1), draft.portions)
            viewModel.onServeDraft(draft.copy(portions = Portions.Dual(0, 99))) // past the setting's max: 10
            advanceUntilIdle()
            viewModel.onConfirmServe()
            advanceUntilIdle()

            assertEquals(
                listOf(FakeDeviceCommandRepository.Write(2004, "hopper2_portions", EntityValue.Number(10.0))),
                commands.writes,
            )
            assertEquals(listOf("feed_hopper_2"), commands.actions.map { it.key })
        }

    @Test
    fun `serving nothing says so in the sheet and sends nothing`() = runTest(main.dispatcher) {
        val viewModel = open(2004)

        viewModel.onServe(later = false)
        advanceUntilIdle()
        val draft = viewModel.uiState.value.serveDraft!!
        viewModel.onServeDraft(draft.copy(portions = Portions.Dual(0, 0)))
        advanceUntilIdle()
        viewModel.onConfirmServe()
        advanceUntilIdle()

        assertEquals(setOf(FeedProblem.NothingServed), viewModel.uiState.value.serveDraft?.shownProblems)
        assertTrue(commands.actions.isEmpty())
        viewModel.onServeDraft(viewModel.uiState.value.serveDraft!!.copy(portions = Portions.Dual(1, 0)))
        advanceUntilIdle()
        assertEquals(emptySet<FeedProblem>(), viewModel.uiState.value.serveDraft?.shownProblems)
    }

    @Test
    fun `a refused portion setting stops before the feed button`() = runTest(main.dispatcher) {
        commands.result = Outcome.Failure(DomainError.Validation(null, "refused", "out of bounds"))
        val viewModel = open(2004)

        viewModel.onServe(later = false)
        runCurrent()
        viewModel.onServeDraft(viewModel.uiState.value.serveDraft!!.copy(portions = Portions.Dual(2, 1)))
        runCurrent()
        viewModel.onConfirmServe()
        runCurrent()

        assertEquals(CommandSubject.Setting("hopper1_portions", "hopper1_portions"), viewModel.feedback?.subject)
        assertTrue(viewModel.feedback?.result is CommandResult.Failed)
        assertTrue(commands.actions.isEmpty())
    }

    @Test
    fun `pausing goes through the plan and reports it`() = runTest(main.dispatcher) {
        val viewModel = open(2001)

        viewModel.onPlanActive(false)
        runCurrent()

        assertEquals(FeederViewModel.PLAN_PAUSED, viewModel.feedback?.subject)
        assertEquals(CommandResult.Sent(CommandDelivery.Mqtt), viewModel.feedback?.result)
        advanceUntilIdle()
        assertEquals(listOf(false), feeding.activeSet)
        assertEquals(false, viewModel.uiState.value.page?.plan?.active)
    }

    @Test
    fun `a day edited and applied to another goes out as groups, and the editor is back on the week`() =
        runTest(main.dispatcher) {
            val viewModel = open(2001)

            viewModel.onEditPlan()
            advanceUntilIdle()
            listOf(
                PlanEdit.OpenDay(DayOfWeek.MONDAY),
                PlanEdit.EditMeal(2),
                PlanEdit.MealPortions(hopper = 1, portions = 3),
                PlanEdit.ConfirmMeal,
                PlanEdit.SaveDay,
                PlanEdit.ToggleApply(DayOfWeek.SUNDAY),
            ).forEach(viewModel::onPlanEdit)
            advanceUntilIdle()
            assertEquals(setOf(DayOfWeek.SUNDAY), viewModel.uiState.value.planDraft?.day?.applying)
            viewModel.onSavePlan()
            runCurrent()
            assertEquals(FeederViewModel.PLAN_SAVED, viewModel.feedback?.subject)
            advanceUntilIdle()

            val sent = feeding.saved.single()
            assertEquals(
                listOf(
                    setOf(DayOfWeek.MONDAY, DayOfWeek.SUNDAY),
                    DayOfWeek.entries.toSet() - DayOfWeek.MONDAY - DayOfWeek.SUNDAY,
                ),
                sent.map { it.days },
            )
            assertEquals(Portions.Single(3), sent[0].meals[2].portions)
            assertEquals(Portions.Single(2), sent[1].meals[2].portions)
            val draft = viewModel.uiState.value.planDraft!!
            assertNull(draft.day)
            assertEquals(Portions.Single(3), draft.meals(DayOfWeek.SUNDAY)[2].portions)
        }

    @Test
    fun `every day's meals go out as one group of all seven days`() = runTest(main.dispatcher) {
        val viewModel = open(2001)

        viewModel.onEditPlan()
        advanceUntilIdle()
        listOf(PlanEdit.OpenAllDays(DayOfWeek.MONDAY), PlanEdit.SaveDay).forEach(viewModel::onPlanEdit)
        viewModel.onSavePlan()
        advanceUntilIdle()

        val sent = feeding.saved.single()
        assertEquals(listOf(DayOfWeek.entries.toSet()), sent.map { it.days })
        assertTrue(viewModel.uiState.value.planDraft!!.sameEveryDay)
    }

    @Test
    fun `a day the server refuses stays open with its reason`() = runTest(main.dispatcher) {
        feeding.writeResult =
            Outcome.Failure(DomainError.Validation(null, "invalid_schedule", "not a valid feeding schedule"))
        val viewModel = open(2001)

        viewModel.onEditPlan()
        advanceUntilIdle()
        viewModel.onPlanEdit(PlanEdit.OpenDay(DayOfWeek.TUESDAY))
        viewModel.onPlanEdit(PlanEdit.SaveDay)
        viewModel.onSavePlan()
        advanceUntilIdle()

        val day = viewModel.uiState.value.planDraft?.day
        assertNotNull(day)
        assertNull(day!!.applying)
        assertEquals("invalid_schedule", (day.refusal as DomainError.Validation).code)
    }

    @Test
    fun `a feed for later is proposed in ten minutes, checked, added, then cancelled`() = runTest(main.dispatcher) {
        val viewModel = open(2004)

        viewModel.onServe(later = true)
        advanceUntilIdle()
        val draft = viewModel.uiState.value.serveDraft!!
        // 10:00 now.
        assertEquals(LocalTime.of(10, 10), draft.time)
        assertTrue(draft.later)
        assertEquals(Portions.Dual(1, 1), draft.portions)

        viewModel.onServeDraft(draft.copy(time = LocalTime.of(9, 0), portions = Portions.Dual(0, 0)))
        advanceUntilIdle()
        viewModel.onConfirmServe()
        advanceUntilIdle()
        assertEquals(
            setOf(FeedProblem.InThePast, FeedProblem.NothingServed),
            viewModel.uiState.value.serveDraft?.shownProblems,
        )
        assertTrue(feeding.added.isEmpty())

        viewModel.onServeDraft(draft)
        advanceUntilIdle()
        viewModel.onConfirmServe()
        advanceUntilIdle()
        assertNull(viewModel.uiState.value.serveDraft)
        assertEquals(listOf(draft.request), feeding.added)
        assertTrue(commands.actions.isEmpty())
        val id = viewModel.uiState.value.page!!.deferredFeeds!!.single().id

        viewModel.onCancelFeed(id)
        advanceUntilIdle()
        assertEquals(listOf(id), feeding.cancelled)
        assertEquals(emptyList<Any>(), viewModel.uiState.value.page!!.deferredFeeds)
    }

    @Test
    fun `a plan not read yet is read again rather than edited blind`() = runTest(main.dispatcher) {
        feeding.serverPlans.remove(2001)
        val viewModel = open(2001)

        viewModel.onEditPlan()
        advanceUntilIdle()

        assertNull(viewModel.uiState.value.planDraft)
        assertEquals(2, feeding.refreshed.size)
    }

    @Test
    fun `a camera feeder's day counts its meals and what the camera saw, and its chips filter it`() =
        runTest(main.dispatcher) {
            val viewModel = open(2004)

            val day = viewModel.uiState.value.page!!.day
            assertEquals(listOf(FeederDayFilter.All, FeederDayFilter.Meals, FeederDayFilter.Camera), day.filters)
            assertEquals(listOf(6, 2, 4), day.filters.map(day::count))
            assertEquals(
                listOf(37L, 33L, 36L, 32L, 35L, 31L),
                day.rows(viewModel.uiState.value.shownDayFilter).map { it.id },
            )

            viewModel.onDayFilter(FeederDayFilter.Camera)
            advanceUntilIdle()

            val state = viewModel.uiState.value
            // The pets eating, and Mochi coming by.
            assertEquals(listOf(37L, 36L, 32L, 35L), state.page!!.day.rows(state.shownDayFilter).map { it.id })
        }

    @Test
    fun `a dual hopper's meals give their portions per hopper, as their cards say`() = runTest(main.dispatcher) {
        val viewModel = open(2004)

        val rows = viewModel.uiState.value.page!!.day.rows.filter { it.kind == FeederDayKind.Meal }
        assertEquals(listOf(Portions.Dual(0, 2), Portions.Dual(1, 1)), rows.map { it.portions })
        // The clip of the 08:00 meal; the feed the camera did not record has none.
        assertEquals(listOf(false, true), rows.map { it.clip != null })
        // What the camera saw is not a meal served: it says nothing served.
        val others = viewModel.uiState.value.page!!.day.rows.filter { it.kind != FeederDayKind.Meal }
        assertTrue(others.all { it.portions == null })
    }

    @Test
    fun `a camera feeder counts the meals its pets ate and their average, against yesterday`() =
        runTest(main.dispatcher) {
            timeline.days.value = mapOf(
                Household.today to FeederFixtures.todayItems,
                Household.today.minusDays(1) to FeederFixtures.yesterdayItems,
            )
            val viewModel = open(2004)

            val eating = viewModel.uiState.value.page!!.eating!!
            // Three meals eaten; Tigrou's has no end yet, so the average is of the other two.
            assertEquals(EatingStats(meals = 3, averageDurationSec = 68), eating.today)
            // The meal served yesterday is not one eaten.
            assertEquals(EatingStats(meals = 2, averageDurationSec = 90), eating.yesterday)
            assertTrue(eating.durationsKnown)
            assertEquals(
                listOf(EatingEpisode(35, 8 * 60 + 5, 95, 1), EatingEpisode(36, 9 * 60 + 30, 40, null)),
                eating.episodes.take(2),
            )
            assertEquals(EatingEpisode(37, 9 * 60 + 50, null, 2), eating.episodes.last())
            assertEquals(listOf(1L, 2L), eating.chartPets.map { it.id })
        }

    @Test
    fun `with nothing cached for yesterday, today's meals eaten have nothing to compare with`() =
        runTest(main.dispatcher) {
            val viewModel = open(2004)

            val eating = viewModel.uiState.value.page!!.eating!!
            assertEquals(3, eating.today.meals)
            assertEquals(EatingStats(meals = 0, averageDurationSec = null), eating.yesterday)
        }

    @Test
    fun `meals eaten with no duration on either day lose the average, not the count`() = runTest(main.dispatcher) {
        timeline.days.value = mapOf(
            Household.today to FeederFixtures.untimed(FeederFixtures.todayItems),
            Household.today.minusDays(1) to FeederFixtures.untimed(FeederFixtures.yesterdayItems),
        )
        val viewModel = open(2004)

        val eating = viewModel.uiState.value.page!!.eating!!
        assertEquals(EatingStats(meals = 3, averageDurationSec = null), eating.today)
        assertFalse(eating.durationsKnown)
    }

    @Test
    fun `a feeder without a camera has no meals eaten, and the chart's filter follows the chip tapped`() =
        runTest(main.dispatcher) {
            assertNull(open(2001).uiState.value.page!!.eating)

            val viewModel = open(2004)
            viewModel.onPetFilter(2)
            advanceUntilIdle()
            assertEquals(2L, viewModel.uiState.value.petFilter)

            viewModel.onPetFilter(null)
            advanceUntilIdle()
            assertNull(viewModel.uiState.value.petFilter)
        }

    @Test
    fun `a single hopper shows its amount, a failed meal is not served, and has no camera chip`() =
        runTest(main.dispatcher) {
            val viewModel = open(2001)
            viewModel.onDayFilter(FeederDayFilter.Camera)
            advanceUntilIdle()

            val state = viewModel.uiState.value
            val page = state.page!!
            assertEquals(listOf(FeederDayFilter.All, FeederDayFilter.Meals), page.day.filters)
            // The chip it no longer has falls back to All.
            assertEquals(FeederDayFilter.All, state.shownDayFilter)
            assertEquals(listOf(Portions.Single(0), Portions.Single(1)), page.day.rows.map { it.portions })
            assertEquals(false, page.day.rows.first().entry.outcome?.done)
            assertEquals(1, page.mealsToday)
        }

    @Test
    fun `a meal whose card states no amount shows none, and a live card that says it does`() =
        runTest(main.dispatcher) {
            val unsaid = FeederFixtures.todayItems.map { if (it.id == 31L) it.copy(served = null) else it }
            timeline.days.value = mapOf(Household.today to unsaid)
            val viewModel = open(2004)
            assertEquals(null, viewModel.uiState.value.page!!.day.rows.last().portions)

            timeline.days.value = mapOf(Household.today to FeederFixtures.todayItems)
            advanceUntilIdle()

            assertEquals(Portions.Dual(1, 1), viewModel.uiState.value.page!!.day.rows.last().portions)
        }
}

package org.petkitlocal.feature.device.feeder

import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertContentDescriptionEquals
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasStateDescription
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performSemanticsAction
import java.time.DayOfWeek
import java.util.Locale
import kotlin.time.toKotlinInstant
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.petkitlocal.core.designsystem.theme.PkTheme
import org.petkitlocal.core.domain.devicepage.DevicePart
import org.petkitlocal.core.domain.feeder.FeederDayFilter
import org.petkitlocal.core.domain.model.Portions
import org.petkitlocal.core.testing.Household
import org.petkitlocal.core.ui.LiveCardTestTags
import org.petkitlocal.core.ui.formatTimeOfDay
import org.petkitlocal.feature.device.DeviceFixtures
import org.petkitlocal.feature.device.DeviceNavigation
import org.petkitlocal.feature.device.common.ActivityTestTags
import org.petkitlocal.feature.device.common.DeviceTestTags
import org.petkitlocal.feature.device.common.LiveCardUi
import org.petkitlocal.feature.device.litter.PART_ALERTS
import org.petkitlocal.feature.device.litter.PageCommandCallbacks
import org.petkitlocal.feature.device.litter.PageTestTags
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Compose UI test (Robolectric) of the stateless feeder page, its weekly plan and its serve sheet. */
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "w411dp-h2400dp")
class FeederScreenTest {
    @get:Rule
    val compose = createComposeRule()

    private val calls = mutableListOf<String>()

    private val callbacks = FeederCallbacks(
        onRefresh = { calls += "refresh" },
        onServe = { calls += "serve:$it" },
        onConfirmServe = { calls += "confirm-serve" },
        onPlanActive = { calls += "active:$it" },
        onEditPlan = { calls += "edit" },
        onPlanEdit = { calls += "plan:$it" },
        onSavePlan = { calls += "save" },
        onCancelFeed = { calls += "cancel:$it" },
        onDayFilter = { calls += "day:$it" },
        onPetFilter = { calls += "pet:$it" },
        commands = PageCommandCallbacks(onAction = { calls += "action:${it.key}" }),
    )

    private fun show(state: FeederUiState, live: LiveCardUi = LiveCardUi()) {
        compose.setContent { PkTheme { FeederScreen(state, navigation, callbacks, live = live) } }
    }

    private val navigation = DeviceNavigation(
        onOpenHistory = { calls += "history:$it" },
        onOpenClip = { calls += "clip:${it.kind}" },
    )

    private fun time(hour: Int, minute: Int) =
        formatTimeOfDay(Household.at(hour, minute).toKotlinInstant(), Household.zone, Locale.getDefault())

    private fun scrollTo(text: String) {
        compose.onNodeWithTag(PageTestTags.LIST).performScrollToNode(hasText(text, substring = true))
    }

    @Test
    fun `a single hopper shows its next meal, today's plan and its one-off feed`() {
        show(FeederFixtures.single)

        compose.onNodeWithText("Fresh Element Solo").assertExists()
        compose.onNodeWithContentDescription("Desiccant, 3 days, Needs attention").assertExists()
        compose.onNodeWithText("Today, 12:00", substring = true).assertExists()
        compose.onNodeWithText("Served today: 20 g · 1 meal").assertExists()
        compose.onNodeWithTag(FeederTestTags.FEED_NOW).performClick()
        compose.onNodeWithTag(FeederTestTags.FEED_LATER).performClick()
        // The one-off feed still to come, under the buttons that add one.
        compose.onNodeWithText("Scheduled for later").assertExists()
        compose.onNodeWithText("Tomorrow, 12:30", substring = true).assertExists()
        compose.onNodeWithContentDescription("Cancel the feed of Tomorrow, 12:30", substring = true).performClick()
        // The plan opens folded on today's total, says it is active with no switch on the page,
        // and its header unfolds today's meals and the way to the weekly plan.
        scrollTo("Today · 3 meals · 4 portions")
        compose.onNodeWithText("Active", useUnmergedTree = true).assertExists()
        compose.onNodeWithTag(FeederTestTags.PLAN_ACTIVE).assertDoesNotExist()
        compose.onNodeWithContentDescription("1 portion, Served", substring = true).assertDoesNotExist()
        compose.onNodeWithTag(FeederTestTags.EDIT_PLAN).assertDoesNotExist()
        compose.onNodeWithTag(FeederTestTags.PLAN_TOGGLE).performClick()
        scrollTo("Weekly plan")
        compose.onNodeWithContentDescription("1 portion, Served", substring = true).assertExists()
        compose.onNodeWithTag(FeederTestTags.EDIT_PLAN).performClick()

        assertEquals(listOf("serve:false", "serve:true", "cancel:d_1", "edit"), calls)
    }

    @Test
    fun `a single hopper's day reads each meal with its amount, a failed one with its reason`() {
        show(FeederFixtures.single)
        scrollTo("See all in History")

        compose.onNodeWithText("All 2").assertExists()
        compose.onNodeWithText("Meals 2").assertExists()
        // No camera, no chip for it, and no meals eaten: it cannot see who eats.
        compose.onNodeWithText("At the camera", substring = true).assertDoesNotExist()
        compose.onNodeWithTag(FeederTestTags.EATING).assertDoesNotExist()
        compose.onNodeWithTag(
            ActivityTestTags.row(30),
        ).assertContentDescriptionEquals("${time(7, 0)}, Meal served, 1 portion")
        compose.onNodeWithTag(ActivityTestTags.row(34))
            .assertContentDescriptionEquals("${time(9, 15)}, Meal failed: nothing dispensed")
        compose.onNodeWithText("See all in History").performClick()

        assertEquals(listOf("history:2001"), calls)
    }

    @Test
    fun `a camera feeder's live card plays in place, full screen staying on the page`() {
        show(FeederFixtures.dualPaused, live = DeviceFixtures.liveCardUi(DeviceFixtures.liveCard, calls))

        compose.onNodeWithTag(LiveCardTestTags.CARD)
            .assertContentDescriptionEquals("Live video of YumShare Dual-Hopper. Still from ${time(5, 10)}")
            .performClick()
        assertEquals("the middle of a card waiting for play is play", listOf("live-visible", "live-play"), calls)
        compose.onNodeWithContentDescription("Full screen").performClick()
        assertEquals(listOf("live-visible", "live-play", "live-fullscreen"), calls)
        // The live video is the camera's picture: no photo, and only the parts needing attention.
        compose.onNodeWithTag(PART_ALERTS).assertExists()
        compose.onNodeWithContentDescription("Hopper 2, Empty", substring = true).assertExists()
        compose.onNodeWithContentDescription("Hopper 1, Has food", substring = true).assertDoesNotExist()
    }

    @Test
    fun `a feeder without a camera has no live card`() {
        show(FeederFixtures.single, live = LiveCardUi(DeviceFixtures.liveCard))
        compose.onNodeWithTag(LiveCardTestTags.CARD).assertDoesNotExist()
    }

    @Test
    fun `a dual hopper's meals give their portions per hopper, and a clip opens in the player`() {
        show(FeederFixtures.dualPaused)
        scrollTo("See all in History")

        compose.onNodeWithText(
            "2 portions · Hopper\u00A01\u00A0×1 · Hopper\u00A02\u00A0×1",
            useUnmergedTree = true,
        ).assertExists()
        compose.onNodeWithTag(ActivityTestTags.row(31)).assertContentDescriptionEquals(
            "${time(8, 0)}, Meal served, 2 portions, 1 from hopper 1, 1 from hopper 2",
        )
        compose.onNodeWithTag(ActivityTestTags.row(33))
            .assertContentDescriptionEquals("${time(9, 40)}, Meal served, 2 portions, 2 from hopper 2")
        compose.onNodeWithTag(ActivityTestTags.row(32)).assertContentDescriptionEquals("${time(9, 20)}, Mochi came by")
        // Two rows have a clip; the feed the camera did not record has none, and says nothing of it.
        compose.onAllNodesWithContentDescription("Play the video").assertCountEquals(2)
        compose.onAllNodesWithContentDescription("Play the video").onFirst().performClick()
        compose.onNodeWithTag(FeederTestTags.dayFilter(FeederDayFilter.Camera)).assert(hasText("At the camera 4"))
        compose.onNodeWithTag(FeederTestTags.dayFilter(FeederDayFilter.Camera)).performClick()

        assertEquals(listOf("clip:Highlight", "day:Camera"), calls)
    }

    @Test
    fun `a camera feeder's Today reads its meals eaten and the average meal against yesterday`() {
        show(FeederFixtures.eating())
        compose.onNodeWithTag(PageTestTags.LIST).performScrollToNode(hasTestTag(FeederTestTags.EATING))

        compose.onNodeWithContentDescription("Meals eaten, 3, 1 more than yesterday").assertExists()
        compose.onNodeWithContentDescription("Average meal, 1 minute 8 seconds, 22 seconds shorter than yesterday")
            .assertExists()
        // Tigrou is eating still: counted, with no duration yet, so a mark on the axis.
        compose.onNodeWithContentDescription(
            "Chart of 3 meals eaten today, by time and duration. 1 with no known duration, on the axis",
        ).assertExists()
        compose.onNodeWithText("Meals eaten over the day", useUnmergedTree = true).assertExists()
    }

    @Test
    fun `meals eaten with none yesterday have nothing to compare with`() {
        show(FeederFixtures.eating(yesterday = emptyList()))
        compose.onNodeWithTag(PageTestTags.LIST).performScrollToNode(hasTestTag(FeederTestTags.EATING))
        compose.onNodeWithContentDescription("Meals eaten, 3").assertExists()
        compose.onNodeWithContentDescription("Average meal, 1 minute 8 seconds").assertExists()
    }

    @Test
    fun `meals eaten as many and as long as yesterday are the same as yesterday`() {
        val sameAsToday = FeederFixtures.todayItems.map { it.copy(id = it.id + 100) }
        show(FeederFixtures.eating(yesterday = sameAsToday))
        compose.onNodeWithTag(PageTestTags.LIST).performScrollToNode(hasTestTag(FeederTestTags.EATING))

        compose.onNodeWithContentDescription("Meals eaten, 3, Same as yesterday").assertExists()
        compose.onNodeWithContentDescription("Average meal, 1 minute 8 seconds, Same as yesterday").assertExists()
    }

    @Test
    fun `meals eaten without a duration keep their count, lose the average, and lie on the axis`() {
        show(
            FeederFixtures.eating(
                today = FeederFixtures.untimed(FeederFixtures.todayItems),
                yesterday = FeederFixtures.untimed(FeederFixtures.yesterdayItems),
            ),
        )
        compose.onNodeWithTag(PageTestTags.LIST).performScrollToNode(hasTestTag(FeederTestTags.EATING))

        compose.onNodeWithContentDescription("Meals eaten, 3, 1 more than yesterday").assertExists()
        compose.onNodeWithText("Average meal", useUnmergedTree = true).assertDoesNotExist()
        compose.onNodeWithContentDescription(
            "Chart of 3 meals eaten today, by time and duration. 3 with no known duration, on the axis",
        ).assertExists()
        compose.onNodeWithText("Durations not reported", useUnmergedTree = true).assertExists()
    }

    @Test
    fun `the meals eaten chart can be filtered on a pet, apart from the day's chips`() {
        show(FeederFixtures.eating())
        compose.onNodeWithTag(PageTestTags.LIST).performScrollToNode(hasTestTag(FeederTestTags.EATING))

        // Mochi and Tigrou ate today; the cat the camera could not tell has no chip of its own.
        fun chip(name: String) = hasText(name) and hasAnyAncestor(hasTestTag(FeederTestTags.EATING))
        compose.onNode(chip("Tigrou"), useUnmergedTree = true).performClick()
        compose.onNode(chip("Mochi"), useUnmergedTree = true).performClick()

        assertEquals(listOf("pet:2", "pet:1"), calls)
    }

    @Test
    fun `a chip shows only its rows`() {
        show(FeederFixtures.dualPaused.copy(dayFilter = FeederDayFilter.Camera))
        scrollTo("See all in History")

        compose.onNodeWithTag(ActivityTestTags.row(32)).assertExists()
        compose.onNodeWithTag(ActivityTestTags.row(31)).assertDoesNotExist()
        compose.onNodeWithTag(FeederTestTags.dayFilter(FeederDayFilter.Camera)).assertIsSelected()
    }

    @Test
    fun `a paused dual hopper says so, and its meals read their portions per hopper`() {
        show(FeederFixtures.dualPaused)

        compose.onNodeWithText("The plan is paused", substring = true).assertExists()
        compose.onNodeWithContentDescription("Hopper 2, Empty, Needs attention").assertExists()
        scrollTo("Paused")
        compose.onNodeWithTag(FeederTestTags.PLAN_TOGGLE).performClick()
        scrollTo("Weekly plan")
        // The morning's meal came out; the evening's is held back by the pause.
        compose.onAllNodesWithContentDescription("Hopper 1: 1 · Hopper 2: 1, Served", substring = true)
            .assertCountEquals(1)
        compose.onAllNodesWithContentDescription("Hopper 1: 0 · Hopper 2: 2, Paused", substring = true)
            .assertCountEquals(1)
    }

    @Test
    fun `the shared sheet feeds in view, and leads to the plan, later and History behind More`() {
        show(FeederFixtures.single)

        compose.onNode(hasText("Feed") and hasClickAction()).performClick()
        listOf("Plan", "Later", "History").forEach { label ->
            compose.onNodeWithTag(DeviceTestTags.SHEET_MORE).performClick()
            compose.onNode(
                hasText(label) and hasClickAction() and hasAnyAncestor(hasTestTag(DeviceTestTags.ACTION_SHEET)),
            ).performClick()
        }

        // Feed goes to the ViewModel, which feeds now with the feeder's own portions.
        assertEquals(listOf("action:feed", "edit", "serve:true", "history:2001"), calls)
    }

    @Test
    fun `behind More, Food Replenished says what it really does, read with its name`() {
        // A camera feeder has no pills: Food Replenished is behind More, with what it does.
        show(FeederFixtures.eating())
        compose.onNodeWithTag(DeviceTestTags.SHEET_MORE).performClick()
        compose.onNodeWithTag(DeviceTestTags.actionDescription("food_replenished"), useUnmergedTree = true)
            .assertTextContains("Only acknowledges the food-low alert", substring = true)
        // TalkBack reads it with the row's name, and a tap still sends the action.
        compose.onNode(
            hasText("Food Replenished") and hasText("Only acknowledges", substring = true) and hasClickAction(),
        ).performClick()
        // Feed, which the server does not describe, has no line of its own.
        compose.onNodeWithTag(DeviceTestTags.actionDescription("feed"), useUnmergedTree = true).assertDoesNotExist()
        assertEquals(listOf("action:food_replenished"), calls)
    }

    @Test
    fun `the food pill's dialog says what Food Replenished does under its button`() {
        show(FeederFixtures.single.copy(openPart = DevicePart.Food))

        compose.onNodeWithTag(DeviceTestTags.actionDescription("food_replenished"))
            .assertTextContains("serves its full portion", substring = true)
        // The dialog's button, not the sheet's tile of the same name (a Solo keeps it in view).
        compose.onNode(
            hasText("Food Replenished") and hasClickAction() and
                !hasAnyAncestor(hasTestTag(DeviceTestTags.ACTION_SHEET)),
        ).performClick()
        assertEquals(listOf("action:food_replenished"), calls)
    }

    @Test
    fun `an unread plan can be read again`() {
        show(FeederFixtures.planUnread)

        scrollTo("The plan could not be read.")
        compose.onNodeWithText("Try again").performClick()

        assertEquals(listOf("refresh"), calls)
    }

    private fun editor(draft: PlanDraft) {
        compose.setContent {
            PkTheme {
                PlanEditor(
                    draft,
                    DayOfWeek.SUNDAY,
                    active = true,
                    activeSending = false,
                    saving = false,
                    callbacks = PlanEditorCallbacks(
                        onEdit = { calls += "plan:$it" },
                        onSave = { calls += "save" },
                        onActive = { calls += "active:$it" },
                        onClose = { calls += "close" },
                    ),
                )
            }
        }
    }

    @Test
    fun `the week lists each day with its meals, today marked, and opens one`() {
        editor(FeederFixtures.week)

        compose.onNodeWithText("Sunday · today").assertExists()
        compose.onAllNodesWithText("1 meal · 2 portions").assertCountEquals(5)
        compose.onAllNodesWithText("2 meals · 4 portions").assertCountEquals(2)
        compose.onNodeWithText("Differs from day to day").assertExists()
        compose.onNodeWithTag(FeederTestTags.weekDay(DayOfWeek.TUESDAY)).performClick()
        compose.onNodeWithTag(FeederTestTags.ALL_DAYS).performClick()
        compose.onNodeWithTag(FeederTestTags.PLAN_ACTIVE).performClick()
        compose.onNodeWithContentDescription("Back").performClick()

        assertEquals(
            listOf(
                "plan:${PlanEdit.OpenDay(DayOfWeek.TUESDAY)}",
                "plan:${PlanEdit.OpenAllDays(DayOfWeek.SUNDAY)}",
                "active:false",
                "close",
            ),
            calls,
        )
    }

    @Test
    fun `every day's meals save to all seven days at once, asking first when the days differ`() {
        val same = FeederFixtures.week.let { week ->
            week.copy(week = DayOfWeek.entries.associateWith { week.meals(DayOfWeek.SUNDAY) })
        }
        editor(same.apply(PlanEdit.OpenAllDays(DayOfWeek.SUNDAY)))
        compose.onNodeWithText("Every day's plan").assertExists()
        compose.onNodeWithText("These meals are served every day of the week.").assertExists()
        compose.onNodeWithTag(FeederTestTags.SAVE_DAY).performClick()
        assertEquals(listOf("plan:${PlanEdit.SaveDay}", "save"), calls)
    }

    @Test
    fun `every day's meals over days that differ ask before replacing them`() {
        editor(FeederFixtures.week.apply(PlanEdit.OpenAllDays(DayOfWeek.SUNDAY)))
        compose.onNodeWithTag(FeederTestTags.SAVE_DAY).performClick()
        assertEquals(listOf("plan:${PlanEdit.AskReplace}"), calls)
    }

    @Test
    fun `every day's meals over days that differ are saved once replacing them is confirmed`() {
        val asking = FeederFixtures.week.apply(PlanEdit.OpenAllDays(DayOfWeek.SUNDAY)).apply(PlanEdit.AskReplace)
        compose.setContent {
            PkTheme {
                PlanEditorDialog(
                    asking,
                    DayOfWeek.SUNDAY,
                    active = true,
                    activeSending = false,
                    saving = false,
                    callbacks = PlanEditorCallbacks(onEdit = { calls += "plan:$it" }, onSave = { calls += "save" }),
                )
            }
        }
        compose.onNodeWithText("Same meals every day?").assertExists()
        compose.onNodeWithText("Replace").performClick()
        assertEquals(listOf("plan:${PlanEdit.SaveDay}", "save"), calls)
    }

    @Test
    fun `a day lists its meals, each opening its sheet, and saves`() {
        editor(FeederFixtures.day)

        compose.onNodeWithText("Saturday's plan").assertExists()
        compose.onNodeWithContentDescription("Hopper 1: 1 · Hopper 2: 1. Edit it", substring = true).assertExists()
        compose.onAllNodesWithContentDescription("Edit it", substring = true).assertCountEquals(3)
        compose.onAllNodesWithContentDescription("Edit it", substring = true)[2].performClick()
        compose.onNodeWithTag(FeederTestTags.ADD_MEAL).performClick()
        compose.onNodeWithTag(FeederTestTags.SAVE_DAY).performClick()
        compose.onNodeWithContentDescription("Back").performClick()

        assertEquals(
            listOf(
                "plan:${PlanEdit.EditMeal(2)}",
                "plan:${PlanEdit.AddMeal}",
                "plan:${PlanEdit.SaveDay}",
                "plan:${PlanEdit.CloseDay()}",
            ),
            calls,
        )
    }

    @Test
    fun `a meal's sheet says what to fix, and its wheels move by one for TalkBack`() {
        compose.setContent { PkTheme { MealSheet(FeederFixtures.mealSheet, onEdit = { calls += "plan:$it" }) } }

        compose.onNodeWithText("Choose at least one portion.").assertExists()
        compose.onNodeWithTag(FeederTestTags.wheel("Hopper 1"))
            .assert(hasStateDescription("0 portions"))
            .performSemanticsAction(SemanticsActions.SetProgress) { val _ = it(2f) }
        compose.onNodeWithTag(FeederTestTags.MEAL_OK).performClick()
        compose.onNodeWithTag(FeederTestTags.MEAL_DELETE).performClick()

        assertEquals(
            listOf(
                "plan:${PlanEdit.MealPortions(1, 2)}",
                "plan:${PlanEdit.ConfirmMeal}",
                "plan:${PlanEdit.DeleteMeal()}",
            ),
            calls,
        )
    }

    @Test
    fun `saving a day asks which other days take its meals`() {
        val draft = FeederFixtures.applying
        compose.setContent {
            PkTheme {
                ApplyDays(
                    draft,
                    draft.day!!,
                    draft.day.applying!!,
                    saving = false,
                    callbacks = PlanEditorCallbacks(onEdit = { calls += "plan:$it" }, onSave = { calls += "save" }),
                )
            }
        }

        compose.onNodeWithTag(FeederTestTags.applyDay(DayOfWeek.SATURDAY)).assertDoesNotExist()
        compose.onNodeWithTag(FeederTestTags.applyDay(DayOfWeek.MONDAY)).performClick()
        compose.onNodeWithText("Apply to 2 more days").performClick()
        compose.onNodeWithText("Saturday only").performClick()

        assertEquals(
            listOf("plan:${PlanEdit.ToggleApply(DayOfWeek.MONDAY)}", "save", "plan:${PlanEdit.ApplyToNone}", "save"),
            calls,
        )
    }

    @Test
    fun `the serve sheet says what to fix and still lets the user try`() {
        compose.setContent {
            PkTheme {
                ServeSheet(
                    FeederFixtures.serveLater,
                    FeederFixtures.hoppers,
                    FeederFixtures.today,
                    saving = false,
                    onChange = { calls += "change:${it.later}:${it.portions}" },
                    onConfirm = { calls += "confirm-serve" },
                    onDismiss = {},
                )
            }
        }

        compose.onNodeWithText("This time has passed: pick a later one.").assertExists()
        compose.onNodeWithText("Choose at least one portion.").assertExists()
        compose.onNodeWithTag(FeederTestTags.wheel("Hopper 2"))
            .performSemanticsAction(SemanticsActions.SetProgress) { val _ = it(3f) }
        compose.onNodeWithText("Now").performClick()
        compose.onNodeWithTag(FeederTestTags.SAVE).assert(hasText("Schedule")).performClick()

        assertEquals(
            listOf("change:true:${Portions.Dual(0, 3)}", "change:false:${Portions.Dual(0, 0)}", "confirm-serve"),
            calls,
        )
    }

    @Test
    fun `serving now counts the portions on its button`() {
        compose.setContent {
            PkTheme {
                ServeSheet(FeederFixtures.serveNow, FeederFixtures.hoppers, FeederFixtures.today, false, {}, {}, {})
            }
        }

        compose.onNodeWithTag(FeederTestTags.SAVE).assert(hasText("Serve 3 portions"))
        compose.onNodeWithText("Day").assertDoesNotExist()
    }
}

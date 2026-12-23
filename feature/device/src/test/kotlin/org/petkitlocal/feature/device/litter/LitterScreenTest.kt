package org.petkitlocal.feature.device.litter

import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertContentDescriptionEquals
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performSemanticsAction
import java.util.Locale
import kotlin.time.toKotlinInstant
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.petkitlocal.core.designsystem.theme.PkTheme
import org.petkitlocal.core.domain.DomainError
import org.petkitlocal.core.domain.devicepage.DevicePart
import org.petkitlocal.core.domain.litter.MaintenanceStage
import org.petkitlocal.core.domain.model.Device
import org.petkitlocal.core.domain.repository.DumpRun
import org.petkitlocal.core.testing.Household
import org.petkitlocal.core.ui.LiveCardTestTags
import org.petkitlocal.core.ui.RecentClipsTestTags
import org.petkitlocal.core.ui.formatTimeOfDay
import org.petkitlocal.core.ui.talk.TalkTestTags
import org.petkitlocal.feature.device.DeviceFixtures
import org.petkitlocal.feature.device.DeviceNavigation
import org.petkitlocal.feature.device.common.ActivityTestTags
import org.petkitlocal.feature.device.common.CONFIRM_ARM_MS
import org.petkitlocal.feature.device.common.CommandState
import org.petkitlocal.feature.device.common.DayCardTestTags
import org.petkitlocal.feature.device.common.DeviceTestTags
import org.petkitlocal.feature.device.common.LiveCardUi
import org.petkitlocal.feature.device.common.RecentClipsUi
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Compose UI test (Robolectric) of the stateless litter box page: content, clicks, dialogs. */
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "w411dp-h2400dp")
class LitterScreenTest {
    @get:Rule
    val compose = createComposeRule()

    private val calls = mutableListOf<String>()

    private val navigation = DeviceNavigation(
        onBack = { calls += "back" },
        onOpenSettings = { calls += "settings:$it" },
        onOpenHistory = { calls += "history:$it" },
        onOpenHistoryOn = { id, day -> calls += "history:$id:$day" },
        onOpenDevice = { calls += "device:$it" },
        onOpenDumpGuide = { calls += "dump-guide:$it" },
        onOpenAddLitter = { calls += "add-litter:$it" },
    )

    private val callbacks = LitterCallbacks(
        onRefresh = { calls += "refresh" },
        onModeToggle = { key, on -> calls += "mode:$key:$on" },
        onPetFilter = { calls += "pet:$it" },
        onSelectDay = { calls += "day:$it" },
        onHotspot = { calls += "hotspot:$it" },
        onDumpDone = { calls += "dump-done" },
        onForgetRequest = { calls += "forget" },
        commands = PageCommandCallbacks(
            onAction = { calls += "action:${it.key}" },
            onConfirmAction = { calls += "confirm" },
            onDismissConfirmation = { calls += "dismiss" },
        ),
    )

    private fun show(state: LitterUiState, clips: RecentClipsUi? = null, live: LiveCardUi = LiveCardUi()) {
        compose.setContent { PkTheme { LitterScreen(state, navigation, callbacks, clips = clips, live = live) } }
    }

    /** A time of today as the page writes it, in the test's locale. */
    private fun time(hour: Int, minute: Int) =
        formatTimeOfDay(Household.at(hour, minute).toKotlinInstant(), Household.zone, Locale.getDefault())

    private fun scrollTo(text: String) {
        compose.onNodeWithTag(PageTestTags.LIST).performScrollToNode(hasText(text, substring = true))
    }

    @Test
    fun `the page shows the box's parts, its status and today against yesterday`() {
        show(LitterFixtures.content)

        compose.onNodeWithText("Pura Max").assertIsDisplayed()
        compose.onNodeWithText("Idle", useUnmergedTree = true).assertExists()
        compose.onNodeWithContentDescription("Litter, 91 %").assertExists()
        compose.onNodeWithContentDescription("Waste bin, OK").assertExists()
        compose.onNodeWithContentDescription("N50 pack, 21 days").assertExists()
        // A Pura Max has no N60 of its own, and no Pura Air is linked to this one.
        compose.onNodeWithContentDescription("N60 spray", substring = true).assertDoesNotExist()
        compose.onNodeWithContentDescription("Pura Air · N60", substring = true).assertDoesNotExist()
        // Four visits today, two yesterday.
        // Each tile is read as words, never as an arrow.
        scrollTo("Today")
        compose.onNodeWithContentDescription("Visits, 4, 2 more than yesterday").assertExists()
        // (95 + 186 + 60 + 40) / 4 = 95 s today; (100 + 140) / 2 = 120 s yesterday.
        compose.onNodeWithContentDescription(
            "Average visit, 1 minute 35 seconds, 25 seconds shorter than yesterday",
        ).assertExists()
    }

    @Test
    fun `the chart can be filtered on a pet, and the day card leads to History on its day`() {
        show(LitterFixtures.content)

        scrollTo("Today · 4 visits")
        compose.onNodeWithContentDescription("Chart of 4 visits, by time and duration").assertExists()
        compose.onAllNodesWithText("Tigrou", useUnmergedTree = true).onFirst().performClick()
        scrollTo("See all in History")
        compose.onNodeWithText("See all in History").performClick()

        assertEquals(listOf("pet:2", "history:1002:2026-11-15"), calls)
    }

    @Test
    fun `the strip reads each of the last seven days with its count, today selected, and picks one`() {
        show(LitterFixtures.content)
        compose.onNodeWithTag(PageTestTags.LIST).performScrollToNode(hasTestTag(DayCardTestTags.CARD))

        compose.onNodeWithTag(DayCardTestTags.day(Household.today))
            .assertContentDescriptionEquals("Today, Sunday 15 November, 4 visits")
            .assertIsSelected()
        compose.onNodeWithTag(DayCardTestTags.day(Household.today.minusDays(5)))
            .assertContentDescriptionEquals("Tuesday 10 November, 7 visits")
            .assertIsNotSelected()
        compose.onNodeWithTag(DayCardTestTags.day(Household.today.minusDays(4)))
            .assertContentDescriptionEquals("Wednesday 11 November, 0 visits")
        compose.onNodeWithTag(DayCardTestTags.day(Household.today.minusDays(7))).assertDoesNotExist()
        // The summary is the card's heading, its figures in words.
        compose.onNodeWithTag(DayCardTestTags.SUMMARY)
            .assert(hasContentDescription("Today, Sunday 15 November, 4 visits, average weight 5.5", substring = true))

        compose.onNodeWithTag(DayCardTestTags.day(Household.today.minusDays(5))).performClick()
        assertEquals(listOf("day:2026-11-10"), calls)
    }

    // The summary line keeps each of its parts on one line: their spaces are no-break spaces.
    @Test
    fun `a day picked on the strip shows its count, its chart and its last three cards`() {
        show(LitterFixtures.earlierDay)
        compose.onNodeWithTag(PageTestTags.LIST).performScrollToNode(hasTestTag(DayCardTestTags.HISTORY))

        compose.onNodeWithTag(DayCardTestTags.day(Household.today.minusDays(5))).assertIsSelected()
        compose.onNodeWithText("Tue 10 Nov · 7 visits", substring = true).assertExists()
        compose.onNodeWithContentDescription("Chart of 7 visits, by time and duration").assertExists()
        // Newest first: the last three of the seven, none of today's.
        listOf(1056L, 1055L, 1054L).forEach { compose.onNodeWithTag(ActivityTestTags.row(it)).assertExists() }
        compose.onNodeWithTag(ActivityTestTags.row(1053)).assertDoesNotExist()
        compose.onNodeWithTag(ActivityTestTags.row(16)).assertDoesNotExist()
        // The Today card still compares today with yesterday.
        compose.onNodeWithContentDescription("Visits, 4, 2 more than yesterday").assertExists()

        compose.onNodeWithText("See all in History").performClick()
        assertEquals(listOf("history:1002:2026-11-10"), calls)
    }

    @Test
    fun `a day without a visit says so, and lists nothing under its chart`() {
        show(LitterFixtures.content.copy(page = LitterFixtures.page(selected = Household.today.minusDays(4))))
        compose.onNodeWithTag(PageTestTags.LIST).performScrollToNode(hasTestTag(DayCardTestTags.HISTORY))

        compose.onNodeWithText("Wed 11 Nov · 0 visits").assertExists()
        compose.onNodeWithText("No visit that day.").assertExists()
        compose.onNodeWithTag(ActivityTestTags.row(16)).assertDoesNotExist()
    }

    @Test
    fun `a visit is one row, read as one sentence with the steps that followed it`() {
        show(LitterFixtures.content)
        scrollTo("Mochi spent")

        // Shown: the sentence with the weight, and each step under it with its time.
        compose.onNodeWithText("Mochi spent 1:35 · 4.3\u00A0kg", useUnmergedTree = true).assertExists()
        compose.onNodeWithText("${time(9, 47)} · Cleaning done", useUnmergedTree = true).assertExists()
        // The weight check and the mechanism's start are low-level steps the app does not show.
        compose.onNodeWithText("Weight check", substring = true, useUnmergedTree = true).assertDoesNotExist()
        // Read: one item for the visit and its steps, durations in words.
        compose.onNodeWithTag(ActivityTestTags.row(16)).assertContentDescriptionEquals(
            "${time(9, 45)}, Mochi spent 1 minute 35 seconds, 4.3\u00A0kg. " +
                "${time(9, 47)}, Cleaning done. ${time(9, 48)}, Deodorizing done",
        )
    }

    @Test
    fun `a failed step says so with its reason, and pets the box could not tell are a pet`() {
        show(LitterFixtures.content)
        scrollTo("Tigrou spent")

        compose.onNodeWithTag(ActivityTestTags.row(14))
            .assert(hasContentDescription("${time(6, 22)}, Deodorizing failed", substring = true))
        // Tigrou has no photo: its initial stands for it.
        compose.onNode(hasText("T") and hasAnyAncestor(hasTestTag(ActivityTestTags.row(14))), useUnmergedTree = true)
            .assertExists()
        // A pet seen stays a single row; the day card lists the last three cards only.
        compose.onNodeWithTag(ActivityTestTags.row(13)).assertContentDescriptionEquals("${time(5, 10)}, A pet came by")
        compose.onNodeWithTag(ActivityTestTags.row(11)).assertDoesNotExist()
    }

    @Test
    fun `a stopped cleaning says why, and a visit the box could not attribute is a pet's`() {
        // The day's earlier cards, once they are its last three.
        show(LitterFixtures.content.copy(page = LitterFixtures.page(today = LitterFixtures.todayItems.drop(3))))
        scrollTo("A pet spent")
        compose.onNodeWithTag(ActivityTestTags.row(10))
            .assert(hasContentDescription("${time(1, 22)}, Cleaning failed: bin full", substring = true))
        compose.onNodeWithTag(ActivityTestTags.row(9))
            .assertContentDescriptionEquals("${time(0, 40)}, A pet spent 40 seconds")
        // A scheduled cleaning stays a single row.
        compose.onNodeWithText("Cleaning done", useUnmergedTree = true).assertExists()
        compose.onNodeWithText("Periodic", useUnmergedTree = true).assertExists()
    }

    @Test
    fun `the shared action sheet keeps the everyday actions in view`() {
        show(LitterFixtures.content)

        compose.onNodeWithTag(DeviceTestTags.ACTION_SHEET).assertExists()
        compose.onNode(hasText("Scoop") and hasClickAction()).performClick()
        // Dump Litter is maintenance and destructive: behind More, not in the collapsed row.
        compose.onNodeWithText("Dump Litter").assertDoesNotExist()

        assertEquals(listOf("action:cleaning_start"), calls)
    }

    @Test
    fun `a destructive action is confirmed in the shared dialog naming it`() {
        val dump = LitterFixtures.actionsT4.first { it.key == "dump_litter" }
        show(LitterFixtures.content.copy(commands = CommandState(confirming = dump)))
        compose.mainClock.advanceTimeBy(CONFIRM_ARM_MS)

        compose.onNodeWithText("This cannot be undone", substring = true).assertExists()
        compose.onNode(hasText("Dump Litter") and hasClickAction() and hasAnyAncestor(isDialog())).performClick()

        assertEquals(listOf("confirm"), calls)
    }

    @Test
    fun `a Pura Max with its Pura Air shows the N60 level as a pill`() {
        show(LitterFixtures.withPuraAir)
        compose.onNodeWithContentDescription("Pura Air · N60, 63 %").performClick()

        assertEquals(listOf("hotspot:${DevicePart.PuraAirSpray}"), calls)
    }

    @Test
    fun `the Pura Air's pill shows its other readings and leads to its own screen`() {
        show(LitterFixtures.withPuraAir.copy(openPart = DevicePart.PuraAirSpray))
        compose.onNodeWithText("by the level it reports", substring = true).assertExists()
        // Its other reading, and the way to its own screen.
        compose.onNodeWithText("K3 Battery").assertExists()
        compose.onNodeWithText("88 %").assertExists()
        compose.onNodeWithText("Open the Pura Air K3").performClick()

        assertEquals(listOf("hotspot:null", "device:4001"), calls)
    }

    @Test
    fun `a hotspot pill opens its part`() {
        show(LitterFixtures.content)
        compose.onNodeWithContentDescription("Litter, 91 %").performClick()
        assertEquals(listOf("hotspot:${DevicePart.Litter}"), calls)
    }

    @Test
    fun `a hotspot's explanation offers the actions on that part, and no way to the settings`() {
        show(LitterFixtures.content.copy(openPart = DevicePart.Litter))
        compose.onNodeWithText("Top it up", substring = true).assertExists()
        compose.onNode(hasText("Level Litter") and hasAnyAncestor(isDialog())).performClick()
        compose.onNodeWithText("All settings").assertDoesNotExist()

        assertEquals(listOf("action:level_litter"), calls)
    }

    @Test
    fun `the header's gear is the way to the settings`() {
        show(LitterFixtures.content)

        compose.onNodeWithContentDescription("Settings").performClick()

        assertEquals(listOf("settings:1002"), calls)
    }

    @Test
    fun `a camera's live card plays in place, with sound, full screen and Talk, and never navigates`() {
        show(LitterFixtures.trouble, live = DeviceFixtures.liveCardUi(DeviceFixtures.liveCard, calls))
        // Shown on a started page: it plays.
        assertEquals(listOf("live-visible"), calls)

        compose.onNodeWithTag(LiveCardTestTags.CARD)
            .assertIsDisplayed()
            .assertContentDescriptionEquals("Live video of Purobot Ultra. Still from ${time(5, 10)}")
            .assert(hasClickAction().not())
        compose.onNodeWithTag(LiveCardTestTags.CARD).performClick()
        assertEquals("the middle of a card waiting for play is play", listOf("live-visible", "live-play"), calls)

        compose.onNodeWithContentDescription("Turn sound on").performClick()
        compose.onNodeWithContentDescription("Full screen").performClick()
        compose.onNodeWithTag(TalkTestTags.TALK).performSemanticsAction(SemanticsActions.OnClick)
        // Full screen is in place: no navigation, the page asks its ViewModel.
        assertEquals(listOf("live-visible", "live-play", "live-mute", "live-fullscreen", "talk-toggle"), calls)
        compose.onNodeWithContentDescription("Settings").assertExists()
    }

    @Test
    fun `a camera with no still yet still has its live card, and no picture of the device`() {
        show(LitterFixtures.trouble)

        compose.onNodeWithTag(LiveCardTestTags.CARD).assertContentDescriptionEquals("Live video of Purobot Ultra")
    }

    @Test
    fun `a camera's page shows only the parts that need attention, each opening its dialog`() {
        val page = LitterFixtures.trouble.page!!
        val alerts = page.hotspots.filter { it.attention }
        check(alerts.isNotEmpty() && alerts.size < page.hotspots.size) { "the fixture needs both kinds" }
        show(LitterFixtures.trouble)

        val pills = compose.onAllNodes(hasAnyAncestor(hasTestTag(PART_ALERTS)) and hasClickAction())
        assertEquals(alerts.size, pills.fetchSemanticsNodes().size)
        pills.onFirst().performClick()
        assertEquals(listOf("hotspot:${alerts.first().part}"), calls)
    }

    @Test
    fun `a camera's page whose parts are all fine shows none of them`() {
        val page = LitterFixtures.trouble.page!!
        val fine = page.copy(hotspots = page.hotspots.map { it.copy(attention = false) })
        show(LitterFixtures.trouble.copy(page = fine))

        compose.onNodeWithTag(PART_ALERTS).assertDoesNotExist()
    }

    @Test
    fun `full screen is the same card over the page, with its own way back, snapshot and Talk`() {
        val fullscreen = DeviceFixtures.liveCard.copy(fullscreen = true)
        show(LitterFixtures.trouble, live = DeviceFixtures.liveCardUi(fullscreen, calls))

        compose.onNodeWithTag(LiveCardTestTags.FULLSCREEN_VIEW).assertIsDisplayed()
        // The card and its full screen both show the video: the ViewModel counts them.
        assertEquals(listOf("live-visible", "live-visible"), calls)
        compose.onNodeWithTag(LiveCardTestTags.EXIT_FULLSCREEN).performClick()
        compose.onNodeWithContentDescription("Save a snapshot").performClick()
        assertEquals(listOf("live-visible", "live-visible", "live-exit", "live-snapshot"), calls)
    }

    @Test
    fun `a box without a camera has no live video`() {
        show(LitterFixtures.content, live = LiveCardUi(DeviceFixtures.liveCard))

        compose.onNodeWithTag(LiveCardTestTags.CARD).assertDoesNotExist()
    }

    @Test
    fun `a camera's page shows its recent clips, each opening its clip, the rest in History`() {
        val clips = DeviceFixtures.recentClips.copy(
            onOpenClip = { calls += "clip:${it.kind}" },
            onSeeAll = { calls += "all-clips" },
        )
        show(LitterFixtures.trouble, clips)

        val list = compose.onNodeWithTag(PageTestTags.LIST)
        list.performScrollToNode(hasTestTag(RecentClipsTestTags.SECTION))
        compose.onNodeWithText("Recent videos").assertIsDisplayed()
        compose.onNodeWithTag(RecentClipsTestTags.clip(12)).performClick()
        list.performScrollToNode(hasText("More videos in History"))
        compose.onNodeWithText("More videos in History").performClick()

        assertEquals(listOf("clip:Highlight", "all-clips"), calls)
    }

    @Test
    fun `a box without a camera has no recent clips`() {
        show(LitterFixtures.content, DeviceFixtures.recentClips)

        compose.onNodeWithTag(RecentClipsTestTags.SECTION).assertDoesNotExist()
    }

    @Test
    fun `mode chips say their state and write the other one`() {
        show(LitterFixtures.content)

        compose.onNodeWithText("Auto Clean · On", useUnmergedTree = true).assertExists()
        compose.onNodeWithTag(PageTestTags.mode("auto_work")).performClick()

        assertEquals(listOf("mode:auto_work:false"), calls)
    }

    @Test
    fun `a box in trouble says so in words, over the last known data, with the last command's banner`() {
        show(LitterFixtures.trouble)

        compose.onNodeWithText("Error: bin full", useUnmergedTree = true).assertExists()
        compose.onNodeWithContentDescription("Waste bin, Full, Needs attention").assertExists()
        compose.onNodeWithContentDescription("N60 spray, Missing, Needs attention").assertExists()
        compose.onNodeWithContentDescription("Litter, 12 %, Needs attention").assertExists()
        compose.onNodeWithText("Showing the last known data", substring = true).assertExists()
        compose.onNodeWithTag(DeviceTestTags.FEEDBACK).assertExists()
        compose.onNodeWithText("Sent to the device.", useUnmergedTree = true).assertExists()
    }

    @Test
    fun `a Pura Max says which part is open, in its status and on the day's cards`() {
        show(LitterFixtures.sideCoverOpen)

        // The status line, then the day's card.
        compose.onAllNodesWithText("Error: the side cover is not closed", useUnmergedTree = true).assertCountEquals(2)
        scrollTo("A pet spent")
        compose.onNodeWithTag(ActivityTestTags.row(21))
            .assert(hasContentDescription("Error: the side cover is not closed", substring = true))
        compose.onNodeWithTag(ActivityTestTags.row(20))
            .assert(hasContentDescription("Cleaning failed: the waste bin is not in place", substring = true))
    }

    @Test
    fun `with nothing cached and the server unreachable, it says so and offers to retry`() {
        show(LitterFixtures.gone.copy(refreshError = DomainError.Network("timeout")))

        compose.onNodeWithText("The server cannot be reached.").assertExists()
        compose.onNodeWithText("Retry").performClick()
        assertEquals(listOf("refresh"), calls)
    }

    @Test
    fun `a device the server no longer has, and the way back`() {
        show(LitterFixtures.gone)

        compose.onNodeWithText("This device is no longer on the server.").assertExists()
        compose.onNodeWithContentDescription("Back").performClick()
        assertEquals(listOf("back"), calls)
    }

    @Test
    fun `with a Pura Air linked, its light is a switch right after Deodorize, on as the box reports`() {
        show(LitterFixtures.withPuraAir)

        compose.onNodeWithTag(DeviceTestTags.actionSwitch("k3_light"))
            .assertIsDisplayed()
            .assertIsOn()
            .assertIsEnabled()
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Switch))
            .performClick()
        compose.onNodeWithText("Pura Air light").assertIsDisplayed()
        assertEquals(listOf("action:k3_light"), calls)
    }

    @Test
    fun `the Pura Air light is off when the box says so, and still pressable`() {
        val page = LitterFixtures.withPuraAir.page!!
        val off = page.copy(
            actions = page.actions.map {
                if (it.key ==
                    "k3_light"
                ) {
                    it.copy(switchedOn = false)
                } else {
                    it
                }
            },
        )
        show(LitterFixtures.withPuraAir.copy(page = off))

        compose.onNodeWithTag(DeviceTestTags.actionSwitch("k3_light")).assertIsOff().assertIsEnabled().performClick()
        assertEquals(listOf("action:k3_light"), calls)
    }

    @Test
    fun `a box without a Pura Air has no light switch`() {
        show(LitterFixtures.content)
        compose.onNodeWithTag(DeviceTestTags.actionSwitch("k3_light")).assertDoesNotExist()
    }

    @Test
    @Config(qualifiers = "fr-w411dp-h2400dp")
    fun `in French, it is the Pura Air's light`() {
        show(LitterFixtures.withPuraAir)
        compose.onNodeWithText("Lumière du Pura Air").assertIsDisplayed()
    }

    private fun working(device: Device, dump: DumpRun? = null, maintenance: MaintenanceStage? = null) =
        LitterFixtures.working(LitterFixtures.work(device, dump, maintenance))

    @Test
    fun `a running cycle shows its time, an estimate of what is left, and Pause`() {
        show(working(LitterFixtures.dumping, LitterFixtures.asked()))
        compose.onNodeWithText("Emptying the drum").assertIsDisplayed()
        compose.onNodeWithText("Running for 1:12").assertIsDisplayed()
        compose.onNodeWithText("Estimated time left: about 5 min").assertIsDisplayed()
        compose.onNodeWithTag(LitterWorkTestTags.action("pause")).performClick()
        compose.onNodeWithText("See the steps").performClick()
        assertEquals(listOf("action:pause", "dump-guide:1002"), calls)
    }

    @Test
    fun `a paused cycle says why, what to check, and resumes`() {
        show(working(LitterFixtures.paused))
        compose.onNodeWithText("Paused: a pet came near").assertIsDisplayed()
        compose.onNodeWithText("check that no pet", substring = true).assertIsDisplayed()
        compose.onNodeWithTag(LitterWorkTestTags.action("resume")).performClick()
        assertEquals(listOf("action:resume"), calls)
    }

    @Test
    fun `maintenance says since when, and the way out is on the banner and first in the sheet`() {
        show(working(LitterFixtures.inMaintenance))
        compose.onNodeWithText("In maintenance").assertIsDisplayed()
        compose.onNodeWithText("25 min", substring = true).assertIsDisplayed()
        compose.onNodeWithTag(LitterWorkTestTags.action("maintenance_stop")).performClick()
        compose.onNode(
            hasText("Exit Maintenance") and hasAnyAncestor(hasTestTag(DeviceTestTags.ACTION_SHEET)),
        ).performClick()
        compose.onNodeWithTag(LitterWorkTestTags.MAINTENANCE).assertIsDisplayed()
        assertEquals(listOf("action:maintenance_stop", "action:maintenance_stop"), calls)
    }

    @Test
    fun `an exit the box did not confirm keeps the banner and offers to try again`() {
        show(working(LitterFixtures.inMaintenance, maintenance = MaintenanceStage.ExitUnconfirmed))
        compose.onNodeWithText("In maintenance").assertIsDisplayed()
        compose.onNodeWithText("did not confirm", substring = true).assertIsDisplayed()
        compose.onNodeWithText("Try again").performClick()
        assertEquals(listOf("action:maintenance_stop"), calls)
    }

    @Test
    fun `after an emptying the remover's card stays until Done, and offers what comes next`() {
        show(working(LitterFixtures.emptied, LitterFixtures.asked()))
        compose.onNodeWithText("Emptied in 5:37").assertIsDisplayed()
        compose.onNodeWithText("Clean the drum").performClick()
        compose.onNode(hasText("Add litter") and hasAnyAncestor(hasTestTag(LitterWorkTestTags.DUMP))).performClick()
        compose.onNodeWithText("Done").performClick()
        assertEquals(listOf("action:maintenance_start", "add-litter:1002", "dump-done"), calls)
    }

    @Test
    fun `dumping opens the guide the first times, and a model without verified steps only confirms`() {
        val state = mutableStateOf(working(LitterFixtures.pura))
        compose.setContent { PkTheme { LitterScreen(state.value, navigation, callbacks) } }
        fun dump() {
            compose.onNodeWithTag(DeviceTestTags.SHEET_MORE).performClick()
            compose.onNodeWithText("Dump Litter").performScrollTo().performClick()
        }
        dump()
        state.value = working(LitterFixtures.pura.copy(type = "t6"))
        dump()
        state.value = working(LitterFixtures.pura).let { it.copy(work = it.work?.copy(dumpStepsKnown = true)) }
        dump()
        assertEquals(
            listOf("hotspot:null", "dump-guide:1002", "action:dump_litter", "action:dump_litter"),
            calls,
        )
    }

    @Test
    fun `the short confirmation recalls the steps and leads back to them`() {
        val dump = LitterFixtures.actionsT4.first { it.key == "dump_litter" }
        show(working(LitterFixtures.pura).copy(commands = CommandState(confirming = dump)))
        compose.onNodeWithText("A new bag is in the waste bin").assertIsDisplayed()
        compose.onNodeWithText("Take the remover off").assertIsDisplayed()
        compose.onNodeWithText("See the steps again").performClick()
        assertEquals(listOf("dismiss", "dump-guide:1002"), calls)
    }
}

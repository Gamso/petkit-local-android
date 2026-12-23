package org.petkitlocal.android

import android.app.NotificationManager
import android.service.notification.StatusBarNotification
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isEnabled
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextClearance
import androidx.compose.ui.test.performTextInput
import androidx.core.app.NotificationCompat
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.petkitlocal.core.designsystem.component.PkConfirmTestTags
import org.petkitlocal.core.e2e.MockOnly
import org.petkitlocal.core.e2e.MockServer
import org.petkitlocal.core.e2e.TestServer
import org.petkitlocal.core.e2e.TestServerRule
import org.petkitlocal.feature.auth.SignInTestTags
import org.petkitlocal.feature.device.common.DeviceTestTags
import org.petkitlocal.feature.device.litter.LitterWorkTestTags
import org.petkitlocal.feature.device.litter.PageTestTags
import org.petkitlocal.feature.home.HomeTestTags
import org.petkitlocal.push.MaintenanceNotifications

/**
 * What a litter box needs hands for, end to end against the mock's Pura Max 2 (issue #155): the
 * emptying is guided the first time and confirmed in short once it was done; maintenance shows
 * on Home and on the page whoever asked for it, and is ended from either; adding litter goes
 * through maintenance and back; a maintenance left on is reminded of, and ended from the
 * notification.
 */
@MockOnly("the mock's Pura Max 2, its drum and its maintenance")
@OptIn(ExperimentalTestApi::class) // waitUntil...Exists
@RunWith(AndroidJUnit4::class)
class LitterCareFlowTest {
    @get:Rule(order = 0)
    val server = TestServerRule()

    @get:Rule(order = 1)
    val compose = createAndroidComposeRule<MainActivity>()

    @Test
    fun theFirstEmptyingIsGuidedAndTheNextOneConfirmedInShort() {
        signIn()
        openBox()
        askForDump()

        // Never done from this phone: the steps, one by one, and nothing sent before the third.
        press("The bag is in place")
        press("It holds")
        press("Dump the litter")
        waitFor(hasText("Emptying"))
        // The mock's drum is empty a few seconds later; the box cannot tell that the remover is off.
        waitFor(hasText("Take the magnetic remover off"))
        press("Done")

        // Back on the page. The steps are known now: a short confirmation, which leads back to them.
        waitFor(hasTestTag(DeviceTestTags.STATUS))
        compose.waitUntilDoesNotExist(hasTestTag(LitterWorkTestTags.DUMP), TIMEOUT_MS)
        askForDump()
        waitFor(hasTestTag(PkConfirmTestTags.CONFIRM))
        press("See the steps again")
        waitFor(hasText("Put in a new bag"))
    }

    @Test
    fun maintenanceShowsWhoeverAskedForItAndIsEndedFromHome() {
        signIn()
        waitFor(hasTestTag(HomeTestTags.device(PURA_MAX)))
        // From the box's own buttons, ten minutes ago.
        MockServer.control("PUT", "devices/$PURA_MAX/maintenance", """{"on":true,"ago_sec":600}""")
        waitFor(hasTestTag(HomeTestTags.maintenance(PURA_MAX)))

        openBox()
        waitFor(hasTestTag(LitterWorkTestTags.MAINTENANCE))
        waitFor(hasText("In maintenance"))
        compose.runOnUiThread { compose.activity.onBackPressedDispatcher.onBackPressed() }

        waitFor(hasTestTag(HomeTestTags.exitMaintenance(PURA_MAX)))
        compose.onNodeWithTag(HomeTestTags.exitMaintenance(PURA_MAX)).tap()
        compose.waitUntilDoesNotExist(hasTestTag(HomeTestTags.maintenance(PURA_MAX)), TIMEOUT_MS)
    }

    @Test
    fun addingLitterGoesThroughMaintenanceAndEndsWithTheDrumLevel() {
        signIn()
        openBox()
        compose.onNodeWithTag(DeviceTestTags.SHEET_MORE).performClick()
        press("Add litter", within = DeviceTestTags.ACTION_SHEET)

        waitFor(hasText("Put the box in maintenance"))
        press("Enter Maintenance")
        // The next step comes with the box's report, not with the tap.
        press("The litter is in")
        press("Exit Maintenance")
        press("Level Litter")
        waitFor(hasText("The box is back in service."))
    }

    @Test
    fun aMaintenanceLeftOnIsRemindedOfAndEndedFromTheNotification() {
        manager.cancelAll()
        signIn()
        waitFor(hasTestTag(HomeTestTags.device(PURA_MAX)))
        MockServer.control("PUT", "devices/$PURA_MAX/maintenance", """{"on":true,"ago_sec":2400}""")

        val reminder = waitForReminder()
        assertEquals(
            "Pura Max 2 is still in maintenance",
            reminder.notification.extras.getString(NotificationCompat.EXTRA_TITLE),
        )
        reminder.notification.actions.single().actionIntent.send()
        compose.waitUntil(TIMEOUT_MS) { reminders().isEmpty() }
        compose.waitUntilDoesNotExist(hasTestTag(HomeTestTags.maintenance(PURA_MAX)), TIMEOUT_MS)
    }

    private val manager = InstrumentationRegistry.getInstrumentation().targetContext
        .getSystemService(NotificationManager::class.java)

    private fun reminders(): List<StatusBarNotification> =
        manager.activeNotifications.filter { it.tag == MaintenanceNotifications.TAG }

    private fun waitForReminder(): StatusBarNotification {
        compose.waitUntil(TIMEOUT_MS) { reminders().isNotEmpty() }
        return reminders().single()
    }

    private fun askForDump() {
        compose.onNodeWithTag(DeviceTestTags.SHEET_MORE).performClick()
        press("Dump Litter", within = DeviceTestTags.ACTION_SHEET)
    }

    /** Presses the button that says [text] once it is there and takes taps, [within] a tagged node if given. */
    private fun press(text: String, within: String? = null) {
        val button = hasText(text) and hasClickAction() and isEnabled()
        val matcher = if (within == null) button else button and hasAnyAncestor(hasTestTag(within))
        waitFor(matcher)
        compose.onNode(matcher).tap()
    }

    private fun openBox() {
        val card = hasTestTag(HomeTestTags.device(PURA_MAX))
        waitFor(hasTestTag(HomeTestTags.LIST))
        waitFor(card)
        compose.onNodeWithTag(HomeTestTags.LIST).performScrollToNode(card)
        compose.onNode(card).performClick()
        waitFor(hasTestTag(DeviceTestTags.STATUS))
        waitFor(hasTestTag(PageTestTags.LIST))
    }

    private fun signIn() {
        waitFor(hasTestTag(SignInTestTags.SCREEN))
        compose.onNodeWithTag(SignInTestTags.ADDRESS).performTextClearance()
        compose.onNodeWithTag(SignInTestTags.ADDRESS).performTextInput(TestServer.address)
        compose.onNodeWithTag(SignInTestTags.PASSWORD).performTextInput(TestServer.password)
        waitFor(hasTestTag(SignInTestTags.SUBMIT) and isEnabled())
        compose.onNodeWithTag(SignInTestTags.SUBMIT).performScrollTo().performClick()
        compose.waitUntilDoesNotExist(hasTestTag(SignInTestTags.SCREEN), TIMEOUT_MS)
    }

    /** Through the node's own click action: a list item may sit under the action sheet. */
    private fun SemanticsNodeInteraction.tap() {
        performSemanticsAction(SemanticsActions.OnClick)
    }

    private fun waitFor(matcher: SemanticsMatcher) {
        compose.waitUntilAtLeastOneExists(matcher, TIMEOUT_MS)
    }

    private companion object {
        const val PURA_MAX = 1002L

        // Leaving maintenance from the notification waits fifteen seconds before it asks the server.
        const val TIMEOUT_MS = 40_000L
    }
}

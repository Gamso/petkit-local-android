package org.petkitlocal.android

import android.Manifest
import android.os.Build
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isEnabled
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextClearance
import androidx.compose.ui.test.performTextInput
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import dagger.hilt.android.EntryPointAccessors
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.petkitlocal.core.domain.drinksync.DrinkRecord
import org.petkitlocal.core.e2e.MockOnly
import org.petkitlocal.core.e2e.MockServer
import org.petkitlocal.core.e2e.TestServer
import org.petkitlocal.core.e2e.TestServerRule
import org.petkitlocal.feature.auth.SignInTestTags
import org.petkitlocal.feature.device.common.ActivityTestTags
import org.petkitlocal.feature.device.common.DeviceTestTags
import org.petkitlocal.feature.device.fountain.FountainTestTags
import org.petkitlocal.feature.device.litter.PageTestTags
import org.petkitlocal.feature.home.HomeTestTags

/**
 * A CTW3's drink history synced over the phone's Bluetooth (issues #104, #122), end to end against
 * the mock. The permissions are granted, so the EverSweet Max 2's page syncs as it opens: on an
 * emulator its sync line says why it cannot (no Bluetooth, Bluetooth off, or no fountain in range:
 * whichever this emulator has) and still takes a tap; with a scripted fountain in place of the
 * radio, the drinks reach the server and the page's activity, a tap syncs again and finds nothing
 * new, and a fountain whose secret the server lacks says so with the server's words.
 */
@MockOnly("the mock's CTW3, its pairing secret and its control API")
@OptIn(ExperimentalTestApi::class) // waitUntil...Exists
@RunWith(AndroidJUnit4::class)
class DrinkSyncFlowTest {
    /** The server cuts its days in the mock's time zone, and the page asks for the phone's today. */
    @get:Rule(order = 0)
    val zone = DevicePagesFlowTest.TimeZoneRule(MOCK_ZONE)

    @get:Rule(order = 1)
    val server = TestServerRule()

    @get:Rule(order = 2)
    val compose = createAndroidComposeRule<MainActivity>()

    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val bluetooth: EndToEndBleTransport
        get() = EntryPointAccessors.fromApplication(
            instrumentation.targetContext.applicationContext,
            EndToEndEntryPoint::class.java,
        ).bleTransport()

    @Before
    fun allowBluetooth() {
        val permissions = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            listOf(Manifest.permission.BLUETOOTH_SCAN, Manifest.permission.BLUETOOTH_CONNECT)
        } else {
            listOf(Manifest.permission.ACCESS_FINE_LOCATION)
        }
        permissions.forEach {
            instrumentation.uiAutomation.grantRuntimePermission(instrumentation.targetContext.packageName, it)
        }
    }

    @After
    fun backToTheRadio() {
        bluetooth.replacement = null
    }

    @Test
    fun theLineSaysWhyTheEmulatorCannotSync() {
        bluetooth.replacement = null
        signIn()
        openFountain()

        // Started by itself. Whatever this emulator's Bluetooth is: none, off, or on with no
        // fountain in range (a scan gives up after PetKit's 30 s).
        val reasons = listOf("No Bluetooth LE on this phone", "Bluetooth is off", "Fountain not found")
        compose.waitUntil(SCAN_TIMEOUT_MS) { lineTexts().any { it in reasons } }
        // Still tappable: what keeps it from syncing is said, never a grey control.
        waitFor(line() and hasText("Tap to retry", substring = true) and isEnabled())
    }

    @Test
    fun aFountainNearbySyncsItsDrinksIntoTheServerAndThePage() {
        val now = System.currentTimeMillis() / MS_PER_S - CLOCK_EPOCH
        // Just now: minutes ago would be yesterday in a run just after midnight.
        val fountain = ScriptedFountainTransport(SECRET, listOf(DrinkRecord(now - 60, 21), DrinkRecord(now - 30, 34)))
        bluetooth.replacement = fountain
        signIn()
        openFountain()

        // Synced as the page opened, without a tap.
        waitFor(line() and hasText("Done: 2 new drinks"))
        waitFor(line() and hasText("Last synced today at", substring = true))
        assertEquals(listOf(MAC), fountain.connectedTo)
        // Its firmware came with the sync, through the server.
        waitFor(hasText("Firmware 1.111"))
        // The drinks are on the server, and on the page: today's activity lists both.
        compose.onNodeWithTag(PageTestTags.LIST).performScrollToNode(hasTestTag(ActivityTestTags.CARD))
        compose.waitUntil(TIMEOUT_MS) { activityRows() == 2 }

        // Synced again by a tap: the fountain still holds them, the server already has them.
        compose.onNodeWithTag(PageTestTags.LIST).performScrollToNode(line())
        compose.onNode(line()).performClick()
        waitFor(line() and hasText("Done: no new drinks"))
    }

    @Test
    fun aFountainWhoseSecretTheServerLacksSaysWhatToDo() {
        MockServer.control("PUT", "devices/$CTW3/ble-secret", """{"secret": null}""")
        val fountain = ScriptedFountainTransport(SECRET, emptyList())
        bluetooth.replacement = fountain
        signIn()
        openFountain()

        waitFor(line() and hasText("No pairing key on the server"))
        waitFor(line() and hasText("Import from PetKit", substring = true))
        assertEquals(emptyList<String>(), fountain.connectedTo)
    }

    /** The header's sync line, its status and detail merged into it. */
    private fun line() = hasTestTag(FountainTestTags.DRINK_SYNC)

    private fun lineTexts(): List<String> = compose.onAllNodes(line())
        .fetchSemanticsNodes()
        .flatMap { node -> node.config.getOrNull(SemanticsProperties.Text).orEmpty().map { it.text } }

    private fun activityRows(): Int = compose.onAllNodes(
        SemanticsMatcher("an activity row") { node ->
            node.config.getOrNull(SemanticsProperties.TestTag)?.startsWith("device:activity:") == true
        },
        useUnmergedTree = true,
    ).fetchSemanticsNodes().size

    /** From Home to the EverSweet Max 2's page, its sync line at the top. */
    private fun openFountain() {
        waitFor(hasTestTag(HomeTestTags.device(FIRST_CARD)))
        val card = hasTestTag(HomeTestTags.device(CTW3))
        compose.onNodeWithTag(HomeTestTags.LIST).performScrollToNode(card)
        compose.onNode(card).performClick()
        waitFor(hasTestTag(DeviceTestTags.STATUS))
        waitFor(line())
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

    private fun waitFor(matcher: SemanticsMatcher) {
        compose.waitUntilAtLeastOneExists(matcher, TIMEOUT_MS)
    }

    private companion object {
        const val FIRST_CARD = 1001L
        const val CTW3 = 3003L
        const val MOCK_ZONE = "Europe/Paris"

        /** The mock's CTW3 (mock-server Seed): its address and its pairing secret's bytes. */
        const val MAC = "A4:C1:38:00:0B:BB"
        val SECRET =
            byteArrayOf(0, 0, 0xA1.toByte(), 0xB2.toByte(), 0xC3.toByte(), 0xD4.toByte(), 0xE5.toByte(), 0xF6.toByte())

        const val CLOCK_EPOCH = 946_684_800L
        const val MS_PER_S = 1000L
        const val TIMEOUT_MS = 30_000L

        /** PetKit's 30 s scan, then the line's answer. */
        const val SCAN_TIMEOUT_MS = 60_000L
    }
}

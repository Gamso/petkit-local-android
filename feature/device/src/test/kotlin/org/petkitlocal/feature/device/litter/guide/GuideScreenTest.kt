package org.petkitlocal.feature.device.litter.guide

import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasStateDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.petkitlocal.core.designsystem.theme.PkTheme
import org.petkitlocal.feature.device.litter.LitterWorkTestTags
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** The two guides' screens: each button does what it says, and TalkBack hears the step without the drawing. */
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "w411dp-h900dp")
class GuideScreenTest {
    @get:Rule
    val compose = createComposeRule()

    private val calls = mutableListOf<String>()

    private fun showDump(name: String) = compose.setContent {
        PkTheme {
            DumpGuideScreen(
                GuideFixtures.dump.getValue(name),
                DumpGuideCallbacks(
                    onPrepared = { calls += "prepared" },
                    onDump = { calls += "dump" },
                    onAction = { calls += it.key },
                    onStartAgain = { calls += "again" },
                    onTakeOff = { calls += "take off" },
                    onLeave = { calls += "leave" },
                    onDone = { calls += "done" },
                    onAddLitter = { calls += "add litter" },
                ),
            )
        }
    }

    private fun press(vararg labels: String) = labels.forEach { compose.onNodeWithText(it).performClick() }

    @Test
    fun `the step says where it is and what to do, and is read out when it changes`() {
        showDump("1_bag")
        compose.onNodeWithText("Step 1 of 5").assertIsDisplayed()
        compose.onNodeWithText("Put in a new bag")
            .assert(SemanticsMatcher.keyIsDefined(SemanticsProperties.Heading))
            .assert(SemanticsMatcher.keyIsDefined(SemanticsProperties.LiveRegion))
        press("The bag is in place")
        assertEquals(listOf("prepared"), calls)
    }

    @Test
    fun `the last step before says what cannot be undone, and its button does it`() {
        showDump("3_ready")
        compose.onNodeWithText("This cannot be undone", substring = true).assertIsDisplayed()
        press("Dump the litter")
        assertEquals(listOf("dump"), calls)
    }

    @Test
    fun `paused, the main button resumes`() {
        showDump("4_paused")
        compose.onNodeWithTag(LitterWorkTestTags.action("resume")).performClick()
        press("Leave for now")
        assertEquals(listOf("resume", "leave"), calls)
    }

    @Test
    fun `a full bin starts again or goes on to the remover`() {
        showDump("4_bin_full")
        press("Start emptying again", "Take the remover off")
        assertEquals(listOf("again", "take off"), calls)
    }

    @Test
    fun `the remover off, the guide is done or goes on with litter`() {
        showDump("5_take_off")
        press("Done", "Add litter")
        assertEquals(listOf("done", "add litter"), calls)
    }

    @Test
    fun `the litter's checklist says each step's state in words`() {
        compose.setContent {
            PkTheme {
                AddLitterScreen(
                    GuideFixtures.addLitter.getValue("2_pour"),
                    AddLitterCallbacks(onPoured = { calls += "poured" }),
                )
            }
        }
        compose.onNode(hasText("Put the box in maintenance") and hasStateDescription("Done")).assertExists()
        compose.onNode(hasText("Pour the litter") and hasStateDescription("To do now")).assertExists()
        compose.onNode(hasText("Level the litter") and hasStateDescription("Later")).assertExists()
        press("The litter is in")
        assertEquals(listOf("poured"), calls)
    }
}

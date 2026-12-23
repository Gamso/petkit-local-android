// RoborazziComposeOptions is how Roborazzi varies locale, night mode and font scale.
@file:OptIn(ExperimentalRoborazziApi::class)

package org.petkitlocal.feature.device.litter.guide

import androidx.compose.runtime.Composable
import com.github.takahirom.roborazzi.ExperimentalRoborazziApi
import com.github.takahirom.roborazzi.captureRoboImage
import org.junit.Test
import org.junit.runner.RunWith
import org.petkitlocal.core.designsystem.theme.PkTheme
import org.petkitlocal.core.testing.ScreenshotVariant
import org.robolectric.ParameterizedRobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * The emptying and "Add litter" guides (issue #155), each step in light English and dark French;
 * the two longest ones in every variant, 130 % font scale included.
 */
@RunWith(ParameterizedRobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w360dp-h740dp-xhdpi", sdk = [36])
class GuideScreenshotTest(private val variant: ScreenshotVariant) {
    @Test
    fun dump() = GuideFixtures.dump.filterKeys(::isCaptured).forEach { (name, state) ->
        capture("guide_dump_$name") { DumpGuideScreen(state, DumpGuideCallbacks()) }
    }

    @Test
    fun addLitter() = GuideFixtures.addLitter.filterKeys(::isCaptured).forEach { (name, state) ->
        capture("guide_add_litter_$name") { AddLitterScreen(state, AddLitterCallbacks()) }
    }

    private fun isCaptured(name: String): Boolean =
        name in EVERY_VARIANT || variant.toString() in setOf("light_en_100", "dark_fr_100")

    private fun capture(name: String, content: @Composable () -> Unit) {
        captureRoboImage(
            filePath = "src/test/screenshots/${name}_$variant.png",
            roborazziComposeOptions = variant.options(),
        ) {
            PkTheme { content() }
        }
    }

    companion object {
        /** The paused card with its checks, and the step with the longest text over the checklist. */
        private val EVERY_VARIANT = setOf("4_paused", "1_enter")

        @JvmStatic
        @ParameterizedRobolectricTestRunner.Parameters(name = "{0}")
        fun variants(): List<ScreenshotVariant> = ScreenshotVariant.all
    }
}

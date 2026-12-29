// RoborazziComposeOptions is how Roborazzi varies locale, night mode and font scale.
@file:OptIn(ExperimentalRoborazziApi::class)

package org.petkitlocal.feature.device.feeder

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.github.takahirom.roborazzi.ExperimentalRoborazziApi
import com.github.takahirom.roborazzi.captureRoboImage
import java.time.DayOfWeek
import org.junit.Test
import org.junit.runner.RunWith
import org.petkitlocal.core.designsystem.theme.PkTheme
import org.petkitlocal.core.domain.devicepage.DevicePart
import org.petkitlocal.core.testing.ScreenshotVariant
import org.petkitlocal.core.ui.PreviewImages
import org.petkitlocal.feature.device.DeviceFixtures
import org.petkitlocal.feature.device.DeviceNavigation
import org.petkitlocal.feature.device.common.LiveCardUi
import org.petkitlocal.feature.device.common.RecentClipsUi
import org.petkitlocal.feature.device.litter.HotspotDialogContent
import org.robolectric.ParameterizedRobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * The feeder page in light/dark x EN/FR, the busiest state (the dual hopper, paused, offline)
 * also at 130 %: a single hopper with its plan and a one-off feed, the dual one; the weekly plan's
 * week and day, a meal's sheet with its problem, "apply to other days", and the serve sheet now
 * and for later (issue #128); the dual hopper's sheet expanded and the food pill's dialog, where
 * Food Replenished says what it does (Gamso/petkit-local#215).
 */
@RunWith(ParameterizedRobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
// Phone width, tall enough for the whole page. SDK 36: see LitterScreenshotTest.
@Config(qualifiers = "w360dp-h1900dp-xhdpi", sdk = [36])
class FeederScreenshotTest(private val variant: ScreenshotVariant) {
    @Test
    fun single() {
        if (variant.fontScale == 1f) capture("feeder_single") { Screen(FeederFixtures.single) }
    }

    /** Taller: a camera feeder's Today adds its meals eaten and their chart (#68). */
    @Test
    @Config(qualifiers = "w360dp-h2800dp-xhdpi", sdk = [36])
    fun dualPaused() = capture("feeder_dual_paused") {
        PreviewImages {
            Screen(FeederFixtures.dualPaused, DeviceFixtures.recentClips, LiveCardUi(DeviceFixtures.liveCard))
        }
    }

    /** A YumShare Dual-Hopper 2 (app issue #81): its own name, photo and pills. */
    @Test
    @Config(qualifiers = "w360dp-h2800dp-xhdpi", sdk = [36])
    fun dualHopper2() {
        if (variant.fontScale != 1f) return
        capture("feeder_dual_hopper_2") { PreviewImages { Screen(FeederFixtures.dualHopper2) } }
    }

    /** The Dual-Hopper's sheet expanded: Food Replenished says what it really does (Gamso/petkit-local#215). */
    @Test
    @Config(qualifiers = "w360dp-h2800dp-xhdpi", sdk = [36])
    fun dualSheet() {
        if (variant.fontScale != 1f) return
        capture("feeder_dual_sheet") { PreviewImages { Screen(FeederFixtures.dualHopper2, expanded = true) } }
    }

    /** The food pill's dialog on a single hopper, Food Replenished with what it does under it. */
    @Test
    fun foodHotspot() {
        if (variant.fontScale != 1f) return
        val hotspot = FeederFixtures.single.page!!.hotspots.first { it.part == DevicePart.Food }
        capture("feeder_food_hotspot") {
            Box(Modifier.background(PkTheme.colors.background).padding(16.dp)) {
                HotspotDialogContent(hotspot, sending = emptySet(), onAction = {}, onDismiss = {})
            }
        }
    }

    @Test
    fun week() = editor("feeder_plan_week", FeederFixtures.week)

    @Test
    fun day() = editor("feeder_plan_day", FeederFixtures.day)

    @Test
    fun everyDay() = editor("feeder_plan_every_day", FeederFixtures.week.apply(PlanEdit.OpenAllDays(DayOfWeek.SUNDAY)))

    @Test
    fun mealSheet() = sheet("feeder_meal_sheet") { MealSheet(FeederFixtures.mealSheet, onEdit = {}) }

    @Test
    fun applyDays() {
        if (variant.fontScale != 1f) return
        val draft = FeederFixtures.applying
        capture("feeder_apply_days") {
            Box(Modifier.background(PkTheme.colors.background).padding(16.dp)) {
                ApplyDays(draft, draft.day!!, draft.day.applying!!, saving = false, callbacks = PlanEditorCallbacks())
            }
        }
    }

    @Test
    fun serveNow() = sheet("feeder_serve_now") {
        ServeSheet(FeederFixtures.serveNow, FeederFixtures.hoppers, FeederFixtures.today, false, {}, {}, {})
    }

    @Test
    fun serveLater() = sheet("feeder_serve_later") {
        ServeSheet(FeederFixtures.serveLater, FeederFixtures.hoppers, FeederFixtures.today, false, {}, {}, {})
    }

    private fun editor(name: String, draft: PlanDraft) {
        if (variant.fontScale != 1f) return
        capture(name) {
            PlanEditor(
                draft,
                java.time.DayOfWeek.SUNDAY,
                active = false,
                activeSending = false,
                saving = false,
                PlanEditorCallbacks(),
            )
        }
    }

    /** A sheet's content on the sheet's own colour, as it sits over the page. */
    private fun sheet(name: String, content: @Composable () -> Unit) {
        if (variant.fontScale != 1f) return
        capture(name) {
            Surface(color = PkTheme.colors.surface, contentColor = PkTheme.colors.onSurface) {
                Box(Modifier.padding(top = 16.dp)) { content() }
            }
        }
    }

    @Composable
    private fun Screen(
        state: FeederUiState,
        clips: RecentClipsUi? = null,
        live: LiveCardUi = LiveCardUi(),
        expanded: Boolean = false,
    ) = FeederScreen(
        state,
        DeviceNavigation(),
        FeederCallbacks(),
        initiallyExpanded = expanded,
        clips = clips,
        live = live,
    )

    private fun capture(name: String, content: @Composable () -> Unit) {
        captureRoboImage(
            filePath = "src/test/screenshots/${name}_$variant.png",
            roborazziComposeOptions = variant.options(),
        ) {
            PkTheme { content() }
        }
    }

    companion object {
        @JvmStatic
        @ParameterizedRobolectricTestRunner.Parameters(name = "{0}")
        fun variants(): List<ScreenshotVariant> = ScreenshotVariant.all
    }
}

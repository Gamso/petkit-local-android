// RoborazziComposeOptions is how Roborazzi varies locale, night mode and font scale.
@file:OptIn(ExperimentalRoborazziApi::class)

package org.petkitlocal.feature.device.litter

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.github.takahirom.roborazzi.ExperimentalRoborazziApi
import com.github.takahirom.roborazzi.captureRoboImage
import org.junit.Test
import org.junit.runner.RunWith
import org.petkitlocal.core.designsystem.component.PkConfirmDialogContent
import org.petkitlocal.core.designsystem.theme.PkTheme
import org.petkitlocal.core.domain.devicepage.DevicePart
import org.petkitlocal.core.domain.litter.MaintenanceStage
import org.petkitlocal.core.testing.Household
import org.petkitlocal.core.testing.ScreenshotVariant
import org.petkitlocal.core.ui.PreviewImages
import org.petkitlocal.core.ui.rememberServerLabels
import org.petkitlocal.feature.device.DeviceFixtures
import org.petkitlocal.feature.device.DeviceNavigation
import org.petkitlocal.feature.device.R
import org.petkitlocal.feature.device.common.LiveCardUi
import org.petkitlocal.feature.device.common.RecentClipsUi
import org.robolectric.ParameterizedRobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * The litter box page in light/dark x EN/FR, the busiest state also at 130 % font scale: a Pura
 * Max with its day (and its day card alone, an earlier day picked), a Purobot Ultra in trouble with
 * its live card's still, its actions unfolded and its recent clips, and a hotspot's explanation.
 * The golden images are in src/test/screenshots.
 */
@RunWith(ParameterizedRobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
// Phone width, tall enough for the whole page. SDK 36: Robolectric's SDK 37 graphics capture
// some images blank (ComponentScreenshotTest).
@Config(qualifiers = "w360dp-h1700dp-xhdpi", sdk = [36])
class LitterScreenshotTest(private val variant: ScreenshotVariant) {
    /** Mochi's photo is drawn as a placeholder: the capture fetches nothing. */
    @Test
    fun content() = capture("litter_content") { PreviewImages { Screen(LitterFixtures.content) } }

    /** The still and the clips' thumbnails are drawn as placeholders: the capture fetches nothing. */
    @Test
    fun trouble() {
        if (variant.fontScale == 1f) {
            capture("litter_trouble") {
                PreviewImages {
                    Screen(
                        LitterFixtures.trouble,
                        expanded = true,
                        clips = DeviceFixtures.recentClips,
                        live = LiveCardUi(DeviceFixtures.liveCard),
                    )
                }
            }
        }
    }

    /** A Pura Max with its Pura Air's N60, and that pill's dialog: EN light and FR dark. */
    @Test
    fun puraAir() {
        if (variant.toString() !in setOf("light_en_100", "dark_fr_100")) return
        capture("litter_pura_air") { PreviewImages { Screen(LitterFixtures.withPuraAir) } }
        val hotspot = LitterFixtures.withPuraAir.page!!.hotspots.first { it.part == DevicePart.PuraAirSpray }
        capture("litter_pura_air_hotspot") {
            Box(Modifier.background(PkTheme.colors.background).padding(16.dp)) {
                HotspotDialogContent(
                    hotspot,
                    sending = emptySet(),
                    onAction = {},
                    onDismiss = {},
                    accessory = LitterFixtures.puraAir,
                )
            }
        }
    }

    /**
     * A Pura Max 2 with its Pura Air (app issue #81): its own name, its own photo, and its pills
     * where that photo has its parts, the N60 on the left of the box.
     */
    @Test
    fun puraMax2() {
        if (variant.fontScale != 1f) return
        capture("litter_pura_max_2") { PreviewImages { Screen(LitterFixtures.puraMax2WithPuraAir) } }
    }

    /**
     * The Pura Max 2's Pura Air light (issue #100), off as the box reports it, with the sheet
     * unfolded: right after Deodorize in the row, a switch like the others' tiles. The page above
     * shows it on (litter_pura_max_2).
     */
    @Test
    fun puraAirLightOff() {
        if (variant.fontScale != 1f) return
        val state = LitterFixtures.puraMax2WithPuraAir
        val page = state.page!!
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
        capture("litter_k3_light_off") {
            PreviewImages { Screen(state.copy(page = off), expanded = true) }
        }
    }

    /**
     * The day card alone (issue #126), an earlier day picked on its strip: seven visits, the
     * average weight, the chart and the last three cards. The page above shows it on today.
     */
    @Test
    fun dayCard() {
        val state = LitterFixtures.earlierDay
        capture("litter_day_card") {
            PreviewImages {
                Box(Modifier.background(PkTheme.colors.background).padding(16.dp)) {
                    LitterDayCard(state.page!!, state.zone, petFilter = null, {}, {}, {})
                }
            }
        }
    }

    @Test
    fun hotspot() {
        if (variant.fontScale != 1f) return
        val hotspot = LitterFixtures.page().hotspots.first { it.part == DevicePart.Deodorizer }
        capture("litter_hotspot") {
            Box(Modifier.background(PkTheme.colors.background).padding(16.dp)) {
                HotspotDialogContent(hotspot, sending = emptySet(), onAction = {}, onDismiss = {})
            }
        }
    }

    /**
     * What the box is at (issue #155), on its page: emptying, paused by a pet, in maintenance with
     * the way out first in the sheet, and the remover to take off.
     */
    @Test
    fun work() {
        val states = mapOf(
            "litter_dumping" to LitterFixtures.work(LitterFixtures.dumping, LitterFixtures.asked()),
            "litter_maintenance" to LitterFixtures.work(LitterFixtures.inMaintenance),
            "litter_remover" to LitterFixtures.work(LitterFixtures.emptied, LitterFixtures.asked()),
        )
        states.forEach { (name, work) ->
            if (variant.toString() in setOf("light_en_100", "dark_fr_100")) {
                capture(name) { PreviewImages { Screen(LitterFixtures.working(work)) } }
            }
        }
    }

    /** Every other state of these cards, one under the other, in every variant. */
    @Test
    @Config(qualifiers = "w360dp-h2200dp-xhdpi", sdk = [36])
    fun workCards() {
        val asked = LitterFixtures.asked()
        val late = LitterFixtures.asked(90)
        val states = listOf(
            LitterFixtures.work(LitterFixtures.paused, asked),
            LitterFixtures.work(LitterFixtures.pura, asked),
            LitterFixtures.work(LitterFixtures.pura, late),
            LitterFixtures.work(LitterFixtures.binFull, asked),
            LitterFixtures.work(LitterFixtures.pura, maintenance = MaintenanceStage.EnterAsked),
            LitterFixtures.work(LitterFixtures.pura, maintenance = MaintenanceStage.EnterUnconfirmed),
            LitterFixtures.work(LitterFixtures.inMaintenance, maintenance = MaintenanceStage.ExitAsked),
            LitterFixtures.work(LitterFixtures.inMaintenance, maintenance = MaintenanceStage.ExitUnconfirmed),
            LitterFixtures.work(LitterFixtures.inMaintenance, maintenance = MaintenanceStage.Leaving),
        )
        capture("litter_work_cards") {
            Column(
                verticalArrangement = Arrangement.spacedBy(12.dp),
                modifier = Modifier.background(PkTheme.colors.background).padding(16.dp),
            ) {
                states.forEach {
                    LitterWorkCards(it, emptySet(), Household.today, Household.zone, LitterWorkCallbacks())
                }
            }
        }
    }

    /** Dump Litter once its steps are known. */
    @Test
    fun dumpConfirmation() = capture("litter_dump_confirmation") {
        Box(Modifier.background(PkTheme.colors.background).padding(16.dp)) {
            val name = rememberServerLabels().action("dump_litter", "Dump Litter")
            PkConfirmDialogContent(
                title = stringResource(R.string.device_confirm_title, name),
                message = stringResource(R.string.dump_confirm_message),
                confirmLabel = name,
                onConfirm = {},
                onDismiss = {},
                details = { DumpReminders(onSeeSteps = {}) },
            )
        }
    }

    @Composable
    private fun Screen(
        state: LitterUiState,
        expanded: Boolean = false,
        clips: RecentClipsUi? = null,
        live: LiveCardUi = LiveCardUi(),
    ) = LitterScreen(
        state,
        DeviceNavigation(),
        LitterCallbacks(),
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

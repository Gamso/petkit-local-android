package org.petkitlocal.feature.device.litter

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.FlowRowScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import java.time.Duration
import java.time.LocalDate
import java.time.ZoneId
import org.petkitlocal.core.designsystem.component.PkButton
import org.petkitlocal.core.designsystem.component.PkButtonStyle
import org.petkitlocal.core.designsystem.icon.PkIcons
import org.petkitlocal.core.designsystem.theme.PkTheme
import org.petkitlocal.core.domain.litter.CycleTiming
import org.petkitlocal.core.domain.litter.DumpStage
import org.petkitlocal.core.domain.litter.LitterWork
import org.petkitlocal.core.domain.model.CyclePhase
import org.petkitlocal.core.domain.model.Device
import org.petkitlocal.core.domain.model.DeviceAction
import org.petkitlocal.core.domain.model.LitterCycle
import org.petkitlocal.core.domain.model.LitterMode
import org.petkitlocal.core.domain.model.PauseReason
import org.petkitlocal.core.ui.formatDurationMinSec
import org.petkitlocal.core.ui.rememberServerLabels
import org.petkitlocal.feature.device.R

/*
 * What the litter box is at, now, on its page and in its guides (issue #155): the maintenance
 * banner, the progress card of a cycle, and what is left to do by hand after an emptying.
 */

/** What the user can do on these cards. */
data class LitterWorkCallbacks(
    /** A button of the box: pause, resume, enter or leave maintenance. */
    val onAction: (DeviceAction) -> Unit = {},
    /** "Done": the remover is off. */
    val onDumpDone: () -> Unit = {},
    /** "Not now" on a maintenance request the box did not confirm. */
    val onForgetRequest: () -> Unit = {},
    val onOpenDumpGuide: () -> Unit = {},
    val onOpenAddLitter: () -> Unit = {},
)

/** Everything the page shows of [work], most pressing first; nothing when the box is at rest. */
@Composable
internal fun LitterWorkCards(
    work: LitterWork,
    sending: Set<String>,
    today: LocalDate,
    zone: ZoneId,
    callbacks: LitterWorkCallbacks,
    modifier: Modifier = Modifier,
) {
    Column(verticalArrangement = Arrangement.spacedBy(PkTheme.spacing.cardGap), modifier = modifier) {
        work.maintenance?.let { MaintenanceBanner(work, it, sending, today, zone, callbacks) }
        val dump = work.dump
        work.cycle?.let { cycle ->
            CycleCard(cycle, work.timing ?: CycleTiming(null), work.device, sending, callbacks.onAction) {
                if (dump is DumpStage.Running) {
                    PkButton(
                        stringResource(R.string.dump_see_steps),
                        onClick = callbacks.onOpenDumpGuide,
                        style = PkButtonStyle.Text,
                    )
                }
            }
        }
        if (dump != null && work.cycle?.mode != LitterMode.DUMPING) DumpCard(work, dump, sending, callbacks)
    }
}

/** The button of the box's own action [key], when it has it; disabled only while it is being sent. */
@Composable
internal fun ActionButton(
    device: Device,
    key: String,
    sending: Set<String>,
    onAction: (DeviceAction) -> Unit,
    modifier: Modifier = Modifier,
    label: Int? = null,
    style: PkButtonStyle = PkButtonStyle.Primary,
    icon: ImageVector? = null,
) {
    val action = device.actions.firstOrNull { it.key == key } ?: return
    PkButton(
        label?.let { stringResource(it) } ?: rememberServerLabels().action(action.key, action.name),
        onClick = { onAction(action) },
        style = style,
        icon = icon,
        enabled = key !in sending,
        modifier = modifier.testTag(LitterWorkTestTags.action(key)),
    )
}

/**
 * A cycle under way: what it is, for how long, and about how long is left. The box reports no
 * progress, so the time left is always called an estimate, and goes once it is past.
 */
@Composable
internal fun CycleCard(
    cycle: LitterCycle,
    timing: CycleTiming,
    device: Device,
    sending: Set<String>,
    onAction: (DeviceAction) -> Unit,
    modifier: Modifier = Modifier,
    /** False when the page around it has the button the user is waited for. */
    resumable: Boolean = true,
    more: @Composable FlowRowScope.() -> Unit = {},
) {
    val paused = cycle.phase == CyclePhase.Paused
    WorkCard(
        icon = if (paused) PkIcons.Pause else PkIcons.Timelapse,
        title = stringResource(cycleTitle(cycle.mode)),
        warning = paused,
        modifier = modifier.testTag(LitterWorkTestTags.CYCLE),
        buttons = {
            if (paused && resumable) {
                ActionButton(device, RESUME, sending, onAction, icon = PkIcons.PlayArrow)
            } else if (!paused) {
                ActionButton(device, PAUSE, sending, onAction, style = PkButtonStyle.Secondary, icon = PkIcons.Pause)
            }
            more()
        },
    ) {
        if (paused) {
            PausedText(cycle.pauseReason, timing.elapsed)
        } else {
            RunningTime(timing)
        }
    }
}

@Composable
private fun RunningTime(timing: CycleTiming) {
    val elapsed = timing.elapsed
    if (elapsed == null) {
        Text(stringResource(R.string.cycle_running), style = PkTheme.typography.bodyMedium)
        return
    }
    Text(stringResource(R.string.cycle_elapsed, clockText(elapsed)), style = PkTheme.typography.bodyMedium)
    val left = timing.left ?: return
    LinearProgressIndicator(
        progress = { timing.fraction ?: 0f },
        color = PkTheme.colors.accent,
        trackColor = PkTheme.colors.surfaceMuted,
        strokeCap = StrokeCap.Round,
        gapSize = 0.dp,
        drawStopIndicator = {},
        // Only an estimate: the words below say it, a percentage would pass for a measure.
        modifier = Modifier.fillMaxWidth().height(6.dp).clearAndSetSemantics {},
    )
    val minutes = left.plusSeconds(SECONDS_PER_MINUTE - 1L).toMinutes().toInt()
    Text(
        if (minutes <= 1) {
            stringResource(R.string.cycle_left_under_a_minute)
        } else {
            pluralStringResource(R.plurals.cycle_left_minutes, minutes, minutes)
        },
        style = PkTheme.typography.bodyMedium,
        color = PkTheme.colors.onSurfaceMuted,
    )
}

@Composable
private fun PausedText(reason: PauseReason?, elapsed: Duration?) {
    val why = when (reason) {
        PauseReason.PetApproaching -> stringResource(R.string.cycle_paused_pet_near)
        PauseReason.PetEntered -> stringResource(R.string.cycle_paused_pet_inside)
        PauseReason.CoverOpened -> stringResource(R.string.cycle_paused_cover)
        else -> stringResource(R.string.cycle_paused)
    }
    Text(why, style = PkTheme.typography.labelLarge)
    // The server says when the cycle started, not when it paused.
    elapsed?.let {
        Text(stringResource(R.string.cycle_started_ago, clockText(it)), style = PkTheme.typography.bodyMedium)
    }
    Text(stringResource(R.string.cycle_paused_check), style = PkTheme.typography.bodyMedium)
}

/** The card these states share: a symbol and a title read out as it changes, the text, the buttons. */
@OptIn(ExperimentalLayoutApi::class) // FlowRow
@Composable
internal fun WorkCard(
    icon: ImageVector,
    title: String,
    warning: Boolean,
    modifier: Modifier = Modifier,
    buttons: @Composable FlowRowScope.() -> Unit = {},
    content: @Composable ColumnScope.() -> Unit,
) {
    val colors = PkTheme.colors
    Surface(
        shape = PkTheme.shapes.card,
        color = if (warning) colors.warningContainer else colors.surface,
        contentColor = if (warning) colors.onWarningContainer else colors.onSurface,
        shadowElevation = 1.dp,
        modifier = modifier.fillMaxWidth(),
    ) {
        Column(
            verticalArrangement = Arrangement.spacedBy(PkTheme.spacing.xs),
            modifier = Modifier.padding(PkTheme.spacing.m),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    icon,
                    contentDescription = null,
                    tint = if (warning) colors.warning else colors.accent,
                    modifier = Modifier.size(22.dp),
                )
                Spacer(Modifier.width(PkTheme.spacing.xs))
                Text(
                    title,
                    style = PkTheme.typography.titleMedium,
                    modifier = Modifier.semantics {
                        heading()
                        liveRegion = LiveRegionMode.Polite
                    },
                )
            }
            content()
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(PkTheme.spacing.xs),
                verticalArrangement = Arrangement.spacedBy(PkTheme.spacing.xs),
                content = buttons,
            )
        }
    }
}

private fun cycleTitle(mode: String): Int = when (mode) {
    LitterMode.DUMPING -> R.string.cycle_dumping
    LitterMode.LEVELING -> R.string.cycle_leveling
    else -> R.string.cycle_cleaning
}

internal fun clockText(duration: Duration): String = formatDurationMinSec(duration.seconds.toInt())

private const val PAUSE = "pause"
internal const val RESUME = "resume"
private const val SECONDS_PER_MINUTE = 60

/** Test tags of these cards, for the UI and end-to-end tests. */
object LitterWorkTestTags {
    const val MAINTENANCE = "litter:maintenance"
    const val CYCLE = "litter:cycle"
    const val DUMP = "litter:dump"

    fun action(key: String): String = "litter:work:$key"
}

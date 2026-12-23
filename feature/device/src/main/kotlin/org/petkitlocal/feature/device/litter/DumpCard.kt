package org.petkitlocal.feature.device.litter

import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import org.petkitlocal.core.designsystem.component.PkButton
import org.petkitlocal.core.designsystem.component.PkButtonStyle
import org.petkitlocal.core.designsystem.icon.PkIcons
import org.petkitlocal.core.designsystem.theme.PkTheme
import org.petkitlocal.core.domain.litter.DumpOutcome
import org.petkitlocal.core.domain.litter.DumpStage
import org.petkitlocal.core.domain.litter.LitterWork
import org.petkitlocal.core.domain.litter.MaintenanceRules
import org.petkitlocal.feature.device.R

/**
 * An emptying besides its running cycle: asked and not confirmed yet, or over, with the remover
 * still to take off. The app cannot see the remover: the card stays until the user says "Done".
 */
@Composable
internal fun DumpCard(work: LitterWork, dump: DumpStage, sending: Set<String>, callbacks: LitterWorkCallbacks) {
    val trouble = dump.trouble
    WorkCard(
        icon = if (trouble == null) PkIcons.Clean else PkIcons.Warning,
        title = stringResource(title(dump)),
        warning = trouble != null,
        modifier = Modifier.testTag(LitterWorkTestTags.DUMP),
        buttons = {
            if (dump is DumpStage.Ended && trouble == null) {
                PkButton(stringResource(R.string.dump_done), onClick = callbacks.onDumpDone)
                NextButtons(work, sending, callbacks)
            } else {
                PkButton(stringResource(R.string.dump_see_steps), onClick = callbacks.onOpenDumpGuide)
                trouble?.let {
                    PkButton(
                        stringResource(it.dismiss),
                        onClick = callbacks.onDumpDone,
                        style = PkButtonStyle.Secondary,
                    )
                }
            }
        },
    ) {
        DumpText(dump)
    }
}

/** What to do once the remover is off: clean the drum, held still by maintenance, or fill it. */
@Composable
private fun NextButtons(work: LitterWork, sending: Set<String>, callbacks: LitterWorkCallbacks) {
    ActionButton(
        work.device,
        MaintenanceRules.START,
        sending,
        callbacks.onAction,
        label = R.string.dump_clean_drum,
        style = PkButtonStyle.Secondary,
    )
    if (work.canGuideAddingLitter) {
        PkButton(
            stringResource(R.string.add_litter_title),
            onClick = callbacks.onOpenAddLitter,
            style = PkButtonStyle.Secondary,
        )
    }
}

/** An emptying that needs someone, and the words that put its card away. */
private enum class DumpTrouble(val dismiss: Int) {
    NotStarted(R.string.work_not_now),
    Interrupted(R.string.dump_remover_is_off),
}

private val DumpStage.trouble: DumpTrouble?
    get() = when (this) {
        is DumpStage.Asked -> DumpTrouble.NotStarted.takeIf { unconfirmed }

        is DumpStage.Running -> null

        is DumpStage.Ended ->
            DumpTrouble.Interrupted.takeIf { outcome == DumpOutcome.BinFull || outcome == DumpOutcome.Stopped }
    }

private fun title(dump: DumpStage): Int = when (dump) {
    is DumpStage.Asked -> if (dump.unconfirmed) R.string.dump_unconfirmed else R.string.dump_asked

    is DumpStage.Running -> R.string.cycle_dumping

    is DumpStage.Ended -> when (dump.outcome) {
        DumpOutcome.BinFull -> R.string.dump_bin_full
        DumpOutcome.Stopped -> R.string.dump_stopped
        else -> R.string.dump_take_off
    }
}

@Composable
private fun DumpText(dump: DumpStage) {
    val duration = (dump as? DumpStage.Ended)?.takeIf { it.outcome == DumpOutcome.Emptied }?.duration
    duration?.let {
        Text(stringResource(R.string.dump_took, clockText(it)), style = PkTheme.typography.labelLarge)
    }
    val text = when (dump) {
        is DumpStage.Asked -> if (dump.unconfirmed) R.string.maintenance_check_box else R.string.dump_asked_text

        is DumpStage.Running -> R.string.cycle_running

        is DumpStage.Ended -> when (dump.outcome) {
            DumpOutcome.BinFull -> R.string.dump_bin_full_text
            DumpOutcome.Stopped -> R.string.dump_stopped_text
            else -> R.string.dump_take_off_text
        }
    }
    Text(stringResource(text), style = PkTheme.typography.bodyMedium)
}

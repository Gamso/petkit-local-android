package org.petkitlocal.feature.device.litter.guide

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import org.petkitlocal.core.designsystem.component.PkButton
import org.petkitlocal.core.designsystem.component.PkButtonStyle
import org.petkitlocal.core.designsystem.icon.PkIcons
import org.petkitlocal.core.designsystem.theme.PkTheme
import org.petkitlocal.core.domain.litter.CycleTiming
import org.petkitlocal.core.domain.litter.DumpOutcome
import org.petkitlocal.core.domain.litter.DumpStage
import org.petkitlocal.core.domain.model.CyclePhase
import org.petkitlocal.core.domain.model.DeviceAction
import org.petkitlocal.feature.device.R
import org.petkitlocal.feature.device.common.guide.GuideProgress
import org.petkitlocal.feature.device.common.guide.GuideScaffold
import org.petkitlocal.feature.device.litter.ActionButton
import org.petkitlocal.feature.device.litter.CycleCard
import org.petkitlocal.feature.device.litter.RESUME

/** What the user can do in the emptying guide, one callback per intent. */
data class DumpGuideCallbacks(
    val onBack: () -> Unit = {},
    val onPrepared: () -> Unit = {},
    val onDump: () -> Unit = {},
    val onAction: (DeviceAction) -> Unit = {},
    val onStartAgain: () -> Unit = {},
    val onTakeOff: () -> Unit = {},
    val onGiveUp: () -> Unit = {},
    val onLeave: () -> Unit = {},
    val onDone: () -> Unit = {},
    val onAddLitter: () -> Unit = {},
    val onDismissFeedback: () -> Unit = {},
)

@Composable
internal fun DumpGuideRoute(
    onBack: () -> Unit,
    onAddLitter: (deviceId: Long) -> Unit,
    viewModel: DumpGuideViewModel = hiltViewModel(),
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val stepBack = { if (!viewModel.onStepBack()) onBack() }
    BackHandler(onBack = stepBack)
    DumpGuideScreen(
        uiState,
        DumpGuideCallbacks(
            onBack = stepBack,
            onPrepared = viewModel::onPrepared,
            onDump = viewModel::onDump,
            onAction = viewModel::onAction,
            onStartAgain = viewModel::onStartAgain,
            onTakeOff = viewModel::onTakeOff,
            onGiveUp = viewModel::onGiveUp,
            onLeave = onBack,
            onDone = { viewModel.onDone(onBack) },
            onAddLitter = { viewModel.onDone { onAddLitter(viewModel.deviceId) } },
            onDismissFeedback = viewModel::onDismissFeedback,
        ),
    )
}

/** The emptying guide (issue #155): a new bag, the remover on, empty, wait, the remover off. */
@Composable
internal fun DumpGuideScreen(uiState: DumpGuideUiState, callbacks: DumpGuideCallbacks, modifier: Modifier = Modifier) {
    val work = uiState.work
    if (work == null) {
        GuideMissing(uiState.loaded, callbacks.onBack, modifier)
        return
    }
    val step = uiState.step
    val dump = work.dump
    val clicks = work.procedure?.clicks == true
    GuideScaffold(
        title = stringResource(R.string.dump_guide_title),
        progress = GuideProgress(step.number, STEPS),
        heading = stringResource(heading(step, dump)),
        text = stringResource(text(step, dump, clicks)),
        onBack = callbacks.onBack,
        drawing = { LitterGuideDrawing(sketch(step, dump), it) },
        buttons = { DumpGuideButtons(uiState, clicks, callbacks) },
        modifier = modifier,
        feedback = uiState.commands.feedback,
        onDismissFeedback = callbacks.onDismissFeedback,
    ) {
        val cycle = work.cycle
        if (step == DumpGuideStep.Emptying && dump is DumpStage.Running) {
            if (cycle != null) {
                CycleCard(
                    cycle,
                    work.timing ?: CycleTiming(null),
                    work.device,
                    uiState.commands.sending,
                    callbacks.onAction,
                    resumable = false,
                )
            }
            Text(
                stringResource(R.string.dump_guide_emptying_text),
                style = PkTheme.typography.bodyMedium,
                color = PkTheme.colors.onSurfaceMuted,
            )
        }
    }
}

@Composable
private fun ColumnScope.DumpGuideButtons(uiState: DumpGuideUiState, clicks: Boolean, callbacks: DumpGuideCallbacks) {
    when (uiState.step) {
        DumpGuideStep.Bag -> GuideButton(R.string.dump_guide_bag_button, callbacks.onPrepared)

        DumpGuideStep.Remover -> GuideButton(
            if (clicks) R.string.dump_guide_remover_click_button else R.string.dump_guide_remover_hold_button,
            callbacks.onPrepared,
        )

        DumpGuideStep.Ready ->
            GuideButton(R.string.dump_guide_ready_button, callbacks.onDump, PkButtonStyle.Danger, !uiState.sending)

        DumpGuideStep.Emptying -> if (uiState.work?.dump == DumpStage.Asked(unconfirmed = true)) {
            GuideButton(R.string.work_try_again, callbacks.onDump, enabled = !uiState.sending)
            GuideButton(R.string.work_not_now, callbacks.onGiveUp, PkButtonStyle.Text)
        } else {
            val work = uiState.work
            if (work != null && work.dump.isPaused()) {
                ActionButton(
                    work.device,
                    RESUME,
                    uiState.commands.sending,
                    callbacks.onAction,
                    icon = PkIcons.PlayArrow,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            GuideButton(R.string.dump_guide_leave, callbacks.onLeave, PkButtonStyle.Secondary)
        }

        DumpGuideStep.Interrupted -> {
            GuideButton(R.string.dump_guide_again, callbacks.onStartAgain)
            GuideButton(R.string.dump_guide_take_off, callbacks.onTakeOff, PkButtonStyle.Secondary)
        }

        DumpGuideStep.TakeOff -> {
            GuideButton(R.string.dump_done, callbacks.onDone)
            if (uiState.work?.canGuideAddingLitter == true) {
                GuideButton(R.string.add_litter_title, callbacks.onAddLitter, PkButtonStyle.Secondary)
            }
        }
    }
}

/** A guide's button: the width of the screen, one under the other. */
@Composable
internal fun GuideButton(
    label: Int,
    onClick: () -> Unit,
    style: PkButtonStyle = PkButtonStyle.Primary,
    enabled: Boolean = true,
) = PkButton(
    stringResource(label),
    onClick = onClick,
    style = style,
    enabled = enabled,
    modifier = Modifier.fillMaxWidth(),
)

private fun heading(step: DumpGuideStep, dump: DumpStage?): Int = when (step) {
    DumpGuideStep.Bag -> R.string.dump_guide_bag

    DumpGuideStep.Remover -> R.string.dump_guide_remover

    DumpGuideStep.Ready -> R.string.dump_guide_ready

    DumpGuideStep.Emptying -> when (dump) {
        is DumpStage.Asked -> if (dump.unconfirmed) R.string.dump_unconfirmed else R.string.dump_asked
        else -> if (dump.isPaused()) R.string.dump_guide_paused else R.string.dump_guide_emptying
    }

    DumpGuideStep.Interrupted -> if (dump.isBinFull()) R.string.dump_bin_full else R.string.dump_stopped

    DumpGuideStep.TakeOff -> R.string.dump_take_off
}

private fun text(step: DumpGuideStep, dump: DumpStage?, clicks: Boolean): Int = when (step) {
    DumpGuideStep.Bag -> R.string.dump_guide_bag_text

    DumpGuideStep.Remover ->
        if (clicks) R.string.dump_guide_remover_click_text else R.string.dump_guide_remover_hold_text

    DumpGuideStep.Ready -> R.string.dump_guide_ready_text

    DumpGuideStep.Emptying -> when (dump) {
        is DumpStage.Asked -> if (dump.unconfirmed) R.string.maintenance_check_box else R.string.dump_asked_text
        else -> if (dump.isPaused()) R.string.dump_guide_paused_text else R.string.dump_guide_emptying_falls
    }

    DumpGuideStep.Interrupted -> if (dump.isBinFull()) R.string.dump_bin_full_text else R.string.dump_stopped_text

    DumpGuideStep.TakeOff -> R.string.dump_take_off_text
}

private fun sketch(step: DumpGuideStep, dump: DumpStage?): LitterSketch = when (step) {
    DumpGuideStep.Bag -> LitterSketch.NewBag

    DumpGuideStep.Remover -> LitterSketch.ClipOn

    DumpGuideStep.Ready -> LitterSketch.Ready

    DumpGuideStep.Emptying -> when {
        dump is DumpStage.Asked -> LitterSketch.Ready
        dump.isPaused() -> LitterSketch.Still
        else -> LitterSketch.Emptying
    }

    DumpGuideStep.Interrupted -> if (dump.isBinFull()) LitterSketch.BinFull else LitterSketch.Still

    DumpGuideStep.TakeOff -> LitterSketch.TakeOff
}

private fun DumpStage?.isPaused(): Boolean = (this as? DumpStage.Running)?.cycle?.phase == CyclePhase.Paused

private fun DumpStage?.isBinFull(): Boolean = (this as? DumpStage.Ended)?.outcome == DumpOutcome.BinFull

private const val STEPS = 5

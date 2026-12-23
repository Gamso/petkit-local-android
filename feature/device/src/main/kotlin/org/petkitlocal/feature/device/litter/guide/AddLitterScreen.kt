package org.petkitlocal.feature.device.litter.guide

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import org.petkitlocal.core.designsystem.component.PkBackButton
import org.petkitlocal.core.designsystem.component.PkCard
import org.petkitlocal.core.designsystem.component.PkEmptyView
import org.petkitlocal.core.designsystem.component.PkLoadingView
import org.petkitlocal.core.designsystem.icon.PkIcons
import org.petkitlocal.core.designsystem.theme.PkTheme
import org.petkitlocal.core.domain.litter.CycleTiming
import org.petkitlocal.core.domain.litter.LevelingWatch
import org.petkitlocal.core.domain.litter.LitterWork
import org.petkitlocal.core.domain.litter.MaintenanceRules
import org.petkitlocal.core.domain.litter.MaintenanceStage
import org.petkitlocal.core.domain.model.DeviceAction
import org.petkitlocal.core.domain.model.LitterMode
import org.petkitlocal.feature.device.R
import org.petkitlocal.feature.device.common.guide.GuideProgress
import org.petkitlocal.feature.device.common.guide.GuideScaffold
import org.petkitlocal.feature.device.litter.ActionButton
import org.petkitlocal.feature.device.litter.CycleCard

/** What the user can do in the "Add litter" guide, one callback per intent. */
data class AddLitterCallbacks(
    val onBack: () -> Unit = {},
    val onEnter: () -> Unit = {},
    val onPoured: () -> Unit = {},
    val onExit: () -> Unit = {},
    val onLevel: () -> Unit = {},
    val onAction: (DeviceAction) -> Unit = {},
    val onDismissFeedback: () -> Unit = {},
)

@Composable
internal fun AddLitterRoute(onBack: () -> Unit, viewModel: AddLitterViewModel = hiltViewModel()) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    AddLitterScreen(
        uiState,
        AddLitterCallbacks(
            onBack = onBack,
            onEnter = viewModel::onEnter,
            onPoured = viewModel::onPoured,
            onExit = viewModel::onExit,
            onLevel = viewModel::onLevel,
            onAction = viewModel::onAction,
            onDismissFeedback = viewModel::onDismissFeedback,
        ),
    )
}

/** The "Add litter" guide (issue #155): the step to do now, then all of them with their ticks. */
@Composable
internal fun AddLitterScreen(uiState: AddLitterUiState, callbacks: AddLitterCallbacks, modifier: Modifier = Modifier) {
    val work = uiState.work
    if (work == null) {
        GuideMissing(uiState.loaded, callbacks.onBack, modifier)
        return
    }
    val step = uiState.step
    GuideScaffold(
        title = stringResource(R.string.add_litter_title),
        progress = GuideProgress((step.ordinal + 1).coerceAtMost(STEPS.size), STEPS.size),
        heading = stringResource(HEADINGS[step] ?: R.string.add_litter_all_done),
        text = stringResource(text(uiState, work.maintenance?.stage)),
        onBack = callbacks.onBack,
        drawing = { LitterGuideDrawing(sketch(step), it) },
        buttons = { AddLitterButtons(uiState, work, callbacks) },
        modifier = modifier,
        feedback = uiState.commands.feedback,
        onDismissFeedback = callbacks.onDismissFeedback,
    ) {
        val cycle = work.cycle
        if (step == AddLitterStep.Level && cycle?.mode == LitterMode.LEVELING) {
            CycleCard(
                cycle,
                work.timing ?: CycleTiming(null),
                work.device,
                uiState.commands.sending,
                callbacks.onAction,
            )
        }
        Checklist(step)
    }
}

@Composable
private fun ColumnScope.AddLitterButtons(uiState: AddLitterUiState, work: LitterWork, callbacks: AddLitterCallbacks) {
    val sending = uiState.commands.sending

    /** The box's own button, by its own name, or "Try again" once it did not confirm. */
    @Composable
    fun press(key: String, retry: Boolean, onClick: () -> Unit) = ActionButton(
        work.device,
        key,
        sending,
        onAction = { onClick() },
        label = if (retry) R.string.work_try_again else null,
        modifier = Modifier.fillMaxWidth(),
    )
    val stage = work.maintenance?.stage
    // While the box is on its way there is nothing to press: the text says what is awaited.
    val waiting = stage in setOf(MaintenanceStage.EnterAsked, MaintenanceStage.ExitAsked, MaintenanceStage.Leaving)
    when (uiState.step) {
        AddLitterStep.Enter -> if (!waiting) {
            press(MaintenanceRules.START, stage == MaintenanceStage.EnterUnconfirmed, callbacks.onEnter)
        }

        AddLitterStep.Pour -> GuideButton(R.string.add_litter_pour_button, callbacks.onPoured)

        AddLitterStep.Exit -> if (!waiting) {
            press(MaintenanceRules.STOP, stage == MaintenanceStage.ExitUnconfirmed, callbacks.onExit)
        }

        AddLitterStep.Level -> if (uiState.leveling != LevelingWatch.State.Running) {
            press(LitterWork.LEVEL, uiState.leveling == LevelingWatch.State.Stopped, callbacks.onLevel)
        }

        AddLitterStep.Finished -> GuideButton(R.string.dump_done, callbacks.onBack)
    }
}

/** Every step with its state, in words as well as by its mark. */
@Composable
private fun Checklist(current: AddLitterStep) {
    PkCard(Modifier.fillMaxWidth().padding(top = PkTheme.spacing.xs)) {
        Column(verticalArrangement = Arrangement.spacedBy(PkTheme.spacing.s)) {
            STEPS.forEach { step -> ChecklistRow(step, current) }
        }
    }
}

@Composable
private fun ChecklistRow(step: AddLitterStep, current: AddLitterStep) {
    val colors = PkTheme.colors
    val done = step < current
    val state = stringResource(
        when {
            done -> R.string.guide_item_done
            step == current -> R.string.guide_item_current
            else -> R.string.guide_item_later
        },
    )
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(PkTheme.spacing.s),
        modifier = Modifier.semantics(mergeDescendants = true) { stateDescription = state },
    ) {
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .size(MARK_SIZE)
                .clip(CircleShape)
                .background(if (done) colors.accent else colors.surfaceMuted),
        ) {
            if (done) {
                Icon(PkIcons.Check, contentDescription = null, tint = colors.onAccent, modifier = Modifier.size(18.dp))
            } else {
                Text("${step.ordinal + 1}", style = PkTheme.typography.labelMedium, color = colors.onSurface)
            }
        }
        Text(
            stringResource(HEADINGS.getValue(step)),
            style = if (step == current) PkTheme.typography.titleMedium else PkTheme.typography.bodyLarge,
            color = if (step > current) colors.onSurfaceMuted else colors.onSurface,
            modifier = Modifier.weight(1f),
        )
    }
}

private val MARK_SIZE = 28.dp

/** Before the cache answers, or for a device that is gone. */
@Composable
internal fun GuideMissing(loaded: Boolean, onBack: () -> Unit, modifier: Modifier = Modifier) {
    Column(
        verticalArrangement = Arrangement.spacedBy(PkTheme.spacing.m),
        modifier = modifier
            .fillMaxSize()
            .background(PkTheme.colors.background)
            .safeDrawingPadding()
            .padding(PkTheme.spacing.gutter),
    ) {
        PkBackButton(onClick = onBack)
        if (loaded) PkEmptyView(stringResource(R.string.page_not_found)) else PkLoadingView(cards = 2)
    }
}

private fun text(uiState: AddLitterUiState, stage: MaintenanceStage?): Int = when (uiState.step) {
    AddLitterStep.Enter -> ENTER_TEXTS[stage] ?: R.string.add_litter_enter_text

    AddLitterStep.Pour -> R.string.add_litter_pour_text

    AddLitterStep.Exit -> EXIT_TEXTS[stage] ?: R.string.add_litter_exit_text

    AddLitterStep.Level ->
        if (uiState.leveling == LevelingWatch.State.Stopped) {
            R.string.add_litter_level_again
        } else {
            R.string.add_litter_level_text
        }

    AddLitterStep.Finished -> R.string.add_litter_all_done_text
}

/** What a step says once its button was pressed, by what the box does about it. */
private val ENTER_TEXTS = mapOf(
    MaintenanceStage.EnterAsked to R.string.maintenance_enter_asked_text,
    MaintenanceStage.EnterUnconfirmed to R.string.add_litter_enter_unconfirmed,
    MaintenanceStage.Leaving to R.string.maintenance_leaving_text,
)

private val EXIT_TEXTS = mapOf(
    MaintenanceStage.ExitAsked to R.string.maintenance_exit_asked_text,
    MaintenanceStage.ExitUnconfirmed to R.string.maintenance_exit_unconfirmed_text,
    MaintenanceStage.Leaving to R.string.maintenance_leaving_text,
)

private fun sketch(step: AddLitterStep): LitterSketch = when (step) {
    AddLitterStep.Enter -> LitterSketch.Still
    AddLitterStep.Pour -> LitterSketch.Pour
    AddLitterStep.Exit -> LitterSketch.BackInPlace
    AddLitterStep.Level -> LitterSketch.Level
    AddLitterStep.Finished -> LitterSketch.Ready
}

private val STEPS = AddLitterStep.entries - AddLitterStep.Finished

private val HEADINGS = mapOf(
    AddLitterStep.Enter to R.string.add_litter_enter,
    AddLitterStep.Pour to R.string.add_litter_pour,
    AddLitterStep.Exit to R.string.add_litter_exit,
    AddLitterStep.Level to R.string.add_litter_level,
)

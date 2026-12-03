package org.petkitlocal.feature.device.feeder

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.SheetValue
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import org.petkitlocal.core.designsystem.component.PkButton
import org.petkitlocal.core.designsystem.component.PkButtonStyle
import org.petkitlocal.core.designsystem.component.PkIconButton
import org.petkitlocal.core.designsystem.icon.PkIcons
import org.petkitlocal.core.designsystem.theme.PkTheme
import org.petkitlocal.core.domain.feeder.FeedProblem
import org.petkitlocal.core.domain.feeder.HopperPortions
import org.petkitlocal.feature.device.R
import org.petkitlocal.feature.device.common.errorText

/** The serve sheet over the page (issue #128): a meal now, or one for later. */
@OptIn(ExperimentalMaterial3Api::class) // ModalBottomSheet
@Composable
internal fun ServeSheetDialog(
    draft: ServeDraft,
    hoppers: List<HopperPortions>,
    today: LocalDate,
    saving: Boolean,
    onChange: (ServeDraft) -> Unit,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
) {
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberBottomSheetState(
            initialValue = SheetValue.Hidden,
            enabledValues = setOf(SheetValue.Hidden, SheetValue.Expanded),
        ),
        shape = PkTheme.shapes.sheet,
        containerColor = PkTheme.colors.surface,
        contentColor = PkTheme.colors.onSurface,
    ) {
        ServeSheet(draft, hoppers, today, saving, onChange, onConfirm, onDismiss, Modifier.navigationBarsPadding())
    }
}

/**
 * What the sheet holds, outside any window (what tests render): now or later, the day and time
 * for later, one wheel per hopper, and the button, never greyed out for a mistake: pressed with
 * one, the sheet says what to fix. Now, the wheels stay within each hopper's setting; a single
 * hopper that has none gives its own portion, which the sheet says, with no wheel.
 */
@Composable
internal fun ServeSheet(
    draft: ServeDraft,
    hoppers: List<HopperPortions>,
    today: LocalDate,
    saving: Boolean,
    onChange: (ServeDraft) -> Unit,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var pickingDay by remember { mutableStateOf(false) }
    var pickingTime by remember { mutableStateOf(false) }
    Column(
        verticalArrangement = Arrangement.spacedBy(PkTheme.spacing.s),
        modifier = modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = PkTheme.spacing.xl)
            .padding(bottom = PkTheme.spacing.xl)
            .testTag(FeederTestTags.SERVE_SHEET),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                stringResource(R.string.feeder_serve_title),
                style = PkTheme.typography.titleLarge,
                modifier = Modifier.weight(1f).semantics { heading() },
            )
            PkIconButton(PkIcons.Close, stringResource(R.string.feeder_cancel), onDismiss)
        }
        WhenChoice(draft.later) { later -> onChange(draft.copy(later = later)) }
        if (draft.later) LaterFields(draft, onPickDay = { pickingDay = true }, onPickTime = { pickingTime = true })
        ServePortions(draft, hoppers, onChange)
        if (FeedProblem.NothingServed in
            draft.shownProblems
        ) {
            ProblemLine(stringResource(R.string.feeder_nothing_chosen))
        }
        draft.refusal?.let { ProblemLine(errorText(it)) }
        PkButton(
            confirmLabel(draft, hoppers),
            onClick = onConfirm,
            icon = if (draft.later) PkIcons.Clock else PkIcons.Feed,
            enabled = !saving,
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = PkTheme.spacing.xs)
                .testTag(FeederTestTags.SAVE),
        )
    }
    if (pickingDay) {
        DayPickerSheet(draft.date, from = today, onPick = { onChange(draft.copy(date = it)) }, onDismiss = {
            pickingDay = false
        })
    }
    if (pickingTime) {
        TimePickerSheet(draft.time, onPick = { onChange(draft.copy(time = it)) }, onDismiss = { pickingTime = false })
    }
}

/** For later: the day and the time, each opening its picker, and whether that time has passed. */
@Composable
private fun LaterFields(draft: ServeDraft, onPickDay: () -> Unit, onPickTime: () -> Unit) {
    val locale = locale()
    FieldRow(stringResource(R.string.feeder_feed_day)) {
        PkButton(
            DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM).withLocale(locale).format(draft.date),
            onClick = onPickDay,
            style = PkButtonStyle.Secondary,
            icon = PkIcons.Calendar,
        )
    }
    FieldRow(stringResource(R.string.feeder_feed_time)) {
        PkButton(
            clockText(draft.time, locale),
            onClick = onPickTime,
            style = PkButtonStyle.Secondary,
            icon = PkIcons.Clock,
        )
    }
    if (FeedProblem.InThePast in draft.shownProblems) ProblemLine(stringResource(R.string.feeder_problem_past))
}

/** The wheels or, now on a single hopper with no setting, a word that it gives its own portion. */
@Composable
private fun ServePortions(draft: ServeDraft, hoppers: List<HopperPortions>, onChange: (ServeDraft) -> Unit) {
    if (!draft.later && hoppers.isEmpty()) {
        Text(
            stringResource(R.string.feeder_feed_now_single),
            style = PkTheme.typography.bodyMedium,
            color = PkTheme.colors.onSurfaceMuted,
        )
    } else {
        PortionWheels(
            portions = draft.portions,
            range = { hopper -> wheelRange(hoppers.firstOrNull { it.hopper == hopper }, now = !draft.later) },
            onChange = { hopper, count -> onChange(draft.copy(portions = draft.portions.with(hopper, count))) },
            modifier = Modifier.padding(top = PkTheme.spacing.xs),
        )
    }
}

/** "Serve 3 portions", "Serve" for a feeder's own portion, or "Schedule" for later. */
@Composable
private fun confirmLabel(draft: ServeDraft, hoppers: List<HopperPortions>): String = when {
    draft.later -> stringResource(R.string.feeder_serve_schedule)

    hoppers.isEmpty() -> stringResource(R.string.feeder_serve)

    else -> {
        val total = hoppers.sumOf { draft.portions.of(it.hopper).coerceIn(it.min, it.max) }
        pluralStringResource(R.plurals.feeder_serve_count, total, total)
    }
}

/**
 * A wheel's counts: now, within the hopper's setting; later, from none up to that setting's
 * highest, or [LATER_MAX] where the feeder has no setting.
 */
internal fun wheelRange(hopper: HopperPortions?, now: Boolean): IntRange = when {
    hopper == null -> 0..LATER_MAX
    now -> hopper.min..hopper.max
    else -> 0..hopper.max
}

/** Now or later, two segments, the one chosen filled. */
@Composable
private fun WhenChoice(later: Boolean, onChoose: (Boolean) -> Unit) {
    val colors = PkTheme.colors
    Surface(shape = PkTheme.shapes.button, color = colors.surfaceMuted, modifier = Modifier.fillMaxWidth()) {
        Row(Modifier.padding(PkTheme.spacing.xxs).selectableGroup()) {
            listOf(false to R.string.feeder_serve_now, true to R.string.feeder_serve_later).forEach { (value, text) ->
                val on = value == later
                Surface(
                    shape = PkTheme.shapes.button,
                    color = if (on) colors.accent else colors.surfaceMuted,
                    contentColor = if (on) colors.onAccent else colors.onSurface,
                    modifier = Modifier
                        .weight(1f)
                        .selectable(selected = on, role = Role.Tab, onClick = { onChoose(value) }),
                ) {
                    Box(contentAlignment = Alignment.Center, modifier = Modifier.padding(PkTheme.spacing.s)) {
                        Text(stringResource(text), style = PkTheme.typography.labelLarge, textAlign = TextAlign.Center)
                    }
                }
            }
        }
    }
}

@Composable
internal fun FieldRow(label: String, content: @Composable () -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
        Text(label, style = PkTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
        content()
    }
}

/** The highest count a wheel offers for a feeder with no portion setting to bound it. */
private const val LATER_MAX = 10

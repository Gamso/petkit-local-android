package org.petkitlocal.feature.device.feeder

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import java.time.DayOfWeek
import java.time.format.TextStyle
import java.time.temporal.WeekFields
import java.util.Locale
import org.petkitlocal.core.designsystem.component.PkBackButton
import org.petkitlocal.core.designsystem.component.PkCard
import org.petkitlocal.core.designsystem.component.PkConfirmDialog
import org.petkitlocal.core.designsystem.icon.PkIcons
import org.petkitlocal.core.designsystem.theme.PkTheme
import org.petkitlocal.core.domain.model.Meal
import org.petkitlocal.feature.device.R

/** What the plan's editor can do besides editing its draft: save, pause, and close. */
data class PlanEditorCallbacks(
    val onEdit: (PlanEdit) -> Unit = {},
    val onSave: () -> Unit = {},
    val onActive: (Boolean) -> Unit = {},
    val onClose: () -> Unit = {},
)

/**
 * The weekly plan, full screen, day by day as PetKit's app has it (issue #128, SPEC.md §5.6):
 * the week, one row per day; a day's meals, each opening its sheet; and, on saving a day, which
 * other days take its meals.
 *
 * @param today the phone's day of the week, marked in the week.
 * @param active the plan's pause switch as the server has it; null hides it.
 */
@Composable
internal fun PlanEditorDialog(
    draft: PlanDraft,
    today: DayOfWeek,
    active: Boolean?,
    activeSending: Boolean,
    saving: Boolean,
    callbacks: PlanEditorCallbacks,
) {
    Dialog(
        onDismissRequest = {
            if (draft.day != null) callbacks.onEdit(PlanEdit.CloseDay()) else callbacks.onClose()
        },
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        PlanEditor(draft, today, active, activeSending, saving, callbacks)
    }
    PlanEditorOverlays(draft, saving, callbacks)
}

/** The week, or the day open: what tests render, outside any window. */
@Composable
internal fun PlanEditor(
    draft: PlanDraft,
    today: DayOfWeek,
    active: Boolean?,
    activeSending: Boolean,
    saving: Boolean,
    callbacks: PlanEditorCallbacks,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier
            .fillMaxSize()
            .background(PkTheme.colors.background)
            .windowInsetsPadding(WindowInsets.safeDrawing)
            .testTag(FeederTestTags.PLAN_EDITOR),
    ) {
        // The window has no surface of its own: text takes the theme's colour, not the default black.
        CompositionLocalProvider(LocalContentColor provides PkTheme.colors.onSurface) {
            val day = draft.day
            if (day == null) {
                WeekView(draft, today, active, activeSending, callbacks)
            } else {
                DayView(day, draft.sameEveryDay, saving, callbacks)
            }
        }
    }
}

/** The meal sheet and the questions over the day: deleting a meal, leaving, applying to other days. */
@Composable
private fun PlanEditorOverlays(draft: PlanDraft, saving: Boolean, callbacks: PlanEditorCallbacks) {
    val day = draft.day ?: return
    val locale = locale()
    val name = dayName(day.day, locale)
    day.meal?.let { meal -> MealSheetDialog(meal, callbacks.onEdit) }
    if (day.meal?.deleting == true) {
        val time = clockText(day.meal.time, locale)
        PkConfirmDialog(
            title = stringResource(R.string.feeder_meal_delete_title),
            message = if (day.allDays) {
                stringResource(R.string.feeder_meal_delete_message_all, time)
            } else {
                stringResource(R.string.feeder_meal_delete_message, time, name)
            },
            confirmLabel = stringResource(R.string.feeder_meal_delete),
            onConfirm = { callbacks.onEdit(PlanEdit.DeleteMeal(confirmed = true)) },
            onDismiss = { callbacks.onEdit(PlanEdit.CancelDelete) },
        )
    }
    if (day.discarding) {
        PkConfirmDialog(
            title = stringResource(R.string.feeder_discard_title),
            message = if (day.allDays) {
                stringResource(R.string.feeder_discard_message_all)
            } else {
                stringResource(R.string.feeder_discard_message, name)
            },
            confirmLabel = stringResource(R.string.feeder_discard_confirm),
            onConfirm = { callbacks.onEdit(PlanEdit.CloseDay(force = true)) },
            onDismiss = { callbacks.onEdit(PlanEdit.KeepEditing) },
        )
    }
    if (day.replacing) {
        PkConfirmDialog(
            title = stringResource(R.string.feeder_replace_title),
            message = stringResource(R.string.feeder_replace_message),
            confirmLabel = stringResource(R.string.feeder_replace_confirm),
            onConfirm = {
                callbacks.onEdit(PlanEdit.SaveDay)
                callbacks.onSave()
            },
            onDismiss = { callbacks.onEdit(PlanEdit.KeepEditing) },
        )
    }
    // Every day's meals go to all seven days at once: no question which.
    day.applying?.takeIf { !day.allDays }?.let { chosen ->
        Dialog(onDismissRequest = { callbacks.onEdit(PlanEdit.DismissApply) }) {
            ApplyDays(draft, day, chosen, saving, callbacks)
        }
    }
}

/** The seven days, the week starting where the locale starts it, each with its meals in short. */
@Composable
private fun ColumnScope.WeekView(
    draft: PlanDraft,
    today: DayOfWeek,
    active: Boolean?,
    activeSending: Boolean,
    callbacks: PlanEditorCallbacks,
) {
    val locale = locale()
    TopBar(stringResource(R.string.feeder_editor_title), callbacks.onClose)
    LazyColumn(
        verticalArrangement = Arrangement.spacedBy(PkTheme.spacing.cardGap),
        contentPadding = PaddingValues(
            start = PkTheme.spacing.gutter,
            end = PkTheme.spacing.gutter,
            bottom = PkTheme.spacing.gutter,
        ),
        modifier = Modifier.weight(1f),
    ) {
        item(key = "all") {
            PkCard(Modifier.fillMaxWidth()) {
                DayRow(
                    title = stringResource(R.string.feeder_every_day),
                    summary = if (draft.sameEveryDay) {
                        daySummary(draft.meals(today))
                    } else {
                        stringResource(R.string.feeder_week_differs)
                    },
                    tag = FeederTestTags.ALL_DAYS,
                ) { callbacks.onEdit(PlanEdit.OpenAllDays(today)) }
            }
        }
        item(key = "days") {
            PkCard(Modifier.fillMaxWidth()) {
                weekOf(locale).forEachIndexed { index, day ->
                    if (index > 0) HorizontalDivider(color = PkTheme.colors.outline)
                    val name = dayName(day, locale)
                    DayRow(
                        title = if (day == today) stringResource(R.string.feeder_week_today, name) else name,
                        summary = daySummary(draft.meals(day)),
                        tag = FeederTestTags.weekDay(day),
                        accent = day == today,
                    ) { callbacks.onEdit(PlanEdit.OpenDay(day)) }
                }
            }
        }
        if (active != null) {
            item(key = "active") {
                PkCard(Modifier.fillMaxWidth()) {
                    ActiveRow(active, activeSending, callbacks.onActive)
                }
            }
        }
    }
}

/** A row of the week: a day, or every day, with its meals in short; [accent] marks today. */
@Composable
private fun DayRow(title: String, summary: String, tag: String, accent: Boolean = false, onOpen: () -> Unit) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .clickable(role = Role.Button, onClick = onOpen)
            .semantics(mergeDescendants = true) {}
            .padding(vertical = PkTheme.spacing.s)
            .testTag(tag),
    ) {
        Column(Modifier.weight(1f)) {
            Text(
                title,
                style = PkTheme.typography.titleMedium,
                color = if (accent) PkTheme.colors.accent else PkTheme.colors.onSurface,
            )
            Text(summary, style = PkTheme.typography.bodyMedium, color = PkTheme.colors.onSurfaceMuted)
        }
        Icon(PkIcons.ChevronRight, contentDescription = null, tint = PkTheme.colors.onSurfaceMuted)
    }
}

/** The plan's pause switch, in the week: "Plan active" or "Plan paused". */
@Composable
private fun ActiveRow(active: Boolean, pending: Boolean, onChange: (Boolean) -> Unit) {
    val colors = PkTheme.colors
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .toggleable(value = active, enabled = !pending, role = Role.Switch, onValueChange = onChange)
            .testTag(FeederTestTags.PLAN_ACTIVE),
    ) {
        Column(Modifier.weight(1f)) {
            Text(stringResource(R.string.feeder_plan), style = PkTheme.typography.titleMedium)
            Text(
                stringResource(if (active) R.string.feeder_plan_active else R.string.feeder_plan_paused),
                style = PkTheme.typography.bodyMedium,
                color = if (active) colors.accent else colors.warning,
            )
        }
        Switch(
            checked = active,
            onCheckedChange = null,
            enabled = !pending,
            colors = SwitchDefaults.colors(checkedTrackColor = colors.accent, checkedThumbColor = colors.onAccent),
        )
    }
}

@Composable
internal fun TopBar(title: String, onBack: () -> Unit) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.fillMaxWidth().padding(PkTheme.spacing.gutter),
    ) {
        PkBackButton(onBack)
        Text(
            title,
            style = PkTheme.typography.titleLarge,
            modifier = Modifier
                .weight(1f)
                .padding(horizontal = PkTheme.spacing.s)
                .semantics { heading() },
        )
    }
}

/** "4 meals · 16 portions", or "No meal". */
@Composable
internal fun daySummary(meals: List<Meal>): String {
    if (meals.isEmpty()) return stringResource(R.string.feeder_week_no_meal)
    val portions = meals.sumOf { it.portions.total }
    return listOf(
        pluralStringResource(R.plurals.feeder_meals_today, meals.size, meals.size),
        pluralStringResource(R.plurals.feeder_portions, portions, portions),
    ).joinToString(" · ")
}

/** The seven days, from the one the locale starts its week with. */
internal fun weekOf(locale: Locale): List<DayOfWeek> {
    val first = WeekFields.of(locale).firstDayOfWeek
    return List(DAYS_PER_WEEK) { first.plus(it.toLong()) }
}

/** A day's name as a sentence carries it: "Tuesday", "mardi". */
internal fun dayInSentence(day: DayOfWeek, locale: Locale): String = day.getDisplayName(TextStyle.FULL, locale)

private const val DAYS_PER_WEEK = 7

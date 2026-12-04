package org.petkitlocal.feature.device.feeder

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import org.petkitlocal.core.designsystem.component.PkButton
import org.petkitlocal.core.designsystem.component.PkButtonStyle
import org.petkitlocal.core.designsystem.component.PkCard
import org.petkitlocal.core.designsystem.icon.PkIcons
import org.petkitlocal.core.designsystem.theme.PkTheme
import org.petkitlocal.core.domain.model.Meal
import org.petkitlocal.feature.device.R
import org.petkitlocal.feature.device.common.errorText

/**
 * One day's meals, or every day's: their count and portions, a row per meal, Add a meal, and Save.
 * Every day's meals are saved to all seven days at once, after asking when the days differ.
 *
 * @param sameEveryDay whether the week as saved serves the same meals every day.
 */
@Composable
internal fun ColumnScope.DayView(
    day: DayDraft,
    sameEveryDay: Boolean,
    saving: Boolean,
    callbacks: PlanEditorCallbacks,
) {
    val title = if (day.allDays) {
        stringResource(R.string.feeder_every_day_plan)
    } else {
        stringResource(R.string.feeder_day_plan, dayInSentence(day.day, locale()))
    }
    TopBar(title, { callbacks.onEdit(PlanEdit.CloseDay()) })
    LazyColumn(
        verticalArrangement = Arrangement.spacedBy(PkTheme.spacing.xs),
        contentPadding = PaddingValues(
            start = PkTheme.spacing.gutter,
            end = PkTheme.spacing.gutter,
            bottom = PkTheme.spacing.gutter,
        ),
        modifier = Modifier.weight(1f),
    ) {
        item(key = "summary") { DaySummaryCard(day.meals) }
        if (day.allDays) {
            item(key = "every") {
                Text(
                    stringResource(R.string.feeder_every_day_note),
                    style = PkTheme.typography.bodyMedium,
                    color = PkTheme.colors.onSurfaceMuted,
                    modifier = Modifier.padding(bottom = PkTheme.spacing.xs),
                )
            }
        }
        if (day.meals.isEmpty()) {
            item(key = "empty") {
                Text(
                    stringResource(R.string.feeder_day_empty),
                    style = PkTheme.typography.bodyLarge,
                    color = PkTheme.colors.onSurfaceMuted,
                    modifier = Modifier.padding(vertical = PkTheme.spacing.s),
                )
            }
        }
        itemsIndexed(day.meals) { index, meal -> MealRow(meal) { callbacks.onEdit(PlanEdit.EditMeal(index)) } }
        item(key = "add") {
            Column {
                PkButton(
                    stringResource(R.string.feeder_editor_add_meal),
                    onClick = { callbacks.onEdit(PlanEdit.AddMeal) },
                    style = PkButtonStyle.Text,
                    icon = PkIcons.Add,
                    modifier = Modifier.testTag(FeederTestTags.ADD_MEAL),
                )
                if (day.full) ProblemLine(stringResource(R.string.feeder_problem_too_many))
                day.refusal?.let { ProblemLine(errorText(it)) }
            }
        }
    }
    SaveDayButton(day.allDays, sameEveryDay, saving, callbacks)
}

/** Save: a day asks which other days take its meals; every day's go to all seven, asked first if they differ. */
@Composable
private fun SaveDayButton(allDays: Boolean, sameEveryDay: Boolean, saving: Boolean, callbacks: PlanEditorCallbacks) {
    PkButton(
        stringResource(R.string.feeder_editor_save),
        onClick = {
            when {
                !allDays -> callbacks.onEdit(PlanEdit.SaveDay)

                sameEveryDay -> {
                    callbacks.onEdit(PlanEdit.SaveDay)
                    callbacks.onSave()
                }

                else -> callbacks.onEdit(PlanEdit.AskReplace)
            }
        },
        enabled = !saving,
        modifier = Modifier
            .fillMaxWidth()
            .padding(PkTheme.spacing.gutter)
            .testTag(FeederTestTags.SAVE_DAY),
    )
}

/** How many meals and portions the day gives, as two big numbers. */
@Composable
private fun DaySummaryCard(meals: List<Meal>) {
    val portions = meals.sumOf { it.portions.total }
    PkCard(Modifier.fillMaxWidth().padding(bottom = PkTheme.spacing.xs)) {
        Row(Modifier.fillMaxWidth().semantics(mergeDescendants = true) {}) {
            SummaryNumber(
                meals.size,
                pluralStringResource(R.plurals.feeder_tile_meals, meals.size),
                Modifier.weight(1f),
            )
            SummaryNumber(portions, pluralStringResource(R.plurals.feeder_tile_portions, portions), Modifier.weight(1f))
        }
    }
}

@Composable
private fun SummaryNumber(value: Int, label: String, modifier: Modifier = Modifier) {
    Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = modifier) {
        Text(value.toString(), style = PkTheme.typography.headlineLarge)
        Text(label, style = PkTheme.typography.bodyMedium, color = PkTheme.colors.onSurfaceMuted)
    }
}

/** A meal in the day: its time, big, and its portions per hopper; a tap opens its sheet. */
@Composable
private fun MealRow(meal: Meal, onOpen: () -> Unit) {
    val time = clockText(meal.time, locale())
    val description = stringResource(R.string.feeder_edit_meal, time, portionsText(meal.portions))
    Surface(
        onClick = onOpen,
        shape = PkTheme.shapes.tile,
        color = PkTheme.colors.surface,
        modifier = Modifier
            .fillMaxWidth()
            .semantics { contentDescription = description }
            .testTag(FeederTestTags.meal(time)),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.padding(horizontal = PkTheme.spacing.m, vertical = PkTheme.spacing.s),
        ) {
            Text(time, style = PkTheme.typography.headlineSmall, modifier = Modifier.weight(1f))
            PortionPills(meal.portions)
            Icon(
                PkIcons.Edit,
                contentDescription = null,
                tint = PkTheme.colors.onSurfaceMuted,
                modifier = Modifier.padding(start = PkTheme.spacing.s).size(20.dp),
            )
        }
    }
}

@Composable
internal fun ProblemLine(text: String) {
    Text(
        text,
        style = PkTheme.typography.bodyMedium,
        color = PkTheme.colors.warning,
        modifier = Modifier.padding(top = PkTheme.spacing.xxs),
    )
}

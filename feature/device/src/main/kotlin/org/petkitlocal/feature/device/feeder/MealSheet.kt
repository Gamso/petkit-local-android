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
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.SheetValue
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.rememberBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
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
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import java.time.DayOfWeek
import java.time.format.TextStyle
import java.time.temporal.WeekFields
import java.util.Locale
import org.petkitlocal.core.designsystem.component.PkBackButton
import org.petkitlocal.core.designsystem.component.PkButton
import org.petkitlocal.core.designsystem.component.PkButtonStyle
import org.petkitlocal.core.designsystem.component.PkCard
import org.petkitlocal.core.designsystem.component.PkConfirmDialog
import org.petkitlocal.core.designsystem.icon.PkIcons
import org.petkitlocal.core.designsystem.theme.PkTheme
import org.petkitlocal.core.domain.model.Meal
import org.petkitlocal.feature.device.R
import org.petkitlocal.feature.device.common.errorText

/** A meal's sheet over the day. */
@OptIn(ExperimentalMaterial3Api::class) // ModalBottomSheet
@Composable
internal fun MealSheetDialog(meal: MealDraft, onEdit: (PlanEdit) -> Unit) {
    ModalBottomSheet(
        onDismissRequest = { onEdit(PlanEdit.DismissMeal) },
        sheetState = rememberBottomSheetState(
            initialValue = SheetValue.Hidden,
            enabledValues = setOf(SheetValue.Hidden, SheetValue.Expanded),
        ),
        shape = PkTheme.shapes.sheet,
        containerColor = PkTheme.colors.surface,
        contentColor = PkTheme.colors.onSurface,
    ) {
        MealSheet(meal, onEdit, Modifier.navigationBarsPadding())
    }
}

/**
 * The meal sheet's content, outside any window: its time, which opens the clock, a wheel per
 * hopper, Delete for a meal already in the day, and OK, which says what to fix if anything.
 */
@Composable
internal fun MealSheet(meal: MealDraft, onEdit: (PlanEdit) -> Unit, modifier: Modifier = Modifier) {
    var pickingTime by remember { mutableStateOf(false) }
    val locale = locale()
    val time = clockText(meal.time, locale)
    val timeDescription = stringResource(R.string.feeder_editor_meal_time, time)
    Column(
        verticalArrangement = Arrangement.spacedBy(PkTheme.spacing.s),
        modifier = modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = PkTheme.spacing.xl)
            .padding(bottom = PkTheme.spacing.xl)
            .testTag(FeederTestTags.MEAL_SHEET),
    ) {
        MealSheetTitle(meal, time, onEdit)
        FieldRow(stringResource(R.string.feeder_feed_time)) {
            PkButton(
                time,
                onClick = { pickingTime = true },
                style = PkButtonStyle.Secondary,
                icon = PkIcons.Clock,
                modifier = Modifier.semantics { contentDescription = timeDescription },
            )
        }
        PortionWheels(
            portions = meal.portions,
            range = { hopper -> 0..maxOf(MEAL_MAX, meal.portions.of(hopper)) },
            onChange = { hopper, count -> onEdit(PlanEdit.MealPortions(hopper, count)) },
        )
        when (meal.problem) {
            MealProblem.NothingServed -> ProblemLine(stringResource(R.string.feeder_nothing_chosen))
            MealProblem.SameTime -> ProblemLine(stringResource(R.string.feeder_meal_same_time, time))
            null -> Unit
        }
        MealButtons(onEdit)
    }
    if (pickingTime) {
        TimePickerSheet(meal.time, onPick = { onEdit(PlanEdit.MealTime(it)) }, onDismiss = { pickingTime = false })
    }
}

/** "Meal at 18:00" or "New meal", and Delete for a meal already in the day. */
@Composable
private fun MealSheetTitle(meal: MealDraft, time: String, onEdit: (PlanEdit) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(
            if (meal.index == null) {
                stringResource(R.string.feeder_meal_new)
            } else {
                stringResource(R.string.feeder_meal_title, time)
            },
            style = PkTheme.typography.titleLarge,
            modifier = Modifier.weight(1f).semantics { heading() },
        )
        if (meal.index != null) {
            DangerTextButton(stringResource(R.string.feeder_meal_delete)) { onEdit(PlanEdit.DeleteMeal()) }
        }
    }
}

@Composable
private fun MealButtons(onEdit: (PlanEdit) -> Unit) {
    Row(horizontalArrangement = Arrangement.spacedBy(PkTheme.spacing.xs), modifier = Modifier.fillMaxWidth()) {
        PkButton(
            stringResource(R.string.feeder_cancel),
            onClick = { onEdit(PlanEdit.DismissMeal) },
            style = PkButtonStyle.Secondary,
            modifier = Modifier.weight(1f),
        )
        PkButton(
            stringResource(R.string.feeder_ok),
            onClick = { onEdit(PlanEdit.ConfirmMeal) },
            modifier = Modifier.weight(1f).testTag(FeederTestTags.MEAL_OK),
        )
    }
}

/** A text button in the danger colour: Delete on the meal sheet, which then asks. */
@Composable
private fun DangerTextButton(text: String, onClick: () -> Unit) {
    Surface(
        onClick = onClick,
        shape = PkTheme.shapes.button,
        color = PkTheme.colors.surface,
        contentColor = PkTheme.colors.danger,
        modifier = Modifier.testTag(FeederTestTags.MEAL_DELETE),
    ) {
        Text(
            text,
            style = PkTheme.typography.labelLarge,
            fontWeight = FontWeight.SemiBold,
            modifier = Modifier.padding(horizontal = PkTheme.spacing.s, vertical = PkTheme.spacing.s),
        )
    }
}

/** A meal's wheels go up to this, or to the meal's own count if it is higher. */
private const val MEAL_MAX = 10

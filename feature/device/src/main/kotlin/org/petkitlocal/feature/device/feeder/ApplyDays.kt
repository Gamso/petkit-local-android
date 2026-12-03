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

/**
 * "Save Tuesday's plan; also apply it to:" the other days with their meals in short, Select all,
 * the day alone, or the days chosen.
 */
@Composable
internal fun ApplyDays(
    draft: PlanDraft,
    day: DayDraft,
    chosen: Set<DayOfWeek>,
    saving: Boolean,
    callbacks: PlanEditorCallbacks,
    modifier: Modifier = Modifier,
) {
    val locale = locale()
    val name = dayName(day.day, locale)
    Surface(
        shape = PkTheme.shapes.dialog,
        color = PkTheme.colors.surface,
        contentColor = PkTheme.colors.onSurface,
        modifier = modifier.testTag(FeederTestTags.APPLY_DAYS),
    ) {
        Column(Modifier.verticalScroll(rememberScrollState()).padding(PkTheme.spacing.xl)) {
            Text(
                stringResource(R.string.feeder_apply_title, dayInSentence(day.day, locale)),
                style = PkTheme.typography.titleLarge,
            )
            Text(
                stringResource(R.string.feeder_apply_message),
                style = PkTheme.typography.bodyMedium,
                color = PkTheme.colors.onSurfaceMuted,
                modifier = Modifier.padding(top = PkTheme.spacing.xs),
            )
            weekOf(locale).filter { it != day.day }.forEach { other ->
                ApplyDayRow(other, draft.meals(other), other in chosen) {
                    callbacks.onEdit(PlanEdit.ToggleApply(other))
                }
            }
            PkButton(
                stringResource(R.string.feeder_apply_all),
                onClick = { callbacks.onEdit(PlanEdit.ApplyToAll) },
                style = PkButtonStyle.Text,
            )
            ApplyButtons(name, chosen, saving, callbacks)
        }
    }
}

/** Another day, its meals in short, and whether it takes the day's meals. */
@Composable
private fun ApplyDayRow(day: DayOfWeek, meals: List<Meal>, on: Boolean, onToggle: () -> Unit) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .toggleable(value = on, role = Role.Checkbox) { onToggle() }
            .padding(vertical = PkTheme.spacing.xxs)
            .testTag(FeederTestTags.applyDay(day)),
    ) {
        Column(Modifier.weight(1f)) {
            Text(dayName(day, locale()), style = PkTheme.typography.bodyLarge)
            Text(daySummary(meals), style = PkTheme.typography.labelMedium, color = PkTheme.colors.onSurfaceMuted)
        }
        Checkbox(
            checked = on,
            onCheckedChange = null,
            colors = CheckboxDefaults.colors(
                checkedColor = PkTheme.colors.accent,
                checkmarkColor = PkTheme.colors.onAccent,
                uncheckedColor = PkTheme.colors.outline,
            ),
        )
    }
}

/** Save to the days chosen (or the day alone when none is), the day alone, and Cancel. */
@Composable
private fun ApplyButtons(name: String, chosen: Set<DayOfWeek>, saving: Boolean, callbacks: PlanEditorCallbacks) {
    Column(
        verticalArrangement = Arrangement.spacedBy(PkTheme.spacing.xs),
        modifier = Modifier.fillMaxWidth().padding(top = PkTheme.spacing.s),
    ) {
        PkButton(
            if (chosen.isEmpty()) {
                stringResource(R.string.feeder_editor_save)
            } else {
                pluralStringResource(R.plurals.feeder_apply_count, chosen.size, chosen.size)
            },
            onClick = callbacks.onSave,
            enabled = !saving,
            modifier = Modifier.fillMaxWidth().testTag(FeederTestTags.SAVE),
        )
        if (chosen.isNotEmpty()) {
            PkButton(
                stringResource(R.string.feeder_apply_only, name),
                onClick = {
                    callbacks.onEdit(PlanEdit.ApplyToNone)
                    callbacks.onSave()
                },
                style = PkButtonStyle.Secondary,
                enabled = !saving,
                modifier = Modifier.fillMaxWidth(),
            )
        }
        PkButton(
            stringResource(R.string.feeder_cancel),
            onClick = { callbacks.onEdit(PlanEdit.DismissApply) },
            style = PkButtonStyle.Text,
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

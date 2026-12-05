package org.petkitlocal.feature.device.settings

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.RadioButton
import androidx.compose.material3.RadioButtonDefaults
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.SliderState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableDoubleStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import kotlin.math.abs
import kotlin.math.roundToInt
import org.petkitlocal.core.designsystem.component.PkButton
import org.petkitlocal.core.designsystem.component.PkButtonStyle
import org.petkitlocal.core.designsystem.component.PkCard
import org.petkitlocal.core.designsystem.component.PkIconButton
import org.petkitlocal.core.designsystem.icon.PkIcons
import org.petkitlocal.core.designsystem.theme.PkTheme
import org.petkitlocal.core.domain.DomainError
import org.petkitlocal.core.domain.model.DeviceTimezone
import org.petkitlocal.core.domain.model.TimezoneOffsets
import org.petkitlocal.core.domain.model.TimezoneSource
import org.petkitlocal.feature.device.R
import org.petkitlocal.feature.device.common.DeviceSectionTitle
import org.petkitlocal.feature.device.common.DeviceTestTags
import org.petkitlocal.feature.device.common.errorText

/** The time zone editor while open: whether a value is in flight, and why the last one was refused. */
data class TimezoneEditorState(val saving: Boolean = false, val error: DomainError? = null)

/**
 * The device's clock (issue #131): the UTC offset every meal and cleaning time runs on, under its
 * own title. Shown once read; a device whose time zone could not be read shows nothing here.
 */
internal fun LazyListScope.timezoneSetting(timezone: DeviceTimezone?, onEdit: () -> Unit) {
    timezone ?: return
    item(key = "timezone-title") { DeviceSectionTitle(stringResource(R.string.device_timezone_section)) }
    item(key = "timezone") { TimezoneCard(timezone, onEdit) }
}

@Composable
private fun TimezoneCard(timezone: DeviceTimezone, onEdit: () -> Unit) {
    val title = stringResource(R.string.device_timezone_title)
    PkCard(Modifier.fillMaxWidth()) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .fillMaxWidth()
                .defaultMinSize(minHeight = PkTheme.spacing.minTouchTarget)
                .clickable(onClickLabel = title, role = Role.Button, onClick = onEdit)
                .padding(vertical = PkTheme.spacing.xxs)
                .testTag(DeviceTestTags.TIMEZONE_ROW),
        ) {
            Column(Modifier.weight(1f)) {
                Text(
                    title,
                    style = PkTheme.typography.bodyLarge.copy(fontWeight = FontWeight.SemiBold),
                    color = PkTheme.colors.onSurface,
                )
                Text(
                    timezoneSourceText(timezone),
                    style = PkTheme.typography.bodyMedium,
                    color = PkTheme.colors.onSurfaceMuted,
                )
            }
            Spacer(Modifier.width(PkTheme.spacing.s))
            Text(
                offsetText(timezone.effective),
                style = PkTheme.typography.labelLarge,
                color = PkTheme.colors.accent,
                textAlign = TextAlign.End,
            )
            Spacer(Modifier.width(PkTheme.spacing.xxs))
            Icon(
                PkIcons.Edit,
                contentDescription = null,
                tint = PkTheme.colors.onSurfaceMuted,
                modifier = Modifier.size(18.dp),
            )
        }
    }
}

/** Where the offset in use comes from, in a sentence. */
@Composable
internal fun timezoneSourceText(timezone: DeviceTimezone): String = when (timezone.source) {
    TimezoneSource.Fixed -> stringResource(R.string.device_timezone_source_fixed)

    TimezoneSource.DeviceZone ->
        timezone.zone
            ?.let { stringResource(R.string.device_timezone_source_zone, it) }
            ?: stringResource(R.string.device_timezone_source_automatic)

    TimezoneSource.DeviceOffset -> stringResource(R.string.device_timezone_source_device)

    TimezoneSource.Server -> stringResource(R.string.device_timezone_source_server)

    null -> stringResource(R.string.device_timezone_source_automatic)
}

/** `UTC+1`, `UTC−3:30`, `UTC+5:45`, `UTC+0`: hours, and minutes when there are some. */
internal fun offsetText(hours: Double): String {
    val minutes = (hours * MINUTES_PER_HOUR).roundToInt()
    val sign = if (minutes < 0) "−" else "+"
    val whole = abs(minutes) / MINUTES_PER_HOUR
    val rest = abs(minutes) % MINUTES_PER_HOUR
    return if (rest == 0) "UTC$sign$whole" else "UTC$sign$whole:${rest.toString().padStart(2, '0')}"
}

private const val MINUTES_PER_HOUR = 60

@Composable
internal fun TimezoneEditorDialog(
    timezone: DeviceTimezone,
    state: TimezoneEditorState,
    onSave: (Double?) -> Unit,
    onDismiss: () -> Unit,
) {
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        TimezoneEditorContent(
            timezone,
            state,
            onSave,
            onDismiss,
            Modifier
                .padding(PkTheme.spacing.gutter)
                .fillMaxWidth(),
        )
    }
}

/**
 * Automatic, or a fixed offset chosen with a stepper and a slider by quarter hours. Save is
 * disabled only while the value is in flight; a refusal is said above the buttons.
 */
@Composable
internal fun TimezoneEditorContent(
    timezone: DeviceTimezone,
    state: TimezoneEditorState,
    onSave: (Double?) -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var fixed by rememberSaveable { mutableStateOf(timezone.fixed != null) }
    var draft by rememberSaveable { mutableDoubleStateOf(TimezoneOffsets.snap(timezone.fixed ?: timezone.effective)) }
    Surface(
        shape = PkTheme.shapes.dialog,
        color = PkTheme.colors.surface,
        contentColor = PkTheme.colors.onSurface,
        modifier = modifier.testTag(DeviceTestTags.TIMEZONE_EDITOR),
    ) {
        Column(
            verticalArrangement = Arrangement.spacedBy(PkTheme.spacing.s),
            modifier = Modifier
                .verticalScroll(rememberScrollState())
                .padding(PkTheme.spacing.xl),
        ) {
            Text(
                stringResource(R.string.device_timezone_title),
                style = PkTheme.typography.titleLarge,
                color = PkTheme.colors.onSurface,
            )
            Text(
                stringResource(R.string.device_timezone_explanation),
                style = PkTheme.typography.bodyMedium,
                color = PkTheme.colors.onSurfaceMuted,
            )
            Column(Modifier.selectableGroup()) {
                ModeRow(
                    title = stringResource(R.string.device_timezone_automatic),
                    detail = automaticText(timezone),
                    selected = !fixed,
                    tag = DeviceTestTags.TIMEZONE_AUTOMATIC,
                    onClick = { fixed = false },
                )
                ModeRow(
                    title = stringResource(R.string.device_timezone_fixed),
                    detail = stringResource(R.string.device_timezone_fixed_detail),
                    selected = fixed,
                    tag = DeviceTestTags.TIMEZONE_FIXED,
                    onClick = { fixed = true },
                )
            }
            if (fixed) OffsetPicker(draft, onChange = { draft = it })
            state.error?.let { error ->
                Text(
                    errorText(error),
                    style = PkTheme.typography.bodyMedium,
                    color = PkTheme.colors.danger,
                    modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                )
            }
            TimezoneButtons(state.saving, onSave = { onSave(if (fixed) draft else null) }, onDismiss)
        }
    }
}

/** Cancel and Save; Save is disabled only while the value is in flight. */
@Composable
private fun TimezoneButtons(saving: Boolean, onSave: () -> Unit, onDismiss: () -> Unit) {
    Row(
        horizontalArrangement = Arrangement.spacedBy(PkTheme.spacing.xs, Alignment.End),
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = PkTheme.spacing.xs),
    ) {
        PkButton(
            stringResource(org.petkitlocal.core.designsystem.R.string.pk_cancel),
            onDismiss,
            style = PkButtonStyle.Text,
        )
        PkButton(
            stringResource(if (saving) R.string.device_editor_saving else R.string.device_editor_save),
            onClick = onSave,
            enabled = !saving,
            modifier = Modifier.testTag(DeviceTestTags.EDITOR_SAVE),
        )
    }
}

/** What automatic would give: the zone the device reported, else where the offset would come from. */
@Composable
private fun automaticText(timezone: DeviceTimezone): String {
    val zone = timezone.zone
    return if (zone != null) {
        stringResource(R.string.device_timezone_automatic_zone, zone)
    } else {
        stringResource(R.string.device_timezone_automatic_detail)
    }
}

@Composable
private fun ModeRow(title: String, detail: String, selected: Boolean, tag: String, onClick: () -> Unit) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = PkTheme.spacing.minTouchTarget)
            .selectable(selected = selected, role = Role.RadioButton, onClick = onClick)
            .padding(vertical = PkTheme.spacing.xxs)
            .testTag(tag),
    ) {
        RadioButton(
            selected = selected,
            onClick = null,
            colors = RadioButtonDefaults.colors(
                selectedColor = PkTheme.colors.accent,
                unselectedColor = PkTheme.colors.onSurfaceMuted,
            ),
        )
        Column(
            Modifier
                .weight(1f)
                .padding(start = PkTheme.spacing.s),
        ) {
            Text(title, style = PkTheme.typography.bodyLarge, color = PkTheme.colors.onSurface)
            Text(detail, style = PkTheme.typography.bodyMedium, color = PkTheme.colors.onSurfaceMuted)
        }
    }
}

/** The fixed offset: in words, with a stepper by a quarter hour and a slider over the whole range. */
@Composable
private fun OffsetPicker(draft: Double, onChange: (Double) -> Unit) {
    Text(
        offsetText(draft),
        style = PkTheme.typography.headlineLarge,
        color = PkTheme.colors.onSurface,
        textAlign = TextAlign.Center,
        modifier = Modifier
            .fillMaxWidth()
            .semantics { liveRegion = LiveRegionMode.Polite },
    )
    Row(verticalAlignment = Alignment.CenterVertically) {
        PkIconButton(PkIcons.Remove, stringResource(R.string.device_editor_decrease), {
            onChange(TimezoneOffsets.snap(draft - TimezoneOffsets.STEP))
        })
        val range = TimezoneOffsets.MIN.toFloat()..TimezoneOffsets.MAX.toFloat()
        val slider = remember { SliderState(draft.toFloat(), trackRange = range) }
        slider.value = draft.toFloat()
        Slider(
            state = slider,
            onValueChange = { onChange(TimezoneOffsets.snap(it.toDouble())) },
            colors = SliderDefaults.colors(
                thumbColor = PkTheme.colors.accent,
                activeTrackColor = PkTheme.colors.accent,
                inactiveTrackColor = PkTheme.colors.surfaceMuted,
            ),
            modifier = Modifier
                .weight(1f)
                .padding(horizontal = PkTheme.spacing.xs),
        )
        PkIconButton(PkIcons.Add, stringResource(R.string.device_editor_increase), {
            onChange(TimezoneOffsets.snap(draft + TimezoneOffsets.STEP))
        })
    }
    Text(
        stringResource(R.string.device_editor_range, offsetText(TimezoneOffsets.MIN), offsetText(TimezoneOffsets.MAX)),
        style = PkTheme.typography.bodyMedium,
        color = PkTheme.colors.onSurfaceMuted,
        textAlign = TextAlign.Center,
        modifier = Modifier.fillMaxWidth(),
    )
}

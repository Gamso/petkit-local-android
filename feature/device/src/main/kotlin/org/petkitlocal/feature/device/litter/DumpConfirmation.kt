package org.petkitlocal.feature.device.litter

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import org.petkitlocal.core.designsystem.component.PkButton
import org.petkitlocal.core.designsystem.component.PkButtonStyle
import org.petkitlocal.core.designsystem.component.PkConfirmDialog
import org.petkitlocal.core.designsystem.icon.PkIcons
import org.petkitlocal.core.designsystem.theme.PkTheme
import org.petkitlocal.core.domain.model.DeviceAction
import org.petkitlocal.core.ui.rememberServerLabels
import org.petkitlocal.feature.device.R
import org.petkitlocal.feature.device.common.CONFIRM_ARM_MS

/**
 * Dump Litter once its steps are known (issue #155): what cannot be undone, the two things to
 * have done before, the one to do after, and the way back to the guide.
 */
@Composable
internal fun DumpConfirmation(
    action: DeviceAction,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
    onSeeSteps: () -> Unit,
) {
    val name = rememberServerLabels().action(action.key, action.name)
    PkConfirmDialog(
        title = stringResource(R.string.device_confirm_title, name),
        message = stringResource(R.string.dump_confirm_message),
        confirmLabel = name,
        onConfirm = onConfirm,
        onDismiss = onDismiss,
        armDelayMillis = CONFIRM_ARM_MS,
        details = { DumpReminders(onSeeSteps) },
    )
}

@Composable
internal fun ColumnScope.DumpReminders(onSeeSteps: () -> Unit) {
    Moment(R.string.dump_confirm_before)
    Reminder(R.string.dump_confirm_bag)
    Reminder(R.string.dump_confirm_remover)
    Moment(R.string.dump_confirm_after)
    Reminder(R.string.dump_confirm_off)
    PkButton(stringResource(R.string.dump_confirm_steps_again), onClick = onSeeSteps, style = PkButtonStyle.Text)
}

@Composable
private fun Moment(text: Int) = Text(
    stringResource(text),
    style = PkTheme.typography.labelLarge,
    modifier = Modifier.semantics { heading() },
)

/** A plain mark, not a tick: the app cannot know that it is done. */
@Composable
private fun Reminder(text: Int) = Row(horizontalArrangement = Arrangement.spacedBy(PkTheme.spacing.xs)) {
    Icon(
        PkIcons.ChevronRight,
        contentDescription = null,
        tint = PkTheme.colors.accent,
        modifier = Modifier.size(20.dp),
    )
    Text(stringResource(text), style = PkTheme.typography.bodyMedium)
}

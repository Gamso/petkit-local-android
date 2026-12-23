package org.petkitlocal.feature.device.litter

import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import java.time.Duration
import java.time.LocalDate
import java.time.ZoneId
import org.petkitlocal.core.designsystem.component.PkButton
import org.petkitlocal.core.designsystem.component.PkButtonStyle
import org.petkitlocal.core.designsystem.icon.PkIcons
import org.petkitlocal.core.designsystem.theme.PkTheme
import org.petkitlocal.core.domain.litter.LitterWork
import org.petkitlocal.core.domain.litter.Maintenance
import org.petkitlocal.core.domain.litter.MaintenanceRules
import org.petkitlocal.core.domain.litter.MaintenanceStage
import org.petkitlocal.core.ui.formatSince
import org.petkitlocal.feature.device.R
import org.petkitlocal.feature.device.common.currentLocale

/**
 * Orange, not red: a state the user chose, which keeps the box out of service until it is ended.
 * It says what the box reports, whoever asked for it, and what was asked but not confirmed.
 */
@Composable
internal fun MaintenanceBanner(
    work: LitterWork,
    maintenance: Maintenance,
    sending: Set<String>,
    today: LocalDate,
    zone: ZoneId,
    callbacks: LitterWorkCallbacks,
    modifier: Modifier = Modifier,
) {
    val on = maintenance.isOn
    WorkCard(
        icon = PkIcons.Build,
        title = stringResource(
            when (maintenance.stage) {
                MaintenanceStage.EnterAsked -> R.string.maintenance_enter_asked
                MaintenanceStage.EnterUnconfirmed -> R.string.maintenance_enter_unconfirmed
                MaintenanceStage.Leaving -> R.string.maintenance_leaving
                else -> R.string.maintenance_on
            },
        ),
        warning = on || maintenance.stage == MaintenanceStage.EnterUnconfirmed,
        modifier = modifier.testTag(LitterWorkTestTags.MAINTENANCE),
        buttons = { MaintenanceButtons(work, maintenance.stage, sending, callbacks) },
    ) {
        maintenance.since?.takeIf { on }?.let { since ->
            Text(
                listOfNotNull(
                    stringResource(R.string.maintenance_since, formatSince(since, today, zone, currentLocale())),
                    work.maintenanceFor?.let { durationText(it) },
                ).joinToString(" · "),
                style = PkTheme.typography.labelLarge,
            )
        }
        val text = when (maintenance.stage) {
            MaintenanceStage.EnterAsked -> R.string.maintenance_enter_asked_text
            MaintenanceStage.EnterUnconfirmed -> R.string.maintenance_check_box
            MaintenanceStage.On -> R.string.maintenance_on_text
            MaintenanceStage.ExitAsked -> R.string.maintenance_exit_asked_text
            MaintenanceStage.ExitUnconfirmed -> R.string.maintenance_exit_unconfirmed_text
            MaintenanceStage.Leaving -> R.string.maintenance_leaving_text
        }
        Text(stringResource(text), style = PkTheme.typography.bodyMedium)
    }
}

@Composable
private fun MaintenanceButtons(
    work: LitterWork,
    stage: MaintenanceStage,
    sending: Set<String>,
    callbacks: LitterWorkCallbacks,
) {
    when (stage) {
        MaintenanceStage.EnterAsked, MaintenanceStage.ExitAsked, MaintenanceStage.Leaving -> Unit

        MaintenanceStage.EnterUnconfirmed -> {
            // The user confirmed it already; the page still asks, as each time it is pressed.
            ActionButton(
                work.device,
                MaintenanceRules.START,
                sending,
                callbacks.onAction,
                label = R.string.work_try_again,
            )
            PkButton(
                stringResource(R.string.work_not_now),
                onClick = callbacks.onForgetRequest,
                style = PkButtonStyle.Text,
            )
        }

        MaintenanceStage.On -> {
            ActionButton(work.device, MaintenanceRules.STOP, sending, callbacks.onAction)
            if (work.canGuideAddingLitter) {
                PkButton(
                    stringResource(R.string.add_litter_title),
                    onClick = callbacks.onOpenAddLitter,
                    style = PkButtonStyle.Secondary,
                )
            }
        }

        MaintenanceStage.ExitUnconfirmed ->
            ActionButton(
                work.device,
                MaintenanceRules.STOP,
                sending,
                callbacks.onAction,
                label = R.string.work_try_again,
            )
    }
}

/** Whole minutes, then hours: `25 min`, `2 h 05`. */
@Composable
private fun durationText(duration: Duration): String {
    val hours = duration.toHours().toInt()
    val minutes = (duration.toMinutes() % MINUTES_PER_HOUR).toInt()
    return if (hours == 0) {
        stringResource(R.string.fountain_minutes, minutes)
    } else {
        stringResource(R.string.fountain_hours_minutes, hours, minutes)
    }
}

private const val MINUTES_PER_HOUR = 60

package org.petkitlocal.feature.home

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import java.time.LocalDate
import java.time.ZoneId
import org.petkitlocal.core.designsystem.component.PkButton
import org.petkitlocal.core.designsystem.icon.PkIcons
import org.petkitlocal.core.designsystem.theme.PkTheme
import org.petkitlocal.core.domain.home.DeviceOverview
import org.petkitlocal.core.domain.litter.Maintenance
import org.petkitlocal.core.domain.litter.MaintenanceRules
import org.petkitlocal.core.domain.litter.MaintenanceStage
import org.petkitlocal.core.ui.formatSince
import org.petkitlocal.core.ui.rememberServerLabels

/**
 * A litter box in maintenance (issue #155): easy to forget, and out of service until it is ended,
 * so Home says it and ends it without opening the box's page. Orange, not red: a chosen state.
 */
@Composable
internal fun MaintenanceCard(
    overview: DeviceOverview,
    maintenance: Maintenance,
    exit: MaintenanceExit?,
    today: LocalDate,
    zone: ZoneId,
    onExit: () -> Unit,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = PkTheme.colors
    Surface(
        onClick = onClick,
        shape = PkTheme.shapes.card,
        color = colors.warningContainer,
        contentColor = colors.onWarningContainer,
        modifier = modifier.fillMaxWidth().testTag(HomeTestTags.maintenance(overview.device.id)),
    ) {
        Column(
            verticalArrangement = Arrangement.spacedBy(PkTheme.spacing.xs),
            modifier = Modifier.padding(PkTheme.spacing.m),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(PkIcons.Build, contentDescription = null, tint = colors.warning, modifier = Modifier.size(22.dp))
                Spacer(Modifier.width(PkTheme.spacing.xs))
                Column(Modifier.weight(1f)) {
                    Text(
                        stringResource(
                            R.string.home_alert_line,
                            stringResource(maintenanceTitle(maintenance.stage)),
                            overview.device.modelName,
                        ),
                        style = PkTheme.typography.titleMedium,
                    )
                    maintenance.since?.takeIf { maintenance.isOn }?.let { since ->
                        val locale = LocalConfiguration.current.locales[0]
                        Text(
                            stringResource(R.string.home_maintenance_since, formatSince(since, today, zone, locale)),
                            style = PkTheme.typography.labelLarge,
                        )
                    }
                }
            }
            maintenanceText(maintenance.stage, exit)?.let { Text(it, style = PkTheme.typography.bodyMedium) }
            val action = overview.device.actions.firstOrNull { it.key == MaintenanceRules.STOP }
            if (action != null && maintenance.canExit) {
                PkButton(
                    if (maintenance.stage == MaintenanceStage.ExitUnconfirmed) {
                        stringResource(R.string.home_maintenance_try_again)
                    } else {
                        rememberServerLabels().action(action.key, action.name)
                    },
                    onClick = onExit,
                    enabled = exit != MaintenanceExit.Sending,
                    modifier = Modifier.testTag(HomeTestTags.exitMaintenance(overview.device.id)),
                )
            }
        }
    }
}

private val Maintenance.canExit: Boolean
    get() = stage == MaintenanceStage.On || stage == MaintenanceStage.ExitUnconfirmed

private fun maintenanceTitle(stage: MaintenanceStage): Int = when (stage) {
    MaintenanceStage.Leaving -> R.string.home_maintenance_leaving
    else -> R.string.home_maintenance
}

/** What the box is waited for, or why the request did not go; nothing while it is simply on. */
@Composable
private fun maintenanceText(stage: MaintenanceStage, exit: MaintenanceExit?): String? = when {
    exit == MaintenanceExit.Sending -> stringResource(R.string.home_maintenance_sending)

    exit is MaintenanceExit.Failed -> stringResource(
        R.string.home_maintenance_failed,
        refreshErrorMessage(exit.error),
    )

    stage == MaintenanceStage.ExitAsked -> stringResource(R.string.home_maintenance_exit_asked)

    stage == MaintenanceStage.ExitUnconfirmed -> stringResource(R.string.home_maintenance_unconfirmed)

    else -> null
}

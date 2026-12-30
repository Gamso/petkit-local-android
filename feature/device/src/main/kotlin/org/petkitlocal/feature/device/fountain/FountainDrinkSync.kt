package org.petkitlocal.feature.device.fountain

import android.os.Build
import androidx.annotation.StringRes
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import org.petkitlocal.core.designsystem.icon.PkIcons
import org.petkitlocal.core.designsystem.theme.PkTheme
import org.petkitlocal.core.domain.drinksync.DrinkSyncFailure
import org.petkitlocal.core.domain.drinksync.DrinkSyncStep
import org.petkitlocal.core.domain.drinksync.FountainLinkFailure
import org.petkitlocal.core.domain.drinksync.ServerSyncFailure
import org.petkitlocal.feature.device.R
import org.petkitlocal.feature.device.common.currentLocale
import org.petkitlocal.feature.device.common.errorText

/**
 * A CTW3's drink sync as one line at the top of its page (issues #104, #122, after PetKit's app):
 * the fountain keeps its drinks and gives them only over a direct Bluetooth link, so the phone
 * reads them and sends them to the server. The sync starts by itself when the page opens and
 * Android already allows Bluetooth; the line says where it stands (searching, connected, the
 * percentage read, sending, done) or why it failed in a few words, and when one last succeeded
 * on this phone. A tap starts it again, or opens Android's settings when the permission was
 * refused; it takes no tap only while a sync runs.
 */
@Composable
internal fun DrinkSyncLine(
    state: DrinkSyncState,
    today: LocalDate,
    zone: ZoneId,
    onSync: () -> Unit,
    onOpenSettings: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val step = state.step
    val opensSettings = step.isPermissionRefused()
    val colors = PkTheme.colors
    val tint = if (step is DrinkSyncStep.Failed) colors.onWarningContainer else colors.onSurface
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = modifier
            .clip(PkTheme.shapes.tile)
            .background(if (step is DrinkSyncStep.Failed) colors.warningContainer else colors.surface)
            .clickable(
                enabled = !state.running,
                onClickLabel = stringResource(clickLabel(step)),
                role = Role.Button,
                onClick = if (opensSettings) onOpenSettings else onSync,
            )
            .defaultMinSize(minHeight = PkTheme.spacing.minTouchTarget)
            .padding(horizontal = PkTheme.spacing.s, vertical = PkTheme.spacing.xxs)
            .semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Polite }
            .testTag(FountainTestTags.DRINK_SYNC),
    ) {
        StatusIcon(state, tint)
        Spacer(Modifier.width(PkTheme.spacing.xs))
        Column(Modifier.weight(1f, fill = false), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                statusText(state),
                style = PkTheme.typography.labelLarge,
                color = tint,
                modifier = Modifier.testTag(FountainTestTags.DRINK_SYNC_STATUS),
            )
            Text(
                detailText(state, today, zone),
                style = PkTheme.typography.labelMedium,
                color = if (step is DrinkSyncStep.Failed) tint else colors.onSurfaceMuted,
                modifier = Modifier.testTag(FountainTestTags.DRINK_SYNC_LAST),
            )
        }
    }
}

@Composable
private fun StatusIcon(state: DrinkSyncState, tint: Color) {
    val step = state.step
    val icon: ImageVector? = when {
        state.askingPermission -> PkIcons.Bluetooth
        step == null -> PkIcons.Sync
        step is DrinkSyncStep.Done -> PkIcons.Check
        step is DrinkSyncStep.Failed -> PkIcons.Warning
        step == DrinkSyncStep.Connected -> PkIcons.Bluetooth
        else -> null
    }
    Box(Modifier.size(20.dp), contentAlignment = Alignment.Center) {
        when {
            icon != null -> Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.size(20.dp))

            step is DrinkSyncStep.Reading -> CircularProgressIndicator(
                progress = { step.percent / PERCENT },
                color = PkTheme.colors.accent,
                trackColor = PkTheme.colors.surfaceMuted,
                strokeWidth = 2.dp,
                modifier = Modifier.size(18.dp),
            )

            else -> WorkingIndicator()
        }
    }
}

/**
 * The spinner while the fountain is searched for, or the drinks sent. Still in inspection mode
 * (previews, screenshot tests): animated, it never lets Robolectric's looper go idle and the
 * capture hangs.
 */
@Composable
private fun WorkingIndicator() {
    val modifier = Modifier.size(18.dp)
    if (LocalInspectionMode.current) {
        CircularProgressIndicator(
            progress = { STILL_PROGRESS },
            color = PkTheme.colors.accent,
            strokeWidth = 2.dp,
            modifier = modifier,
        )
    } else {
        CircularProgressIndicator(color = PkTheme.colors.accent, strokeWidth = 2.dp, modifier = modifier)
    }
}

private const val STILL_PROGRESS = 0.25f
private const val PERCENT = 100f

/** What a tap does, for TalkBack: sync, sync again, retry, or open Android's settings. */
@StringRes
private fun clickLabel(step: DrinkSyncStep?): Int = when {
    step.isPermissionRefused() -> R.string.fountain_sync_open_settings_label
    step is DrinkSyncStep.Failed -> R.string.fountain_sync_retry_label
    else -> R.string.fountain_sync_button
}

@Composable
private fun statusText(state: DrinkSyncState): String {
    val nearby = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S
    val step = state.step
    return when {
        state.askingPermission -> stringResource(
            if (nearby) R.string.fountain_sync_permission_reason else R.string.fountain_sync_location_reason,
        )

        step == null -> stringResource(R.string.fountain_sync_button)

        else -> stepText(step, nearby)
    }
}

@Composable
private fun stepText(step: DrinkSyncStep, nearby: Boolean): String = when (step) {
    DrinkSyncStep.Searching -> stringResource(R.string.fountain_sync_searching)

    DrinkSyncStep.Connected -> stringResource(R.string.fountain_sync_connected)

    is DrinkSyncStep.Reading -> stringResource(R.string.fountain_sync_progress, step.percent)

    DrinkSyncStep.ServerReading -> stringResource(R.string.fountain_sync_server_reading)

    is DrinkSyncStep.Uploading -> pluralStringResource(R.plurals.fountain_sync_uploading, step.drinks, step.drinks)

    is DrinkSyncStep.Done -> if (step.newDrinks == 0) {
        stringResource(R.string.fountain_sync_done_none)
    } else {
        pluralStringResource(R.plurals.fountain_sync_done, step.newDrinks, step.newDrinks)
    }

    is DrinkSyncStep.Failed -> failureText(step.reason, nearby)
}

@Composable
private fun failureText(reason: DrinkSyncFailure, nearby: Boolean): String = when (reason) {
    is DrinkSyncFailure.Link -> stringResource(
        if (reason.reason == FountainLinkFailure.PermissionMissing && !nearby) {
            R.string.fountain_sync_location_refused
        } else {
            LINK_FAILURE_TEXTS.getValue(reason.reason)
        },
    )

    is DrinkSyncFailure.SecretUnknown -> stringResource(R.string.fountain_sync_secret_unknown)

    is DrinkSyncFailure.SecretInvalid -> stringResource(R.string.fountain_sync_secret_invalid)

    DrinkSyncFailure.Unsupported -> stringResource(R.string.fountain_sync_unsupported)

    is DrinkSyncFailure.ServerBluetooth -> stringResource(SERVER_FAILURE_TEXTS.getValue(reason.reason))

    is DrinkSyncFailure.Server -> stringResource(R.string.fountain_sync_server_failed, errorText(reason.error))
}

/** What each way the link failed says, in a few words (a refused permission names location before Android 12). */
private val LINK_FAILURE_TEXTS: Map<FountainLinkFailure, Int> = mapOf(
    FountainLinkFailure.BluetoothUnavailable to R.string.fountain_sync_bluetooth_unavailable,
    FountainLinkFailure.BluetoothOff to R.string.fountain_sync_bluetooth_off,
    FountainLinkFailure.PermissionMissing to R.string.fountain_sync_permission_refused,
    FountainLinkFailure.NotFound to R.string.fountain_sync_not_found,
    FountainLinkFailure.SecretRefused to R.string.fountain_sync_secret_refused,
    FountainLinkFailure.ClockRefused to R.string.fountain_sync_clock_refused,
    FountainLinkFailure.StreamRefused to R.string.fountain_sync_stream_refused,
    FountainLinkFailure.Timeout to R.string.fountain_sync_timeout,
    FountainLinkFailure.ConnectionLost to R.string.fountain_sync_connection_lost,
)

/** What each way petkit-local's own reading failed says. */
private val SERVER_FAILURE_TEXTS: Map<ServerSyncFailure, Int> = mapOf(
    ServerSyncFailure.BluetoothUnavailable to R.string.fountain_sync_server_bluetooth_unavailable,
    ServerSyncFailure.NotFound to R.string.fountain_sync_server_not_found,
    ServerSyncFailure.SecretUnknown to R.string.fountain_sync_secret_unknown,
    ServerSyncFailure.SecretRefused to R.string.fountain_sync_secret_refused,
    ServerSyncFailure.LinkLost to R.string.fountain_sync_connection_lost,
    ServerSyncFailure.Failed to R.string.fountain_sync_server_not_read,
)

/**
 * The line's second row: how many drinks have come while reading; otherwise what a tap does
 * after a failure (with the server's own words about a pairing key, when it gave some), then
 * when a sync last succeeded on this phone.
 */
@Composable
private fun detailText(state: DrinkSyncState, today: LocalDate, zone: ZoneId): String {
    val step = state.step
    if (step is DrinkSyncStep.Reading) {
        return pluralStringResource(R.plurals.fountain_sync_read, step.drinks, step.read, step.drinks)
    }
    if (step == DrinkSyncStep.ServerReading) return stringResource(R.string.fountain_sync_server_duration)
    return listOfNotNull(failureHint(step), lastSyncText(state.lastSync, today, zone)).joinToString(" · ")
}

@Composable
private fun failureHint(step: DrinkSyncStep?): String? {
    val reason = (step as? DrinkSyncStep.Failed)?.reason ?: return null
    return when {
        reason is DrinkSyncFailure.SecretUnknown -> reason.message ?: stringResource(R.string.fountain_sync_secret_hint)

        reason is DrinkSyncFailure.SecretInvalid -> reason.message ?: stringResource(R.string.fountain_sync_secret_hint)

        reason in SECRET_FAILURES ->
            stringResource(R.string.fountain_sync_secret_hint)

        step.isPermissionRefused() -> stringResource(R.string.fountain_sync_open_settings)

        reason == DrinkSyncFailure.Link(FountainLinkFailure.NotFound) ->
            stringResource(R.string.fountain_sync_not_found_hint)

        reason == DrinkSyncFailure.ServerBluetooth(ServerSyncFailure.BluetoothUnavailable) ->
            stringResource(R.string.fountain_sync_server_bluetooth_hint)

        reason == DrinkSyncFailure.ServerBluetooth(ServerSyncFailure.NotFound) ->
            stringResource(R.string.fountain_sync_server_not_found_hint)

        else -> stringResource(R.string.fountain_sync_retry)
    }
}

/** The failures a new pairing key mends, whoever read the fountain. */
private val SECRET_FAILURES: Set<DrinkSyncFailure> = setOf(
    DrinkSyncFailure.Link(FountainLinkFailure.SecretRefused),
    DrinkSyncFailure.ServerBluetooth(ServerSyncFailure.SecretUnknown),
    DrinkSyncFailure.ServerBluetooth(ServerSyncFailure.SecretRefused),
)

private fun DrinkSyncStep?.isPermissionRefused(): Boolean =
    ((this as? DrinkSyncStep.Failed)?.reason as? DrinkSyncFailure.Link)?.reason == FountainLinkFailure.PermissionMissing

/** "Last synced today at 14:32", yesterday, or on a date; never on this phone. */
@Composable
private fun lastSyncText(at: Instant?, today: LocalDate, zone: ZoneId): String {
    if (at == null) return stringResource(R.string.fountain_sync_never)
    val locale = currentLocale()
    val local = at.atZone(zone)
    val time = DateTimeFormatter.ofLocalizedTime(FormatStyle.SHORT).withLocale(locale).format(local)
    return when (val day = local.toLocalDate()) {
        today -> stringResource(R.string.fountain_sync_last_today, time)

        today.minusDays(1) -> stringResource(R.string.fountain_sync_last_yesterday, time)

        else -> stringResource(
            R.string.fountain_sync_last_date,
            DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM).withLocale(locale).format(day),
            time,
        )
    }
}

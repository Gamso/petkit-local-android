package org.petkitlocal.feature.device.fountain

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.delay
import org.petkitlocal.core.designsystem.theme.PkTheme
import org.petkitlocal.core.domain.devicepage.DevicePart
import org.petkitlocal.core.domain.devicepage.DrinkRecording
import org.petkitlocal.core.domain.fountain.FountainPage
import org.petkitlocal.core.domain.model.EntityValue
import org.petkitlocal.core.ui.BluetoothPermissionRequests
import org.petkitlocal.core.ui.rememberServerLabels
import org.petkitlocal.core.ui.talk.openAppSettings
import org.petkitlocal.feature.device.DeviceNavigation
import org.petkitlocal.feature.device.R
import org.petkitlocal.feature.device.common.ActivityCard
import org.petkitlocal.feature.device.common.CameraLiveCard
import org.petkitlocal.feature.device.common.CameraLiveFullscreen
import org.petkitlocal.feature.device.common.DayChartCard
import org.petkitlocal.feature.device.common.DayDot
import org.petkitlocal.feature.device.common.DeviceHeader
import org.petkitlocal.feature.device.common.DeviceStatusLine
import org.petkitlocal.feature.device.common.DeviceTestTags
import org.petkitlocal.feature.device.common.LiveCardUi
import org.petkitlocal.feature.device.common.RecentClipsUi
import org.petkitlocal.feature.device.common.UntimedWords
import org.petkitlocal.feature.device.common.recentClips
import org.petkitlocal.feature.device.common.rememberLiveCard
import org.petkitlocal.feature.device.common.rememberRecentClips
import org.petkitlocal.feature.device.litter.DeviceHero
import org.petkitlocal.feature.device.litter.DevicePageScaffold
import org.petkitlocal.feature.device.litter.HotspotDialog
import org.petkitlocal.feature.device.litter.PageCommandCallbacks
import org.petkitlocal.feature.device.litter.PageTop
import org.petkitlocal.feature.device.litter.PartAlerts
import org.petkitlocal.feature.device.litter.RefreshBanner
import org.petkitlocal.feature.device.litter.gutter
import org.petkitlocal.feature.device.litter.heroPhoto
import org.petkitlocal.feature.device.litter.missingPage
import org.petkitlocal.feature.device.settings.SettingEditorDialog

/** What the user can do on the fountain page besides its commands, one callback per intent. */
data class FountainCallbacks(
    val onRefresh: () -> Unit = {},
    /** An option of the bottom bar's mode selector. */
    val onMode: (String) -> Unit = {},
    /** The bar's Pause tile. */
    val onPause: () -> Unit = {},
    /** The bar's battery mode tile opens its times (true); their window closes (false). */
    val onBatteryMode: (Boolean) -> Unit = {},
    /** A setting of the battery mode: its editor opens; null closes it. */
    val onEdit: (String?) -> Unit = {},
    val onSave: (key: String, value: EntityValue) -> Unit = { _, _ -> },
    val onPetFilter: (Long?) -> Unit = {},
    val onHotspot: (DevicePart?) -> Unit = {},
    /** The header's drink sync line, tapped: a sync starts (again). */
    val onSyncDrinks: () -> Unit = {},
    /** Android's page for this app, where a refused Bluetooth permission is allowed. */
    val onOpenAppSettings: () -> Unit = {},
    val commands: PageCommandCallbacks = PageCommandCallbacks(),
)

@Composable
internal fun FountainRoute(navigation: DeviceNavigation, viewModel: FountainViewModel = hiltViewModel()) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val clips = rememberRecentClips(navigation)
    val context = LocalContext.current
    BluetoothPermissionRequests(viewModel.requestBluetoothPermission, viewModel::onBluetoothPermissionResult)
    // "Seen 2 min ago" moves on while the page is shown.
    LaunchedEffect(viewModel) {
        while (true) {
            delay(TICK_MS)
            viewModel.onTick()
        }
    }
    FountainScreen(
        uiState = uiState,
        navigation = navigation,
        clips = clips,
        live = rememberLiveCard(),
        callbacks = FountainCallbacks(
            onRefresh = {
                viewModel.onRefresh()
                clips.onRefresh()
            },
            onMode = viewModel::onMode,
            onPause = viewModel::onPause,
            onBatteryMode = viewModel::onBatteryMode,
            onEdit = viewModel::onEdit,
            onSave = viewModel::onSave,
            onPetFilter = viewModel::onPetFilter,
            onHotspot = viewModel::onHotspot,
            onSyncDrinks = viewModel::onSyncDrinks,
            onOpenAppSettings = { openAppSettings(context) },
            commands = PageCommandCallbacks(
                onAction = viewModel::onAction,
                onConfirmAction = viewModel::onConfirmAction,
                onDismissConfirmation = viewModel::onDismissConfirmation,
                onDismissFeedback = viewModel::onDismissFeedback,
            ),
        ),
    )
}

private const val TICK_MS = 60_000L

/**
 * The fountain page: header with the settings gear; under it a CTW3's drink sync line and the
 * badge saying how the phone reaches the fountain, the battery and the features that are on, and
 * for a Bluetooth fountain when it was seen and through which device (online or not);
 * a camera's live card; the hero with the parts the model has, the live status line, today against yesterday, the
 * drinks' 24-hour chart and the day's activity on a fountain that records them (a CTW3's are those
 * the phone synced over its Bluetooth), a camera's recent
 * clips, and the action sheet every device screen shares. When the server lets the fountain's
 * mode be set, the sheet's collapsed row is the mode selector, every action behind More; a
 * cordless fountain's battery mode there opens its times, and their editors over them.
 */
@Composable
internal fun FountainScreen(
    uiState: FountainUiState,
    navigation: DeviceNavigation,
    callbacks: FountainCallbacks,
    modifier: Modifier = Modifier,
    initiallyExpanded: Boolean = false,
    /** A camera's recent clips; null shows none. */
    clips: RecentClipsUi? = null,
    /** A camera's live card: what it shows, and its player. */
    live: LiveCardUi = LiveCardUi(),
) {
    val page = uiState.page
    val tint = PkTheme.colors.heroFountain
    DevicePageScaffold(
        actions = page?.actions.orEmpty(),
        commands = uiState.commands,
        refreshing = uiState.refreshing && page != null,
        onRefresh = callbacks.onRefresh,
        callbacks = callbacks.commands,
        modifier = modifier,
        // A camera's page has no pills: their actions are the sheet's.
        hotspots = page?.takeUnless { it.device.isCamera }?.hotspots.orEmpty(),
        initiallyExpanded = initiallyExpanded,
        sheetRow = page?.modeBar?.let { bar ->
            {
                FountainModeSelector(
                    bar = bar,
                    pending = uiState.pendingMode,
                    sending = uiState.commands.sending,
                    callbacks = FountainBarCallbacks(
                        onMode = callbacks.onMode,
                        onPause = callbacks.onPause,
                        onBatteryMode = { callbacks.onBatteryMode(true) },
                    ),
                )
            }
        },
    ) {
        if (page == null) {
            missingPage(uiState, tint, navigation.onBack, callbacks.onRefresh)
        } else {
            fountainContent(page, uiState, navigation, callbacks, live)
            recentClips(page.device, clips, Modifier.gutter())
        }
    }
    CameraLiveFullscreen(page?.device, live)
    uiState.openHotspot?.let { hotspot ->
        HotspotDialog(
            hotspot = hotspot,
            sending = uiState.commands.sending,
            onAction = callbacks.commands.onAction,
            onDismiss = { callbacks.onHotspot(null) },
        )
    }
    BatteryModeDialogs(uiState, callbacks)
}

/**
 * The battery mode's times, and over them the editor of the one tapped: closing the editor
 * comes back to the times, as saving one does once the server took it.
 */
@Composable
private fun BatteryModeDialogs(uiState: FountainUiState, callbacks: FountainCallbacks) {
    val page = uiState.page ?: return
    val editor = uiState.editor
    val battery = page.modeBar?.battery
    when {
        editor != null -> SettingEditorDialog(
            editor,
            onSave = { value -> callbacks.onSave(editor.entity.key, value) },
            onDismiss = { callbacks.onEdit(null) },
        )

        uiState.batteryModeOpen && battery != null -> FountainBatteryModeDialog(
            device = page.device,
            battery = battery,
            zone = uiState.zone,
            onEdit = callbacks.onEdit,
            onDismiss = { callbacks.onBatteryMode(false) },
        )
    }
}

private fun LazyListScope.fountainContent(
    page: FountainPage,
    uiState: FountainUiState,
    navigation: DeviceNavigation,
    callbacks: FountainCallbacks,
    live: LiveCardUi,
) {
    item(key = "top") { FountainTop(page, uiState, navigation, live, callbacks) }
    item(key = "status") {
        Column(Modifier.gutter(), verticalArrangement = Arrangement.spacedBy(PkTheme.spacing.xs)) {
            DeviceStatusLine(
                page.device,
                page.status,
                rememberServerLabels(),
                uiState.zone,
                Modifier.testTag(DeviceTestTags.STATUS),
                // The relay's line at the top says when it was seen.
                showLastSeen = page.relay == null,
            )
            if (page.device.isCamera) PartAlerts(page.hotspots, callbacks.onHotspot)
            RefreshBanner(uiState.offline, uiState.refreshError)
        }
    }
    if (page.recordsDrinks || page.pumpTodaySec != null) {
        item(key = "today") { FountainTodayCard(page, Modifier.gutter()) }
    }
    if (page.recordsDrinks) {
        item(key = "chart") {
            DayChartCard(
                title = stringResource(R.string.fountain_chart_title),
                emptyText = stringResource(
                    if (page.drinkRecording == DrinkRecording.PhoneSync) {
                        R.string.fountain_chart_empty_synced
                    } else {
                        R.string.fountain_chart_empty
                    },
                ),
                description = R.plurals.fountain_chart_description,
                untimed = UntimedWords(R.plurals.fountain_chart_untimed, R.string.fountain_chart_no_durations),
                dots = page.drinks.map { DayDot(it.minuteOfDay, it.durationSec, it.petId) },
                pets = page.chartPets,
                colorIndexOf = page::colorIndexOf,
                petFilter = uiState.petFilter,
                onPetFilter = callbacks.onPetFilter,
                chartTag = FountainTestTags.CHART,
                modifier = Modifier.gutter(),
                minScaleMinutes = 1,
            )
        }
    }
    // A fountain that keeps no drink (a W5): an empty list there would only say so twice.
    if (page.recordsDrinks || page.activity.isNotEmpty()) {
        item(key = "activity") {
            ActivityCard(page.activity, uiState.zone, { navigation.onOpenHistory(page.device.id) }, Modifier.gutter())
        }
    }
}

/**
 * The page's top, on its tint: the header; a CTW3's drink sync line with the badge saying how the
 * phone reaches the fountain; the battery and the features that are on, a Bluetooth fountain's
 * freshness through its relay, a camera's live card, and the hero.
 */
@Composable
private fun FountainTop(
    page: FountainPage,
    uiState: FountainUiState,
    navigation: DeviceNavigation,
    live: LiveCardUi,
    callbacks: FountainCallbacks,
) {
    PageTop(PkTheme.colors.heroFountain) {
        DeviceHeader(
            title = page.device.modelName,
            onBack = navigation.onBack,
            onOpenSettings = { navigation.onOpenSettings(page.device.id) },
        )
        FountainLinkRow(uiState, callbacks)
        FountainStatusChips(page.battery, page.modes, Modifier.padding(top = PkTheme.spacing.xs))
        page.relay?.let { relay ->
            RelayFreshness(
                relay = relay,
                lastSeen = page.device.lastSeen,
                now = uiState.now,
                onOpen = { navigation.onOpenDevice(relay.id) },
                modifier = Modifier.padding(top = PkTheme.spacing.xs),
            )
        }
        CameraLiveCard(page.device, live, Modifier.padding(top = PkTheme.spacing.xs))
        if (!page.device.isCamera) {
            DeviceHero(
                hotspots = page.hotspots,
                anchors = ::fountainAnchor,
                onHotspot = callbacks.onHotspot,
                modifier = Modifier.padding(top = PkTheme.spacing.xs),
                photo = heroPhoto(page.device),
            ) { FountainIllustration(Modifier.fillMaxSize()) }
        }
    }
}

/**
 * A CTW3's drink sync line on the left, and the badge saying how the phone reaches the fountain
 * on the right, as PetKit's app has them. Only on a fountain the phone syncs: elsewhere the link
 * never changes, and the status line (Wi-Fi) or the relay's line (Bluetooth) already says it.
 */
@Composable
private fun FountainLinkRow(uiState: FountainUiState, callbacks: FountainCallbacks) {
    val link = uiState.link?.takeIf { uiState.syncsDrinks } ?: return
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
        DrinkSyncLine(
            state = uiState.drinkSync,
            today = uiState.now.atZone(uiState.zone).toLocalDate(),
            zone = uiState.zone,
            onSync = callbacks.onSyncDrinks,
            onOpenSettings = callbacks.onOpenAppSettings,
            modifier = Modifier.weight(1f),
        )
        Spacer(Modifier.width(PkTheme.spacing.xs))
        FountainLinkBadge(link)
    }
}

/** Test tags of the fountain page's own nodes, for the UI and end-to-end tests. */
object FountainTestTags {
    const val CHART = "fountain:chart"
    const val TODAY = "fountain:today"
    const val BATTERY = "fountain:battery"
    const val MODE_BAR = "fountain:mode-bar"

    /** The options of the mode select, one radio group, between Pause and the battery mode. */
    const val MODE_OPTIONS = "fountain:mode-options"

    /** The bar's Pause tile (a CTW3's `ctw3_working`). */
    const val PAUSE = "fountain:pause"

    /** The bar's battery mode tile, and the window it opens. */
    const val BATTERY_MODE = "fountain:battery-mode"
    const val BATTERY_MODE_DIALOG = "fountain:battery-mode-dialog"

    /** A CTW3's drink sync line (tapped to sync), its step or reason, and its last sync or hint. */
    const val DRINK_SYNC = "fountain:drink-sync"
    const val DRINK_SYNC_STATUS = "fountain:drink-sync:status"
    const val DRINK_SYNC_LAST = "fountain:drink-sync:last"

    /** The badge saying how the phone reaches the fountain. */
    const val LINK = "fountain:link"

    /** An option of the mode selector, by its value (`smart`, `continuous`...). */
    fun mode(option: String): String = "fountain:mode:$option"

    fun pet(id: Long): String = "fountain:pet:$id"
}

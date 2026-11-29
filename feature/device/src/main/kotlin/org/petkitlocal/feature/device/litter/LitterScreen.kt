package org.petkitlocal.feature.device.litter

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import java.time.LocalDate
import org.petkitlocal.core.designsystem.theme.PkTheme
import org.petkitlocal.core.domain.devicepage.DevicePart
import org.petkitlocal.core.domain.litter.LitterBoxPage
import org.petkitlocal.core.ui.rememberServerLabels
import org.petkitlocal.feature.device.DeviceNavigation
import org.petkitlocal.feature.device.common.CameraLiveCard
import org.petkitlocal.feature.device.common.CameraLiveFullscreen
import org.petkitlocal.feature.device.common.DeviceHeader
import org.petkitlocal.feature.device.common.DeviceStatusLine
import org.petkitlocal.feature.device.common.DeviceTestTags
import org.petkitlocal.feature.device.common.LiveCardUi
import org.petkitlocal.feature.device.common.RecentClipsUi
import org.petkitlocal.feature.device.common.recentClips
import org.petkitlocal.feature.device.common.rememberLiveCard
import org.petkitlocal.feature.device.common.rememberRecentClips

/** What the user can do on the litter box page besides its commands, one callback per intent. */
data class LitterCallbacks(
    val onRefresh: () -> Unit = {},
    val onModeToggle: (String, Boolean) -> Unit = { _, _ -> },
    val onPetFilter: (Long?) -> Unit = {},
    val onSelectDay: (LocalDate) -> Unit = {},
    val onHotspot: (DevicePart?) -> Unit = {},
    val commands: PageCommandCallbacks = PageCommandCallbacks(),
)

@Composable
internal fun LitterRoute(navigation: DeviceNavigation, viewModel: LitterViewModel = hiltViewModel()) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val clips = rememberRecentClips(navigation)
    LitterScreen(
        uiState = uiState,
        navigation = navigation,
        clips = clips,
        live = rememberLiveCard(),
        callbacks = LitterCallbacks(
            onRefresh = {
                viewModel.onRefresh()
                clips.onRefresh()
            },
            onModeToggle = viewModel::onModeToggle,
            onPetFilter = viewModel::onPetFilter,
            onSelectDay = viewModel::onSelectDay,
            onHotspot = viewModel::onHotspot,
            commands = PageCommandCallbacks(
                onAction = viewModel::onAction,
                onConfirmAction = viewModel::onConfirmAction,
                onDismissConfirmation = viewModel::onDismissConfirmation,
                onDismissFeedback = viewModel::onDismissFeedback,
            ),
        ),
    )
}

/**
 * The litter box page (SPEC.md §5.3): header with the mode chips and the settings gear, a
 * camera's live card, the hero with its hotspots, the live status line, today against yesterday,
 * the day card (the last seven days, and the picked day's chart and last cards), a camera's recent
 * clips, and the action sheet every device screen shares.
 */
@Composable
internal fun LitterScreen(
    uiState: LitterUiState,
    navigation: DeviceNavigation,
    callbacks: LitterCallbacks,
    modifier: Modifier = Modifier,
    initiallyExpanded: Boolean = false,
    /** A camera's recent clips; null shows none. */
    clips: RecentClipsUi? = null,
    /** A camera's live card: what it shows, and its player. */
    live: LiveCardUi = LiveCardUi(),
) {
    val page = uiState.page
    val tint = PkTheme.colors.heroLitter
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
    ) {
        if (page == null) {
            missingPage(uiState, tint, navigation.onBack, callbacks.onRefresh)
        } else {
            litterContent(page, uiState, navigation, callbacks, live)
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
            accessory = page?.puraAir?.takeIf { hotspot.part == DevicePart.PuraAirSpray },
            onOpenAccessory = {
                callbacks.onHotspot(null)
                page?.puraAir?.let { navigation.onOpenDevice(it.id) }
            },
        )
    }
}

private fun LazyListScope.litterContent(
    page: LitterBoxPage,
    uiState: LitterUiState,
    navigation: DeviceNavigation,
    callbacks: LitterCallbacks,
    live: LiveCardUi,
) {
    item(key = "top") {
        PageTop(PkTheme.colors.heroLitter) {
            DeviceHeader(
                title = page.device.modelName,
                onBack = navigation.onBack,
                onOpenSettings = { navigation.onOpenSettings(page.device.id) },
            )
            ModeChips(page.modes, uiState.commands.sending, callbacks.onModeToggle)
            CameraLiveCard(page.device, live, Modifier.padding(top = PkTheme.spacing.xs))
            if (!page.device.isCamera) {
                DeviceHero(
                    hotspots = page.hotspots,
                    anchors = ::litterAnchor,
                    onHotspot = callbacks.onHotspot,
                    modifier = Modifier.padding(top = PkTheme.spacing.xs),
                    photo = heroPhoto(page.device),
                ) { LitterBoxIllustration(Modifier.fillMaxSize()) }
            }
        }
    }
    item(key = "status") {
        Column(Modifier.gutter(), verticalArrangement = Arrangement.spacedBy(PkTheme.spacing.xs)) {
            DeviceStatusLine(
                page.device,
                page.status,
                rememberServerLabels(),
                uiState.zone,
                Modifier.testTag(DeviceTestTags.STATUS),
            )
            if (page.device.isCamera) {
                PartAlerts(page.hotspots, callbacks.onHotspot)
                // Its N60's pill opened the Pura Air; without the pill, this does.
                page.puraAir?.let { puraAir -> OpenAccessoryButton(puraAir) { navigation.onOpenDevice(puraAir.id) } }
            }
            RefreshBanner(uiState.offline, uiState.refreshError)
        }
    }
    item(key = "today") { TodayCard(page, Modifier.gutter()) }
    item(key = "day") {
        LitterDayCard(
            page = page,
            zone = uiState.zone,
            petFilter = uiState.petFilter,
            onPetFilter = callbacks.onPetFilter,
            onSelectDay = callbacks.onSelectDay,
            onOpenHistory = { day -> navigation.onOpenHistoryOn(page.device.id, day) },
            modifier = Modifier.gutter(),
        )
    }
}

package org.petkitlocal.feature.device.litter

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import java.time.LocalDate
import org.petkitlocal.core.designsystem.theme.PkTheme
import org.petkitlocal.core.domain.devicepage.DevicePart
import org.petkitlocal.core.domain.litter.DumpProcedures
import org.petkitlocal.core.domain.litter.LitterBoxPage
import org.petkitlocal.core.domain.litter.LitterWork
import org.petkitlocal.core.domain.litter.MaintenanceRules
import org.petkitlocal.core.domain.model.DeviceAction
import org.petkitlocal.core.ui.rememberServerLabels
import org.petkitlocal.feature.device.DeviceNavigation
import org.petkitlocal.feature.device.R
import org.petkitlocal.feature.device.common.ActionConfirmation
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
    /** "Done": the remover is off after an emptying. */
    val onDumpDone: () -> Unit = {},
    /** "Not now" on a maintenance request the box did not confirm. */
    val onForgetRequest: () -> Unit = {},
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
            onDumpDone = viewModel::onDumpDone,
            onForgetRequest = viewModel::onForgetRequest,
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
    val work = uiState.work
    val tint = PkTheme.colors.heroLitter
    val onAction = rememberLitterAction(work, navigation, callbacks)
    DevicePageScaffold(
        actions = sheetActions(page, work),
        commands = uiState.commands,
        refreshing = uiState.refreshing && page != null,
        onRefresh = callbacks.onRefresh,
        callbacks = callbacks.commands.copy(onAction = onAction),
        modifier = modifier,
        // A camera's page has no pills: their actions are the sheet's.
        hotspots = page?.takeUnless { it.device.isCamera }?.hotspots.orEmpty(),
        initiallyExpanded = initiallyExpanded,
        firstAction = MaintenanceRules.STOP.takeIf { work?.maintenance?.isOn == true },
        confirmation = { action -> LitterConfirmation(action, work, navigation, callbacks.commands) },
    ) {
        if (page == null) {
            missingPage(uiState, tint, navigation.onBack, callbacks.onRefresh)
        } else {
            litterContent(page, uiState, navigation, callbacks, onAction, live)
            recentClips(page.device, clips, Modifier.gutter())
        }
    }
    CameraLiveFullscreen(page?.device, live)
    uiState.openHotspot?.let { hotspot ->
        HotspotDialog(
            hotspot = hotspot,
            sending = uiState.commands.sending,
            onAction = onAction,
            onDismiss = { callbacks.onHotspot(null) },
            accessory = page?.puraAir?.takeIf { hotspot.part == DevicePart.PuraAirSpray },
            onOpenAccessory = {
                callbacks.onHotspot(null)
                page?.puraAir?.let { navigation.onOpenDevice(it.id) }
            },
        )
    }
}

/** The box's own actions, and the way to the "Add litter" guide where it has what the guide needs. */
@Composable
private fun sheetActions(page: LitterBoxPage?, work: LitterWork?): List<DeviceAction> {
    val actions = page?.actions.orEmpty()
    if (work?.canGuideAddingLitter != true) return actions
    val title = stringResource(R.string.add_litter_title)
    return remember(actions, title) { actions + DeviceAction(SHEET_ADD_LITTER, title, destructive = false) }
}

private const val SHEET_ADD_LITTER = "litter:add"

/** A tap on an action, wherever it is: some lead to a guide, the rest go to the box. */
@Composable
private fun rememberLitterAction(
    work: LitterWork?,
    navigation: DeviceNavigation,
    callbacks: LitterCallbacks,
): (DeviceAction) -> Unit = remember(work, navigation, callbacks) {
    { action ->
        when {
            work == null -> callbacks.commands.onAction(action)

            action.key == SHEET_ADD_LITTER -> navigation.onOpenAddLitter(work.device.id)

            work.opensDumpGuide(action.key) -> {
                callbacks.onHotspot(null)
                navigation.onOpenDumpGuide(work.device.id)
            }

            else -> callbacks.commands.onAction(action)
        }
    }
}

/** Emptying says what to do before and after, on a model whose steps are verified; the rest asks as usual. */
@Composable
private fun LitterConfirmation(
    action: DeviceAction,
    work: LitterWork?,
    navigation: DeviceNavigation,
    callbacks: PageCommandCallbacks,
) {
    if (action.key != DumpProcedures.ACTION || work?.procedure == null) {
        ActionConfirmation(action, callbacks.onConfirmAction, callbacks.onDismissConfirmation)
        return
    }
    DumpConfirmation(
        action,
        onConfirm = callbacks.onConfirmAction,
        onDismiss = callbacks.onDismissConfirmation,
        onSeeSteps = {
            callbacks.onDismissConfirmation()
            navigation.onOpenDumpGuide(work.device.id)
        },
    )
}

/** What the box is at, when it is at something (issue #155). */
private fun LazyListScope.workItem(
    uiState: LitterUiState,
    navigation: DeviceNavigation,
    callbacks: LitterCallbacks,
    onAction: (DeviceAction) -> Unit,
) {
    val work = uiState.work?.takeIf { it.isShown } ?: return
    item(key = "work") {
        LitterWorkCards(
            work = work,
            sending = uiState.commands.sending,
            today = uiState.today,
            zone = uiState.zone,
            callbacks = LitterWorkCallbacks(
                onAction = onAction,
                onDumpDone = callbacks.onDumpDone,
                onForgetRequest = callbacks.onForgetRequest,
                onOpenDumpGuide = { navigation.onOpenDumpGuide(work.device.id) },
                onOpenAddLitter = { navigation.onOpenAddLitter(work.device.id) },
            ),
            modifier = Modifier.gutter(),
        )
    }
}

@Suppress("LongParameterList") // What the page shows, and its three ways out.
private fun LazyListScope.litterContent(
    page: LitterBoxPage,
    uiState: LitterUiState,
    navigation: DeviceNavigation,
    callbacks: LitterCallbacks,
    onAction: (DeviceAction) -> Unit,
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
    workItem(uiState, navigation, callbacks, onAction)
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

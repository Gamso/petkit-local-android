package org.petkitlocal.feature.device.litter

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import java.time.Clock
import java.time.LocalDate
import java.time.ZoneId
import javax.inject.Inject
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import org.petkitlocal.core.domain.DomainError
import org.petkitlocal.core.domain.Outcome
import org.petkitlocal.core.domain.device.ObserveLiveUpdatesUseCase
import org.petkitlocal.core.domain.device.RunDeviceActionUseCase
import org.petkitlocal.core.domain.device.SetEntityValueUseCase
import org.petkitlocal.core.domain.devicepage.DevicePart
import org.petkitlocal.core.domain.devicepage.Hotspot
import org.petkitlocal.core.domain.devicepage.RefreshDevicePageUseCase
import org.petkitlocal.core.domain.devicepage.RefreshEarlierDaysUseCase
import org.petkitlocal.core.domain.home.TodayUseCase
import org.petkitlocal.core.domain.litter.LitterBoxPage
import org.petkitlocal.core.domain.litter.LitterWork
import org.petkitlocal.core.domain.litter.LitterWorkUseCases
import org.petkitlocal.core.domain.litter.ObserveLitterBoxUseCase
import org.petkitlocal.core.domain.model.DeviceAction
import org.petkitlocal.core.domain.model.EntityValue
import org.petkitlocal.feature.device.DEVICE_ID_KEY
import org.petkitlocal.feature.device.common.CommandState
import org.petkitlocal.feature.device.common.DeviceCommandController
import org.petkitlocal.feature.device.generic.isUnreachable

/**
 * What the litter box page shows. [page] is the cache (null until read, or when the device is
 * gone, which [loaded] tells apart); [commands] is what the actions and switches did; the rest is
 * the page's own state.
 */
data class LitterUiState(
    val page: LitterBoxPage? = null,
    override val loaded: Boolean = false,
    override val refreshing: Boolean = false,
    /** Why the last refresh failed; null after a successful one. */
    override val refreshError: DomainError? = null,
    /** The live socket cannot reach the server: what is shown is the last known data. */
    val liveUnreachable: Boolean = false,
    val commands: CommandState = CommandState(),
    /** The phone's time zone, which the activity's times are shown in. */
    val zone: ZoneId = ZoneId.systemDefault(),
    /** The pet the chart shows, or every pet. */
    val petFilter: Long? = null,
    /** What the box is at now: a cycle, maintenance, an emptying to finish by hand (issue #155). */
    val work: LitterWork? = null,
    /** The phone's day, which times "since" are said against. */
    val today: LocalDate = LocalDate.now(zone),
    /** The part whose explanation is open. */
    val openPart: DevicePart? = null,
) : PageLoadState {
    val offline: Boolean get() = liveUnreachable || refreshError is DomainError.Network

    /** The hotspot of [openPart], as the cache has it now. */
    val openHotspot: Hotspot? get() = page?.hotspots?.firstOrNull { it.part == openPart }
}

/**
 * The litter box page (SPEC.md §5.3). It observes the cache only (ADR 0002), keeps the live
 * socket open while shown, and refreshes when it opens. Actions, their confirmation and the mode
 * switches go through the device screens' shared [DeviceCommandController]: nothing changes on
 * screen but its feedback until the device's next report.
 */
@OptIn(ExperimentalCoroutinesApi::class) // flatMapLatest
@HiltViewModel
@Suppress("LongParameterList") // One use case per thing the page reads or does.
class LitterViewModel @Inject constructor(
    savedStateHandle: SavedStateHandle,
    observeLitterBox: ObserveLitterBoxUseCase,
    private val litter: LitterWorkUseCases,
    observeLiveUpdates: ObserveLiveUpdatesUseCase,
    private val refreshPage: RefreshDevicePageUseCase,
    private val refreshEarlierDays: RefreshEarlierDaysUseCase,
    runAction: RunDeviceActionUseCase,
    setEntityValue: SetEntityValueUseCase,
    private val today: TodayUseCase,
    clock: Clock,
) : ViewModel() {
    val deviceId: Long = checkNotNull(savedStateHandle[DEVICE_ID_KEY]) { "no $DEVICE_ID_KEY argument" }

    private val commands = DeviceCommandController(viewModelScope, deviceId, runAction, setEntityValue)
    private val day = MutableStateFlow(today())

    /** The day picked on the day card's strip; null follows today, across midnight too. */
    private val selected = MutableStateFlow<LocalDate?>(null)
    private val local = MutableStateFlow(LitterUiState(zone = clock.zone, today = today()))

    val uiState: StateFlow<LitterUiState> = combine(
        combine(day, selected, ::Pair).flatMapLatest { (today, picked) -> observeLitterBox(deviceId, today, picked) },
        observeLiveUpdates(),
        commands.state,
        litter.observe(deviceId),
        local,
    ) { page, live, commands, work, state ->
        state.copy(page = page, loaded = true, liveUnreachable = live.isUnreachable(), commands = commands, work = work)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS), local.value)

    init {
        viewModelScope.launch { litter.trackDump(deviceId) }
        onRefresh()
    }

    fun onRefresh() {
        if (local.value.refreshing) return
        local.update { it.copy(refreshing = true) }
        viewModelScope.launch {
            day.value = today()
            local.update { it.copy(today = day.value) }
            val result = refreshPage(day.value)
            local.update { it.copy(refreshing = false, refreshError = (result as? Outcome.Failure)?.error) }
            // The strip's earlier days, once the page is drawn: a request per day, which the page
            // does not wait for; a failure there is the one the page's refresh already told.
            if (result is Outcome.Success) refreshEarlierDays(day.value)
        }
    }

    /**
     * A day of the day card's strip: the card shows it, from the cache. Today follows the clock
     * again; the pet filter starts over, the pets of another day being others.
     */
    fun onSelectDay(date: LocalDate) {
        selected.value = date.takeIf { it != day.value }
        local.update { it.copy(petFilter = null) }
    }

    /**
     * A button of the action sheet or of a hotspot's explanation (which it closes). A switch among
     * the actions (the Pura Air light) writes the opposite of what the device reports; it changes
     * when the device's report does, and a refusal says the server's reason in the banner.
     */
    fun onAction(action: DeviceAction) {
        local.update { it.copy(openPart = null) }
        val on = action.switchedOn
        if (on == null) {
            commands.onAction(action)
        } else {
            val entity = uiState.value.page?.device?.entity(action.key) ?: return
            commands.onWrite(entity, EntityValue.Bool(!on))
        }
    }

    fun onConfirmAction() = commands.onConfirm()

    /** "Done" on the emptying's card: the remover is off, or the emptying never started. */
    fun onDumpDone() {
        val stage = uiState.value.work?.dump
        viewModelScope.launch { litter.finishDump(deviceId, stage) }
    }

    /** "Not now" on a maintenance request the box did not confirm. */
    fun onForgetRequest() = litter.forgetRequest(deviceId)

    fun onDismissConfirmation() = commands.onDismissConfirmation()

    fun onDismissFeedback() = commands.onDismissFeedback()

    /** A mode chip: writes its switch; the chip changes when the device's report does. */
    fun onModeToggle(key: String, on: Boolean) {
        val entity = uiState.value.page?.device?.entity(key) ?: return
        commands.onWrite(entity, EntityValue.Bool(on))
    }

    fun onPetFilter(petId: Long?) = local.update { it.copy(petFilter = petId) }

    fun onHotspot(part: DevicePart?) = local.update { it.copy(openPart = part) }

    private companion object {
        const val STOP_TIMEOUT_MS = 5_000L
    }
}

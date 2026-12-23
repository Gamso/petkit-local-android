package org.petkitlocal.feature.home

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import java.time.Clock
import java.time.LocalDate
import java.time.ZoneId
import javax.inject.Inject
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import org.petkitlocal.core.domain.DomainError
import org.petkitlocal.core.domain.Outcome
import org.petkitlocal.core.domain.device.RunDeviceActionUseCase
import org.petkitlocal.core.domain.home.HomeOverview
import org.petkitlocal.core.domain.home.ObserveHomeUseCase
import org.petkitlocal.core.domain.home.RefreshHomeUseCase
import org.petkitlocal.core.domain.home.TodayUseCase
import org.petkitlocal.core.domain.litter.MaintenanceRules
import org.petkitlocal.core.domain.notifications.MarkNotificationPromptUseCase
import org.petkitlocal.core.domain.notifications.NotificationPrompt
import org.petkitlocal.core.domain.notifications.ObserveNotificationBannerUseCase
import org.petkitlocal.core.domain.notifications.ObservePhoneNotificationsUseCase

/**
 * What Home shows. [overview] is the cache, null only until it has been read once; the refresh
 * fields say how the last fetch from the server went, never what the devices are doing.
 */
data class HomeUiState(
    val overview: HomeOverview? = null,
    val refreshing: Boolean = false,
    /** Why the last refresh failed; null after a successful one. */
    val refreshError: DomainError? = null,
    /** Notifications are on, but Android 13+ does not let them show: the banner asking for it. */
    val askNotifications: Boolean = false,
    /** What became of "Exit maintenance" on each box it was asked for, until its state says it. */
    val maintenanceExits: Map<Long, MaintenanceExit> = emptyMap(),
    /** The phone's day and time zone, which "since" is said in. */
    val today: LocalDate = LocalDate.now(),
    val zone: ZoneId = ZoneId.systemDefault(),
) {
    /** The server could not be reached: what is on screen is the last known data. */
    val offline: Boolean get() = refreshError is DomainError.Network
}

/** "Exit maintenance" on its way to the server; once there, the box's own state says the rest. */
sealed interface MaintenanceExit {
    data object Sending : MaintenanceExit

    data class Failed(val error: DomainError) : MaintenanceExit
}

/**
 * Home observes the cache only (ADR 0002), so it shows the last known data at once and whether
 * or not the server answers; it refreshes when it opens and when the user pulls.
 */
@OptIn(ExperimentalCoroutinesApi::class) // flatMapLatest
@HiltViewModel
@Suppress("LongParameterList") // One use case per thing Home reads or does.
class HomeViewModel @Inject constructor(
    observeHome: ObserveHomeUseCase,
    private val refreshHome: RefreshHomeUseCase,
    private val today: TodayUseCase,
    private val runAction: RunDeviceActionUseCase,
    observeNotificationBanner: ObserveNotificationBannerUseCase,
    private val observePhoneNotifications: ObservePhoneNotificationsUseCase,
    private val markPrompt: MarkNotificationPromptUseCase,
    clock: Clock,
) : ViewModel() {
    /** The local day being counted; it moves on at each refresh, so a new day is picked up. */
    private val day = MutableStateFlow(today())
    private val refreshing = MutableStateFlow(false)
    private val refreshError = MutableStateFlow<DomainError?>(null)
    private val exits = MutableStateFlow(emptyMap<Long, MaintenanceExit>())

    /** Emits when Home comes back to the front: the permission may have been granted meanwhile. */
    private val recheck = MutableSharedFlow<Unit>(extraBufferCapacity = 1)

    private val permissionRequestChannel = Channel<Boolean>(Channel.BUFFERED)

    /** Asks for the notification permission; the value says whether it was asked before. */
    val permissionRequests: Flow<Boolean> = permissionRequestChannel.receiveAsFlow()

    val uiState: StateFlow<HomeUiState> = combine(
        combine(day, day.flatMapLatest { observeHome(it) }, ::Pair),
        refreshing,
        refreshError,
        observeNotificationBanner(recheck),
        exits,
    ) { (today, overview), refreshing, error, askNotifications, exits ->
        HomeUiState(
            overview = overview,
            refreshing = refreshing,
            refreshError = error,
            askNotifications = askNotifications,
            maintenanceExits = exits,
            today = today,
            zone = clock.zone,
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS), HomeUiState())

    init {
        onRefresh()
    }

    /** Pull to refresh, or retry. A refresh already running is not started twice. */
    fun onRefresh() {
        if (refreshing.value) return
        refreshing.value = true
        viewModelScope.launch {
            day.value = today()
            val result = refreshHome(day.value)
            refreshError.value = (result as? Outcome.Failure)?.error
            refreshing.value = false
        }
    }

    /** "Exit maintenance" on a box's card. Its state changes when the box says so (ADR 0002). */
    fun onExitMaintenance(deviceId: Long) {
        if (exits.value[deviceId] == MaintenanceExit.Sending) return
        val device = uiState.value.overview?.devices?.firstOrNull { it.device.id == deviceId }?.device
        val action = device?.actions?.firstOrNull { it.key == MaintenanceRules.STOP } ?: return
        exits.update { it + (deviceId to MaintenanceExit.Sending) }
        viewModelScope.launch {
            val result = runAction(deviceId, action, confirmed = false)
            exits.update {
                if (result is Outcome.Failure) {
                    it + (deviceId to MaintenanceExit.Failed(result.error))
                } else {
                    it - deviceId
                }
            }
        }
    }

    /** Back in front: the permission may have been granted in Android's settings meanwhile. */
    fun onResume() {
        recheck.tryEmit(Unit)
    }

    /** The banner's "Allow": Android's prompt, or its settings once the permission was refused for good. */
    fun onAllowNotificationsClick() {
        viewModelScope.launch {
            val askedBefore = observePhoneNotifications(recheck).first().asked.permission
            permissionRequestChannel.trySend(askedBefore)
        }
    }

    /** Android answered; granted, the banner goes. */
    fun onNotificationPermissionResult(@Suppress("UNUSED_PARAMETER") granted: Boolean) {
        viewModelScope.launch {
            markPrompt(NotificationPrompt.Permission)
            recheck.tryEmit(Unit)
        }
    }

    /** "Not now": the banner goes for the rest of the session; Settings keeps its prompt. */
    fun onNotificationsNotNow() {
        viewModelScope.launch { markPrompt(NotificationPrompt.HomeBanner) }
    }

    private companion object {
        const val STOP_TIMEOUT_MS = 5_000L
    }
}

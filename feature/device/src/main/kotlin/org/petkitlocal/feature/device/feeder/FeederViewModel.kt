package org.petkitlocal.feature.device.feeder

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import java.time.Clock
import java.time.LocalDateTime
import java.time.temporal.ChronoUnit
import javax.inject.Inject
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.shareIn
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import org.petkitlocal.core.domain.DomainError
import org.petkitlocal.core.domain.Outcome
import org.petkitlocal.core.domain.device.ObserveLiveUpdatesUseCase
import org.petkitlocal.core.domain.device.RunDeviceActionUseCase
import org.petkitlocal.core.domain.device.SetEntityValueUseCase
import org.petkitlocal.core.domain.devicepage.DevicePart
import org.petkitlocal.core.domain.devicepage.RefreshDevicePageUseCase
import org.petkitlocal.core.domain.feeder.FeedNow
import org.petkitlocal.core.domain.feeder.FeedProblem
import org.petkitlocal.core.domain.feeder.FeederDayFilter
import org.petkitlocal.core.domain.feeder.FeederPage
import org.petkitlocal.core.domain.feeder.FeederRules
import org.petkitlocal.core.domain.feeder.FeedingPlanRules
import org.petkitlocal.core.domain.feeder.ObserveFeederUseCase
import org.petkitlocal.core.domain.home.TodayUseCase
import org.petkitlocal.core.domain.model.DeviceAction
import org.petkitlocal.core.domain.model.EntityValue
import org.petkitlocal.core.domain.model.Portions
import org.petkitlocal.core.domain.repository.CommandDelivery
import org.petkitlocal.core.domain.repository.FeedingRepository
import org.petkitlocal.feature.device.DEVICE_ID_KEY
import org.petkitlocal.feature.device.R
import org.petkitlocal.feature.device.common.CommandSubject
import org.petkitlocal.feature.device.common.DeviceCommandController
import org.petkitlocal.feature.device.generic.isUnreachable

/**
 * The feeder page (SPEC.md §5.6). It observes the caches only (ADR 0002), keeps the live socket
 * open while shown, and refreshes when it opens; the plan and one-off feeds are read again
 * whenever the feeder's stored schedule changes (its `feeding_schedule` entity, which live
 * updates patch), so a change made elsewhere shows. Every command, the plan's and the feeds'
 * included, goes through the device screens' shared [DeviceCommandController], which says how
 * it went out; a form's refusal stays in the form.
 */
@Suppress("TooManyFunctions") // One function per user intent (ARCHITECTURE.md §3).
@OptIn(ExperimentalCoroutinesApi::class) // flatMapLatest
@HiltViewModel
class FeederViewModel @Inject constructor(
    savedStateHandle: SavedStateHandle,
    observeFeeder: ObserveFeederUseCase,
    observeLiveUpdates: ObserveLiveUpdatesUseCase,
    private val refreshPage: RefreshDevicePageUseCase,
    private val feeding: FeedingRepository,
    runAction: RunDeviceActionUseCase,
    setEntityValue: SetEntityValueUseCase,
    private val today: TodayUseCase,
    private val clock: Clock,
) : ViewModel() {
    val deviceId: Long = checkNotNull(savedStateHandle[DEVICE_ID_KEY]) { "no $DEVICE_ID_KEY argument" }

    private val commands = DeviceCommandController(viewModelScope, deviceId, runAction, setEntityValue)
    private val day = MutableStateFlow(today())
    private val local = MutableStateFlow(FeederUiState(zone = clock.zone, today = day.value))

    private val pages = day.flatMapLatest { observeFeeder(deviceId, it) }
        .shareIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS), replay = 1)

    val uiState: StateFlow<FeederUiState> = combine(
        pages,
        observeLiveUpdates(),
        commands.state,
        local,
    ) { page, live, commands, state ->
        state.copy(page = page, loaded = true, liveUnreachable = live.isUnreachable(), commands = commands)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS), local.value)

    init {
        onRefresh()
        viewModelScope.launch {
            pages
                .map { page -> page?.device?.let { it.entity(SCHEDULE_KEY)?.value to it.entity(ACTIVE_KEY)?.value } }
                .filterNotNull()
                .distinctUntilChanged()
                .drop(1)
                .collect { feeding.refresh(deviceId) }
        }
    }

    fun onRefresh() {
        if (local.value.refreshing) return
        local.update { it.copy(refreshing = true) }
        viewModelScope.launch {
            day.value = today()
            val result = coroutineScope {
                val page = async { refreshPage(day.value) }
                val plan = async { feeding.refresh(deviceId) }
                listOf(page.await(), plan.await()).firstOrNull { it is Outcome.Failure }
            }
            local.update {
                it.copy(refreshing = false, today = day.value, refreshError = (result as? Outcome.Failure)?.error)
            }
        }
    }

    /**
     * A button of the action sheet or of a hotspot's explanation (which it closes). `feed` is
     * feed now with the portions the feeder is set to give; the serve sheet chooses others.
     */
    fun onAction(action: DeviceAction) {
        local.update { it.copy(openPart = null) }
        if (action.key == FEED_KEY) {
            page()?.let { page -> feedNow(page, page.manualFeed.hoppers.map { it.portions }) }
        } else {
            commands.onAction(action)
        }
    }

    fun onConfirmAction() = commands.onConfirm()

    fun onDismissConfirmation() = commands.onDismissConfirmation()

    fun onDismissFeedback() = commands.onDismissFeedback()

    fun onHotspot(part: DevicePart?) = local.update { it.copy(openPart = part) }

    /** A chip over the day's list. */
    fun onDayFilter(filter: FeederDayFilter) = local.update { it.copy(dayFilter = filter) }

    /** A pet of the meals-eaten chart's filter, or null for every pet. */
    fun onPetFilter(petId: Long?) = local.update { it.copy(petFilter = petId) }

    /**
     * Opens the serve sheet, to serve now or [later]: one portion from each hopper (within its
     * setting's bounds), and for later ten minutes from now, as PetKit's app proposes.
     */
    fun onServe(later: Boolean) {
        val page = page() ?: return
        val start = LocalDateTime.now(clock).plusMinutes(LATER_MINUTES).truncatedTo(ChronoUnit.MINUTES)
        val portions = if (page.dualHopper) {
            val hoppers = page.manualFeed.hoppers
            fun first(n: Int) = hoppers.firstOrNull { it.hopper == n }?.let { 1.coerceIn(it.min, it.max) } ?: 1
            Portions.Dual(first(1), first(2))
        } else {
            Portions.Single(1)
        }
        local.update {
            it.copy(serveDraft = ServeDraft(later, start.toLocalDate(), start.toLocalTime(), portions), openPart = null)
        }
    }

    fun onServeDraft(draft: ServeDraft) = local.update { state ->
        state.copy(serveDraft = draft.copy(problems = problems(draft), refusal = null))
    }

    fun onDismissServe() = local.update { it.copy(serveDraft = null) }

    /** Serves now, or adds the feed for later, unless the sheet has something to fix, which it then shows. */
    fun onConfirmServe() {
        val draft = local.value.serveDraft ?: return
        val page = page() ?: return
        val problems = problems(draft)
        if (problems.isNotEmpty()) {
            local.update { it.copy(serveDraft = draft.copy(checked = true, problems = problems)) }
            return
        }
        if (draft.later) {
            submit(
                subject = FEED_ADDED,
                write = { feeding.addDeferredFeed(deviceId, draft.request) },
                onSaved = { local.update { it.copy(serveDraft = null) } },
                onRefused = { error -> local.update { it.copy(serveDraft = it.serveDraft?.copy(refusal = error)) } },
            )
        } else {
            local.update { it.copy(serveDraft = null) }
            feedNow(page, page.manualFeed.hoppers.map { draft.portions.of(it.hopper).coerceIn(it.min, it.max) })
        }
    }

    /** Pauses or resumes the plan; the switch follows the server's answer. */
    fun onPlanActive(active: Boolean) {
        if (PLAN_ACTIVE_KEY in commands.state.value.sending) return
        val subject = if (active) PLAN_RESUMED else PLAN_PAUSED
        viewModelScope.launch {
            commands.report(subject, reportFailure = true) { feeding.setPlanActive(deviceId, active) }
        }
    }

    /** Opens the weekly plan, once it has been read. */
    fun onEditPlan() {
        val plan = page()?.plan
        if (plan == null) {
            viewModelScope.launch { feeding.refresh(deviceId) }
            return
        }
        local.update { it.copy(planDraft = PlanDraft(plan.groups, plan.dualHopper), openPart = null) }
    }

    fun onPlanEdit(edit: PlanEdit) = local.update { state -> state.copy(planDraft = state.planDraft?.apply(edit)) }

    fun onDismissPlan() = local.update { it.copy(planDraft = null) }

    /**
     * Saves the day open, and the days it is applied to: the whole week goes out, as groups. Saved,
     * the editor is back on the week; refused, the day stays open with the server's reason.
     */
    fun onSavePlan() {
        val draft = local.value.planDraft ?: return
        if (draft.day == null) return
        val week = draft.saved()
        submit(
            subject = PLAN_SAVED,
            write = { feeding.savePlan(deviceId, FeedingPlanRules.groups(week)) },
            onSaved = { local.update { it.copy(planDraft = it.planDraft?.copy(week = week, day = null)) } },
            onRefused = { error ->
                local.update { state ->
                    state.copy(
                        planDraft = state.planDraft?.let { plan ->
                            plan.copy(day = plan.day?.copy(applying = null, refusal = error))
                        },
                    )
                }
            },
        )
    }

    fun onCancelFeed(feedId: String) {
        val subject = CommandSubject.Labelled(
            "$FEED_CANCEL_KEY:$feedId",
            "Cancel one-off feed",
            R.string.feeder_change_feed_cancelled,
        )
        if (subject.key in commands.state.value.sending) return
        viewModelScope.launch {
            commands.report(subject, reportFailure = true) { feeding.cancelDeferredFeed(deviceId, feedId) }
        }
    }

    private fun page(): FeederPage? = uiState.value.page

    /** Feeds now: the hopper settings that changed first, then the feed button (FeederRules.feedNow). */
    private fun feedNow(page: FeederPage, chosen: List<Int>) {
        if (FEED_KEY in commands.state.value.sending) return
        when (val plan = FeederRules.feedNow(page.manualFeed, chosen)) {
            FeedNow.NothingChosen, FeedNow.NoFeedAction -> Unit

            is FeedNow.Steps -> viewModelScope.launch {
                plan.settings.forEach { (hopper, count) ->
                    val entity = page.device.entity(hopper.entityKey) ?: return@launch
                    val written = commands.write(entity, EntityValue.Number(count.toDouble()), reportFailure = true)
                    if (written is Outcome.Failure) return@launch
                }
                commands.onAction(plan.action)
            }
        }
    }

    /**
     * What keeps the serve sheet from going out: for later, a time past or nothing served; now,
     * nothing served from hoppers the app chooses for (a single hopper gives its own portion).
     */
    private fun problems(draft: ServeDraft): Set<FeedProblem> = when {
        draft.later -> FeedingPlanRules.feedProblems(draft.request, clock.instant(), clock.zone)

        page()?.manualFeed?.hoppers.orEmpty().isNotEmpty() && draft.portions.total == 0 ->
            setOf(FeedProblem.NothingServed)

        else -> emptySet()
    }

    /** A write from a form: success closes it and says so in the banner; a refusal stays in the form. */
    private fun submit(
        subject: CommandSubject,
        write: suspend () -> Outcome<CommandDelivery>,
        onSaved: () -> Unit,
        onRefused: (DomainError) -> Unit,
    ) {
        if (subject.key in commands.state.value.sending) return
        viewModelScope.launch {
            when (val result = commands.report(subject, reportFailure = false, request = write)) {
                is Outcome.Success -> onSaved()
                is Outcome.Failure -> onRefused(result.error)
            }
        }
    }

    companion object {
        private const val STOP_TIMEOUT_MS = 5_000L

        /** A feed for later is proposed this long from now. */
        private const val LATER_MINUTES = 10L

        /** The stored schedule and its pause switch: a change re-reads the plan and the feeds. */
        private const val SCHEDULE_KEY = "feeding_schedule"
        private const val ACTIVE_KEY = "feeding_schedule_active"

        const val FEED_KEY = "feed"
        const val PLAN_ACTIVE_KEY = "page:plan_active"
        const val PLAN_SAVE_KEY = "page:plan_save"
        const val FEED_ADD_KEY = "page:feed_add"
        const val FEED_CANCEL_KEY = "page:feed_cancel"

        val PLAN_PAUSED = CommandSubject.Labelled(PLAN_ACTIVE_KEY, "Plan paused", R.string.feeder_change_plan_paused)
        val PLAN_RESUMED = CommandSubject.Labelled(PLAN_ACTIVE_KEY, "Plan resumed", R.string.feeder_change_plan_resumed)
        val PLAN_SAVED = CommandSubject.Labelled(PLAN_SAVE_KEY, "Feeding plan", R.string.feeder_change_plan_saved)
        val FEED_ADDED = CommandSubject.Labelled(FEED_ADD_KEY, "One-off feed", R.string.feeder_change_feed_added)
    }
}

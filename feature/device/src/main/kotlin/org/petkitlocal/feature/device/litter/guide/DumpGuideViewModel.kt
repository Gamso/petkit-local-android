package org.petkitlocal.feature.device.litter.guide

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import org.petkitlocal.core.domain.device.ObserveLiveUpdatesUseCase
import org.petkitlocal.core.domain.device.RunDeviceActionUseCase
import org.petkitlocal.core.domain.device.SetEntityValueUseCase
import org.petkitlocal.core.domain.litter.DumpOutcome
import org.petkitlocal.core.domain.litter.DumpProcedures
import org.petkitlocal.core.domain.litter.DumpStage
import org.petkitlocal.core.domain.litter.LitterWork
import org.petkitlocal.core.domain.litter.LitterWorkUseCases
import org.petkitlocal.core.domain.model.DeviceAction
import org.petkitlocal.feature.device.DEVICE_ID_KEY
import org.petkitlocal.feature.device.common.CommandState
import org.petkitlocal.feature.device.common.DeviceCommandController

/** The guide's screens. The first three are the user's word; the others follow the box. */
enum class DumpGuideStep {
    Bag,
    Remover,

    /** The confirmation: its button throws the litter away. */
    Ready,

    /** Asked, or under way. */
    Emptying,

    /** It stopped on its way, or the bin is full: change the bag, start again if litter is left. */
    Interrupted,
    TakeOff,
    ;

    /** From 1; an interrupted emptying is still the fourth step. */
    val number: Int get() = if (this < Interrupted) ordinal + 1 else ordinal
}

data class DumpGuideUiState(
    /** Null until the cache is read, or when the device is gone ([loaded] tells apart). */
    val work: LitterWork? = null,
    val loaded: Boolean = false,
    /** How far the user said they are, before the box takes over. */
    val prepared: DumpGuideStep = DumpGuideStep.Bag,
    /** After an interrupted emptying, the user chose what comes next; null while they have not. */
    val afterInterruption: DumpGuideStep? = null,
    val commands: CommandState = CommandState(),
) {
    val step: DumpGuideStep
        get() = when (val dump = work?.dump) {
            null -> prepared

            is DumpStage.Asked, is DumpStage.Running -> DumpGuideStep.Emptying

            is DumpStage.Ended -> afterInterruption ?: when (dump.outcome) {
                DumpOutcome.BinFull, DumpOutcome.Stopped -> DumpGuideStep.Interrupted
                else -> DumpGuideStep.TakeOff
            }
        }

    val sending: Boolean get() = DumpProcedures.ACTION in commands.sending
}

/**
 * The emptying guide (issue #155). Until the litter is thrown away the steps are the user's word,
 * kept with the screen; from then on they follow what the box reports and what the phone
 * remembers of the emptying, so the guide can be left and found where it was. The app never
 * claims to have seen the bag or the remover.
 */
@HiltViewModel
class DumpGuideViewModel @Inject constructor(
    private val saved: SavedStateHandle,
    private val litter: LitterWorkUseCases,
    observeLiveUpdates: ObserveLiveUpdatesUseCase,
    runAction: RunDeviceActionUseCase,
    setEntityValue: SetEntityValueUseCase,
) : ViewModel() {
    val deviceId: Long = checkNotNull(saved[DEVICE_ID_KEY]) { "no $DEVICE_ID_KEY argument" }

    private val commands = DeviceCommandController(viewModelScope, deviceId, runAction, setEntityValue)
    private val prepared = saved.getStateFlow(PREPARED, DumpGuideStep.Bag)
    private val afterInterruption = saved.getStateFlow<DumpGuideStep?>(AFTER_INTERRUPTION, null)

    val uiState: StateFlow<DumpGuideUiState> = combine(
        litter.observe(deviceId),
        prepared,
        afterInterruption,
        commands.state,
        // Collected to keep the live socket open: the steps follow the box's reports.
        observeLiveUpdates(),
    ) { work, prepared, next, commands, _ ->
        DumpGuideUiState(work, loaded = true, prepared, next, commands)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS), DumpGuideUiState())

    init {
        viewModelScope.launch { litter.trackDump(deviceId) }
        viewModelScope.launch {
            // Started again: what was chosen after the last interruption has served.
            litter.observe(deviceId).collect { work ->
                val dump = work?.dump
                if (dump is DumpStage.Asked || dump is DumpStage.Running) saved[AFTER_INTERRUPTION] = null
            }
        }
    }

    /** "The bag is in place", "I heard the click": the next of the first three steps. */
    fun onPrepared() {
        saved[PREPARED] = when (prepared.value) {
            DumpGuideStep.Bag -> DumpGuideStep.Remover
            else -> DumpGuideStep.Ready
        }
    }

    /** One step back, or false when the guide is to be left. */
    fun onStepBack(): Boolean {
        val state = uiState.value
        if (state.afterInterruption != null) {
            saved[AFTER_INTERRUPTION] = null
            return true
        }
        val previous = when (state.step) {
            DumpGuideStep.Remover -> DumpGuideStep.Bag
            DumpGuideStep.Ready -> DumpGuideStep.Remover
            else -> return false
        }
        saved[PREPARED] = previous
        return true
    }

    /** "Dump the litter", which this step confirms, or "Try again" when the box did not start. */
    fun onDump() {
        val action = uiState.value.work?.device?.actions?.firstOrNull { it.key == DumpProcedures.ACTION }
        action?.let(commands::onConfirmed)
    }

    /** Pause and resume, on the progress card. */
    fun onAction(action: DeviceAction) = commands.onAction(action)

    fun onDismissFeedback() = commands.onDismissFeedback()

    /** The bag is changed: start again, from the step that says what cannot be undone. */
    fun onStartAgain() {
        saved[AFTER_INTERRUPTION] = DumpGuideStep.Ready
    }

    /** Nothing is left in the drum: on to the remover. */
    fun onTakeOff() {
        saved[AFTER_INTERRUPTION] = DumpGuideStep.TakeOff
    }

    /** "Not now" on an emptying the box never started: back to the last step before it. */
    fun onGiveUp() {
        saved[PREPARED] = DumpGuideStep.Ready
        finish {}
    }

    /** The remover is off: the emptying is over for the phone too. [then] leaves the guide. */
    fun onDone(then: () -> Unit) = finish(then)

    private fun finish(then: () -> Unit) {
        val state = uiState.value
        // Gone on to the remover on purpose: the steps were followed, whatever stopped the drum.
        val stage = (state.work?.dump as? DumpStage.Ended)
            ?.let { if (state.step == DumpGuideStep.TakeOff) it.copy(outcome = DumpOutcome.Emptied) else it }
        viewModelScope.launch {
            litter.finishDump(deviceId, stage)
            then()
        }
    }

    private companion object {
        const val STOP_TIMEOUT_MS = 5_000L
        const val PREPARED = "prepared"
        const val AFTER_INTERRUPTION = "afterInterruption"
    }
}

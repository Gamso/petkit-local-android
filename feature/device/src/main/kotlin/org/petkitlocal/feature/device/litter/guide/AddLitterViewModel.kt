package org.petkitlocal.feature.device.litter.guide

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import org.petkitlocal.core.domain.device.ObserveLiveUpdatesUseCase
import org.petkitlocal.core.domain.device.RunDeviceActionUseCase
import org.petkitlocal.core.domain.device.SetEntityValueUseCase
import org.petkitlocal.core.domain.litter.LevelingWatch
import org.petkitlocal.core.domain.litter.LitterWork
import org.petkitlocal.core.domain.litter.LitterWorkUseCases
import org.petkitlocal.core.domain.litter.MaintenanceRules
import org.petkitlocal.core.domain.model.DeviceAction
import org.petkitlocal.feature.device.DEVICE_ID_KEY
import org.petkitlocal.feature.device.common.CommandState
import org.petkitlocal.feature.device.common.DeviceCommandController

/** The steps of adding litter, in order; [Finished] is past the last. */
enum class AddLitterStep { Enter, Pour, Exit, Level, Finished }

data class AddLitterUiState(
    val work: LitterWork? = null,
    val loaded: Boolean = false,
    /** The user says the litter is in: the one step no box can confirm. */
    val poured: Boolean = false,
    /** The box left maintenance after the litter was poured. */
    val left: Boolean = false,
    /** What became of the leveling asked here; null before it is. */
    val leveling: LevelingWatch.State? = null,
    val commands: CommandState = CommandState(),
) {
    val step: AddLitterStep
        get() = when {
            leveling == LevelingWatch.State.Done -> AddLitterStep.Finished
            left -> AddLitterStep.Level
            poured -> if (work?.maintenance == null) AddLitterStep.Level else AddLitterStep.Exit
            work?.maintenance?.isOn == true -> AddLitterStep.Pour
            else -> AddLitterStep.Enter
        }
}

/**
 * The "Add litter" guide (issue #155): into maintenance so the drum stays still, pour, out of it,
 * level. A step the box takes is ticked when the box confirms it, whoever asked; pouring is ticked
 * by the user. If the box leaves maintenance before the litter is in (its own buttons do it), the
 * guide goes back to the first step rather than let hands near a drum that may turn.
 */
@HiltViewModel
class AddLitterViewModel @Inject constructor(
    private val saved: SavedStateHandle,
    private val litter: LitterWorkUseCases,
    observeLiveUpdates: ObserveLiveUpdatesUseCase,
    runAction: RunDeviceActionUseCase,
    setEntityValue: SetEntityValueUseCase,
) : ViewModel() {
    val deviceId: Long = checkNotNull(saved[DEVICE_ID_KEY]) { "no $DEVICE_ID_KEY argument" }

    private val commands = DeviceCommandController(viewModelScope, deviceId, runAction, setEntityValue)
    private val poured = saved.getStateFlow(POURED, false)
    private val left = saved.getStateFlow(LEFT, false)
    private val leveling = saved.getStateFlow<LevelingWatch.State?>(LEVELING, null)

    val uiState: StateFlow<AddLitterUiState> = combine(
        litter.observe(deviceId),
        combine(poured, left, leveling, ::Triple),
        commands.state,
        // Collected to keep the live socket open: the ticks follow the box's reports.
        observeLiveUpdates(),
    ) { work, (poured, left, leveling), commands, _ ->
        AddLitterUiState(work, loaded = true, poured, left, leveling, commands)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS), AddLitterUiState())

    init {
        viewModelScope.launch {
            litter.observe(deviceId).collect { work ->
                if (work == null) return@collect
                if (poured.value && work.maintenance == null) saved[LEFT] = true
                leveling.value?.let { state ->
                    saved[LEVELING] = LevelingWatch.next(state, work.device, saved.get<Long>(LEVELED_BEFORE))
                }
            }
        }
    }

    fun onEnter() = press(MaintenanceRules.START)

    fun onPoured() {
        saved[POURED] = true
    }

    fun onExit() = press(MaintenanceRules.STOP)

    fun onLevel() {
        viewModelScope.launch {
            val device = litter.observe(deviceId).first()?.device ?: return@launch
            saved[LEVELED_BEFORE] = device.lastCycle?.endedAt?.toEpochMilli()
            saved[LEVELING] = LevelingWatch.State.Asked
            press(LitterWork.LEVEL)
        }
    }

    /** Pause and resume, on the progress card. */
    fun onAction(action: DeviceAction) = commands.onAction(action)

    fun onDismissFeedback() = commands.onDismissFeedback()

    /** Each step says what its button does: it is its own confirmation. */
    private fun press(key: String) {
        val action = uiState.value.work?.device?.actions?.firstOrNull { it.key == key }
        action?.let(commands::onConfirmed)
    }

    private companion object {
        const val STOP_TIMEOUT_MS = 5_000L
        const val POURED = "poured"
        const val LEFT = "left"
        const val LEVELING = "leveling"
        const val LEVELED_BEFORE = "leveledBefore"
    }
}

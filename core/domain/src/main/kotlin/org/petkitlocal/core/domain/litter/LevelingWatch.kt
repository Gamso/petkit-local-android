package org.petkitlocal.core.domain.litter

import org.petkitlocal.core.domain.model.CycleResult
import org.petkitlocal.core.domain.model.Device
import org.petkitlocal.core.domain.model.LitterMode

/** What became of a leveling that was asked, from what the box reports alone. */
object LevelingWatch {
    enum class State {
        Asked,

        /** The box was seen leveling. */
        Running,
        Done,

        /** Canceled, or failed: to be started again. */
        Stopped,
    }

    /**
     * After [state], once [device] reports: a leveling ended since the last cycle known when it was
     * asked ([endedBefore], epoch milliseconds) says how it went; an older server only that the
     * box, seen leveling, no longer is.
     */
    fun next(state: State, device: Device, endedBefore: Long?): State {
        if (state == State.Done || state == State.Stopped) return state
        if (device.isInMode(LitterMode.LEVELING)) return State.Running
        val end = device.lastCycle?.takeIf { it.endedAt.toEpochMilli() != endedBefore }
        return when {
            end?.mode == LitterMode.LEVELING ->
                if (end.result == CycleResult.Canceled ||
                    end.result == CycleResult.Failed
                ) {
                    State.Stopped
                } else {
                    State.Done
                }

            state == State.Running -> State.Done

            else -> state
        }
    }
}

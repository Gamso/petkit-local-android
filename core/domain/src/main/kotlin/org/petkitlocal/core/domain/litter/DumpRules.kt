package org.petkitlocal.core.domain.litter

import java.time.Duration
import java.time.Instant
import org.petkitlocal.core.domain.model.CycleResult
import org.petkitlocal.core.domain.model.Device
import org.petkitlocal.core.domain.model.LitterCycle
import org.petkitlocal.core.domain.model.LitterMode
import org.petkitlocal.core.domain.model.asBoolean
import org.petkitlocal.core.domain.repository.DumpRun

/** Where an emptying stands: only what the box reported moves it on (ADR 0002). */
sealed interface DumpStage {
    /**
     * Asked, and the box has not said it started. [unconfirmed]: for longer than a box takes, so
     * the app says so, rather than wait without a word.
     */
    data class Asked(val unconfirmed: Boolean) : DumpStage

    /** The drum is turning, or paused. [cycle] is null from a server that does not send it. */
    data class Running(val cycle: LitterCycle?) : DumpStage

    /** Over: the remover is to be taken off. [duration] is null when it is not known. */
    data class Ended(val outcome: DumpOutcome, val duration: Duration?) : DumpStage
}

enum class DumpOutcome {
    /** The box said it went to the end. */
    Emptied,

    /**
     * The waste bin is full: the bag is to be changed, and emptying started again if litter is
     * left. A Purobot Max Pro 2 stops on its way; a Pura Max 2 says so a second after it completed.
     */
    BinFull,

    /** It was canceled or failed: litter may be left in the drum. */
    Stopped,

    /** It is over, and the box did not say how. */
    Unknown,
}

/** What the phone's memory of an emptying ([DumpRun]) and the box's reports say together. */
object DumpRules {
    /**
     * How long a box may take to say it started: one on HTTP takes its commands every ten
     * seconds or so (SPEC.md §6). To be settled on real devices (issue #155).
     */
    val CONFIRM_TIMEOUT: Duration = Duration.ofSeconds(60)

    /**
     * How long after asking an emptying never seen is taken for over, when the server cannot tell
     * how cycles end. The longest measured took 5 min 37.
     */
    val UNSEEN_LIMIT: Duration = Duration.ofMinutes(10)

    fun isDumping(device: Device): Boolean = device.isInMode(LitterMode.DUMPING)

    fun isBinFull(device: Device): Boolean = device.entity("waste_bin")?.value?.asBoolean == true

    fun stage(device: Device, run: DumpRun, now: Instant): DumpStage {
        if (isDumping(device)) return DumpStage.Running(device.cycle)
        val end = device.lastCycle?.takeIf { it.endedAt != run.previousEnd }
        val asked = Duration.between(run.askedAt, now)
        return when {
            end?.mode == LitterMode.DUMPING -> ended(device, end.result, end.duration)

            // It was seen, and the box has done something else since, or the server is older.
            run.seen -> ended(device, CycleResult.Unknown, null)

            // Something ended since, or nothing can be known: too long ago to be still waiting.
            asked >= UNSEEN_LIMIT && (end != null || device.lastCycle == null) ->
                ended(device, CycleResult.Unknown, null)

            else -> DumpStage.Asked(unconfirmed = asked >= CONFIRM_TIMEOUT)
        }
    }

    private fun ended(device: Device, result: CycleResult, duration: Duration?) = DumpStage.Ended(
        outcome = when {
            isBinFull(device) -> DumpOutcome.BinFull
            result == CycleResult.Completed -> DumpOutcome.Emptied
            result == CycleResult.Unknown -> DumpOutcome.Unknown
            else -> DumpOutcome.Stopped
        },
        duration = duration.takeIf { result == CycleResult.Completed },
    )
}

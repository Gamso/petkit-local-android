package org.petkitlocal.core.domain.model

import java.time.Duration
import java.time.Instant

/**
 * What a litter box's mechanism is doing now (`DeviceSummary.cycle`). The box reports starts,
 * pauses, resumes and ends, never a progress: what is left can only be estimated.
 *
 * Every time here is the server's clock, which may differ from the phone's: compare them with
 * each other, and never show a negative time against the phone's.
 */
data class LitterCycle(
    /** The label `device_status` displays: one of [LitterMode], or one the server added later. */
    val mode: String,
    val phase: CyclePhase = CyclePhase.Active,
    /** Why it is paused; null when it is not, or when the box does not say. */
    val pauseReason: PauseReason? = null,
    /** Null when the server did not see the start: there is no time to count from then. */
    val startedAt: Instant? = null,
    /**
     * How long this box's last completed cycle of the same mode took, its pauses left out; null
     * until one was seen, and always null for maintenance.
     */
    val typicalDuration: Duration? = null,
)

/** The modes the app gives a meaning to, as `device_status` labels them. */
object LitterMode {
    const val CLEANING = "cleaning"
    const val DUMPING = "dumping"
    const val LEVELING = "leveling"
    const val MAINTENANCE = "maintenance"
}

enum class CyclePhase {
    Active,
    Paused,

    /** The drum going back to its place, e.g. on the way out of maintenance. */
    Resetting,
}

enum class PauseReason {
    PetApproaching,
    PetEntered,
    CoverOpened,

    /** A reason the server added later. */
    Unknown,
}

/** How a litter box's last cycle ended (`DeviceSummary.last_cycle`), on the server's clock. */
data class LitterCycleEnd(
    val mode: String,
    val result: CycleResult,
    val startedAt: Instant?,
    val endedAt: Instant,
    /** From start to end, pauses included; null when it is not known. */
    val duration: Duration?,
)

enum class CycleResult {
    Completed,
    Canceled,

    /** Includes a cycle the box stopped because its waste bin was full. */
    Failed,

    /** The box gave no result, or one whose meaning is not known. */
    Unknown,
}

package org.petkitlocal.core.domain.litter

import java.time.Duration
import java.time.Instant
import org.petkitlocal.core.domain.model.CyclePhase
import org.petkitlocal.core.domain.model.Device
import org.petkitlocal.core.domain.model.LitterCycle
import org.petkitlocal.core.domain.model.LitterMode

/**
 * How far a cycle is, for now: the box reports no progress, so [left] and [fraction] are only an
 * estimate, made from how long the last one took, and are absent when there is nothing to
 * estimate from, when the cycle is paused, and once the estimate is past.
 */
data class CycleTiming(val elapsed: Duration?, val left: Duration? = null, val fraction: Float? = null)

/** What the page's progress card follows, and what it can say about time (issue #155). */
object LitterCycleRules {
    /** The cycles worth following: long enough, and asked for by the user. */
    private val FOLLOWED = setOf(LitterMode.CLEANING, LitterMode.DUMPING, LitterMode.LEVELING)

    /**
     * The cycle the progress card shows; null when the box runs none, when it is not one of
     * [FOLLOWED] (maintenance has its own banner), and from a server that does not send cycles.
     */
    fun followed(device: Device): LitterCycle? = device.cycle?.takeIf { it.mode in FOLLOWED }

    /** The time since [start], a server time, never negative: the two clocks may differ. */
    fun elapsed(start: Instant?, now: Instant): Duration? =
        start?.let { Duration.between(it, now).coerceAtLeast(Duration.ZERO) }

    fun timing(cycle: LitterCycle, now: Instant): CycleTiming {
        val elapsed = elapsed(cycle.startedAt, now)
        val typical = cycle.typicalDuration?.takeIf { !it.isZero && !it.isNegative }
            ?.takeIf { cycle.phase == CyclePhase.Active }
        if (elapsed == null || typical == null || elapsed >= typical) return CycleTiming(elapsed)
        return CycleTiming(
            elapsed = elapsed,
            left = typical - elapsed,
            fraction = elapsed.toMillis().toFloat() / typical.toMillis(),
        )
    }
}

/** What the box is doing by the mode's label, from its cycle or, on an older server, its status. */
internal fun Device.isInMode(mode: String): Boolean = when (val cycle = cycle) {
    null -> entity(STATUS_KEY)?.display == mode
    else -> cycle.mode == mode
}

private const val STATUS_KEY = "device_status"

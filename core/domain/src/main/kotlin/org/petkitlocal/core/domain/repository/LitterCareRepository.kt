package org.petkitlocal.core.domain.repository

import java.time.Instant
import kotlinx.coroutines.flow.Flow

/**
 * What the phone remembers about the parts of a litter box's care that no device reports: the
 * magnetic remover the user clips on and takes off by hand, and what they were already told.
 * Kept on the phone only, per device id, across sessions on the same server.
 */
data class LitterCare(
    /** Emptying was followed to its end once: the short confirmation replaces the guide. */
    val dumpStepsKnown: Boolean = false,
    /** The emptying under way, or over with the remover still to take off; null once "Done". */
    val dump: DumpRun? = null,
    /** The start of the maintenance the user was last reminded of, on the server's clock. */
    val remindedMaintenance: Instant? = null,
)

/**
 * One emptying of the drum, from the moment it was asked until the user says the remover is off.
 *
 * @property askedAt when this phone asked for it, or first saw it, on the phone's clock.
 * @property previousEnd when the box's last known cycle ended, on the server's clock, at the time
 *   of asking: a later end is this emptying's. Compared with the server's times only.
 * @property seen the box was seen emptying: what an older server, which does not say how a cycle
 *   ended, is judged by.
 */
data class DumpRun(val askedAt: Instant, val previousEnd: Instant? = null, val seen: Boolean = false)

interface LitterCareRepository {
    fun observe(deviceId: Long): Flow<LitterCare>

    /**
     * Replaces what is remembered of [deviceId] with [transform] of it, in one step. False when
     * the phone could not write it: nothing changed then.
     */
    suspend fun update(deviceId: Long, transform: (LitterCare) -> LitterCare): Boolean
}

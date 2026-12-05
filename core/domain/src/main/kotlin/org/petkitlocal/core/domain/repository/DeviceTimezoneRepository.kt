package org.petkitlocal.core.domain.repository

import kotlinx.coroutines.flow.Flow
import org.petkitlocal.core.domain.Outcome
import org.petkitlocal.core.domain.model.DeviceTimezone

/**
 * A device's time zone. The flow emits what was last read or written, null until read once; a
 * write changes it only with what the server answered (ADR 0002).
 */
interface DeviceTimezoneRepository {
    fun observe(deviceId: Long): Flow<DeviceTimezone?>

    suspend fun refresh(deviceId: Long): Outcome<Unit>

    /** Fixes the offset to [hours], or goes back to automatic when null. */
    suspend fun set(deviceId: Long, hours: Double?): Outcome<CommandDelivery>
}

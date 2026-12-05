package org.petkitlocal.core.testing

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.map
import org.petkitlocal.core.domain.DomainError
import org.petkitlocal.core.domain.Outcome
import org.petkitlocal.core.domain.model.DeviceTimezone
import org.petkitlocal.core.domain.model.TimezoneSource
import org.petkitlocal.core.domain.repository.CommandDelivery
import org.petkitlocal.core.domain.repository.DeviceTimezoneRepository

/**
 * A [DeviceTimezoneRepository] holding one time zone per device: [refresh] reads [onServer], [set]
 * answers [result] (after [gate], if any) and, on success, keeps what the server would have.
 */
class FakeDeviceTimezoneRepository(
    /** What a refresh reads, by device; a device missing here fails to read. */
    val onServer: MutableMap<Long, DeviceTimezone> = mutableMapOf(),
) : DeviceTimezoneRepository {
    private val read = MutableStateFlow<Map<Long, DeviceTimezone>>(emptyMap())

    var result: Outcome<CommandDelivery> = Outcome.Success(CommandDelivery.Mqtt)
    var gate: CompletableDeferred<Unit>? = null
    val writes = mutableListOf<Pair<Long, Double?>>()
    var refreshes = 0
        private set

    override fun observe(deviceId: Long): Flow<DeviceTimezone?> = read.map { it[deviceId] }

    override suspend fun refresh(deviceId: Long): Outcome<Unit> {
        refreshes++
        val timezone = onServer[deviceId]
            ?: return Outcome.Failure(DomainError.NotFound("not_found", "no time zone for $deviceId"))
        read.value += deviceId to timezone
        return Outcome.Success(Unit)
    }

    override suspend fun set(deviceId: Long, hours: Double?): Outcome<CommandDelivery> {
        writes += deviceId to hours
        gate?.await()
        val answer = result
        if (answer is Outcome.Success) {
            val before = read.value[deviceId] ?: onServer[deviceId] ?: PARIS
            val after = if (hours == null) {
                before.copy(effective = PARIS.effective, fixed = null, source = TimezoneSource.DeviceZone)
            } else {
                before.copy(effective = hours, fixed = hours, source = TimezoneSource.Fixed)
            }
            read.value += deviceId to after
        }
        return answer
    }

    companion object {
        /** Automatic, from the zone the device reported. */
        val PARIS =
            DeviceTimezone(effective = 1.0, fixed = null, zone = "Europe/Paris", source = TimezoneSource.DeviceZone)
    }
}

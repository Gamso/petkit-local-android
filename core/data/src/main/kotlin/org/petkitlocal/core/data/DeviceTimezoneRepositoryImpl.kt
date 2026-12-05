package org.petkitlocal.core.data

import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import org.petkitlocal.core.domain.Outcome
import org.petkitlocal.core.domain.auth.SessionScopedCache
import org.petkitlocal.core.domain.map
import org.petkitlocal.core.domain.model.DeviceTimezone
import org.petkitlocal.core.domain.model.TimezoneSource
import org.petkitlocal.core.domain.repository.CommandDelivery
import org.petkitlocal.core.domain.repository.DeviceTimezoneRepository
import org.petkitlocal.core.network.PetkitApi
import org.petkitlocal.core.network.dto.DeviceTimezoneDto
import org.petkitlocal.core.network.dto.TimezoneSourceValue
import org.petkitlocal.core.network.dto.TimezoneWriteRequestDto
import org.petkitlocal.core.network.error.apiCall

/**
 * `GET`/`PUT /devices/{id}/timezone`, kept in memory per device for the session, as feeding plans
 * are: no live message carries it, and only a device's settings show it. A write changes it only
 * with the time zone the server answered.
 */
class DeviceTimezoneRepositoryImpl @Inject constructor(
    private val api: PetkitApi,
    private val store: DeviceTimezoneStore,
) : DeviceTimezoneRepository {
    override fun observe(deviceId: Long): Flow<DeviceTimezone?> =
        store.timezones.map { it[deviceId] }.distinctUntilChanged()

    override suspend fun refresh(deviceId: Long): Outcome<Unit> =
        apiCall { api.getDeviceTimezone(deviceId) }.map { keep(deviceId, it) }

    override suspend fun set(deviceId: Long, hours: Double?): Outcome<CommandDelivery> =
        apiCall { api.setDeviceTimezone(deviceId, TimezoneWriteRequestDto(hours)) }.map { result ->
            keep(deviceId, result.timezone)
            commandDelivery(result.delivered)
        }

    private fun keep(deviceId: Long, dto: DeviceTimezoneDto) {
        store.timezones.update { it + (deviceId to dto.toDomain()) }
    }
}

/** The time zones read this session, by device; cleared when the session ends. */
@Singleton
class DeviceTimezoneStore @Inject constructor() : SessionScopedCache {
    val timezones = MutableStateFlow<Map<Long, DeviceTimezone>>(emptyMap())

    override suspend fun clear() {
        timezones.value = emptyMap()
    }
}

internal fun DeviceTimezoneDto.toDomain(): DeviceTimezone = DeviceTimezone(
    effective = effective,
    fixed = override,
    zone = locale.takeIf { it.isNotBlank() },
    source = when (source) {
        TimezoneSourceValue.OVERRIDE -> TimezoneSource.Fixed
        TimezoneSourceValue.LOCALE -> TimezoneSource.DeviceZone
        TimezoneSourceValue.DEVICE -> TimezoneSource.DeviceOffset
        TimezoneSourceValue.SERVER -> TimezoneSource.Server
        else -> null
    },
)

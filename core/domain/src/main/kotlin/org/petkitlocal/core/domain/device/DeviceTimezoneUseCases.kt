package org.petkitlocal.core.domain.device

import javax.inject.Inject
import kotlinx.coroutines.flow.Flow
import org.petkitlocal.core.domain.DomainError
import org.petkitlocal.core.domain.Outcome
import org.petkitlocal.core.domain.model.DeviceTimezone
import org.petkitlocal.core.domain.model.TimezoneOffsets
import org.petkitlocal.core.domain.repository.CommandDelivery
import org.petkitlocal.core.domain.repository.DeviceTimezoneRepository

/** A device's time zone as last read; null until read. */
class ObserveDeviceTimezoneUseCase @Inject constructor(private val timezones: DeviceTimezoneRepository) {
    operator fun invoke(deviceId: Long): Flow<DeviceTimezone?> = timezones.observe(deviceId)
}

class RefreshDeviceTimezoneUseCase @Inject constructor(private val timezones: DeviceTimezoneRepository) {
    suspend operator fun invoke(deviceId: Long): Outcome<Unit> = timezones.refresh(deviceId)
}

/**
 * Fixes a device's offset, or goes back to automatic ([hours] null). An offset the server would
 * refuse is refused here with its code, [INVALID_TIMEZONE], before any request.
 */
class SetDeviceTimezoneUseCase @Inject constructor(private val timezones: DeviceTimezoneRepository) {
    suspend operator fun invoke(deviceId: Long, hours: Double?): Outcome<CommandDelivery> {
        if (hours != null && !TimezoneOffsets.isValid(hours)) {
            return Outcome.Failure(DomainError.Validation(field = FIELD, code = INVALID_TIMEZONE, message = ""))
        }
        return timezones.set(deviceId, hours)
    }

    companion object {
        const val FIELD = "override"
        const val INVALID_TIMEZONE = "invalid_timezone"
    }
}

package org.petkitlocal.core.testing

import java.time.Clock
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.map
import org.petkitlocal.core.domain.device.RunDeviceActionUseCase
import org.petkitlocal.core.domain.litter.FollowLitterActionUseCase
import org.petkitlocal.core.domain.litter.MaintenanceRequests
import org.petkitlocal.core.domain.repository.DeviceCommandRepository
import org.petkitlocal.core.domain.repository.DeviceRepository
import org.petkitlocal.core.domain.repository.LitterCare
import org.petkitlocal.core.domain.repository.LitterCareRepository

/** What the phone remembers of each litter box's care, in memory: [stored] by device id. */
class FakeLitterCareRepository(initial: Map<Long, LitterCare> = emptyMap()) : LitterCareRepository {
    val stored = MutableStateFlow(initial)

    override fun observe(deviceId: Long): Flow<LitterCare> = stored.map { it[deviceId] ?: LitterCare() }

    override suspend fun update(deviceId: Long, transform: (LitterCare) -> LitterCare): Boolean {
        stored.value += deviceId to transform(stored.value[deviceId] ?: LitterCare())
        return true
    }
}

/** Runs actions through [commands], and follows them as the app does ([care], [requests]). */
fun runDeviceAction(
    commands: DeviceCommandRepository,
    devices: DeviceRepository = FakeDeviceRepository(),
    care: LitterCareRepository = FakeLitterCareRepository(),
    clock: Clock = Household.clock,
    requests: MaintenanceRequests = MaintenanceRequests(clock),
) = RunDeviceActionUseCase(commands, FollowLitterActionUseCase(devices, care, requests, clock))

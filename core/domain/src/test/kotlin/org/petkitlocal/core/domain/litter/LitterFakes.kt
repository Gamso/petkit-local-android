package org.petkitlocal.core.domain.litter

import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.time.ZoneId
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.map
import org.petkitlocal.core.domain.Outcome
import org.petkitlocal.core.domain.devicepage.PageFixtures.paris
import org.petkitlocal.core.domain.model.Device
import org.petkitlocal.core.domain.repository.DeviceRepository
import org.petkitlocal.core.domain.repository.LitterCare
import org.petkitlocal.core.domain.repository.LitterCareRepository

/** One household of devices in memory. */
class InMemoryDevices(vararg initial: Device) : DeviceRepository {
    val state = MutableStateFlow(initial.toList())

    /** Replaces the device of the same id, as a report does. */
    fun report(device: Device) {
        state.value = state.value.filterNot { it.id == device.id } + device
    }

    override fun observeDevices(): Flow<List<Device>> = state

    override fun observeDevice(id: Long): Flow<Device?> = state.map { list -> list.firstOrNull { it.id == id } }

    override suspend fun refresh(): Outcome<Unit> = Outcome.Success(Unit)
}

class InMemoryLitterCare(initial: Map<Long, LitterCare> = emptyMap()) : LitterCareRepository {
    val state = MutableStateFlow(initial)

    override fun observe(deviceId: Long): Flow<LitterCare> = state.map { it[deviceId] ?: LitterCare() }

    override suspend fun update(deviceId: Long, transform: (LitterCare) -> LitterCare): Boolean {
        state.value += deviceId to transform(state.value[deviceId] ?: LitterCare())
        return true
    }
}

/** A clock the test moves. */
class MovingClock(var now: Instant) : Clock() {
    override fun getZone(): ZoneId = paris

    override fun withZone(zone: ZoneId): Clock = this

    override fun instant(): Instant = now

    operator fun plusAssign(by: Duration) {
        now += by
    }
}

/** What follows a sent action, for a test that does not look at it. */
fun followNothing(devices: DeviceRepository = InMemoryDevices(), clock: Clock = Clock.systemUTC()) =
    FollowLitterActionUseCase(devices, InMemoryLitterCare(), MaintenanceRequests(clock), clock)

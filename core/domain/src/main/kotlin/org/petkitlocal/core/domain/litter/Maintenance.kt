package org.petkitlocal.core.domain.litter

import java.time.Clock
import java.time.Duration
import java.time.Instant
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.transformLatest
import kotlinx.coroutines.flow.update
import org.petkitlocal.core.domain.model.CyclePhase
import org.petkitlocal.core.domain.model.Device
import org.petkitlocal.core.domain.model.LitterMode

/**
 * A box in maintenance, or on its way in or out of it, as the page's banner, Home's card and the
 * "Add litter" guide show it. [since] is when it began, on the server's clock; null when the
 * server does not say.
 */
data class Maintenance(val stage: MaintenanceStage, val since: Instant? = null) {
    /** The box is out of service: it says so. */
    val isOn: Boolean
        get() = stage == MaintenanceStage.On || stage == MaintenanceStage.ExitAsked ||
            stage == MaintenanceStage.ExitUnconfirmed
}

enum class MaintenanceStage {
    /** Entering was asked; the box has not confirmed it. */
    EnterAsked,

    /** Asked for longer than a box takes to confirm: something is wrong. */
    EnterUnconfirmed,

    /** Out of service until it is ended. */
    On,

    /** Leaving was asked; the box still says it is in maintenance. */
    ExitAsked,
    ExitUnconfirmed,

    /** The drum is going back to its place: 38 s on a Pura Max 2. */
    Leaving,
}

/** A request the box has not confirmed yet. [late]: for longer than it should take. */
data class MaintenanceRequest(val enter: Boolean, val askedAt: Instant, val late: Boolean = false)

object MaintenanceRules {
    const val START = "maintenance_start"
    const val STOP = "maintenance_stop"

    /** As [DumpRules.CONFIRM_TIMEOUT], and to be settled on real devices as well. */
    val CONFIRM_TIMEOUT: Duration = DumpRules.CONFIRM_TIMEOUT

    /** When a box left in maintenance is worth a reminder. */
    val REMINDER_AFTER: Duration = Duration.ofMinutes(30)

    /** What the box itself says: [MaintenanceStage.On], [MaintenanceStage.Leaving], or null. */
    fun reported(device: Device): Maintenance? = when {
        !device.isInMode(LitterMode.MAINTENANCE) -> null
        device.cycle?.phase == CyclePhase.Resetting -> Maintenance(MaintenanceStage.Leaving, device.cycle.startedAt)
        else -> Maintenance(MaintenanceStage.On, device.cycle?.startedAt)
    }

    /** What the box says, with what was asked of it and not confirmed yet. */
    fun of(device: Device, request: MaintenanceRequest?): Maintenance? {
        val reported = reported(device)
        return when {
            request == null || isSettled(device, request) -> reported

            request.enter ->
                Maintenance(if (request.late) MaintenanceStage.EnterUnconfirmed else MaintenanceStage.EnterAsked)

            else -> reported?.copy(
                stage = if (request.late) MaintenanceStage.ExitUnconfirmed else MaintenanceStage.ExitAsked,
            )
        }
    }

    /** The box did what [request] asked, or is on its way. */
    fun isSettled(device: Device, request: MaintenanceRequest): Boolean {
        val on = reported(device)?.stage == MaintenanceStage.On
        return if (request.enter) reported(device) != null else !on
    }
}

/**
 * The maintenance requests still waiting for their box, whichever screen (or notification) sent
 * them, so all show the same. In memory only: after a restart the app shows what the box says.
 */
@Singleton
class MaintenanceRequests @Inject constructor(private val clock: Clock) {
    private val pending = MutableStateFlow(emptyMap<Long, MaintenanceRequest>())

    /** Emits again when a request has waited [MaintenanceRules.CONFIRM_TIMEOUT]. */
    @OptIn(ExperimentalCoroutinesApi::class) // transformLatest
    fun observe(): Flow<Map<Long, MaintenanceRequest>> = pending.transformLatest { requests ->
        val waits = requests.mapValues { (_, request) ->
            Duration.between(clock.instant(), request.askedAt + MaintenanceRules.CONFIRM_TIMEOUT)
        }
        val deadlines = waits.values.filter { it > Duration.ZERO }.distinct().sorted()
        var waited = Duration.ZERO
        emit(requests.mapValues { (id, request) -> request.copy(late = waits.getValue(id) <= waited) })
        deadlines.forEach { deadline ->
            delay((deadline - waited).toMillis())
            waited = deadline
            emit(requests.mapValues { (id, request) -> request.copy(late = waits.getValue(id) <= waited) })
        }
    }

    fun asked(deviceId: Long, enter: Boolean) {
        pending.update { it + (deviceId to MaintenanceRequest(enter, clock.instant())) }
    }

    /** The user gave up on it: the app shows what the box says. */
    fun forget(deviceId: Long) {
        pending.update { it - deviceId }
    }

    /** Forgets the requests [devices] have answered, so a later change is not read against them. */
    internal fun settle(devices: List<Device>) {
        pending.update { requests ->
            requests.filterNot { (id, request) ->
                devices.firstOrNull { it.id == id }?.let { MaintenanceRules.isSettled(it, request) } == true
            }
        }
    }
}

/** Each device of [devices][invoke] in maintenance, or asked into or out of it, by its id. */
class ObserveMaintenanceUseCase @Inject constructor(private val requests: MaintenanceRequests) {
    operator fun invoke(devices: Flow<List<Device>>): Flow<Map<Long, Maintenance>> =
        combine(devices, requests.observe()) { all, asked ->
            requests.settle(all)
            all.mapNotNull { device -> MaintenanceRules.of(device, asked[device.id])?.let { device.id to it } }.toMap()
        }.distinctUntilChanged()
}

/** "Not now" on a request the box did not confirm. */
class ForgetMaintenanceRequestUseCase @Inject constructor(private val requests: MaintenanceRequests) {
    operator fun invoke(deviceId: Long) = requests.forget(deviceId)
}

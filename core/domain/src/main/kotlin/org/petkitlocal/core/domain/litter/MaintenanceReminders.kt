package org.petkitlocal.core.domain.litter

import java.time.Clock
import java.time.Duration
import java.time.Instant
import javax.inject.Inject
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withTimeoutOrNull
import org.petkitlocal.core.domain.Outcome
import org.petkitlocal.core.domain.device.RunDeviceActionUseCase
import org.petkitlocal.core.domain.model.Device
import org.petkitlocal.core.domain.repository.DeviceRepository
import org.petkitlocal.core.domain.repository.LitterCare
import org.petkitlocal.core.domain.repository.LitterCareRepository

/**
 * When to remind the user of a box in maintenance: once per maintenance,
 * [MaintenanceRules.REMINDER_AFTER] after it started. Without a start (an older server) there is
 * nothing to count from, and no reminder.
 */
object MaintenanceReminders {
    /** How long until [device] is worth a reminder, zero when it is now; null when it is not. */
    fun dueIn(device: Device, care: LitterCare, now: Instant): Duration? {
        val on = MaintenanceRules.reported(device)?.takeIf { it.stage == MaintenanceStage.On }
        val since = on?.since ?: return null
        if (since == care.remindedMaintenance) return null
        return Duration.between(now, since + MaintenanceRules.REMINDER_AFTER).coerceAtLeast(Duration.ZERO)
    }
}

/** When to look again at the boxes in maintenance, and those no longer in it. */
data class MaintenanceReminderPlan(val next: Instant? = null, val over: Set<Long> = emptySet())

/**
 * The next time a box may be worth a reminder, from what the phone knows now. A request to enter
 * counts from when it was made: the app may be closed before the box confirms it, and
 * [TakeMaintenanceRemindersUseCase] asks the server before anything is said.
 */
class PlanMaintenanceReminderUseCase @Inject constructor(
    private val devices: DeviceRepository,
    private val care: LitterCareRepository,
    private val requests: MaintenanceRequests,
    private val clock: Clock,
) {
    @OptIn(ExperimentalCoroutinesApi::class) // flatMapLatest
    operator fun invoke(): Flow<MaintenanceReminderPlan> =
        combine(devices.observeDevices(), requests.observe(), ::Pair).flatMapLatest { (all, asked) ->
            val (on, off) = all.partition { MaintenanceRules.reported(it)?.stage == MaintenanceStage.On }
            val entering = off.mapNotNull { device ->
                asked[device.id]?.takeIf { it.enter }?.let { it.askedAt + MaintenanceRules.REMINDER_AFTER }
            }
            due(on).map { MaintenanceReminderPlan((it + entering).minOrNull(), off.mapTo(HashSet()) { it.id }) }
        }.distinctUntilChanged()

    private fun due(on: List<Device>): Flow<List<Instant>> {
        if (on.isEmpty()) return flowOf(emptyList())
        return combine(on.map { device -> care.observe(device.id).map { device to it } }) { known ->
            val now = clock.instant()
            known.mapNotNull { (device, care) -> MaintenanceReminders.dueIn(device, care, now)?.let { now + it } }
        }
    }
}

/** One box to remind the user of. [checked]: the server was asked just now, and still says so. */
data class MaintenanceReminder(val device: Device, val since: Instant, val checked: Boolean)

/**
 * The reminders due now, each given only once. The server is asked first: the box may have left
 * maintenance while the app was closed. If it cannot be reached, the last report is all there is,
 * and the reminder says so rather than pass it for news.
 */
class TakeMaintenanceRemindersUseCase @Inject constructor(
    private val devices: DeviceRepository,
    private val care: LitterCareRepository,
    private val clock: Clock,
) {
    suspend operator fun invoke(): List<MaintenanceReminder> {
        val checked = devices.refreshInTime()
        val now = clock.instant()
        return devices.observeDevices().first().mapNotNull { device ->
            val due = MaintenanceReminders.dueIn(device, care.observe(device.id).first(), now)
            val since = MaintenanceRules.reported(device)?.since
            if (due == null || due > EARLY || since == null) return@mapNotNull null
            care.update(device.id) { it.copy(remindedMaintenance = since) }
            MaintenanceReminder(device, since, checked)
        }
    }

    private companion object {
        /** An alarm may ring a little early, and the two clocks may differ: not worth waking again. */
        val EARLY: Duration = Duration.ofMinutes(1)
    }
}

/** What became of "Exit maintenance" pressed on a reminder. */
sealed interface MaintenanceExitResult {
    /** The box is leaving maintenance, or has left it. */
    data object Confirmed : MaintenanceExitResult

    /** Sent, and the box still says it is in maintenance, or cannot be asked. */
    data object Unconfirmed : MaintenanceExitResult

    data class NotSent(val device: Device?) : MaintenanceExitResult
}

/**
 * "Exit maintenance" from a reminder, the app closed: sends it, then asks the server once, a
 * little after the longest a box takes to fetch its commands, whether the box is on its way.
 */
class ExitMaintenanceUseCase @Inject constructor(
    private val devices: DeviceRepository,
    private val runAction: RunDeviceActionUseCase,
) {
    suspend operator fun invoke(deviceId: Long): MaintenanceExitResult {
        val device = devices.observeDevice(deviceId).first()
        val action = device?.actions?.firstOrNull { it.key == MaintenanceRules.STOP }
            ?: return MaintenanceExitResult.NotSent(device)
        if (runAction(deviceId, action, confirmed = false) is Outcome.Failure) {
            return MaintenanceExitResult.NotSent(device)
        }
        delay(CHECK_AFTER.toMillis())
        val answered = devices.refreshInTime()
        val now = devices.observeDevice(deviceId).first()
        val on = now != null && MaintenanceRules.reported(now)?.stage == MaintenanceStage.On
        return if (answered && !on) MaintenanceExitResult.Confirmed else MaintenanceExitResult.Unconfirmed
    }

    private companion object {
        /** A box on HTTP takes its commands every ten seconds or so (SPEC.md §6). */
        val CHECK_AFTER: Duration = Duration.ofSeconds(15)
    }
}

/** Refreshes within the few seconds Android gives a broadcast; false when the server did not answer. */
private suspend fun DeviceRepository.refreshInTime(): Boolean =
    withTimeoutOrNull(REFRESH_LIMIT_MS) { refresh() } is Outcome.Success

private const val REFRESH_LIMIT_MS = 8_000L

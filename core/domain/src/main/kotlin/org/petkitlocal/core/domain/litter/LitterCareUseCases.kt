package org.petkitlocal.core.domain.litter

import java.time.Clock
import java.time.Duration
import java.time.Instant
import javax.inject.Inject
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import org.petkitlocal.core.domain.model.Device
import org.petkitlocal.core.domain.repository.DeviceRepository
import org.petkitlocal.core.domain.repository.DumpRun
import org.petkitlocal.core.domain.repository.LitterCare
import org.petkitlocal.core.domain.repository.LitterCareRepository

/** What the phone remembers of a litter box's care. */
class ObserveLitterCareUseCase @Inject constructor(private val care: LitterCareRepository) {
    operator fun invoke(deviceId: Long): Flow<LitterCare> = care.observe(deviceId)
}

/**
 * What a sent action starts that the app then follows, whichever screen or notification sent it:
 * an emptying whose remover will have to come off, and a request to enter or leave maintenance.
 */
class FollowLitterActionUseCase @Inject constructor(
    private val devices: DeviceRepository,
    private val care: LitterCareRepository,
    private val maintenance: MaintenanceRequests,
    private val clock: Clock,
) {
    suspend operator fun invoke(deviceId: Long, actionKey: String) {
        when (actionKey) {
            MaintenanceRules.START -> maintenance.asked(deviceId, enter = true)

            MaintenanceRules.STOP -> maintenance.asked(deviceId, enter = false)

            DumpProcedures.ACTION -> {
                val device = devices.observeDevice(deviceId).first() ?: return
                if (DumpProcedures.of(device) == null) return
                care.update(deviceId) {
                    it.copy(dump = DumpRun(askedAt = clock.instant(), previousEnd = device.lastCycle?.endedAt))
                }
            }
        }
    }
}

/**
 * Keeps the phone's memory of an emptying in step with the box while collected: one asked from
 * elsewhere (the box, Home Assistant, another phone) needs the remover off too, and an older
 * server is judged by the box having been seen emptying.
 */
class TrackDumpUseCase @Inject constructor(
    private val devices: DeviceRepository,
    private val care: LitterCareRepository,
    private val clock: Clock,
) {
    suspend operator fun invoke(deviceId: Long) {
        combine(devices.observeDevice(deviceId), care.observe(deviceId), ::Pair).collect { (device, known) ->
            if (device == null || DumpProcedures.of(device) == null || !DumpRules.isDumping(device)) return@collect
            if (known.dump?.seen == true) return@collect
            care.update(deviceId) { it.copy(dump = (it.dump ?: seenNow(device)).copy(seen = true)) }
        }
    }

    private fun seenNow(device: Device) = DumpRun(clock.instant(), device.lastCycle?.endedAt)
}

/**
 * "Done": the remover is off, and this emptying is forgotten. One that was followed to its end
 * means the steps are known ([LitterCare.dumpStepsKnown]); one that stopped, or never started,
 * does not.
 */
class FinishDumpUseCase @Inject constructor(private val care: LitterCareRepository) {
    suspend operator fun invoke(deviceId: Long, stage: DumpStage?) {
        val toTheEnd = stage is DumpStage.Ended && stage.outcome != DumpOutcome.Stopped
        care.update(deviceId) { it.copy(dump = null, dumpStepsKnown = it.dumpStepsKnown || toTheEnd) }
    }
}

/**
 * When to remind the user of a box in maintenance: once per maintenance, [REMINDER_AFTER]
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

/** What the litter box page and its guides do with [LitterWork], together: each needs them all. */
class LitterWorkUseCases @Inject constructor(
    val observe: ObserveLitterWorkUseCase,
    val trackDump: TrackDumpUseCase,
    val finishDump: FinishDumpUseCase,
    val forgetRequest: ForgetMaintenanceRequestUseCase,
)

package org.petkitlocal.core.domain.litter

import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.time.temporal.ChronoUnit
import javax.inject.Inject
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.transformLatest
import kotlinx.coroutines.isActive
import org.petkitlocal.core.domain.model.Device
import org.petkitlocal.core.domain.model.LitterCycle
import org.petkitlocal.core.domain.repository.DeviceRepository
import org.petkitlocal.core.domain.repository.LitterCare

/**
 * What a litter box is at, now: what its page and the two guides follow (issue #155). Everything
 * here is what the box reported, but the two things nobody reports, which are said as such: a
 * request it has not confirmed, and the remover still to be taken off.
 */
data class LitterWork(
    val device: Device,
    /** The cycle to follow with its progress card, and what can be said of its time. */
    val cycle: LitterCycle? = null,
    val timing: CycleTiming? = null,
    val maintenance: Maintenance? = null,
    /** For how long it has been in maintenance, in whole minutes; null when the server does not say. */
    val maintenanceFor: Duration? = null,
    /** How this model's drum is emptied; null when its steps are not verified. */
    val procedure: DumpProcedure? = null,
    /** The emptying asked for or seen, until the user says the remover is off. */
    val dump: DumpStage? = null,
    /** The steps were followed to the end once: a short confirmation is enough. */
    val dumpStepsKnown: Boolean = false,
) {
    /**
     * Whether the button [actionKey] opens the step-by-step guide: the first times, and while an
     * emptying is under way. A model without verified steps keeps its plain confirmation.
     */
    fun opensDumpGuide(actionKey: String): Boolean =
        actionKey == DumpProcedures.ACTION && procedure != null && (dump != null || !dumpStepsKnown)

    /** Whether the box has every button the "Add litter" guide presses. */
    val canGuideAddingLitter: Boolean
        get() = listOf(MaintenanceRules.START, MaintenanceRules.STOP, LEVEL).all { key ->
            device.actions.any { it.key == key }
        }

    /** Something to show besides the box's status. */
    val isShown: Boolean
        get() = cycle != null || maintenance != null || dump != null

    /** Something here changes with time alone. */
    internal val isCounting: Boolean
        get() = timing?.elapsed != null || maintenanceFor != null || dump is DumpStage.Asked

    companion object {
        /** The key of the action that evens out the litter. */
        const val LEVEL = "level_litter"

        fun of(device: Device, care: LitterCare, maintenance: Maintenance?, now: Instant): LitterWork {
            val cycle = LitterCycleRules.followed(device)
            return LitterWork(
                device = device,
                cycle = cycle,
                timing = cycle?.let { LitterCycleRules.timing(it, now.truncatedTo(ChronoUnit.SECONDS)) },
                maintenance = maintenance,
                maintenanceFor = LitterCycleRules.elapsed(maintenance?.since, now)?.wholeMinutes(),
                procedure = DumpProcedures.of(device),
                dump = care.dump?.let { DumpRules.stage(device, it, now) },
                dumpStepsKnown = care.dumpStepsKnown,
            )
        }
    }
}

/**
 * [LitterWork] of a device, from the cache and the phone's memory: null while the device is not
 * known. It emits again on each report, and each second while something counts.
 */
class ObserveLitterWorkUseCase @Inject constructor(
    private val devices: DeviceRepository,
    private val care: ObserveLitterCareUseCase,
    private val maintenance: ObserveMaintenanceUseCase,
    private val clock: Clock,
) {
    @OptIn(ExperimentalCoroutinesApi::class) // transformLatest
    operator fun invoke(deviceId: Long): Flow<LitterWork?> {
        val device = devices.observeDevice(deviceId)
        return combine(
            device,
            care(deviceId),
            maintenance(device.map(::listOfNotNull)).map { it[deviceId] },
            ::Triple,
        ).transformLatest { (device, care, maintenance) ->
            if (device == null) {
                emit(null)
                return@transformLatest
            }
            while (currentCoroutineContext().isActive) {
                val work = LitterWork.of(device, care, maintenance, clock.instant())
                emit(work)
                if (!work.isCounting) break
                delay(TICK_MS)
            }
        }.distinctUntilChanged()
    }

    private companion object {
        const val TICK_MS = 1_000L
    }
}

/** `Duration.truncatedTo` needs Android 12, which lint cannot see from this module. */
private fun Duration.wholeMinutes(): Duration = Duration.ofMinutes(toMinutes())

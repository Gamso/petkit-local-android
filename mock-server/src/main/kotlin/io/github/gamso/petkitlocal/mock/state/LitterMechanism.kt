package io.github.gamso.petkitlocal.mock.state

import io.github.gamso.petkitlocal.mock.api.ApiException
import io.github.gamso.petkitlocal.mock.api.LitterCycle
import io.github.gamso.petkitlocal.mock.api.LitterCycleEnd
import kotlin.math.max
import kotlin.math.roundToInt

/*
 * A litter box's drum, as `/app/v1` describes it since petkit-local#197: `cycle` while it does
 * something (active, paused, resetting), `last_cycle` once it is over. Like a real box it reports
 * steps, never a progress, and only its own report ends a cycle.
 */

internal const val IDLE = -1
private const val MAINTENANCE = 9
private const val LITTER_CALIBRATION = 6

/** `LitterCycle.mode` while the box is out of service. */
const val MODE_MAINTENANCE = "maintenance"

/** `LitterCycleEnd.result`. */
enum class CycleResult(
    val wire: String,
) {
    COMPLETED("completed"),
    CANCELED("canceled"),
    FAILED("failed"),
    UNKNOWN("unknown"),
    ;

    companion object {
        fun of(wire: String): CycleResult? = entries.firstOrNull { it.wire == wire }
    }
}

/** The reasons petkit-local gives for a pause; it may add more, and gives none when it knows none. */
val PAUSE_REASONS = setOf("pet_approaching", "pet_entered", "cover_opened")

/**
 * A cycle the drum runs: the event code its completion reports, its work mode, the mode's label
 * (`device_status` and `LitterCycle.mode`) and what the history says.
 */
enum class DrumCycle(
    val eventType: String,
    val workState: Int,
    val mode: String,
    val what: String,
) {
    CLEANING("5", 0, "cleaning", "cleaning"),
    DUMPING("6", 1, "dumping", "litter empty"),
    DEODORIZING("8", 2, "odor removal", "deodorizing"),
    RESETTING("7", 3, "resetting", "reset"),
    LEVELING("12", 4, "leveling", "levelling"),
    ;

    companion object {
        fun ofEvent(eventType: String): DrumCycle =
            entries.firstOrNull { it.eventType == eventType } ?: error("no cycle for event $eventType")

        fun ofMode(mode: String): DrumCycle? = entries.firstOrNull { it.mode == mode }
    }
}

/** One device's drum. Only [World]'s functions below change it, inside [World.change]. */
class Mechanism {
    var cycle: LitterCycle? = null
    var lastCycle: LitterCycleEnd? = null

    /** How long the last completed cycle of each mode took, its pauses left out. */
    val typicalSec = mutableMapOf<String, Int>()

    /** The box takes its buttons and does nothing (control API): no report ever follows. */
    var deaf = false

    /** What completes the cycle under way; null in maintenance, which only ends when asked. */
    internal var run: DrumRun? = null
}

/**
 * A cycle under way: [leftSec] is what it still had to run at [since], the last time it started
 * or resumed; [activeSec] what it ran before that, which is its duration without its pauses.
 */
internal class DrumRun(
    val kind: DrumCycle,
    val reason: Reason,
    val startRow: EventRow,
    val attachTo: Card?,
    var leftSec: Double,
    var since: Double,
    var activeSec: Double = 0.0,
)

/**
 * A litter box's drum turns: `device_status` moves to the work mode and `cycle` appears, back to
 * idle after [durationSec] (`busySec`), and the completion lands in the history — on [attachTo]'s
 * card for a cleaning after a visit, otherwise as a card of its own that replaces the in-progress
 * one. A box already doing something, maintenance included, ignores another start.
 *
 * @param agoSec how long ago it started, for a test that needs a cycle well under way.
 */
fun World.runLitterCycle(
    device: MockDevice,
    eventType: String,
    reason: Reason,
    attachTo: Card? = null,
    durationSec: Double = config.busySec,
    agoSec: Double = 0.0,
) {
    if (device.isBusy) return
    val kind = DrumCycle.ofEvent(eventType)
    val now = clock.now()
    val startRow =
        change(device) {
            device["state.workingState"] = kind.workState
            device.mechanism.cycle =
                LitterCycle(kind.mode, PHASE_ACTIVE, null, now - agoSec, device.mechanism.typicalSec[kind.mode])
            cleaningStart(device, now, reason)
        }
    if (attachTo == null) publish(card(startRow, "event"))
    val run = DrumRun(kind, reason, startRow, attachTo, leftSec = durationSec, since = now, activeSec = agoSec)
    device.mechanism.run = run
    scheduleEnd(device, run)
}

private fun World.scheduleEnd(
    device: MockDevice,
    run: DrumRun,
) {
    device.busyJob?.cancel()
    device.busyJob = later(run.leftSec) { if (alive(device) && device.mechanism.run === run) finishLitterCycle(device) }
}

/** The drum stops where it is, with the [reason] the server knows; resuming finishes the cycle. */
fun World.pauseLitterCycle(
    device: MockDevice,
    reason: String?,
) {
    val run = device.mechanism.run ?: return
    val cycle = device.mechanism.cycle?.takeIf { it.phase == PHASE_ACTIVE } ?: return
    device.busyJob?.cancel()
    val ran = clock.now() - run.since
    run.activeSec += ran
    run.leftSec = max(0.0, run.leftSec - ran)
    change(device) { device.mechanism.cycle = cycle.copy(phase = PHASE_PAUSED, pauseReason = reason) }
}

fun World.resumeLitterCycle(device: MockDevice) {
    val run = device.mechanism.run ?: return
    val cycle = device.mechanism.cycle?.takeIf { it.phase == PHASE_PAUSED } ?: return
    run.since = clock.now()
    change(device) { device.mechanism.cycle = cycle.copy(phase = PHASE_ACTIVE, pauseReason = null) }
    scheduleEnd(device, run)
}

/**
 * The cycle under way ends now. A completed one changes what it did (the litter, the last
 * cleaning) and closes its card; any other result leaves both as they were.
 *
 * @param binFull the box also says its waste bin is full, whatever the result: a Purobot Max Pro 2
 *   stops on the way, a Pura Max 2 says so a second after it completed.
 */
fun World.finishLitterCycle(
    device: MockDevice,
    result: CycleResult = CycleResult.COMPLETED,
    binFull: Boolean = false,
) {
    val run = device.mechanism.run ?: return
    device.busyJob?.cancel()
    if (device.mechanism.cycle?.phase == PHASE_ACTIVE) run.activeSec += clock.now() - run.since
    val completed = result == CycleResult.COMPLETED
    if (completed) device.mechanism.typicalSec[run.kind.mode] = run.activeSec.roundToInt()
    val done =
        change(device) {
            endCycleState(device, result)
            if (binFull) device.setIfShown("state.boxFull", 1)
            if (!completed) return@change null
            drumDid(device, run.kind)
            cleaningDone(device, clock.now(), run.reason, run.kind.eventType, run.kind.what)
        } ?: return
    val attachTo = run.attachTo
    if (attachTo != null && timeline.cards[attachTo.id] === attachTo) {
        attachTo.steps += listOf(run.startRow.id, done.id)
        publish(attachTo)
    } else {
        publish(cleaningCard(run.startRow, done), replaces = listOf(run.startRow.id))
    }
}

private fun World.drumDid(
    device: MockDevice,
    kind: DrumCycle,
) {
    when (kind) {
        DrumCycle.CLEANING -> {
            device.setIfShown("state.lastClean", iso(clock.now()))
            device.number("state.sandPercent")?.let { device["state.sandPercent"] = max(0.0, it - 1) }
            device.number("state.sandWeight")?.let { device["state.sandWeight"] = max(0.0, it - 60) }
        }

        DrumCycle.DUMPING -> {
            device.setIfShown("state.sandPercent", 0)
            device.setIfShown("state.sandWeight", 0)
            device.setIfShown("state.lastClean", iso(clock.now()))
        }

        else -> {}
    }
}

/** Whatever the box was doing is over, [result]: idle again, with `last_cycle` saying how it ended. */
internal fun World.endCycle(
    device: MockDevice,
    result: CycleResult,
) {
    device.busyJob?.cancel()
    change(device) { endCycleState(device, result) }
}

private fun World.endCycleState(
    device: MockDevice,
    result: CycleResult,
) {
    val cycle = device.mechanism.cycle ?: return
    val now = clock.now()
    device["state.workingState"] = IDLE
    device.mechanism.run = null
    device.mechanism.cycle = null
    device.mechanism.lastCycle =
        LitterCycleEnd(cycle.mode, result.wire, cycle.startedAt, now, cycle.startedAt?.let { (now - it).roundToInt() })
}

/**
 * Out of service, until asked otherwise. A cycle under way is canceled first.
 *
 * @param agoSec how long ago it started, for a box that has been forgotten there.
 */
fun World.enterMaintenance(
    device: MockDevice,
    agoSec: Double = 0.0,
) {
    if (device.mechanism.cycle?.mode == MODE_MAINTENANCE) return
    if (device.mechanism.cycle != null) endCycle(device, CycleResult.CANCELED)
    device.busyJob?.cancel()
    change(device) {
        device["state.workingState"] = MAINTENANCE
        device.mechanism.cycle = LitterCycle(MODE_MAINTENANCE, PHASE_ACTIVE, null, clock.now() - agoSec, null)
    }
}

/** The drum goes back to its place first ([resettingSec]; 38 s on a Pura Max 2), then the box is idle. */
fun World.leaveMaintenance(
    device: MockDevice,
    resettingSec: Double = config.busySec,
) {
    val cycle = device.mechanism.cycle?.takeIf { it.mode == MODE_MAINTENANCE && it.phase == PHASE_ACTIVE } ?: return
    change(device) { device.mechanism.cycle = cycle.copy(phase = PHASE_RESETTING) }
    device.busyJob = later(resettingSec) { if (alive(device)) endCycle(device, CycleResult.COMPLETED) }
}

/** The drum buttons that do not start a cycle. */
internal fun World.litterControl(
    device: MockDevice,
    key: String,
) {
    when (key) {
        "maintenance_start" -> {
            enterMaintenance(device)
        }

        "maintenance_stop" -> {
            leaveMaintenance(device)
        }

        // The user's own pause has no reason to give.
        "pause" -> {
            pauseLitterCycle(device, null)
        }

        "resume" -> {
            resumeLitterCycle(device)
        }

        "finish_litter_calibration" -> {
            val catInside = device["state.petInTime"]?.let(MockDevice::truthy) == true
            if (!device.online || device.isBusy || catInside) {
                throw ApiException(422, "refused", "Wait until the device is online, idle and no cat is inside")
            }
            pulse(device, "state.workingState", LITTER_CALIBRATION, IDLE)
        }
    }
}

private const val PHASE_ACTIVE = "active"
private const val PHASE_PAUSED = "paused"
private const val PHASE_RESETTING = "resetting"

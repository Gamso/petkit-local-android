package io.github.gamso.petkitlocal.mock.state

import io.github.gamso.petkitlocal.mock.api.ApiException
import kotlin.math.max
import kotlin.math.roundToInt

/*
 * Episodes played live: each step changes the device's state (a `state` message), and each
 * report adds or changes a card (a `timeline` message). Timings come from the config, so a test
 * running with 0 s sees the whole sequence at once and a demo sees it unfold.
 */

/** Whether the device still exists as this object (a reset or a removal drops it). */
internal fun World.alive(device: MockDevice) = devices[device.id] === device

private fun MockDevice.incr(
    path: String,
    by: Double,
) {
    if (path in doc || model.entities.any { it.valuePath == path }) this[path] = (number(path) ?: 0.0) + by
}

internal fun MockDevice.setIfShown(
    path: String,
    value: Any?,
) {
    if (model.entities.any { it.valuePath == path }) this[path] = value
}

/**
 * A pet uses a litter box: in-progress card, then the summary replacing it, then (camera models)
 * the recording, then (auto clean on) the cleaning cycle attached to the same card.
 *
 * @return the in-progress card's id.
 */
fun World.playVisit(
    device: MockDevice,
    petId: Int?,
    weightG: Int? = null,
    durationSec: Int? = null,
    autoClean: Boolean? = null,
    healthAlert: Boolean = false,
): Int {
    val pet = petId?.let { pets[it] }
    val started =
        change(device) {
            device["state.petInTime"] = 1
            visitStarted(device, clock.now(), pet?.id)
        }
    publish(started)
    later(config.visitSec) {
        if (!alive(device)) return@later
        val duration = durationSec ?: random.nextInt(35, 190)
        val weight = weightG ?: pet?.weightG?.let { (it * (1 + random.nextDouble(-0.02, 0.02))).roundToInt() } ?: random.nextInt(3500, 6500)
        val now = clock.now()
        val finished =
            change(device) {
                device["state.petInTime"] = 0
                device.setIfShown("state.petWeight", weight)
                device.setIfShown("state.lastPet", pet?.name)
                device.setIfShown("state.lastVisit", iso(now))
                device.incr("state.usedTimes", 1.0)
                device.incr("state.totalTime", duration.toDouble())
                visitFinished(device, started, now, duration, weight, random.nextInt(15, 60), healthAlert, device.model.isCamera)
            }
        publish(finished, replaces = listOf(started.id))
        if (device.model.isCamera) {
            later(config.videoDelaySec) {
                if (!alive(device) || timeline.cards[finished.id] !== finished) return@later
                videoArrived(device, finished)
                publish(finished)
            }
        }
        val auto = autoClean ?: (device["settings.autoWork"]?.let(MockDevice::truthy) ?: false)
        if (auto) later(config.busySec) { if (alive(device)) runLitterCycle(device, "5", Reason.AUTO, attachTo = finished) }
    }
    return started.id
}

/** A feeder serves [portions] (or [a1]/[a2] on a Dual-Hopper); one still dispensing ignores it. */
fun World.playFeed(
    device: MockDevice,
    source: FeedSource,
    portions: Int?,
    a1: Int? = null,
    a2: Int? = null,
) {
    if (device.isBusy) return
    val total = if (device.isDualHopper) (a1 ?: 0) + (a2 ?: 0) else portions ?: 1
    change(device) { device.setIfShown("state.feeding", 1) }
    device.busyJob =
        later(config.busySec) {
            if (!alive(device)) return@later
            val card =
                change(device) {
                    device.setIfShown("state.feeding", 0)
                    device.incr("state.feedState.times", 1.0)
                    device.incr("state.feedState.realAmountTotal", total * GRAMS_PER_PORTION)
                    device.setIfShown("state.lastFeed", iso(clock.now()))
                    if (device.isDualHopper) {
                        countHoppers(device, source, a1 ?: 0, a2 ?: 0)
                        refillDispensing(device, a1 ?: 0, a2 ?: 0)
                    }
                    device.number("state.bowl")?.let { device["state.bowl"] = minOf(100.0, it + 15) }
                    feedCard(device, clock.now(), source, portions ?: 1, a1, a2)
                }
            publish(card)
        }
}

/**
 * A Dual-Hopper 2 clears a hopper's "empty" when a feed puts out its portions from it, and only
 * then (petkit-local#167): a hopper that dispenses has food.
 */
private fun refillDispensing(
    device: MockDevice,
    a1: Int,
    a2: Int,
) {
    if (a1 > 0) device.setIfShown("state.food1", 2)
    if (a2 > 0) device.setIfShown("state.food2", 2)
}

private fun countHoppers(
    device: MockDevice,
    source: FeedSource,
    a1: Int,
    a2: Int,
) {
    val manual = source == FeedSource.APP
    device.incr(if (manual) "state.feedState.addAmountTotal1" else "state.feedState.planAmountTotal1", a1.toDouble())
    device.incr(if (manual) "state.feedState.addAmountTotal2" else "state.feedState.planAmountTotal2", a2.toDouble())
    if (!manual) {
        device.incr("state.feedState.planRealAmountTotal1", a1.toDouble())
        device.incr("state.feedState.planRealAmountTotal2", a2.toDouble())
    }
}

/** A pet drinks from a fountain (a W7H recognises it; the others do not report drinks). */
fun World.playDrink(
    device: MockDevice,
    petId: Int?,
    durationSec: Int? = null,
): Card {
    val duration = durationSec ?: random.nextInt(8, 60)
    val card =
        change(device) {
            device.setIfShown("state.lastDrink", iso(clock.now()))
            device.setIfShown("state.lastPetDetect", iso(clock.now()))
            drinkCard(device, clock.now(), duration, petId)
        }
    publish(card)
    return card
}

/** A pet eats at a camera feeder: the card arrives when it leaves the bowl, timed. */
fun World.playEating(
    device: MockDevice,
    petId: Int?,
    durationSec: Int? = null,
): Card {
    val duration = durationSec ?: random.nextInt(30, 180)
    val card =
        change(device) {
            device.setIfShown("state.lastPetDetect", iso(clock.now()))
            eatingCard(device, clock.now(), duration, petId)
        }
    publish(card)
    return card
}

fun World.raiseError(
    device: MockDevice,
    message: String,
): Card {
    val card =
        change(device) {
            device.setIfShown("state.errorMsg", message)
            if (device.isLitter && message.contains("full")) device.setIfShown("state.boxFull", 1)
            errorCard(device, clock.now(), message)
        }
    publish(card)
    return card
}

fun World.clearError(device: MockDevice): Card {
    val card =
        change(device) {
            device.setIfShown("state.errorMsg", null)
            device.setIfShown("state.boxFull", 0)
            errorClearedCard(device, clock.now())
        }
    publish(card)
    return card
}

/** A cycle that only moves state: on for `busySec`, then back. */
internal fun World.pulse(
    device: MockDevice,
    path: String,
    on: Any,
    off: Any,
    after: () -> Unit = {},
) {
    change(device) { device[path] = on }
    device.busyJob?.cancel()
    device.busyJob =
        later(config.busySec) {
            if (!alive(device)) return@later
            change(device) {
                device[path] = off
                after()
            }
        }
}

/** Buttons that run a litter box's mechanism, by the event code their completion reports. */
private val LITTER_CYCLES = mapOf("cleaning_start" to "5", "dump_litter" to "6", "deodorize" to "8", "reset" to "7", "level_litter" to "12")

/** Buttons that only move one state field for `busySec`: `(path, on, off)`. */
private val PULSES =
    mapOf(
        "open_sealed_door" to Triple("state.sealDoorState", 1, 0),
        "fountain_flush" to Triple("state.flushState", 1, 0),
        "fountain_refill" to Triple("state.addWaterState", 1, 0),
        "fountain_reset_circulation_pump" to Triple("state.pumpState", 0, 1),
        "fountain_drain" to Triple("state.waterPumpState", 1, 0),
    )

/** Consumable resets: the field and the value a fresh consumable reads. */
private val RESETS =
    mapOf(
        "reset_n50" to ("state.deodorantLeftDays" to 30),
        "reset_n60" to ("state.sprayLeftDays" to 30),
        "reset_bagbox" to ("state.packageCount" to 0),
        "reset_desiccant" to ("state.desiccantLeftDays" to 30),
        "w5_reset_filter" to ("consumables.filterPercentage" to 100),
        "ctw3_reset_filter" to ("consumables.filterPercent" to 100),
    )

/**
 * What a button does to the fake device. Called after the route checked the action exists for
 * this model and that a destructive one was confirmed. Buttons with nothing a sensor of ours
 * shows (light, power_on, power_off, play_sound) are delivered and change nothing. A restart
 * takes the device off line for a while. A litter box told to ignore its buttons (`deaf`) does
 * nothing: the server passed the command on, and no report ever follows.
 */
fun World.runAction(
    device: MockDevice,
    key: String,
) {
    if (device.mechanism.deaf) return
    LITTER_CYCLES[key]?.let { return runLitterCycle(device, it, Reason.MANUAL) }
    PULSES[key]?.let { (path, on, off) -> return pulse(device, path, on, off) }
    RESETS[key]?.let { (path, value) -> return change(device) { device.setIfShown(path, value) } }
    when (key) {
        "maintenance_start", "maintenance_stop", "pause", "resume", "finish_litter_calibration" -> litterControl(device, key)
        "pack_waste" -> pulse(device, "state.packState", 1, 0) { device.incr("state.packageCount", 1.0) }
        "ptz_left", "ptz_right", "ptz_flip" -> moveCamera(device, key)
        "feed", "feed_hopper_1", "feed_hopper_2", "cancel_manual_feed", "food_replenished" -> feederAction(device, key)
        "fountain_deep_clean" -> deepClean(device)
        "reboot" -> restart(device)
    }
}

/**
 * A restart (Gamso/petkit-local#180): the device drops off line at once, cutting short whatever
 * it was doing, and is back `busySec` later, as a real one is about a minute after the command.
 */
private fun World.restart(device: MockDevice) {
    device.busyJob?.cancel()
    if (device.mechanism.cycle != null) endCycle(device, CycleResult.UNKNOWN)
    setOnline(device, false)
    device.busyJob =
        later(config.busySec) {
            if (alive(device)) setOnline(device, true)
        }
}

private fun World.moveCamera(
    device: MockDevice,
    key: String,
) {
    val position = device.number("state.cameraPosition")?.toInt() ?: 0
    val next =
        when (key) {
            "ptz_left" -> position - 1
            "ptz_right" -> position + 1
            else -> if (position == 0) 180 else 0
        }
    change(device) { device["state.cameraPosition"] = next }
}

private fun World.feederAction(
    device: MockDevice,
    key: String,
) {
    when (key) {
        "feed" -> {
            if (device.isDualHopper) {
                playFeed(device, FeedSource.APP, null, portionsOf(device, 1), portionsOf(device, 2))
            } else {
                playFeed(device, FeedSource.APP, 1)
            }
        }

        "feed_hopper_1" -> {
            playFeed(device, FeedSource.APP, null, portionsOf(device, 1), 0)
        }

        "feed_hopper_2" -> {
            playFeed(device, FeedSource.APP, null, 0, portionsOf(device, 2))
        }

        "cancel_manual_feed" -> {
            if (device.isBusy) {
                device.busyJob?.cancel()
                change(device) { device.setIfShown("state.feeding", 0) }
            }
        }

        // One portion from each empty hopper, which is what clears its flag (petkit-local#215);
        // nothing on a feeder that does not report its hoppers, or when none is empty.
        "food_replenished" -> {
            val empty = listOf("state.food1", "state.food2").map { if (device.number(it)?.toInt() == 0) 1 else 0 }
            if (device.isDualHopper && empty.sum() > 0) {
                playFeed(device, FeedSource.APP, null, empty[0], empty[1])
            }
        }
    }
}

private fun World.deepClean(device: MockDevice) {
    val start = clock.now()
    pulse(device, "state.disinfectState", 3, 0) {
        device["state.lastDeepClean"] = iso(clock.now())
        device["state.lastDeepCleanResult"] = 0
        val card = deepCleanCard(device, start, clock.now(), Reason.MANUAL)
        later(0.0) { if (timeline.cards[card.id] === card) publish(card) }
    }
}

private fun portionsOf(
    device: MockDevice,
    hopper: Int,
): Int = device.number("local.feedAmount$hopper")?.toInt() ?: 1

const val GRAMS_PER_PORTION = 10.0

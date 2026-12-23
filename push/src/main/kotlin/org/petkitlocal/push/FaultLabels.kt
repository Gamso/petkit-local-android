package org.petkitlocal.push

import androidx.annotation.StringRes
import org.petkitlocal.core.domain.model.Device
import org.petkitlocal.core.domain.model.DeviceFamily

/**
 * What a device's own fault flags (`PushMessage.faults`) mean, by model: two models may spell the
 * same fault differently, or use one name for two. The tables are petkit-local's
 * (`events/codes.py` `ERROR_FLAGS`, `events/decode.py` `ERR_TEXT`). A flag whose meaning is not
 * established there has no label, and the alert keeps its general text.
 */
internal object FaultLabels {
    /** YumShare feeders (`FEEDER_CAMERA_ERROR_FLAGS`). */
    private val CAMERA_FEEDER: Map<String, Int> = mapOf(
        "DC" to R.string.push_fault_power,
        "sys" to R.string.push_fault_system,
        "rtc_c" to R.string.push_fault_clock,
        "moto" to R.string.push_fault_motor,
        "blk_f" to R.string.push_fault_outlet_blocked,
        "blk_d" to R.string.push_fault_dispensing_blocked,
        "camera" to R.string.push_fault_camera,
        "serial" to R.string.push_fault_serial,
    )

    /** EverSweet Ultra (`FOUNTAIN_W7H_ERROR_FLAGS`), without the two it does not explain. */
    private val EVERSWEET_ULTRA: Map<String, Int> = mapOf(
        "DC" to R.string.push_fault_power,
        "mcu" to R.string.push_fault_serial,
        "rtc" to R.string.push_fault_clock,
        "cameraL" to R.string.push_fault_camera_offline,
        "cameraE" to R.string.push_fault_camera,
        "taryD" to R.string.push_fault_tray_detection,
        "taryL" to R.string.push_fault_tray_missing,
        "taryF" to R.string.push_fault_tray_full,
        "taryO" to R.string.push_fault_tray_removed,
        "ptcL" to R.string.push_fault_heater_undetected,
        "ptcM" to R.string.push_fault_heater,
        "valveL" to R.string.push_fault_valve_position,
        "valveE" to R.string.push_fault_valve,
        "valveN" to R.string.push_fault_valve_timeout,
        "cycL" to R.string.push_fault_circulation_pump_stalled,
        "cycM" to R.string.push_fault_circulation_pump,
        "repL" to R.string.push_fault_refill_pump_stalled,
        "repM" to R.string.push_fault_refill_pump,
        "tankCU" to R.string.push_fault_clean_tank_missing,
        "tankDU" to R.string.push_fault_waste_tank_missing,
        "tankCL" to R.string.push_fault_clean_tank_low,
        "tankDF" to R.string.push_fault_waste_tank_full,
        "ptcU" to R.string.push_fault_heater_missing,
    )

    /** Litter boxes (`ERR_TEXT`). `full` is no fault: it is the `boxFull` alert. */
    private val LITTER_BOX: Map<String, Int> = mapOf(
        "hallL" to R.string.push_fault_hall_l,
        "hallT" to R.string.push_fault_hall_t,
        "hallB" to R.string.push_fault_hall_b,
    )

    /**
     * A Pura Max (`t4`): what `hallT` and `hallB` were seen to mean on one (issue #157, and
     * core:ui's `OpenPartLabels`). Nobody confirmed them on another box.
     */
    private val PURA_MAX: Map<String, Int> = LITTER_BOX + mapOf(
        "hallT" to R.string.push_fault_side_cover_open,
        "hallB" to R.string.push_fault_waste_bin_out,
    )

    /** The labels of those of [faults] this app can name on [device], each once. */
    @StringRes
    fun of(device: Device, faults: List<String>): List<Int> {
        val labels = when {
            device.type in setOf("d4h", "d4sh") -> CAMERA_FEEDER
            device.type == "w7h" -> EVERSWEET_ULTRA
            device.type == "t4" -> PURA_MAX
            device.family == DeviceFamily.LitterBox -> LITTER_BOX
            else -> emptyMap()
        }
        return faults.mapNotNull(labels::get).distinct()
    }
}

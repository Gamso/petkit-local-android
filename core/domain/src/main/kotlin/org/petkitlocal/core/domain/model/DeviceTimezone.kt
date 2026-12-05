package org.petkitlocal.core.domain.model

import kotlin.math.roundToInt

/** Where a device's [DeviceTimezone.effective] offset comes from. */
enum class TimezoneSource {
    /** A fixed offset chosen by the user. */
    Fixed,

    /** The zone the device reported, daylight saving followed. */
    DeviceZone,

    /** The number the device reported when it signed up. */
    DeviceOffset,

    /** petkit-local's own zone: the device said nothing usable. */
    Server,
}

/**
 * The UTC offset a device keeps its clock in (petkit-local `DeviceTimezone`): every meal and
 * cleaning time runs on it, so a wrong one moves them all by as many hours.
 */
data class DeviceTimezone(
    /** The offset in use, in hours. */
    val effective: Double,
    /** The fixed offset chosen, null when automatic. */
    val fixed: Double?,
    /** The zone the device reported (`Europe/Paris`), null if none. */
    val zone: String?,
    /** Null for a source the server added later. */
    val source: TimezoneSource?,
)

/** The offsets a device may be given: every zone in use lies between, in quarter hours. */
object TimezoneOffsets {
    const val MIN = -12.0
    const val MAX = 14.0
    const val STEP = 0.25

    /** [hours] on the nearest quarter hour, within [MIN]..[MAX]. */
    fun snap(hours: Double): Double = ((hours / STEP).roundToInt() * STEP).coerceIn(MIN, MAX)

    fun isValid(hours: Double): Boolean = hours in MIN..MAX && snap(hours) == hours
}

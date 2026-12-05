package io.github.gamso.petkitlocal.mock.state

import io.github.gamso.petkitlocal.mock.api.ApiException
import io.github.gamso.petkitlocal.mock.api.DeviceTimezoneDto
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.doubleOrNull
import java.time.Instant
import java.time.ZoneId

/** The offsets petkit-local accepts (`ha/timezone_sync.py` `TZ_MIN`, `TZ_MAX`). */
private const val TZ_MIN = -12.0
private const val TZ_MAX = 14.0
private const val SECONDS_PER_HOUR = 3600.0

/**
 * [device]'s clock as `app_api/handlers/clock.py` shows it: the override, else the offset of the
 * zone it reported (daylight saving followed), else the number it reported, else the mock's zone.
 */
fun World.timezone(device: MockDevice): DeviceTimezoneDto {
    val now = Instant.ofEpochMilli((clock.now() * 1000).toLong())
    val fromLocale =
        device.locale
            .takeIf { it.isNotEmpty() }
            ?.let { runCatching { ZoneId.of(it) }.getOrNull() }
            ?.let { it.rules.getOffset(now).totalSeconds / SECONDS_PER_HOUR }
    val override = device.timezoneOverride
    val reported = device.reportedTimezone
    val (effective, source) =
        when {
            override != null -> {
                override to "override"
            }

            fromLocale != null -> {
                fromLocale to "locale"
            }

            reported != null -> {
                reported to "device"
            }

            else -> {
                clock.zone.rules
                    .getOffset(now)
                    .totalSeconds / SECONDS_PER_HOUR to "server"
            }
        }
    return DeviceTimezoneDto(effective, override, reported, device.locale, source)
}

/**
 * `PUT /devices/{id}/timezone`: a number of hours fixes the offset, null goes back to automatic;
 * either way the effective offset goes to the device at once. Answers how it went out.
 *
 * @throws ApiException 400 without `override`, 422 `invalid_timezone` for anything but null or a
 *   number in range.
 */
fun World.setTimezone(
    device: MockDevice,
    body: JsonObject,
): String {
    if ("override" !in body) throw ApiException(400, "bad_request", "send {\"override\": hours or null}")
    when (val raw = body["override"]) {
        null, JsonNull -> {
            device.timezoneOverride = null
        }

        else -> {
            val prim = raw as? JsonPrimitive
            // A boolean or a string is not a number of hours, as petkit-local refuses them.
            val hours = prim?.takeUnless { it.isString || it.booleanOrNull != null }?.doubleOrNull
            if (hours == null || hours < TZ_MIN || hours > TZ_MAX) {
                throw ApiException(422, "invalid_timezone", "override is null or a number of hours from -12 to 14")
            }
            device.timezoneOverride = hours
        }
    }
    return delivered(device)
}

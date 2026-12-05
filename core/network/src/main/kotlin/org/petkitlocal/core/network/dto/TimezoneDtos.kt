package org.petkitlocal.core.network.dto

import kotlinx.serialization.KSerializer
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.builtins.nullable
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.descriptors.SerialDescriptor
import kotlinx.serialization.descriptors.buildClassSerialDescriptor
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder
import kotlinx.serialization.json.JsonDecoder
import kotlinx.serialization.json.JsonEncoder
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/** `DeviceTimezone`: the UTC offset a device keeps its clock in, and where it comes from. */
@Serializable
data class DeviceTimezoneDto(
    /** The offset in use, in hours. */
    @SerialName("effective") val effective: Double,
    /** The fixed offset chosen, or null: automatic. */
    @SerialName("override") val override: Double?,
    /** The offset the device sent at signup. */
    @SerialName("reported") val reported: Double?,
    /** The zone the device reported (`Europe/Paris`); empty if none. */
    @SerialName("locale") val locale: String,
    /** One of [TimezoneSourceValue.KNOWN]. */
    @SerialName("source") val source: String,
)

/** `DeviceTimezone.source`'s values. */
object TimezoneSourceValue {
    const val OVERRIDE = "override"
    const val LOCALE = "locale"
    const val DEVICE = "device"
    const val SERVER = "server"
    val KNOWN = setOf(OVERRIDE, LOCALE, DEVICE, SERVER)
}

/**
 * `PUT /devices/{id}/timezone`'s body: [override] in hours, or null for automatic. Null must be
 * sent, not left out (the server answers 400 without the field), and `explicitNulls = false`
 * would drop it, hence [TimezoneWriteRequestSerializer].
 */
@Serializable(with = TimezoneWriteRequestSerializer::class)
data class TimezoneWriteRequestDto(val override: Double?)

/** Writes `override` always, `null` included; reads it back the same way. */
internal object TimezoneWriteRequestSerializer : KSerializer<TimezoneWriteRequestDto> {
    private const val OVERRIDE = "override"

    override val descriptor: SerialDescriptor = buildClassSerialDescriptor("TimezoneWriteRequestDto") {
        element(OVERRIDE, Double.serializer().nullable.descriptor)
    }

    override fun serialize(encoder: Encoder, value: TimezoneWriteRequestDto) {
        val json = encoder as? JsonEncoder ?: throw SerializationException("JSON only")
        json.encodeJsonElement(buildJsonObject { put(OVERRIDE, JsonPrimitive(value.override)) })
    }

    override fun deserialize(decoder: Decoder): TimezoneWriteRequestDto {
        val json = decoder as? JsonDecoder ?: throw SerializationException("JSON only")
        val element = json.decodeJsonElement().jsonObject[OVERRIDE] ?: throw SerializationException("no $OVERRIDE")
        return TimezoneWriteRequestDto(element.jsonPrimitive.doubleOrNull)
    }
}

/** `TimezoneWriteResult`. */
@Serializable
data class TimezoneWriteResultDto(
    @SerialName("ok") val ok: Boolean,
    /** One of [Delivered.KNOWN]. */
    @SerialName("delivered") val delivered: String,
    @SerialName("timezone") val timezone: DeviceTimezoneDto,
)

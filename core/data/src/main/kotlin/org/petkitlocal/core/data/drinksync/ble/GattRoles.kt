package org.petkitlocal.core.data.drinksync.ble

import java.util.UUID

/** One characteristic of the PetKit service, as discovered: its UUID and its property bits. */
internal data class GattCharacteristicInfo(val uuid: UUID, val properties: Int)

/** Which characteristic the link writes to and which one it listens on. */
internal data class GattRoles(val write: UUID?, val notify: UUID?)

/**
 * Picks the write and notify characteristics of the PetKit service by what each can do.
 *
 * PetKit's app names `aaa1` the one it writes to and `aaa2` the one that notifies, and that is
 * preferred whenever the fountain agrees. A CTW3 (EverSweet Max 2, 2026-11-29) did not: Android
 * refused every write to `aaa1` as not allowed (status 200, no write property) and `aaa2` had no
 * 0x2902 descriptor. So a named characteristic that cannot do its job gives way to the first one
 * in the service that can.
 */
internal object GattRolePicker {
    /** `BluetoothGattCharacteristic.PROPERTY_WRITE_NO_RESPONSE`. */
    const val PROPERTY_WRITE_NO_RESPONSE = 0x04

    /** `BluetoothGattCharacteristic.PROPERTY_WRITE`. */
    const val PROPERTY_WRITE = 0x08

    /** `BluetoothGattCharacteristic.PROPERTY_NOTIFY`. */
    const val PROPERTY_NOTIFY = 0x10

    /** `BluetoothGattCharacteristic.PROPERTY_INDICATE`. */
    const val PROPERTY_INDICATE = 0x20

    private const val WRITABLE = PROPERTY_WRITE or PROPERTY_WRITE_NO_RESPONSE
    private const val NOTIFYING = PROPERTY_NOTIFY or PROPERTY_INDICATE

    fun pick(characteristics: List<GattCharacteristicInfo>, preferredWrite: UUID, preferredNotify: UUID): GattRoles =
        GattRoles(
            write = choose(characteristics, preferredWrite, WRITABLE),
            notify = choose(characteristics, preferredNotify, NOTIFYING),
        )

    private fun choose(characteristics: List<GattCharacteristicInfo>, preferred: UUID, mask: Int): UUID? {
        val able = characteristics.filter { it.properties and mask != 0 }
        return (able.firstOrNull { it.uuid == preferred } ?: able.firstOrNull())?.uuid
    }
}

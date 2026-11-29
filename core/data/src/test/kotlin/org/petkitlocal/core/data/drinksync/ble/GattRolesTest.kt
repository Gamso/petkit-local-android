package org.petkitlocal.core.data.drinksync.ble

import java.util.UUID
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class GattRolesTest {
    private val aaa1 = PetkitGatt.WRITE
    private val aaa2 = PetkitGatt.NOTIFY
    private val write = GattRolePicker.PROPERTY_WRITE
    private val writeNoResponse = GattRolePicker.PROPERTY_WRITE_NO_RESPONSE
    private val notify = GattRolePicker.PROPERTY_NOTIFY

    @Test
    fun `the names PetKit's app uses win when the fountain agrees`() {
        val roles = GattRolePicker.pick(
            listOf(GattCharacteristicInfo(aaa1, write or notify), GattCharacteristicInfo(aaa2, notify or write)),
            aaa1,
            aaa2,
        )

        assertEquals(GattRoles(aaa1, aaa2), roles)
    }

    @Test
    fun `a fountain with the two roles swapped is written and heard on the right ones`() {
        val roles = GattRolePicker.pick(
            listOf(GattCharacteristicInfo(aaa1, notify), GattCharacteristicInfo(aaa2, writeNoResponse)),
            aaa1,
            aaa2,
        )

        assertEquals(GattRoles(aaa2, aaa1), roles)
    }

    @Test
    fun `another characteristic is used when neither named one can do the job`() {
        val other = UUID.fromString("0000aaa3-0000-1000-8000-00805f9b34fb")
        val roles = GattRolePicker.pick(
            listOf(GattCharacteristicInfo(aaa1, 0), GattCharacteristicInfo(other, write or notify)),
            aaa1,
            aaa2,
        )

        assertEquals(GattRoles(other, other), roles)
    }

    @Test
    fun `nothing able leaves the role empty`() {
        val roles = GattRolePicker.pick(listOf(GattCharacteristicInfo(aaa1, 0x02)), aaa1, aaa2)

        assertEquals(GattRoles(null, null), roles)
    }
}

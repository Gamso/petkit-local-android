package org.petkitlocal.core.domain.fountain

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import org.petkitlocal.core.domain.DomainError
import org.petkitlocal.core.domain.devicepage.PageFixtures.device
import org.petkitlocal.core.domain.drinksync.DrinkSyncFailure
import org.petkitlocal.core.domain.drinksync.DrinkSyncStep
import org.petkitlocal.core.domain.model.DeviceConnection
import org.petkitlocal.core.domain.model.DeviceFamily

class FountainLinkTest {
    private val w7h = device(3001, DeviceFamily.Fountain, type = "w7h")
    private val ctw3 = device(3003, DeviceFamily.Fountain, type = "ctw3")
        .copy(connection = DeviceConnection.Ble, parentId = 2001)

    @Test
    fun `a Wi-Fi fountain is reached through the server, an accessory through its relay`() {
        assertEquals(FountainLink.Server, FountainLink.of(w7h, null))
        assertEquals(FountainLink.Relay, FountainLink.of(ctw3, null))
        // An accessory whose parent the server has not named is still relayed.
        assertEquals(FountainLink.Relay, FountainLink.of(ctw3.copy(parentId = null), null))
    }

    @Test
    fun `the phone's Bluetooth only while the sync holds a direct link`() {
        val direct = listOf(DrinkSyncStep.Connected, DrinkSyncStep.Reading(14), DrinkSyncStep.Reading(14, read = 3))
        direct.forEach { assertEquals(FountainLink.PhoneBluetooth, FountainLink.of(ctw3, it), it.toString()) }
        val other = listOf(
            DrinkSyncStep.Searching,
            DrinkSyncStep.Uploading(3),
            DrinkSyncStep.Done(2),
            DrinkSyncStep.Failed(DrinkSyncFailure.Server(DomainError.Network("timeout"))),
        )
        other.forEach { assertEquals(FountainLink.Relay, FountainLink.of(ctw3, it), it.toString()) }
    }
}

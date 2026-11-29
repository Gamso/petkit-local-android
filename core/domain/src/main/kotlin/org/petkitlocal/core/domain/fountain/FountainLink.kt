package org.petkitlocal.core.domain.fountain

import org.petkitlocal.core.domain.drinksync.DrinkSyncStep
import org.petkitlocal.core.domain.model.Device

/**
 * How the phone reaches a fountain right now, as the badge at the top of its page says (issue
 * #122, after PetKit's app, whose badge tells Bluetooth from the cloud). The app talks to
 * petkit-local only, so the server is always on the way but for one case: the drink sync, during
 * which the phone holds a direct Bluetooth link with a CTW3.
 */
enum class FountainLink {
    /** The phone's own Bluetooth: it is connected to the fountain, reading its drinks. */
    PhoneBluetooth,

    /**
     * Through petkit-local and the device relaying the fountain over Bluetooth (an accessory: a
     * W5, a CTW3...): a write reaches it when its parent next talks to it.
     */
    Relay,

    /** Through petkit-local, which the fountain reaches itself over Wi-Fi (a W7H). */
    Server,
    ;

    companion object {
        /** [device]'s link, given where the phone's drink sync with it stands ([sync], null for none). */
        fun of(device: Device, sync: DrinkSyncStep?): FountainLink = when {
            sync?.holdsPhoneLink == true -> PhoneBluetooth
            device.isAccessory -> Relay
            else -> Server
        }
    }
}

/**
 * Whether the phone holds a direct Bluetooth link with the fountain at this step: from connected
 * until every record is read. Uploading goes to the server; searching has no link yet.
 */
val DrinkSyncStep.holdsPhoneLink: Boolean
    get() = this == DrinkSyncStep.Connected || this is DrinkSyncStep.Reading

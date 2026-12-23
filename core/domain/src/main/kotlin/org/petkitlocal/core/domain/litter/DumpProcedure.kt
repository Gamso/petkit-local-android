package org.petkitlocal.core.domain.litter

import org.petkitlocal.core.domain.model.Device

/**
 * How the magnetic litter remover goes on for one model, as its manual says.
 *
 * @property clicks the manual says the remover clicks into place, so the guide asks for the click;
 *   otherwise it only asks that the remover holds.
 */
data class DumpProcedure(val clicks: Boolean)

/**
 * Emptying the drum (Dump Litter) needs hands: the magnetic remover is clipped onto the sifter
 * before the drum turns, and taken off afterwards. No sensor known to petkit-local reports it, so
 * the app can only ask. This table holds the models whose steps were read in PetKit's manual; any
 * other keeps the plain confirmation.
 *
 * Sources (issue #155):
 * - **Pura Max** (`t4`, generation 1): `T4_User Manual_EN.pdf`, 5.1: clip the remover onto the
 *   sifter until it clicks, start from the app, then pinch the raised part and take it off.
 * - **Pura Max 2** (`t4`, generation 2): `T4-2_User Manual_EN_V1.1`, 5.1: the same steps, without
 *   a click mentioned.
 * - **Purobot Max Pro 2** (`t5`): `T5-2_Manual_EN_V1.0`, 5.3 and 7.1: the same steps, until it
 *   clicks, with a new waste bag fitted first; when the bin is full the box stops, and goes on
 *   once the bag is changed.
 *
 * The new bag is asked on every one of them: the litter of a whole drum goes into the same bin.
 */
object DumpProcedures {
    /** The key of the action these steps are for. */
    const val ACTION = "dump_litter"

    private const val PURA_MAX = "t4"
    private const val PUROBOT_MAX_PRO = "t5"

    /** Null for a model whose steps are not verified, and for a box that has no such action. */
    fun of(device: Device): DumpProcedure? = when {
        device.actions.none { it.key == ACTION } -> null

        else -> when (device.type.lowercase()) {
            PURA_MAX -> when (device.generation) {
                // While the server does not know the generation it names the box "Pura Max".
                null, 1 -> DumpProcedure(clicks = true)

                2 -> DumpProcedure(clicks = false)

                else -> null
            }

            PUROBOT_MAX_PRO -> DumpProcedure(clicks = true)

            else -> null
        }
    }
}

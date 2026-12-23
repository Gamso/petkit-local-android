package org.petkitlocal.feature.device.litter.guide

import org.petkitlocal.core.domain.litter.LevelingWatch
import org.petkitlocal.core.domain.litter.MaintenanceStage
import org.petkitlocal.feature.device.litter.LitterFixtures

/** Every screen of the two guides, by name. */
object GuideFixtures {
    private val pura = LitterFixtures.pura
    private val asked = LitterFixtures.asked()

    private fun preparing(step: DumpGuideStep) =
        DumpGuideUiState(LitterFixtures.work(pura), loaded = true, prepared = step)

    val dump: Map<String, DumpGuideUiState> = mapOf(
        "1_bag" to preparing(DumpGuideStep.Bag),
        "2_remover" to preparing(DumpGuideStep.Remover),
        "3_ready" to preparing(DumpGuideStep.Ready),
        "4_asked" to DumpGuideUiState(LitterFixtures.work(pura, asked), loaded = true),
        "4_unconfirmed" to DumpGuideUiState(LitterFixtures.work(pura, LitterFixtures.asked(90)), loaded = true),
        "4_emptying" to DumpGuideUiState(LitterFixtures.work(LitterFixtures.dumping, asked), loaded = true),
        "4_paused" to DumpGuideUiState(LitterFixtures.work(LitterFixtures.paused, asked), loaded = true),
        "4_bin_full" to DumpGuideUiState(LitterFixtures.work(LitterFixtures.binFull, asked), loaded = true),
        "5_take_off" to DumpGuideUiState(LitterFixtures.work(LitterFixtures.emptied, asked), loaded = true),
    )

    val addLitter: Map<String, AddLitterUiState> = mapOf(
        "1_enter" to AddLitterUiState(LitterFixtures.work(pura), loaded = true),
        "2_pour" to AddLitterUiState(LitterFixtures.work(LitterFixtures.inMaintenance), loaded = true),
        "3_exit" to AddLitterUiState(LitterFixtures.work(LitterFixtures.inMaintenance), loaded = true, poured = true),
        "3_leaving" to AddLitterUiState(
            LitterFixtures.work(LitterFixtures.inMaintenance, maintenance = MaintenanceStage.Leaving),
            loaded = true,
            poured = true,
        ),
        "4_level" to AddLitterUiState(LitterFixtures.work(pura), loaded = true, poured = true, left = true),
        "5_done" to AddLitterUiState(
            LitterFixtures.work(pura),
            loaded = true,
            poured = true,
            left = true,
            leveling = LevelingWatch.State.Done,
        ),
    )
}

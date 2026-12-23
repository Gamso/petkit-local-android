package org.petkitlocal.feature.home

import org.petkitlocal.core.domain.DomainError
import org.petkitlocal.core.domain.home.HomeOverview
import org.petkitlocal.core.domain.home.HomeRules
import org.petkitlocal.core.domain.litter.Maintenance
import org.petkitlocal.core.domain.litter.MaintenanceStage
import org.petkitlocal.core.domain.model.DeviceAction
import org.petkitlocal.core.domain.model.DeviceFamily
import org.petkitlocal.core.domain.model.EntityValue
import org.petkitlocal.core.domain.model.LitterCycle
import org.petkitlocal.core.domain.model.LitterMode
import org.petkitlocal.core.testing.Household

/** Home's states, built from the shared household by the real rules. */
object HomeFixtures {
    val overview: HomeOverview =
        HomeRules.overview(Household.devices, Household.pets, Household.todayItems, Household.zone)

    val content = HomeUiState(overview = overview)

    /** Notifications on, but Android 13+ does not let them show: the banner above the alerts. */
    val notificationsBlocked = content.copy(askNotifications = true)

    /** The Pura Max in maintenance for 25 minutes (issue #155). */
    val boxInMaintenance = Household.litterBox.copy(
        cycle = LitterCycle(LitterMode.MAINTENANCE, startedAt = Household.clock.instant().minusSeconds(25 * 60)),
        entities = Household.litterBox.entities.map {
            if (it.key == "device_status") it.copy(value = EntityValue.Number(9.0), display = "maintenance") else it
        },
        actions = listOf(DeviceAction("maintenance_stop", "Exit Maintenance", destructive = false)),
    )

    private fun maintenance(stage: MaintenanceStage) = Maintenance(stage, boxInMaintenance.cycle?.startedAt)

    /** That box alone, at [stage]. */
    fun maintenanceState(stage: MaintenanceStage): HomeUiState = HomeUiState(
        overview = HomeRules.overview(
            listOf(boxInMaintenance),
            emptyList(),
            emptyList(),
            Household.zone,
            mapOf(1002L to maintenance(stage)),
        ),
        today = Household.today,
        zone = Household.zone,
    )

    /** The Pura Max with its waste bin out, beside the dual feeder's own fault (issue #157). */
    val wasteBinOut: HomeUiState = run {
        val box = Household.litterBox.copy(
            entities = Household.litterBox.entities
                .filter { it.key != "waste_bin" }
                .map { if (it.key == "error") it.copy(value = EntityValue.Text("hallB")) else it },
        )
        val devices = listOf(box, Household.dualFeeder)
        HomeUiState(overview = HomeRules.overview(devices, emptyList(), emptyList(), Household.zone))
    }

    val offline = HomeUiState(overview = overview, refreshError = DomainError.Network("timeout"))

    val unreachableEmpty = HomeUiState(
        overview = HomeOverview(emptyList(), emptyList(), emptyList()),
        refreshError = DomainError.Network(),
    )

    val loading = HomeUiState()

    /**
     * The generations of one codename side by side (app issue #81), each under the name and with
     * the photo of the generation the server reports: a Pura Max (none reported), a Pura Max 2,
     * a Pura Max 3 (no photo: its glyph), a YumShare Dual-Hopper and Dual-Hopper 2, and a YumShare
     * Solo 2. Nothing else on the page, so the cards are what the eye compares.
     */
    val generations: HomeUiState = run {
        val puraMax = Household.litterBox
        val dualHopper = Household.dualFeeder
        val devices = listOf(
            puraMax,
            puraMax.copy(id = 1006, modelName = "Pura Max 2", generation = 2),
            puraMax.copy(id = 1007, modelName = "Pura Max 3", generation = 3),
            dualHopper,
            dualHopper.copy(id = 2005, modelName = "YumShare Dual-Hopper 2", generation = 2),
            Household.device(2003, "d4h", "YumShare Solo 2", DeviceFamily.Feeder, generation = 2),
        )
        val overview = HomeRules.overview(devices, emptyList(), emptyList(), Household.zone)
        HomeUiState(overview = overview.copy(alerts = emptyList()))
    }
}

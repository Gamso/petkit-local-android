package org.petkitlocal.feature.device.litter

import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import org.petkitlocal.core.domain.DomainError
import org.petkitlocal.core.domain.litter.LitterBoxPage
import org.petkitlocal.core.domain.litter.LitterRules
import org.petkitlocal.core.domain.litter.LitterWork
import org.petkitlocal.core.domain.litter.Maintenance
import org.petkitlocal.core.domain.litter.MaintenanceRules
import org.petkitlocal.core.domain.litter.MaintenanceStage
import org.petkitlocal.core.domain.model.AccessoryRef
import org.petkitlocal.core.domain.model.CyclePhase
import org.petkitlocal.core.domain.model.CycleResult
import org.petkitlocal.core.domain.model.Device
import org.petkitlocal.core.domain.model.DeviceAction
import org.petkitlocal.core.domain.model.DeviceFamily
import org.petkitlocal.core.domain.model.DeviceTransport
import org.petkitlocal.core.domain.model.Entity
import org.petkitlocal.core.domain.model.EntityComponent
import org.petkitlocal.core.domain.model.EntityValue
import org.petkitlocal.core.domain.model.LitterCycle
import org.petkitlocal.core.domain.model.LitterCycleEnd
import org.petkitlocal.core.domain.model.LitterMode
import org.petkitlocal.core.domain.model.PauseReason
import org.petkitlocal.core.domain.model.TimelineCategory
import org.petkitlocal.core.domain.model.TimelineItem
import org.petkitlocal.core.domain.model.TimelineStep
import org.petkitlocal.core.domain.repository.CommandDelivery
import org.petkitlocal.core.domain.repository.DumpRun
import org.petkitlocal.core.domain.repository.LitterCare
import org.petkitlocal.core.testing.Household
import org.petkitlocal.core.testing.Household.at
import org.petkitlocal.core.testing.Household.binary
import org.petkitlocal.core.testing.Household.item
import org.petkitlocal.core.testing.Household.sensor
import org.petkitlocal.feature.device.common.CommandFeedback
import org.petkitlocal.feature.device.common.CommandResult
import org.petkitlocal.feature.device.common.CommandState
import org.petkitlocal.feature.device.common.CommandSubject

/**
 * Litter boxes as the mock serves them (mock-server/README.md): a Pura Max (T4) and a Purobot
 * Ultra (T6) with the entity and action keys petkit-local defines, and their cards; the Pura Max
 * also with the Pura Air (K3) the mock links to it.
 */
object LitterFixtures {
    // First: the devices below are built from it.
    private val NOW: Instant = Household.clock.instant()

    val actionsT4 = listOf(
        DeviceAction("cleaning_start", "Start Cleaning", false),
        DeviceAction("maintenance_stop", "Exit Maintenance", false),
        DeviceAction("deodorize", "Deodorize", false),
        DeviceAction("pause", "Pause", false),
        DeviceAction("resume", "Resume", false),
        DeviceAction("reset", "Reset", false),
        DeviceAction("level_litter", "Level Litter", false),
        DeviceAction("maintenance_start", "Enter Maintenance", true),
        DeviceAction("dump_litter", "Dump Litter", true),
        DeviceAction("reset_n50", "Reset N50", true),
    )

    val pura = Household.device(
        1002,
        "t4",
        "Pura Max",
        DeviceFamily.LitterBox,
        sensor("device_status", EntityValue.Number(-1.0), display = "idle"),
        sensor("error", EntityValue.None),
        sensor("litter_percent", EntityValue.Number(91.0), unit = "%"),
        sensor("n50_durability", EntityValue.Number(21.0), unit = "days"),
        binary("waste_bin", false, "problem", "Waste Bin Full"),
        binary("waste_bin_present", true, "presence"),
        binary("pet_occupied", false, "occupancy"),
        switch("auto_work", "Auto Clean", true),
        switch("child_lock", "Child Lock", false),
        actions = actionsT4,
    )

    /** The Pura Max emptying its drum: a minute and twelve seconds in, the last one having taken 5 min 37. */
    val dumping = pura.running(LitterMode.DUMPING).let {
        it.copy(cycle = it.cycle?.copy(startedAt = NOW.minusSeconds(72), typicalDuration = Duration.ofSeconds(337)))
    }

    /** The same, stopped by a pet. */
    val paused = dumping.copy(
        cycle = dumping.cycle?.copy(phase = CyclePhase.Paused, pauseReason = PauseReason.PetApproaching),
    )

    /** Just emptied, in 5 min 37. */
    val emptied = pura.copy(
        lastCycle = LitterCycleEnd(
            LitterMode.DUMPING,
            CycleResult.Completed,
            NOW.minusSeconds(337),
            NOW,
            Duration.ofSeconds(337),
        ),
    )

    /** Its bin filled up by the litter it threw away. */
    val binFull = emptied.copy(
        entities = emptied.entities.map {
            if (it.key == "waste_bin") it.copy(value = EntityValue.Bool(true)) else it
        },
    )

    /** In maintenance for 25 minutes. */
    val inMaintenance = pura.running(LitterMode.MAINTENANCE).let {
        it.copy(cycle = it.cycle?.copy(startedAt = NOW.minusSeconds(25 * 60)))
    }

    private fun Device.running(mode: String) = copy(
        cycle = LitterCycle(mode),
        entities = entities.map {
            if (it.key ==
                "device_status"
            ) {
                it.copy(value = EntityValue.Number(1.0), display = mode)
            } else {
                it
            }
        },
    )

    /** What the page and the guides follow of [device], with the phone's memory of an emptying. */
    fun work(device: Device, dump: DumpRun? = null, maintenance: MaintenanceStage? = null): LitterWork = LitterWork.of(
        device,
        LitterCare(dump = dump),
        MaintenanceRules.reported(device)?.let { it.copy(stage = maintenance ?: it.stage) }
            ?: maintenance?.let { Maintenance(it) },
        NOW,
    )

    /** An emptying asked [ago] seconds ago. */
    fun asked(ago: Long = 5) = DumpRun(NOW.minusSeconds(ago))

    /** The page of [work]'s device, with what it is at. */
    fun working(work: LitterWork) = LitterUiState(
        page = page(work.device),
        loaded = true,
        zone = Household.zone,
        today = Household.today,
        work = work,
    )

    /** A T6 in trouble: bin full, spray missing, litter low, its error showing. */
    val ultra = Household.device(
        1004,
        "t6",
        "Purobot Ultra",
        DeviceFamily.LitterBox,
        sensor("device_status", EntityValue.Number(-1.0), display = "idle"),
        sensor("error", EntityValue.Text("bin full")),
        sensor("litter_percent", EntityValue.Number(12.0), unit = "%"),
        sensor("n60_spray_days", EntityValue.Number(17.0), unit = "days"),
        binary("waste_bin", true, "problem"),
        binary("waste_bin_present", true, "presence"),
        binary("deodorizer_present", false, "presence"),
        sensor("package_count", EntityValue.Number(7.0)),
        switch("auto_work", "Auto Clean", true),
        switch("auto_spray", "Auto Deodorizing", false),
        transport = DeviceTransport.Mqtt,
        isCamera = true,
        actions = actionsT4.filter { it.key != "reset_n50" } +
            DeviceAction("reset_n60", "Reset N60", true) +
            DeviceAction("pack_waste", "Pack Waste", false),
    )

    /**
     * The Pura Max holding the household's Pura Air (63 % of N60) in its K3 slot, the Pura Air's
     * light on: with a K3 linked, the server offers the T4's `k3_light` switch (issue #100).
     */
    val puraWithK3 = pura.copy(
        accessories = listOf(AccessoryRef(4001, "k3", DeviceFamily.Purifier)),
        entities = pura.entities + switch("k3_light", "K3 Light", true),
    )

    val puraAir: Device = Household.purifier

    // Lazy: the page reads the day's cards, declared below.
    val withPuraAir by lazy {
        LitterUiState(page = page(puraWithK3, puraAir = puraAir), loaded = true, zone = Household.zone)
    }

    /** The same box as the server names a second generation (app issue #81): a Pura Max 2. */
    val puraMax2 = puraWithK3.copy(modelName = "Pura Max 2", generation = 2)

    val puraMax2WithPuraAir by lazy {
        LitterUiState(page = page(puraMax2, puraAir = puraAir), loaded = true, zone = Household.zone)
    }

    val todayItems: List<TimelineItem> = listOf(
        item(16, 1002, at(9, 45), TimelineCategory.Toileting, pet = 1, duration = 95).copy(
            weightG = 4310,
            steps = listOf(
                step(161, at(9, 45), "Weight check", detail = true),
                step(162, at(9, 46), "Mechanism started", detail = true),
                step(163, at(9, 47), "Auto cleaning completed"),
                step(164, at(9, 48), "Auto deodorizing completed"),
            ),
        ),
        item(14, 1002, at(6, 19), TimelineCategory.Toileting, pet = 2, duration = 186).copy(
            weightG = 6065,
            steps = listOf(
                step(141, at(6, 21), "Auto cleaning completed"),
                step(142, at(6, 22), "Auto deodorizing failed"),
            ),
        ),
        item(13, 1002, at(5, 10), TimelineCategory.Pet).copy(eventKind = "pet", label = "Appeared"),
        item(11, 1002, at(3, 0), TimelineCategory.Cleaning).copy(
            eventKind = "cleaning",
            label = "Periodic cleaning completed",
        ),
        item(10, 1002, at(1, 20), TimelineCategory.Toileting, pet = 2, duration = 60).copy(
            weightG = 6010,
            steps = listOf(step(101, at(1, 22), "Auto cleaning stopped (bin full)")),
        ),
        item(9, 1002, at(0, 40), TimelineCategory.Toileting, duration = 40),
    )

    val yesterdayItems: List<TimelineItem> = listOf(
        item(5, 1002, at(22, 0).minusSeconds(DAY), TimelineCategory.Toileting, pet = 1, duration = 100),
        item(4, 1002, at(12, 0).minusSeconds(DAY), TimelineCategory.Toileting, pet = 2, duration = 140),
    )

    /**
     * The box's visits on the strip's earlier days (issue #126), two to six days ago: 5, 3, none,
     * 7 and 2, so the strip's bars differ and one day is empty.
     */
    val earlierDays: Map<LocalDate, List<TimelineItem>> = listOf(5, 3, 0, 7, 2).withIndex().associate { (i, count) ->
        val days = i + 2L
        Household.today.minusDays(days) to (0 until count).map { visit ->
            item(
                1000 + days * 10 + visit,
                1002,
                Household.at(-days, 2 + visit * 3, 15),
                TimelineCategory.Toileting,
                pet = if (visit % 2 == 0) 1 else 2,
                duration = 60 + visit * 20,
            ).copy(weightG = if (visit % 2 == 0) 4300 else 6050)
        }.reversed()
    }

    /** The household, Mochi with a photo (drawn as a placeholder in screenshots), Tigrou without. */
    val pets = Household.pets.map {
        if (it.id ==
            1L
        ) {
            it.copy(photoUrl = "https://petkit.invalid/app/v1/pets/1/photo")
        } else {
            it
        }
    }

    /** The cached days of the strip, [today] being today's cards. */
    fun days(today: List<TimelineItem> = todayItems): Map<LocalDate, List<TimelineItem>> =
        earlierDays + mapOf(Household.today to today, Household.today.minusDays(1) to yesterdayItems)

    fun page(
        device: Device = pura,
        today: List<TimelineItem> = todayItems,
        puraAir: Device? = null,
        selected: LocalDate = Household.today,
    ): LitterBoxPage = LitterRules.page(device, pets, days(today), Household.today, selected, Household.zone, puraAir)

    val content = LitterUiState(page = page(), loaded = true, zone = Household.zone)

    /** Five days ago picked on the strip: seven visits, their weights averaged, the last three listed. */
    val earlierDay = LitterUiState(
        page = page(selected = Household.today.minusDays(5)),
        loaded = true,
        zone = Household.zone,
    )

    val trouble = LitterUiState(
        page = page(ultra, emptyList()),
        loaded = true,
        zone = Household.zone,
        refreshError = DomainError.Network("timeout"),
        commands = CommandState(
            feedback = CommandFeedback(
                CommandSubject.Action("pack_waste", "Pack Waste"),
                CommandResult.Sent(CommandDelivery.Mqtt),
                id = 1,
            ),
        ),
    )

    /** The side cover open now, and the waste bin out during an earlier cleaning (issue #157). */
    val sideCoverOpen: LitterUiState = run {
        val box = pura.copy(
            entities = pura.entities.map {
                if (it.key == "error") it.copy(value = EntityValue.Text("hallT")) else it
            },
        )
        val cards = listOf(
            item(21, 1002, at(9, 0), TimelineCategory.Fault)
                .copy(deviceType = "t4", eventKind = "error", label = "Error - hall sensor (T)"),
            item(20, 1002, at(8, 0), TimelineCategory.Toileting, duration = 40).copy(
                deviceType = "t4",
                steps = listOf(step(201, at(8, 2), "Auto cleaning terminated - hall sensor (B)")),
            ),
        )
        LitterUiState(page = page(box, cards), loaded = true, zone = Household.zone)
    }

    val loading = LitterUiState(zone = Household.zone)

    val gone = LitterUiState(loaded = true, zone = Household.zone)

    private const val DAY = 86_400L

    private fun step(id: Long, at: Instant, label: String, detail: Boolean = false) =
        TimelineStep(id, at, label, detail)

    private fun switch(key: String, name: String, on: Boolean) =
        Entity(key, name, EntityComponent.Switch, EntityValue.Bool(on), settable = true)
}

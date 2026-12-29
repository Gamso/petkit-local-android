package org.petkitlocal.feature.device.feeder

import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import org.petkitlocal.core.domain.DomainError
import org.petkitlocal.core.domain.feeder.FeederDayRules
import org.petkitlocal.core.domain.feeder.FeederPage
import org.petkitlocal.core.domain.feeder.FeederRules
import org.petkitlocal.core.domain.model.DeferredFeed
import org.petkitlocal.core.domain.model.Device
import org.petkitlocal.core.domain.model.DeviceAction
import org.petkitlocal.core.domain.model.DeviceFamily
import org.petkitlocal.core.domain.model.DeviceTransport
import org.petkitlocal.core.domain.model.Entity
import org.petkitlocal.core.domain.model.EntityComponent
import org.petkitlocal.core.domain.model.EntityValue
import org.petkitlocal.core.domain.model.FeedingGroup
import org.petkitlocal.core.domain.model.FeedingPlan
import org.petkitlocal.core.domain.model.Meal
import org.petkitlocal.core.domain.model.MediaKind
import org.petkitlocal.core.domain.model.Portions
import org.petkitlocal.core.domain.model.TimelineCategory
import org.petkitlocal.core.domain.model.TimelineItem
import org.petkitlocal.core.testing.Household
import org.petkitlocal.core.testing.Household.at
import org.petkitlocal.core.testing.Household.binary
import org.petkitlocal.core.testing.Household.item
import org.petkitlocal.core.testing.Household.sensor
import org.petkitlocal.core.testing.Household.withClips

/**
 * Feeders as the mock serves them (mock-server/README.md): a Fresh Element Solo (D4) and a
 * YumShare Dual-Hopper (D4SH), with their plans, a one-off feed and this morning's meals. The
 * household's clock says 10:00 on a Sunday.
 */
object FeederFixtures {
    /** petkit-local's own text (`ha/entities/buttons.py`), as the mock serves it. */
    const val FOOD_REPLENISHED_DESCRIPTION =
        "Press it after refilling. On a feeder that reports each hopper (a D4SH Dual-Hopper), it DISPENSES " +
            "one portion from each hopper reported empty: that is what makes the feeder see the food again " +
            "and ends its alert. If no hopper is reported empty, nothing is dispensed. On any other feeder " +
            "it only acknowledges the food-low alert."

    /** petkit-local's own text for Restart (`ha/entities/buttons.py`). */
    const val RESTART_DESCRIPTION =
        "Restarts the device. It goes off line for about a minute, and whatever it is doing (a meal, a " +
            "cleaning) is cut short."

    private fun feederActions(vararg extra: String) = listOf(
        DeviceAction("feed", "Feed", false),
        DeviceAction("cancel_manual_feed", "Cancel Manual Feed", false),
        DeviceAction("food_replenished", "Food Replenished", false, description = FOOD_REPLENISHED_DESCRIPTION),
    ) + extra.map { DeviceAction(it, it, false) } + DeviceAction("reset_desiccant", "Reset Desiccant", true)

    val solo: Device = Household.device(
        2001,
        "d4",
        "Fresh Element Solo",
        DeviceFamily.Feeder,
        sensor("error", EntityValue.None),
        sensor("desiccant_days", EntityValue.Number(3.0), unit = "days"),
        sensor("total_dispensed", EntityValue.Number(20.0), unit = "g"),
        binary("food_low", false, "problem"),
        binary("feeding", false, "running"),
        Entity(
            "feeding_schedule_active",
            "Feeding Schedule Active",
            EntityComponent.Switch,
            EntityValue.Bool(true),
            settable = true,
        ),
        Entity("feeding_schedule", "Feeding Schedule", EntityComponent.Text, EntityValue.Text("v1"), settable = true),
        actions = feederActions(),
    )

    val dual: Device = Household.device(
        2004,
        "d4sh",
        "YumShare Dual-Hopper",
        DeviceFamily.Feeder,
        sensor("device_status", EntityValue.Number(-1.0), display = "idle"),
        sensor("error", EntityValue.None),
        sensor("desiccant_days", EntityValue.Number(18.0), unit = "days"),
        sensor("total_dispensed", EntityValue.Number(30.0), unit = "g"),
        sensor("hopper1_level", EntityValue.Number(2.0), display = "Has food"),
        sensor("hopper2_level", EntityValue.Number(0.0), display = "Empty"),
        portions("hopper1_portions", 1),
        portions("hopper2_portions", 1),
        transport = DeviceTransport.Mqtt,
        isCamera = true,
        // An embedded-Linux feeder: the server's Restart comes last (Gamso/petkit-local#180).
        actions = feederActions("play_sound", "feed_hopper_1", "feed_hopper_2") +
            DeviceAction("reboot", "Restart", true, description = RESTART_DESCRIPTION),
    )

    val soloPlan = FeedingPlan(
        2001,
        active = true,
        dualHopper = false,
        groups = listOf(
            FeedingGroup(
                DayOfWeek.entries.toSet(),
                listOf(
                    meal(7, 0, Portions.Single(1)),
                    meal(12, 0, Portions.Single(1)),
                    meal(19, 0, Portions.Single(2)),
                ),
            ),
        ),
    )

    val dualPlan = FeedingPlan(
        2004,
        active = false,
        dualHopper = true,
        groups = listOf(
            FeedingGroup(
                setOf(DayOfWeek.MONDAY, DayOfWeek.TUESDAY, DayOfWeek.WEDNESDAY, DayOfWeek.THURSDAY, DayOfWeek.FRIDAY),
                listOf(meal(7, 30, Portions.Dual(1, 1))),
            ),
            FeedingGroup(
                setOf(DayOfWeek.SATURDAY, DayOfWeek.SUNDAY),
                listOf(meal(8, 0, Portions.Dual(1, 1)), meal(18, 0, Portions.Dual(0, 2))),
            ),
        ),
    )

    val tomorrowFeed = DeferredFeed("d_1", at(12, 30).plusSeconds(DAY), Portions.Single(1))

    /**
     * This morning on both feeders, each meal with what its card says it served: on the Solo the
     * 07:00 meal, then one that put nothing out; on the Dual-Hopper the 08:00 meal (with its clip),
     * Mochi eating just after it, Mochi at the camera, a cat it could not tell eating, a feed from
     * hopper 2 the camera did not record, and Tigrou eating still (no end, so no duration yet).
     */
    val todayItems: List<TimelineItem> = listOf(
        eating(37, at(9, 50), pet = 2, duration = null),
        meal(33, 2004, at(9, 40), "Feeding completed", Portions.Dual(0, 2)),
        eating(36, at(9, 30), pet = null, duration = 40),
        item(32, 2004, at(9, 20), TimelineCategory.Pet, pet = 1).copy(label = "Pet detected")
            .withClips(MediaKind.Highlight),
        meal(34, 2001, at(9, 15), "Feeding failed (nothing dispensed)", Portions.Single(0)),
        eating(35, at(8, 5), pet = 1, duration = 95),
        meal(31, 2004, at(8, 0), "Feeding completed", Portions.Dual(1, 1)).withClips(MediaKind.Highlight),
        meal(30, 2001, at(7, 0).plusSeconds(7), "Feeding completed", Portions.Single(1)),
    )

    /**
     * Yesterday at the Dual-Hopper: Mochi and a cat it could not tell eating, 1:30 on average, and
     * a meal served, which the meals eaten leave out.
     */
    val yesterdayItems: List<TimelineItem> = listOf(
        eating(22, at(-1, 18, 10), pet = null, duration = 100),
        meal(21, 2004, at(-1, 8, 0), "Feeding completed", Portions.Dual(1, 1)),
        eating(20, at(-1, 7, 40), pet = 1, duration = 80),
    )

    fun page(
        device: Device = solo,
        plan: FeedingPlan? = soloPlan,
        deferred: List<DeferredFeed>? = listOf(tomorrowFeed),
        today: List<TimelineItem> = todayItems,
        yesterday: List<TimelineItem> = yesterdayItems,
    ): FeederPage = FeederRules.page(
        device,
        plan,
        deferred,
        today,
        Household.clock.instant(),
        Household.zone,
        Household.pets,
        yesterday,
    )

    private fun state(page: FeederPage) =
        FeederUiState(page = page, loaded = true, zone = Household.zone, today = Household.today)

    val single = state(page())

    /** Paused, a hopper empty, offline banner. */
    val dualPaused = state(page(dual, dualPlan, emptyList())).copy(refreshError = DomainError.Network("timeout"))

    val planUnread = state(page(solo, null, null))

    /** The Dual-Hopper as the server names its second generation (app issue #81). */
    val dualHopper2 = state(
        page(dual.copy(modelName = "YumShare Dual-Hopper 2", generation = 2), dualPlan, emptyList()),
    )

    /** The Dual-Hopper's page with [today] and [yesterday] as its cards: its meals eaten. */
    fun eating(today: List<TimelineItem> = todayItems, yesterday: List<TimelineItem> = yesterdayItems) =
        state(page(dual, dualPlan, emptyList(), today, yesterday))

    /** [items] with the pets' meals eaten, timed or not, and no duration. */
    fun untimed(items: List<TimelineItem>): List<TimelineItem> =
        items.map { if (FeederDayRules.isEating(it)) it.copy(durationSec = null) else it }

    /** The Dual-Hopper's week, in the plan's editor. */
    val week = PlanDraft(dualPlan.groups, dual = true)

    /** Saturday open, a meal added at 12:00. */
    val day: PlanDraft = week
        .apply(PlanEdit.OpenDay(DayOfWeek.SATURDAY))
        .apply(PlanEdit.AddMeal)
        .apply(PlanEdit.MealTime(LocalTime.of(12, 0)))
        .apply(PlanEdit.ConfirmMeal)

    /** Saturday's 18:00 meal open, emptied and OK pressed: it says so. */
    val mealSheet: MealDraft = week
        .apply(PlanEdit.OpenDay(DayOfWeek.SATURDAY))
        .apply(PlanEdit.EditMeal(1))
        .apply(PlanEdit.MealPortions(2, 0))
        .apply(PlanEdit.ConfirmMeal)
        .day!!.meal!!

    /** Saving Saturday, Sunday and Wednesday chosen to take its meals. */
    val applying: PlanDraft = day
        .apply(PlanEdit.SaveDay)
        .apply(PlanEdit.ToggleApply(DayOfWeek.SUNDAY))
        .apply(PlanEdit.ToggleApply(DayOfWeek.WEDNESDAY))

    /** Serving now on the Dual-Hopper: one portion from each hopper. */
    val serveNow = ServeDraft(later = false, Household.today, LocalTime.of(10, 10), Portions.Dual(2, 1))

    /** A feed for later at a time already past, giving nothing, Schedule pressed. */
    val serveLater = ServeDraft(
        later = true,
        date = Household.today,
        time = LocalTime.of(9, 0),
        portions = Portions.Dual(0, 0),
        checked = true,
        problems = setOf(
            org.petkitlocal.core.domain.feeder.FeedProblem.InThePast,
            org.petkitlocal.core.domain.feeder.FeedProblem.NothingServed,
        ),
    )

    val hoppers = FeederRules.manualFeed(dual).hoppers

    val today: LocalDate = Household.today

    private const val DAY = 86_400L

    private fun meal(id: Long, device: Long, at: Instant, label: String, served: Portions?) =
        item(id, device, at, TimelineCategory.Feeding)
            .copy(kind = "feeding", eventKind = "feeding", label = label, served = served)

    /** A pet eating at the Dual-Hopper's camera: "Eating done", or "Eating started" with no end yet. */
    private fun eating(id: Long, at: Instant, pet: Long?, duration: Int?) =
        item(id, 2004, at, TimelineCategory.Feeding, pet = pet, duration = duration).copy(
            kind = "feeding",
            eventKind = "feeding",
            label = if (duration == null) "Eating started" else "Eating done",
        )

    private fun meal(hour: Int, minute: Int, portions: Portions) =
        Meal("n_${hour * 3600 + minute * 60}", LocalTime.of(hour, minute), portions)

    private fun portions(key: String, value: Int) = Entity(
        key,
        key,
        EntityComponent.Number,
        EntityValue.Number(value.toDouble()),
        settable = true,
        min = 0.0,
        max = 10.0,
        step = 1.0,
    )
}

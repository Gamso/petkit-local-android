package org.petkitlocal.core.domain.litter

import java.time.LocalDate
import java.time.ZoneId
import kotlin.math.roundToInt
import org.petkitlocal.core.domain.activity.ActivityRules
import org.petkitlocal.core.domain.device.ActionSwitches
import org.petkitlocal.core.domain.devicepage.DayCount
import org.petkitlocal.core.domain.devicepage.DayStripRules
import org.petkitlocal.core.domain.devicepage.HotspotRules
import org.petkitlocal.core.domain.devicepage.LitterParts
import org.petkitlocal.core.domain.home.HomeRules
import org.petkitlocal.core.domain.model.Device
import org.petkitlocal.core.domain.model.EntityComponent
import org.petkitlocal.core.domain.model.Pet
import org.petkitlocal.core.domain.model.TimelineCategory
import org.petkitlocal.core.domain.model.TimelineItem
import org.petkitlocal.core.domain.model.asBoolean

/**
 * The rules of the litter box page. Like Home's, they read entities by stable key and the
 * timeline by category, never by model.
 */
object LitterRules {
    /** The switches shown as mode chips, in this order, when the device has them. */
    val MODE_KEYS = listOf("auto_work", "auto_spray")

    private const val MINUTES_PER_HOUR = 60
    private const val MINUTES_PER_DAY = 24 * MINUTES_PER_HOUR

    /** How many of the selected day's cards the day card lists; History has the rest. */
    const val LATEST = 3

    /**
     * @param days the cards of each local day of the strip ending on [today] (any device; a day
     *   not cached yet is missing or empty), which gives today, yesterday and the [selected] day.
     * @param zone the phone's time zone, which places a visit on the chart.
     * @param puraAir the Pura Air paired with [device], if known (see [LitterParts]).
     */
    @Suppress("LongParameterList") // The page's sources, the days it shows, the zone and the paired Pura Air.
    fun page(
        device: Device,
        pets: List<Pet>,
        days: Map<LocalDate, List<TimelineItem>>,
        today: LocalDate,
        selected: LocalDate,
        zone: ZoneId,
        puraAir: Device? = null,
    ): LitterBoxPage {
        val mine = { date: LocalDate -> days[date].orEmpty().filter { it.deviceId == device.id } }
        val shown = DayStripRules.selected(today, selected)
        return LitterBoxPage(
            device = device,
            status = HomeRules.status(device),
            modes = modes(device),
            hotspots = HotspotRules.litterBox(device, puraAir),
            actions = ActionSwitches.of(device, LitterParts.actions(device, puraAir)),
            today = visitStats(mine(today)),
            yesterday = visitStats(mine(today.minusDays(1))),
            week = DayStripRules.days(today).map { DayCount(it, visitStats(mine(it)).visits) },
            day = day(shown, mine(shown), pets, zone),
            pets = pets,
            puraAir = puraAir,
        )
    }

    /** The day card's [date], from one box's cards of that day ([items], newest first). */
    fun day(date: LocalDate, items: List<TimelineItem>, pets: List<Pet>, zone: ZoneId): LitterDay {
        val weights = items.filter { it.isToiletVisit }.mapNotNull { it.weightG }
        return LitterDay(
            date = date,
            stats = visitStats(items),
            averageWeightG = weights.takeIf { it.isNotEmpty() }?.average()?.roundToInt(),
            visits = visits(items, zone),
            latest = ActivityRules.entries(items.take(LATEST), pets),
        )
    }

    fun modes(device: Device): List<DeviceMode> = MODE_KEYS.mapNotNull { key ->
        val entity = device.entity(key)?.takeIf { it.component == EntityComponent.Switch } ?: return@mapNotNull null
        DeviceMode(key, entity.name, on = entity.value.asBoolean == true)
    }

    /** Toilet visits among [items] (one box's cards of one day), and their average duration. */
    fun visitStats(items: List<TimelineItem>): VisitStats {
        val visits = items.filter { it.isToiletVisit }
        val durations = visits.mapNotNull { it.durationSec }
        return VisitStats(visits.size, durations.takeIf { it.isNotEmpty() }?.average()?.roundToInt())
    }

    fun visits(items: List<TimelineItem>, zone: ZoneId): List<Visit> = items
        .filter { it.isToiletVisit }
        .mapNotNull { item ->
            val local = (item.shownAt ?: return@mapNotNull null).atZone(zone).toLocalTime()
            Visit(
                itemId = item.id,
                minuteOfDay = (local.hour * MINUTES_PER_HOUR + local.minute).coerceIn(0, MINUTES_PER_DAY - 1),
                durationSec = item.durationSec,
                petId = item.pet?.id,
            )
        }
        .sortedBy { it.minuteOfDay }

    private val TimelineItem.isToiletVisit: Boolean get() = TimelineCategory.Toileting in categories
}

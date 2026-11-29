package org.petkitlocal.core.domain.devicepage

import java.time.LocalDate
import javax.inject.Inject
import org.petkitlocal.core.domain.Outcome
import org.petkitlocal.core.domain.repository.TimelineRepository

/** One day of a device page's day strip: its date, and how many visits (or drinks, meals) it counted. */
data class DayCount(val date: LocalDate, val count: Int)

/**
 * The day strip of a device page's day card (issue #126): the last [DAYS] local days, oldest
 * first and ending today, one of them selected. The server has no range endpoint, so each day is
 * the timeline cache of that day ([TimelineRepository.observeDay]), read as History reads it.
 */
object DayStripRules {
    const val DAYS = 7

    /** The days of the strip ending on [today], oldest first. */
    fun days(today: LocalDate): List<LocalDate> = (DAYS - 1 downTo 0).map { today.minusDays(it.toLong()) }

    /** [selected] when the strip ending on [today] shows it, else today: a day that slid out of it at midnight. */
    fun selected(today: LocalDate, selected: LocalDate?): LocalDate = selected?.takeIf { it in days(today) } ?: today

    /**
     * The days of the strip a page's own refresh does not read ([RefreshDevicePageUseCase] reads
     * today and yesterday), newest first, so the nearest fill first.
     */
    fun earlierDays(today: LocalDate): List<LocalDate> = days(today).dropLast(2).reversed()
}

/**
 * Reads the days of the strip that a page's refresh does not ([DayStripRules.earlierDays]) into
 * the cache, one after the other, after the page has drawn: a request per day, since the server
 * has no range endpoint. Its failure is the page refresh's to tell; it reports the first one.
 */
class RefreshEarlierDaysUseCase @Inject constructor(private val timeline: TimelineRepository) {
    suspend operator fun invoke(today: LocalDate): Outcome<Unit> =
        DayStripRules.earlierDays(today).map { timeline.refreshDay(it) }.firstOrNull { it is Outcome.Failure }
            ?: Outcome.Success(Unit)
}

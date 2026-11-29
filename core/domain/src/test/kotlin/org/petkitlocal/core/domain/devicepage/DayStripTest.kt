package org.petkitlocal.core.domain.devicepage

import java.time.LocalDate
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import org.petkitlocal.core.domain.DayOnlyTimeline
import org.petkitlocal.core.domain.DomainError
import org.petkitlocal.core.domain.Outcome
import org.petkitlocal.core.domain.devicepage.PageFixtures.today
import org.petkitlocal.core.domain.model.TimelineItem

class DayStripTest {
    @Test
    fun `the strip is the last seven days, oldest first, ending today`() {
        assertEquals(
            (9..15).map { LocalDate.of(2026, 11, it) },
            DayStripRules.days(today),
        )
        // Across a month's end.
        assertEquals(LocalDate.of(2026, 11, 26), DayStripRules.days(LocalDate.of(2026, 12, 2)).first())
    }

    @Test
    fun `a picked day stays picked while the strip shows it, else today`() {
        assertEquals(today, DayStripRules.selected(today, null))
        assertEquals(today.minusDays(6), DayStripRules.selected(today, today.minusDays(6)))
        // Slid out of the strip at midnight, or not a day of it at all.
        assertEquals(today, DayStripRules.selected(today, today.minusDays(7)))
        assertEquals(today, DayStripRules.selected(today, today.plusDays(1)))
    }

    @Test
    fun `the earlier days are those the page's refresh does not read, nearest first`() {
        assertEquals((2L..6L).map { today.minusDays(it) }, DayStripRules.earlierDays(today))
    }

    @Test
    fun `refreshing the earlier days reads each one, and reports the first failure`() = runTest {
        val timeline = Timeline(failing = setOf(today.minusDays(4), today.minusDays(5)))

        val result = RefreshEarlierDaysUseCase(timeline)(today)

        assertEquals((2L..6L).map { today.minusDays(it) }, timeline.refreshed)
        assertEquals(Outcome.Failure(DomainError.Network(today.minusDays(4).toString())), result)
        assertEquals(Outcome.Success(Unit), RefreshEarlierDaysUseCase(Timeline(emptySet()))(today))
    }

    private class Timeline(private val failing: Set<LocalDate>) : DayOnlyTimeline() {
        val refreshed = mutableListOf<LocalDate>()

        override fun observeDay(day: LocalDate): Flow<List<TimelineItem>> = flowOf(emptyList())

        override suspend fun refreshDay(day: LocalDate): Outcome<Unit> {
            refreshed += day
            return if (day in failing) Outcome.Failure(DomainError.Network(day.toString())) else Outcome.Success(Unit)
        }
    }
}

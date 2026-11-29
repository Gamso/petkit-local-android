package org.petkitlocal.feature.device.litter

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.stringResource
import java.time.LocalDate
import java.time.ZoneId
import org.petkitlocal.core.domain.litter.LitterBoxPage
import org.petkitlocal.core.ui.formatWeightKg
import org.petkitlocal.feature.device.R
import org.petkitlocal.feature.device.common.DayCard
import org.petkitlocal.feature.device.common.DayChart
import org.petkitlocal.feature.device.common.DayDot
import org.petkitlocal.feature.device.common.DayFigure

/**
 * The litter box's day card (issue #126): the last seven days' visits, and the picked day's count,
 * average weight, 24-hour chart (docs/DESIGN.md, DayStemChart: one stem per visit, from the axis
 * at its time up to its duration, in its pet's colour, with a single-select pet filter) and last
 * cards. TalkBack reads the chart's count; the rows under it say the visits in words.
 */
@Composable
@Suppress("LongParameterList") // The page, its zone, the pet filter, the day and their callbacks.
internal fun LitterDayCard(
    page: LitterBoxPage,
    zone: ZoneId,
    petFilter: Long?,
    onPetFilter: (Long?) -> Unit,
    onSelectDay: (LocalDate) -> Unit,
    onOpenHistory: (LocalDate) -> Unit,
    modifier: Modifier = Modifier,
) {
    val day = page.day
    val locale = LocalConfiguration.current.locales[0]
    val weight = day.averageWeightG?.let { formatWeightKg(it.toDouble(), locale) }
    val today = page.week.lastOrNull()?.date == day.date
    DayCard(
        week = page.week,
        selected = day.date,
        onSelectDay = onSelectDay,
        countWords = R.plurals.litter_day_visits,
        latest = day.latest,
        zone = zone,
        onOpenHistory = { onOpenHistory(day.date) },
        modifier = modifier,
        figures = listOfNotNull(
            weight?.let {
                DayFigure(
                    stringResource(R.string.litter_day_average_weight, it),
                    stringResource(R.string.litter_day_average_weight_spoken, it),
                )
            },
        ),
    ) {
        DayChart(
            title = null,
            emptyText = stringResource(if (today) R.string.litter_chart_empty else R.string.litter_chart_empty_day),
            description = R.plurals.litter_chart_description,
            dots = day.visits.map { DayDot(it.minuteOfDay, it.durationSec, it.petId) },
            pets = page.chartPets,
            colorIndexOf = page::colorIndexOf,
            petFilter = petFilter,
            onPetFilter = onPetFilter,
            chartTag = LitterTestTags.CHART,
        )
    }
}

/** Test tags of the litter box page. */
object LitterTestTags {
    const val CHART = "litter:chart"
}

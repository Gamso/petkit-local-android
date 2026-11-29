package org.petkitlocal.feature.device.common

import androidx.annotation.PluralsRes
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle
import java.util.Locale
import org.petkitlocal.core.designsystem.component.PkButton
import org.petkitlocal.core.designsystem.component.PkButtonStyle
import org.petkitlocal.core.designsystem.component.PkCard
import org.petkitlocal.core.designsystem.icon.PkIcons
import org.petkitlocal.core.designsystem.theme.PkTheme
import org.petkitlocal.core.domain.activity.ActivityEntry
import org.petkitlocal.core.domain.devicepage.DayCount
import org.petkitlocal.core.ui.rememberTimeColumnWidth
import org.petkitlocal.feature.device.R

/** Test tags of the day card. */
object DayCardTestTags {
    const val CARD = "device:day-card"
    const val SUMMARY = "device:day-card:summary"
    const val HISTORY = "device:day-card:history"

    fun day(date: LocalDate): String = "device:day-card:day:$date"
}

/** A figure of the day card's summary line after the count: as shown, and as TalkBack reads it. */
internal data class DayFigure(val text: String, val spoken: String = text)

/**
 * A device page's day card (issue #126): on top, the strip of the last seven days, each with its
 * weekday, its date and a bar as long as its count is against the strip's busiest day, the
 * selected one on the accent container; then the selected day's summary line (its date, its count
 * worded by [countWords], and the page's [figures]), its [chart], its last cards ([latest], newest
 * first) and the way to History on that day. TalkBack reads each day as one tab: "Thursday 28
 * November, 6 visits".
 *
 * It holds nothing of one family: the litter box wires it today, a fountain or a feeder may later.
 */
@Composable
internal fun DayCard(
    week: List<DayCount>,
    selected: LocalDate,
    onSelectDay: (LocalDate) -> Unit,
    @PluralsRes countWords: Int,
    latest: List<ActivityEntry>,
    zone: ZoneId,
    onOpenHistory: () -> Unit,
    modifier: Modifier = Modifier,
    figures: List<DayFigure> = emptyList(),
    chart: @Composable () -> Unit,
) {
    val locale = LocalConfiguration.current.locales[0]
    val today = week.lastOrNull()?.date
    PkCard(modifier.fillMaxWidth().testTag(DayCardTestTags.CARD)) {
        DayStrip(week, selected, countWords, locale, onSelectDay)
        DaySummary(
            date = selected,
            today = selected == today,
            count = pluralStringResource(countWords, week.countOn(selected), week.countOn(selected)),
            figures = figures,
            locale = locale,
            modifier = Modifier.padding(top = PkTheme.spacing.m),
        )
        Box(Modifier.padding(top = PkTheme.spacing.s)) { chart() }
        val timeWidth = rememberTimeColumnWidth(locale)
        latest.forEach { entry -> ActivityRow(entry, zone, locale, timeWidth) }
        PkButton(
            stringResource(R.string.device_see_history),
            onClick = onOpenHistory,
            style = PkButtonStyle.Text,
            icon = PkIcons.History,
            modifier = Modifier.padding(top = PkTheme.spacing.xs).testTag(DayCardTestTags.HISTORY),
        )
    }
}

private fun List<DayCount>.countOn(date: LocalDate): Int = firstOrNull { it.date == date }?.count ?: 0

/** The seven days, sharing the card's width so the strip fits a narrow phone at any font size. */
@Composable
private fun DayStrip(
    week: List<DayCount>,
    selected: LocalDate,
    @PluralsRes countWords: Int,
    locale: Locale,
    onSelectDay: (LocalDate) -> Unit,
) {
    val busiest = week.maxOfOrNull { it.count }?.takeIf { it > 0 } ?: 1
    val today = week.lastOrNull()?.date
    Row(
        horizontalArrangement = Arrangement.spacedBy(2.dp),
        modifier = Modifier.fillMaxWidth().selectableGroup(),
    ) {
        week.forEach { day ->
            DayCell(
                day = day,
                share = day.count.toFloat() / busiest,
                selected = day.date == selected,
                spoken = spokenDay(day, day.date == today, countWords, locale),
                locale = locale,
                onClick = { onSelectDay(day.date) },
                modifier = Modifier.weight(1f),
            )
        }
    }
}

@Composable
@Suppress("LongParameterList") // The day, how it is drawn and read, and its click.
private fun DayCell(
    day: DayCount,
    share: Float,
    selected: Boolean,
    spoken: String,
    locale: Locale,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = PkTheme.colors
    val content = if (selected) colors.onAccentContainer else colors.onSurface
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = modifier
            .clip(PkTheme.shapes.tile)
            .selectable(selected = selected, onClick = onClick, role = Role.Tab)
            .background(if (selected) colors.accentContainer else Color.Transparent)
            .padding(horizontal = BAR_INSET, vertical = PkTheme.spacing.xs)
            .semantics(mergeDescendants = true) { contentDescription = spoken }
            .testTag(DayCardTestTags.day(day.date)),
    ) {
        Text(
            day.date.dayOfWeek.getDisplayName(TextStyle.NARROW, locale),
            style = PkTheme.typography.labelMedium,
            color = if (selected) colors.onAccentContainer else colors.onSurfaceMuted,
        )
        Text(day.date.dayOfMonth.toString(), style = PkTheme.typography.titleMedium, color = content)
        // The count as a bar on a track: a day with one visit still shows one.
        Box(
            Modifier
                .padding(top = PkTheme.spacing.xxs)
                .fillMaxWidth()
                .height(BAR_HEIGHT)
                .clip(CircleShape)
                .background(colors.outline),
        ) {
            if (day.count > 0) {
                Box(
                    Modifier
                        .fillMaxWidth(share.coerceIn(MIN_SHARE, 1f))
                        .height(BAR_HEIGHT)
                        .clip(CircleShape)
                        .background(if (selected) colors.onAccentContainer else colors.accent),
                )
            }
        }
    }
}

/** What TalkBack reads for a day: "Thursday 28 November, 6 visits", "Today, Sunday 15 November, 4 visits". */
@Composable
private fun spokenDay(day: DayCount, today: Boolean, @PluralsRes countWords: Int, locale: Locale): String {
    val date = formatPattern(day.date, stringResource(R.string.day_card_spoken_date_pattern), locale)
    val count = pluralStringResource(countWords, day.count, day.count)
    val named = if (today) stringResource(R.string.day_card_spoken_today, date) else date
    return "$named, $count"
}

/**
 * The selected day in one line, the card's heading: "Today · 4 visits · avg. 5.6 kg", "Thu 12 Nov ·
 * 6 visits". TalkBack reads the figures in words.
 */
@Composable
private fun DaySummary(
    date: LocalDate,
    today: Boolean,
    count: String,
    figures: List<DayFigure>,
    locale: Locale,
    modifier: Modifier = Modifier,
) {
    val shown = if (today) {
        stringResource(R.string.day_card_today)
    } else {
        formatPattern(date, stringResource(R.string.day_card_date_pattern), locale)
    }
    val spokenDate = formatPattern(date, stringResource(R.string.day_card_spoken_date_pattern), locale)
    val spoken = listOf(if (today) stringResource(R.string.day_card_spoken_today, spokenDate) else spokenDate, count) +
        figures.map { it.spoken }
    // Each part stays on one line: the line breaks between them, never inside "avg. 5.0 kg".
    Text(
        (listOf(shown, count) + figures.map { it.text }).joinToString(SEPARATOR) { it.replace(' ', NO_BREAK) },
        style = PkTheme.typography.titleMedium,
        color = PkTheme.colors.onSurface,
        modifier = modifier
            .semantics {
                heading()
                contentDescription = spoken.joinToString(", ")
            }
            .testTag(DayCardTestTags.SUMMARY),
    )
}

/** [date] in a pattern of the resources, its first letter capitalised: "Thu 12 Nov", "Jeu. 12 nov.". */
private fun formatPattern(date: LocalDate, pattern: String, locale: Locale): String =
    DateTimeFormatter.ofPattern(pattern, locale).format(date).replaceFirstChar { it.titlecase(locale) }

private const val SEPARATOR = " · "
private const val NO_BREAK = ' '
private const val MIN_SHARE = 0.15f
private val BAR_HEIGHT = 4.dp
private val BAR_INSET = 6.dp

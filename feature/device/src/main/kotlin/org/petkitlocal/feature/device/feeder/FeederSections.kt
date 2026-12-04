package org.petkitlocal.feature.device.feeder

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.unit.dp
import java.text.NumberFormat
import java.time.DayOfWeek
import org.petkitlocal.core.designsystem.component.PkButton
import org.petkitlocal.core.designsystem.component.PkButtonStyle
import org.petkitlocal.core.designsystem.component.PkCard
import org.petkitlocal.core.designsystem.icon.PkIcons
import org.petkitlocal.core.designsystem.theme.PkTheme
import org.petkitlocal.core.domain.feeder.FeederDayFilter
import org.petkitlocal.core.domain.feeder.FeederPage
import org.petkitlocal.core.domain.feeder.MealState
import org.petkitlocal.core.domain.model.Meal
import org.petkitlocal.feature.device.R
import org.petkitlocal.feature.device.litter.CardTitle

/**
 * The next meal, what was served today, and the two ways to serve one (SPEC.md §5.6, issue #128):
 * Serve and Later, which open the serve sheet, where the portions are chosen. Below them, only
 * when there are some, the one-off feeds still to come, each with its cancel button.
 */
@Composable
internal fun NextMealCard(
    state: FeederUiState,
    page: FeederPage,
    callbacks: FeederCallbacks,
    modifier: Modifier = Modifier,
) {
    val colors = PkTheme.colors
    PkCard(modifier.fillMaxWidth()) {
        val next = page.nextMeal
        CardTitle(stringResource(if (next?.oneOff == true) R.string.feeder_next_one_off else R.string.feeder_next_meal))
        if (next != null) {
            Text(
                whenText(next.at, state.today, state.zone),
                style = PkTheme.typography.headlineSmall,
                modifier = Modifier.padding(top = PkTheme.spacing.xxs),
            )
            Text(portionsText(next.portions), style = PkTheme.typography.bodyMedium, color = colors.onSurfaceMuted)
        } else {
            Text(
                stringResource(R.string.feeder_no_next_meal),
                style = PkTheme.typography.bodyLarge,
                modifier = Modifier.padding(top = PkTheme.spacing.xxs),
            )
        }
        if (page.plan?.active == false) {
            Text(
                stringResource(R.string.feeder_plan_paused_note),
                style = PkTheme.typography.bodyMedium,
                color = colors.warning,
                modifier = Modifier.padding(top = PkTheme.spacing.xxs),
            )
        }
        ServedToday(page)
        HorizontalDivider(color = colors.outline, modifier = Modifier.padding(vertical = PkTheme.spacing.s))
        ServeButtons(state, callbacks)
        PendingFeeds(state, page, callbacks)
    }
}

/** The one-off feeds still to come, soonest first; nothing at all when there are none. */
@Composable
private fun PendingFeeds(state: FeederUiState, page: FeederPage, callbacks: FeederCallbacks) {
    val feeds = page.deferredFeeds.orEmpty()
    if (feeds.isEmpty()) return
    HorizontalDivider(color = PkTheme.colors.outline, modifier = Modifier.padding(top = PkTheme.spacing.s))
    Text(
        stringResource(R.string.feeder_pending_feeds),
        style = PkTheme.typography.labelLarge,
        color = PkTheme.colors.onSurfaceMuted,
        modifier = Modifier.padding(top = PkTheme.spacing.s),
    )
    feeds.forEach { feed ->
        val time = feed.fireAt?.let { whenText(it, state.today, state.zone) } ?: "–"
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.fillMaxWidth().testTag(FeederTestTags.oneOff(feed.id)),
        ) {
            Text(time, style = PkTheme.typography.titleMedium, modifier = Modifier.padding(end = PkTheme.spacing.s))
            PortionPills(feed.portions, Modifier.weight(1f))
            CancelButton(stringResource(R.string.feeder_cancel_feed, time)) { callbacks.onCancelFeed(feed.id) }
        }
    }
}

@Composable
private fun ServedToday(page: FeederPage) {
    val locale = locale()
    val meals = pluralStringResource(R.plurals.feeder_meals_today, page.mealsToday, page.mealsToday)
    val dispensed = page.dispensed?.let {
        "${NumberFormat.getNumberInstance(locale).format(it.value)} ${it.unit.orEmpty()}".trim()
    }
    Text(
        stringResource(R.string.feeder_served_today, listOfNotNull(dispensed, meals).joinToString(" · ")),
        style = PkTheme.typography.labelLarge,
        color = PkTheme.colors.onSurfaceMuted,
        modifier = Modifier.padding(top = PkTheme.spacing.xs),
    )
}

@Composable
private fun ServeButtons(state: FeederUiState, callbacks: FeederCallbacks) {
    Row(horizontalArrangement = Arrangement.spacedBy(PkTheme.spacing.xs), modifier = Modifier.fillMaxWidth()) {
        PkButton(
            stringResource(R.string.feeder_serve),
            onClick = { callbacks.onServe(false) },
            icon = PkIcons.Feed,
            enabled = !state.sending(FeederViewModel.FEED_KEY),
            modifier = Modifier.weight(1f).testTag(FeederTestTags.FEED_NOW),
        )
        PkButton(
            stringResource(R.string.feeder_serve_later),
            onClick = { callbacks.onServe(true) },
            style = PkButtonStyle.Secondary,
            icon = PkIcons.Clock,
            modifier = Modifier.weight(1f).testTag(FeederTestTags.FEED_LATER),
        )
    }
}

/**
 * Today's meals with their state and the way to the weekly plan, under a header that says whether
 * the plan is active or paused and unfolds them (the pause itself is in the weekly plan). The
 * card opens folded, keeping today's summary, and stays as it was left while the app runs.
 */
@Composable
internal fun PlanCard(
    state: FeederUiState,
    page: FeederPage,
    callbacks: FeederCallbacks,
    modifier: Modifier = Modifier,
) {
    val plan = page.plan
    var open by rememberSaveable { mutableStateOf(false) }
    PkCard(modifier.fillMaxWidth()) {
        PlanHeader(plan?.active, open) { open = !open }
        when {
            plan == null && state.refreshing -> Muted(stringResource(R.string.feeder_plan_loading))

            plan == null -> {
                Muted(stringResource(R.string.feeder_plan_failed))
                PkButton(
                    stringResource(R.string.feeder_retry),
                    onClick = callbacks.onRefresh,
                    style = PkButtonStyle.Text,
                )
            }

            page.today.isEmpty() -> Muted(stringResource(R.string.feeder_no_meal_today))

            else -> {
                Text(
                    stringResource(R.string.feeder_plan_today_summary, daySummary(page.today.map { it.meal })),
                    style = PkTheme.typography.labelLarge,
                    color = PkTheme.colors.onSurfaceMuted,
                    modifier = Modifier.padding(top = PkTheme.spacing.xs),
                )
                if (open) page.today.forEach { planned -> MealRow(planned.meal, planned.state) }
            }
        }
        if (open) {
            PkButton(
                stringResource(R.string.feeder_edit_plan),
                onClick = callbacks.onEditPlan,
                style = PkButtonStyle.Secondary,
                icon = PkIcons.Calendar,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = PkTheme.spacing.s)
                    .testTag(FeederTestTags.EDIT_PLAN),
            )
        }
    }
}

/** The plan card's title, "Active" or "Paused" in words, and the chevron that folds the card. */
@Composable
private fun PlanHeader(active: Boolean?, open: Boolean, onToggle: () -> Unit) {
    val colors = PkTheme.colors
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .clip(PkTheme.shapes.chip)
            .clickable(
                onClickLabel = stringResource(if (open) R.string.feeder_plan_fold else R.string.feeder_plan_unfold),
                role = Role.Button,
                onClick = onToggle,
            )
            .testTag(FeederTestTags.PLAN_TOGGLE),
    ) {
        CardTitle(stringResource(R.string.feeder_plan), Modifier.weight(1f))
        if (active != null) {
            Text(
                stringResource(if (active) R.string.feeder_plan_active else R.string.feeder_plan_paused),
                style = PkTheme.typography.labelLarge,
                color = if (active) colors.accent else colors.warning,
            )
        }
        Icon(
            if (open) PkIcons.ExpandLess else PkIcons.ExpandMore,
            contentDescription = null,
            tint = colors.onSurfaceMuted,
            modifier = Modifier.padding(start = PkTheme.spacing.xs).size(PkTheme.spacing.minTouchTarget / 2),
        )
    }
}

@Composable
private fun MealRow(meal: Meal, state: MealState) {
    val colors = PkTheme.colors
    val time = clockText(meal.time, locale())
    val spoken = "$time, ${portionsText(meal.portions)}, ${mealStateText(state)}"
    val (container, content) = when (state) {
        MealState.Served -> colors.accentContainer to colors.onAccentContainer
        MealState.Skipped, MealState.Paused -> colors.warningContainer to colors.onWarningContainer
        MealState.Upcoming -> colors.surfaceMuted to colors.onSurface
    }
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = PkTheme.spacing.xs)
            .clearAndSetSemantics { contentDescription = spoken },
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
            Text(time, style = PkTheme.typography.titleMedium, modifier = Modifier.padding(end = PkTheme.spacing.s))
            PortionPills(meal.portions)
        }
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .clip(PkTheme.shapes.chip)
                .background(container)
                .padding(horizontal = PkTheme.spacing.s, vertical = PkTheme.spacing.xxs),
        ) {
            if (state == MealState.Served) {
                Icon(PkIcons.Check, contentDescription = null, tint = content, modifier = Modifier.size(14.dp))
            }
            Text(
                mealStateText(state),
                style = PkTheme.typography.labelMedium,
                color = content,
                modifier = Modifier.padding(start = if (state == MealState.Served) 4.dp else 0.dp),
            )
        }
    }
}

@Composable
private fun CancelButton(description: String, onClick: () -> Unit) {
    Surface(
        onClick = onClick,
        shape = CircleShape,
        color = PkTheme.colors.surfaceMuted,
        contentColor = PkTheme.colors.onSurface,
        modifier = Modifier.size(PkTheme.spacing.minTouchTarget),
    ) {
        Box(contentAlignment = Alignment.Center) {
            Icon(PkIcons.Close, contentDescription = description, modifier = Modifier.size(20.dp))
        }
    }
}

@Composable
private fun Muted(text: String) {
    Text(
        text,
        style = PkTheme.typography.bodyMedium,
        color = PkTheme.colors.onSurfaceMuted,
        modifier = Modifier.padding(top = PkTheme.spacing.xs),
    )
}

/** Test tags of the feeder page. */
object FeederTestTags {
    const val FEED_NOW = "feeder:feed_now"
    const val PLAN_ACTIVE = "feeder:plan_active"
    const val PLAN_TOGGLE = "feeder:plan_toggle"
    const val ALL_DAYS = "feeder:all_days"
    const val EDIT_PLAN = "feeder:edit_plan"
    const val FEED_LATER = "feeder:feed_later"
    const val PLAN_EDITOR = "feeder:plan_editor"
    const val SERVE_SHEET = "feeder:serve_sheet"
    const val SAVE = "feeder:save"
    const val SAVE_DAY = "feeder:save_day"
    const val ADD_MEAL = "feeder:add_meal"
    const val MEAL_SHEET = "feeder:meal_sheet"
    const val MEAL_OK = "feeder:meal_ok"
    const val MEAL_DELETE = "feeder:meal_delete"
    const val APPLY_DAYS = "feeder:apply_days"

    /** The day's card, and its chips. */
    const val DAY = "feeder:day"

    /** A camera feeder's meals eaten, at the top of the day's card, and their chart. */
    const val EATING = "feeder:eating"
    const val EATING_CHART = "feeder:eating:chart"

    fun dayFilter(filter: FeederDayFilter): String = "feeder:day:${filter.name.lowercase()}"

    fun oneOff(id: String): String = "feeder:one_off:$id"

    fun wheel(label: String): String = "feeder:wheel:$label"

    fun weekDay(day: DayOfWeek): String = "feeder:week:${day.name.lowercase()}"

    fun applyDay(day: DayOfWeek): String = "feeder:apply:${day.name.lowercase()}"

    /** A meal of the day open, by its time as shown. */
    fun meal(time: String): String = "feeder:meal:$time"
}

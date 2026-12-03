package org.petkitlocal.feature.device.feeder

import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.snapping.rememberSnapFlingBehavior
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlin.math.roundToInt
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.launch
import org.petkitlocal.core.designsystem.theme.PkTheme
import org.petkitlocal.core.domain.model.Portions
import org.petkitlocal.feature.device.R

/**
 * A portion count on a wheel, as PetKit's app picks it (issue #128): the count chosen in the
 * middle between two lines, the one before and after it above and below. It settles on a count
 * when a fling ends, and a tap on a count picks it. TalkBack reads it as one adjustable control
 * named [label], which the volume keys or a swipe move by one.
 */
@Composable
internal fun PortionWheel(
    label: String,
    value: Int,
    range: IntRange,
    onChange: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    val itemHeight = 44.dp
    val itemPx = with(LocalDensity.current) { itemHeight.toPx() }
    val chosen = value.coerceIn(range)
    val state = rememberLazyListState(initialFirstVisibleItemIndex = chosen - range.first)
    val scope = rememberCoroutineScope()
    val change by rememberUpdatedState(onChange)
    val centred by remember(range) {
        derivedStateOf {
            val index = state.firstVisibleItemIndex + if (state.firstVisibleItemScrollOffset > itemPx / 2) 1 else 0
            (range.first + index).coerceIn(range)
        }
    }
    // A fling that stops picks the count it stopped on.
    LaunchedEffect(state, range) {
        snapshotFlow { state.isScrollInProgress }.filter { !it }.collect { if (centred != chosen) change(centred) }
    }
    // A count set elsewhere (or bounded) moves the wheel to it.
    LaunchedEffect(chosen, range) {
        if (!state.isScrollInProgress && centred != chosen) state.scrollToItem(chosen - range.first)
    }
    val spoken = pluralStringResource(R.plurals.feeder_portions, chosen, chosen)
    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier
            .height(itemHeight * VISIBLE)
            .testTag(FeederTestTags.wheel(label))
            .wheelSemantics(label, spoken, chosen, range, change),
    ) {
        Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(itemHeight)) {
            HorizontalDivider(color = PkTheme.colors.outline, modifier = Modifier.padding(horizontal = 12.dp))
            HorizontalDivider(color = PkTheme.colors.outline, modifier = Modifier.padding(horizontal = 12.dp))
        }
        LazyColumn(
            state = state,
            flingBehavior = rememberSnapFlingBehavior(state),
            contentPadding = PaddingValues(vertical = itemHeight),
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier = Modifier.fillMaxWidth(),
        ) {
            items(range.last - range.first + 1) { index ->
                val count = range.first + index
                WheelItem(count, on = count == chosen, itemHeight) {
                    change(count)
                    scope.launch { state.animateScrollToItem(index) }
                }
            }
        }
    }
}

/** The wheel to TalkBack: one adjustable control, its count read as portions. */
private fun Modifier.wheelSemantics(
    label: String,
    spoken: String,
    chosen: Int,
    range: IntRange,
    onChange: (Int) -> Unit,
): Modifier = clearAndSetSemantics {
    contentDescription = label
    stateDescription = spoken
    progressBarRangeInfo = ProgressBarRangeInfo(
        chosen.toFloat(),
        range.first.toFloat()..range.last.toFloat(),
        steps = (range.last - range.first - 1).coerceAtLeast(0),
    )
    setProgress { target ->
        onChange(target.roundToInt().coerceIn(range))
        true
    }
}

/** One count on the wheel; the one chosen stands out. */
@Composable
private fun WheelItem(count: Int, on: Boolean, height: Dp, onPick: () -> Unit) {
    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .fillMaxWidth()
            .height(height)
            .clickable(onClick = onPick),
    ) {
        Text(
            pluralStringResource(R.plurals.feeder_portions, count, count),
            style = if (on) PkTheme.typography.titleMedium else PkTheme.typography.bodyLarge,
            fontWeight = if (on) FontWeight.SemiBold else FontWeight.Normal,
            color = if (on) PkTheme.colors.onSurface else PkTheme.colors.onSurfaceMuted,
        )
    }
}

/**
 * A meal's or a feed's portions in the wheels that choose them: one per hopper side by side on a
 * Dual-Hopper, each under its hopper's tag, or one wheel on a single hopper.
 */
@Composable
internal fun PortionWheels(
    portions: Portions,
    range: (hopper: Int) -> IntRange,
    onChange: (hopper: Int, count: Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(horizontalArrangement = Arrangement.spacedBy(PkTheme.spacing.m), modifier = modifier.fillMaxWidth()) {
        val hoppers = if (portions is Portions.Dual) listOf(1, 2) else listOf(1)
        hoppers.forEach { hopper ->
            val label = if (portions is Portions.Dual) {
                stringResource(R.string.feeder_hopper, hopper)
            } else {
                stringResource(R.string.feeder_portions_label)
            }
            Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.weight(1f)) {
                if (portions is Portions.Dual) HopperTag(hopper)
                PortionWheel(label, portions.of(hopper), range(hopper), { onChange(hopper, it) })
            }
        }
    }
}

/** A hopper's tag, "01" or "02", outlined in the hopper's colour (as on the hero's food). */
@Composable
internal fun HopperTag(hopper: Int, modifier: Modifier = Modifier) {
    val colour = PkTheme.colors.hopper(hopper)
    Text(
        "%02d".format(hopper),
        style = PkTheme.typography.labelMedium,
        color = colour,
        modifier = modifier
            .border(1.5.dp, colour, RoundedCornerShape(6.dp))
            .padding(horizontal = 6.dp, vertical = 1.dp),
    )
}

/**
 * A meal's portions in a row of a list: "01 ×2  02 ×1" on a Dual-Hopper, "2 portions" on a single
 * one. TalkBack reads the row's own description, so this says nothing to it.
 */
@Composable
internal fun PortionPills(portions: Portions, modifier: Modifier = Modifier) {
    Row(
        horizontalArrangement = Arrangement.spacedBy(PkTheme.spacing.xs),
        verticalAlignment = Alignment.CenterVertically,
        modifier = modifier.clearAndSetSemantics {},
    ) {
        when (portions) {
            is Portions.Dual -> listOf(1 to portions.hopper1, 2 to portions.hopper2).forEach { (hopper, count) ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    HopperTag(hopper)
                    Text(
                        "×$count",
                        style = PkTheme.typography.titleMedium,
                        modifier = Modifier.padding(start = PkTheme.spacing.xxs),
                    )
                }
            }

            is Portions.Single -> Text(
                pluralStringResource(R.plurals.feeder_portions, portions.amount, portions.amount),
                style = PkTheme.typography.titleMedium,
            )
        }
    }
}

private const val VISIBLE = 3

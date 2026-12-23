package org.petkitlocal.feature.device.common.guide

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import org.petkitlocal.core.designsystem.theme.PkTheme
import org.petkitlocal.feature.device.R
import org.petkitlocal.feature.device.common.CommandFeedback
import org.petkitlocal.feature.device.common.CommandFeedbackBanner
import org.petkitlocal.feature.device.common.DeviceHeader

/** Where a guide is: [current] of [total], from 1. */
data class GuideProgress(val current: Int, val total: Int)

/**
 * A guide for something done by hand, one step per screen (issue #155): where it is, our own
 * [drawing], what to do, and its buttons at the bottom, in reach of the thumb. It knows nothing of
 * what is being done, so another procedure can use it (a consumable's replacement, a deep clean).
 *
 * The drawing says nothing the words do not: TalkBack reads the step without it. What does not
 * fit (a large font, a small phone) scrolls from the top; the buttons stay in view.
 */
@Composable
fun GuideScaffold(
    title: String,
    progress: GuideProgress,
    heading: String,
    text: String,
    onBack: () -> Unit,
    drawing: @Composable (Modifier) -> Unit,
    buttons: @Composable ColumnScope.() -> Unit,
    modifier: Modifier = Modifier,
    feedback: CommandFeedback? = null,
    onDismissFeedback: () -> Unit = {},
    content: @Composable ColumnScope.() -> Unit = {},
) {
    val spacing = PkTheme.spacing
    val scroll = rememberScrollState()
    // Each step is read from its top, whatever the last one was scrolled to.
    LaunchedEffect(heading) { scroll.scrollTo(0) }
    Column(
        modifier
            .fillMaxSize()
            .background(PkTheme.colors.background)
            .windowInsetsPadding(WindowInsets.safeDrawing)
            .testTag(GuideTestTags.SCREEN),
    ) {
        Column(
            verticalArrangement = Arrangement.spacedBy(spacing.s),
            modifier = Modifier.padding(start = spacing.gutter, end = spacing.gutter, top = spacing.s),
        ) {
            DeviceHeader(
                title = title,
                subtitle = stringResource(R.string.guide_step, progress.current, progress.total),
                onBack = onBack,
            )
            ProgressSegments(progress)
        }
        Column(
            verticalArrangement = Arrangement.spacedBy(spacing.s),
            modifier = Modifier
                .weight(1f)
                .verticalScroll(scroll)
                .padding(horizontal = spacing.gutter, vertical = spacing.m),
        ) {
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(PkTheme.shapes.card)
                    .background(PkTheme.colors.heroLitter),
            ) {
                drawing(Modifier.widthIn(max = DRAWING_MAX_WIDTH).fillMaxWidth().aspectRatio(DRAWING_RATIO))
            }
            StepHeading(heading)
            Text(text, style = PkTheme.typography.bodyLarge, color = PkTheme.colors.onSurface)
            content()
        }
        Column(
            verticalArrangement = Arrangement.spacedBy(spacing.xs),
            modifier = Modifier.fillMaxWidth().padding(horizontal = spacing.gutter, vertical = spacing.s),
        ) {
            feedback?.let { CommandFeedbackBanner(it, onDismissFeedback) }
            buttons()
        }
    }
}

/** What to do now, read out by TalkBack when the step changes. */
@Composable
private fun StepHeading(text: String) = Text(
    text,
    style = PkTheme.typography.headlineSmall,
    color = PkTheme.colors.onSurface,
    modifier = Modifier
        .padding(top = PkTheme.spacing.xs)
        .semantics {
            heading()
            liveRegion = LiveRegionMode.Polite
        },
)

/** One segment per step, filled up to the current one. The header says the same in words. */
@Composable
private fun ProgressSegments(progress: GuideProgress) {
    Row(horizontalArrangement = Arrangement.spacedBy(PkTheme.spacing.xxs), modifier = Modifier.fillMaxWidth()) {
        repeat(progress.total) { index ->
            Box(
                Modifier
                    .weight(1f)
                    .height(4.dp)
                    .clip(CircleShape)
                    .background(if (index < progress.current) PkTheme.colors.accent else PkTheme.colors.outline),
            )
        }
    }
}

private val DRAWING_MAX_WIDTH = 340.dp

/** Width to height of the guides' drawings. */
internal const val DRAWING_RATIO = 1.5f

object GuideTestTags {
    const val SCREEN = "guide:screen"
}

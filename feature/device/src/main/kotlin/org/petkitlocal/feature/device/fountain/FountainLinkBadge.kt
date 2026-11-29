package org.petkitlocal.feature.device.fountain

import androidx.annotation.StringRes
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.unit.dp
import org.petkitlocal.core.designsystem.icon.PkIcons
import org.petkitlocal.core.designsystem.theme.PkTheme
import org.petkitlocal.core.domain.fountain.FountainLink
import org.petkitlocal.feature.device.R

/**
 * How the phone reaches the fountain now: over its own Bluetooth during a sync, through the
 * relaying device, or through the server. Signal-like symbol and a word, as PetKit's badge.
 */
@Composable
internal fun FountainLinkBadge(link: FountainLink, modifier: Modifier = Modifier) {
    val colors = PkTheme.colors
    val words = LINK_WORDS.getValue(link)
    val description = stringResource(words.spoken)
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = modifier
            .defaultMinSize(minHeight = PkTheme.spacing.minTouchTarget)
            .clip(PkTheme.shapes.chip)
            .background(if (link == FountainLink.PhoneBluetooth) colors.accentContainer else colors.surface)
            .padding(horizontal = PkTheme.spacing.s)
            .testTag(FountainTestTags.LINK)
            .clearAndSetSemantics { contentDescription = description },
    ) {
        val content = if (link == FountainLink.PhoneBluetooth) colors.onAccentContainer else colors.onSurface
        Icon(words.icon, contentDescription = null, tint = content, modifier = Modifier.size(18.dp))
        Spacer(Modifier.width(PkTheme.spacing.xxs))
        Text(stringResource(words.label), style = PkTheme.typography.labelLarge, color = content)
    }
}

/** A link's symbol, its word on the badge, and what TalkBack says of it. */
private class LinkWords(val icon: ImageVector, @StringRes val label: Int, @StringRes val spoken: Int)

private val LINK_WORDS: Map<FountainLink, LinkWords> = mapOf(
    FountainLink.PhoneBluetooth to
        LinkWords(PkIcons.Bluetooth, R.string.fountain_link_phone, R.string.fountain_link_phone_spoken),
    FountainLink.Relay to LinkWords(PkIcons.Router, R.string.fountain_link_relay, R.string.fountain_link_relay_spoken),
    FountainLink.Server to LinkWords(PkIcons.Dns, R.string.fountain_link_server, R.string.fountain_link_server_spoken),
)

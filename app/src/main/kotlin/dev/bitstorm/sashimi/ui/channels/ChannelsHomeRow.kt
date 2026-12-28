package dev.bitstorm.sashimi.ui.channels

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import dev.bitstorm.sashimi.R
import dev.bitstorm.sashimi.core.channels.CHANNELS_TITLE
import dev.bitstorm.sashimi.core.channels.ChannelCard
import dev.bitstorm.sashimi.core.home.HomeRowConfig
import dev.bitstorm.sashimi.di.ServiceLocator
import dev.bitstorm.sashimi.ui.theme.SashimiLink
import dev.bitstorm.sashimi.ui.theme.SashimiTextPrimary
import dev.bitstorm.sashimi.ui.theme.SashimiTextSecondary

internal const val CARD_CLOCK_MS = 15_000L
internal const val OFF_AIR_OPACITY = 0.5f
private val CardWidth = 260.dp

/** Asks what is on for as long as Home is in sight and has the row. */
@Composable
internal fun KeepChannelsCurrent(rows: List<HomeRowConfig>) {
    val capabilities by ServiceLocator.session.capabilities.collectAsStateWithLifecycle()
    val isShown = capabilities.channels && rows.any { it.kind == HomeRowConfig.Kind.CHANNELS && it.isEnabled }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val account by ServiceLocator.session.activeServerId.collectAsStateWithLifecycle()
    LaunchedEffect(isShown, account) {
        if (isShown) lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) { ServiceLocator.channels.keepCurrent() }
    }
}

/** For the pages that arrange Home: whether this server has channels at all. Asks, as a hidden row doesn't. */
@Composable
internal fun rememberHasChannels(): Boolean {
    val capabilities by ServiceLocator.session.capabilities.collectAsStateWithLifecycle()
    LaunchedEffect(capabilities) { if (capabilities.channels) ServiceLocator.channels.load() }
    val cards by ServiceLocator.channels.cards.collectAsStateWithLifecycle()
    return cards.isNotEmpty()
}

/** The phone's row of channels. Nothing without the server's Channels plugin. */
@Composable
internal fun ChannelsHomeRow(
    cards: List<ChannelCard>,
    use24Hour: Boolean,
    onWatch: (channelId: String) -> Unit,
    onOpenGuide: () -> Unit,
) {
    if (cards.isEmpty()) return
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp), Arrangement.SpaceBetween, Alignment.CenterVertically) {
            Text(CHANNELS_TITLE, color = SashimiTextPrimary, fontSize = 20.sp, fontWeight = FontWeight.Bold)
            TextButton(onClick = onOpenGuide) { Text(stringResource(R.string.player_guide), color = SashimiLink) }
        }
        LazyRow(horizontalArrangement = Arrangement.spacedBy(16.dp), contentPadding = PaddingValues(horizontal = 16.dp)) {
            items(cards, key = { it.channel.id }) { ChannelHomeCard(it, use24Hour) { onWatch(it.channel.id) } }
        }
    }
}

@Composable
private fun ChannelHomeCard(
    card: ChannelCard,
    use24Hour: Boolean,
    onClick: () -> Unit,
) {
    val now = rememberNow(CARD_CLOCK_MS)
    val resources = LocalContext.current.resources
    val spoken = card.spoken(now, use24Hour, resources)
    val watch = stringResource(R.string.player_guide_watch)
    Column(
        Modifier
            .width(CardWidth)
            .alpha(if (card.isOffAir) OFF_AIR_OPACITY else 1f)
            .clip(RoundedCornerShape(12.dp))
            .clickable(enabled = !card.isOffAir, onClickLabel = watch, onClick = onClick)
            .semantics(mergeDescendants = true) { contentDescription = spoken },
    ) {
        Column(Modifier.clearAndSetSemantics {}) {
            Box(Modifier.fillMaxWidth().aspectRatio(16f / 9f).clip(RoundedCornerShape(12.dp))) {
                ChannelArt(card, CardWidth, now, textSize = 11.sp)
            }
            Text(
                card.current?.title ?: card.channel.name,
                Modifier.padding(top = 6.dp),
                color = SashimiTextPrimary,
                fontSize = 17.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            val facts = card.facts(resources)
            if (facts.isNotEmpty()) {
                Text(facts, color = SashimiTextSecondary, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            Text(
                card.schedule(now, use24Hour, resources),
                color = if (card.isOffAir) SashimiTextSecondary else SashimiLink,
                fontSize = 13.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

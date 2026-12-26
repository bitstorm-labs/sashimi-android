package dev.bitstorm.sashimi.ui.tv.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Chat
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.bitstorm.sashimi.core.remote.RemoteMessageBoard
import dev.bitstorm.sashimi.ui.remote.MessageBackground
import dev.bitstorm.sashimi.ui.remote.PassingMessage
import dev.bitstorm.sashimi.ui.theme.SashimiTextPrimary
import dev.bitstorm.sashimi.ui.theme.accentShade
import dev.bitstorm.sashimi.ui.tv.TvMargins

/**
 * [content] with the server's messages at the top of the screen, over a film too: they are
 * meant for now, so [TvToast], which waits for the end, won't do. Takes no focus and no key.
 */
@Composable
internal fun WithServerMessages(
    board: RemoteMessageBoard,
    content: @Composable () -> Unit,
) = Box(Modifier.fillMaxSize()) {
    content()
    PassingMessage(board, Modifier.align(Alignment.TopCenter).padding(TvMargins.Side, TvMargins.Vertical)) { message ->
        val shape = RoundedCornerShape(12.dp)
        Row(
            Modifier
                .widthIn(max = 560.dp)
                .background(MessageBackground, shape)
                .border(0.5.dp, Color.White.copy(alpha = 0.09f), shape)
                .semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Polite }
                .padding(horizontal = 18.dp, vertical = 12.dp),
            Arrangement.spacedBy(12.dp),
            Alignment.CenterVertically,
        ) {
            Icon(Icons.AutoMirrored.Filled.Chat, contentDescription = null, Modifier.size(22.dp), tint = HeaderColor)
            Column {
                message.header?.let {
                    Text(
                        it,
                        color = HeaderColor,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Text(
                    message.text,
                    color = SashimiTextPrimary,
                    fontSize = 17.sp,
                    lineHeight = 22.sp,
                    fontWeight = FontWeight.Medium,
                    // As much as leaves the film in view.
                    maxLines = 6,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

/** The accent, light enough to read on a dark panel. */
private val HeaderColor get() = accentShade(Color(0xFFB28EDE))

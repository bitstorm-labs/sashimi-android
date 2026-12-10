package dev.bitstorm.sashimi.ui.wrapped

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** As wide as a Continue Watching card (about two posters and their gap), at the same 16:9. */
private val WrappedHomeCardWidth = 260.dp

/**
 * The Wrapped row pinned first on Home: one wide purple card for [year]. A tap (or D-pad Center)
 * opens the story; a long-press opens a menu whose "Hide Wrapped" calls [onHide]. No header: the
 * card names itself, and a "Wrapped" title over "Your 2026, wrapped" only repeats it.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun WrappedHomeRow(
    year: Int,
    onOpen: () -> Unit,
    onHide: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var menuOpen by remember { mutableStateOf(false) }
    var focused by remember { mutableStateOf(false) }
    val colors = WrappedPurple
    // Same shape as ContextMenuBox (the media cards' long-press menu), minus the item actions.
    Box(modifier.padding(horizontal = 16.dp)) {
        Box(
            Modifier
                .width(WrappedHomeCardWidth)
                .aspectRatio(16f / 9f)
                .clip(RoundedCornerShape(12.dp))
                .background(colors.background)
                // A ripple barely shows on the dark purple, so D-pad focus gets an outline.
                .border(2.dp, if (focused) colors.text else Color.Transparent, RoundedCornerShape(12.dp))
                .onFocusChanged { focused = it.isFocused }
                .combinedClickable(
                    onClickLabel = "Open your $year Wrapped",
                    onLongClickLabel = "Wrapped options",
                    onClick = onOpen,
                    onLongClick = { menuOpen = true },
                ),
        ) {
            Column(
                Modifier.fillMaxSize().padding(16.dp),
                verticalArrangement = Arrangement.Bottom,
            ) {
                Text(
                    wrappedHomeTitle(year),
                    color = colors.text,
                    fontSize = 20.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    "See your year on Sashimi",
                    color = colors.secondary,
                    fontSize = 13.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
            DropdownMenuItem(
                text = { Text("Hide Wrapped") },
                leadingIcon = { Icon(Icons.Filled.VisibilityOff, contentDescription = null) },
                onClick = {
                    menuOpen = false
                    onHide()
                },
            )
        }
    }
}

/** The card's title, as on Roku and the Apple apps. */
fun wrappedHomeTitle(year: Int): String = "Your $year, wrapped"

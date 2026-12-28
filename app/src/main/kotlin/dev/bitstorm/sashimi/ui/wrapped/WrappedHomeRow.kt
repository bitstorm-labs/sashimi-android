package dev.bitstorm.sashimi.ui.wrapped

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoAwesome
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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.bitstorm.sashimi.R
import dev.bitstorm.sashimi.ui.theme.SashimiTextPrimary
import dev.bitstorm.sashimi.ui.theme.SashimiTextTertiary

/** As wide as a Continue Watching card, at the same 16:9. */
private val WrappedHomeCardWidth = 260.dp

/** The row's title, as on the Apple apps. */
const val WRAPPED_ROW_TITLE = "Sashimi Wrapped"

/**
 * The Wrapped row pinned first on Home: just another row, drawn like Continue Watching (a row
 * title over 16:9 cards, each with its title and caption under it). One card per year in [years]
 * (this year first, then the past years). A tap (or D-pad Center) opens that year's story; a
 * long-press opens a menu whose "Hide Wrapped" calls [onHide], which hides the whole row.
 */
@Composable
fun WrappedHomeRow(
    years: List<Int>,
    onOpen: (year: Int) -> Unit,
    onHide: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(12.dp)) {
        // Same as Home's SectionHeader.
        Text(
            WRAPPED_ROW_TITLE,
            fontSize = 22.sp,
            fontWeight = FontWeight.Bold,
            color = SashimiTextPrimary,
            modifier = Modifier.padding(horizontal = 16.dp),
        )
        LazyRow(
            contentPadding = PaddingValues(horizontal = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            items(years, key = { it }) { year ->
                WrappedHomeCard(year = year, onOpen = { onOpen(year) }, onHide = onHide)
            }
        }
    }
}

/** One year's card. Same shape as ContextMenuBox (the media cards' long-press menu), minus the item actions. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun WrappedHomeCard(
    year: Int,
    onOpen: () -> Unit,
    onHide: () -> Unit,
) {
    var menuOpen by remember { mutableStateOf(false) }
    var focused by remember { mutableStateOf(false) }
    val colors = WrappedPurple
    val openLabel = stringResource(R.string.wrapped_open, year)
    val optionsLabel = stringResource(R.string.wrapped_options)
    Box {
        Column(
            Modifier
                .width(WrappedHomeCardWidth)
                .onFocusChanged { focused = it.isFocused }
                .combinedClickable(
                    onClickLabel = openLabel,
                    onLongClickLabel = optionsLabel,
                    onClick = onOpen,
                    onLongClick = { menuOpen = true },
                ),
        ) {
            Box(
                Modifier
                    .fillMaxWidth()
                    .aspectRatio(16f / 9f)
                    .clip(RoundedCornerShape(12.dp))
                    .background(colors.background)
                    // A ripple barely shows on the dark purple, so D-pad focus gets an outline.
                    .border(2.dp, if (focused) colors.text else Color.Transparent, RoundedCornerShape(12.dp)),
                contentAlignment = Alignment.Center,
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Icon(Icons.Filled.AutoAwesome, contentDescription = null, tint = colors.secondary)
                    Text("$year", color = colors.text, fontSize = 28.sp, fontWeight = FontWeight.Black)
                    Text("Wrapped", color = colors.secondary, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                }
            }
            // Same as ContinueWatchingCard's title and caption.
            Text(
                wrappedHomeTitle(year),
                color = SashimiTextPrimary,
                fontSize = 17.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(top = 6.dp),
            )
            Text(
                stringResource(R.string.wrapped_see_your_year),
                color = SashimiTextTertiary,
                fontSize = 12.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
            DropdownMenuItem(
                text = { Text(stringResource(R.string.wrapped_hide)) },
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
@Composable
fun wrappedHomeTitle(year: Int): String = stringResource(R.string.wrapped_home_title, year)

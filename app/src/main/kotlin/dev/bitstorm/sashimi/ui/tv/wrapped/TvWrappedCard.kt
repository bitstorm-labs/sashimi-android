package dev.bitstorm.sashimi.ui.tv.wrapped

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.bitstorm.sashimi.R
import dev.bitstorm.sashimi.ui.theme.SashimiTextSecondary
import dev.bitstorm.sashimi.ui.tv.components.WideSize
import dev.bitstorm.sashimi.ui.tv.focus.TvCard
import dev.bitstorm.sashimi.ui.wrapped.WrappedPurple
import dev.bitstorm.sashimi.ui.wrapped.wrappedHomeTitle

/** One year in Home's Wrapped row, as big as a Continue Watching card. */
@Composable
internal fun TvWrappedCard(
    year: Int,
    onClick: () -> Unit,
    modifier: Modifier,
    onLongClick: () -> Unit,
    isHeld: Boolean,
) = TvCard(
    onClick = onClick,
    artSize = WideSize,
    modifier = modifier,
    shape = RoundedCornerShape(8.dp),
    onLongClick = onLongClick,
    onLongClickLabel = stringResource(R.string.lists_more_options),
    isHeld = isHeld,
    art = {
        Column(
            Modifier.fillMaxSize().background(WrappedPurple.background),
            Arrangement.spacedBy(2.dp, Alignment.CenterVertically),
            Alignment.CenterHorizontally,
        ) {
            Icon(Icons.Filled.AutoAwesome, contentDescription = null, Modifier.size(23.dp), tint = WrappedPurple.secondary)
            Text("$year", color = WrappedPurple.text, fontSize = 38.sp, lineHeight = 42.sp, fontWeight = FontWeight.ExtraBold)
            Text("Wrapped", color = WrappedPurple.secondary, fontSize = 14.sp, lineHeight = 17.sp, fontWeight = FontWeight.SemiBold)
        }
    },
    caption = {
        Text(
            wrappedHomeTitle(year),
            Modifier.fillMaxWidth().padding(top = 7.dp),
            fontSize = 14.sp,
            lineHeight = 17.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Text(
            stringResource(R.string.wrapped_see_your_year),
            Modifier.fillMaxWidth().padding(top = 2.dp),
            color = SashimiTextSecondary,
            fontSize = 12.sp,
            lineHeight = 15.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    },
)

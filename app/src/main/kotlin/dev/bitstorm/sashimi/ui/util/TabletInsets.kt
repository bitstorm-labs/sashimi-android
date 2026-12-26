package dev.bitstorm.sashimi.ui.util

import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration

/**
 * Below the status bar on a tablet, whose layout with the side rail runs up to the edge of the screen.
 * Nothing where something around it has made room already, as the layout with the tabs below does.
 */
@Composable
internal fun Modifier.belowTabletStatusBar(): Modifier =
    if (LocalConfiguration.current.smallestScreenWidthDp >= TABLET_DP) statusBarsPadding() else this

private const val TABLET_DP = 600

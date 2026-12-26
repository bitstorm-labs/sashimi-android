package dev.bitstorm.sashimi.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Color

// Dark-only color scheme built from the ported tokens. The iOS app is dark-only,
// so there is deliberately no light scheme.
private fun sashimiColorScheme() =
    darkColorScheme(
        primary = SashimiAccent,
        onPrimary = SashimiOnAccent,
        secondary = SashimiLink,
        onSecondary = SashimiTextPrimary,
        tertiary = SashimiBadge,
        background = SashimiBackground,
        onBackground = SashimiTextPrimary,
        surface = SashimiCard,
        onSurface = SashimiTextPrimary,
        surfaceVariant = SashimiCard,
        onSurfaceVariant = SashimiTextSecondary,
        outline = SashimiTextTertiary,
        error = Color(0xFFCF6679),
    ).run {
        // Material's own tint of a selected tab goes with the purple, and not with the gold.
        if (ServerAccent.isPlex) copy(secondaryContainer = PlexSelected, onSecondaryContainer = SashimiTextPrimary) else this
    }

@Composable
fun SashimiTheme(content: @Composable () -> Unit) {
    val colors = remember(ServerAccent.kind) { sashimiColorScheme() }
    MaterialTheme(
        colorScheme = colors,
        typography = Typography(),
        content = content,
    )
}

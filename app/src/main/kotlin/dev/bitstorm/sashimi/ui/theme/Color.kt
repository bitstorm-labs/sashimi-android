package dev.bitstorm.sashimi.ui.theme

import androidx.compose.ui.graphics.Color

// Design tokens ported from the iOS mobile app (spec "Visual language"). The
// app is dark-only, matching iOS.
val SashimiBackground = Color(0xFF121217)
val SashimiCard = Color(0xFF1F1F24)

/** The colour of what is chosen, in focus or going on: the active server's, see [ServerAccent]. */
val SashimiAccent: Color get() = accentShade(JellyfinPurple, PlexGold)

/** Words and pictures on [SashimiAccent]. */
val SashimiOnAccent: Color get() = accentShade(Color.White, OnPlexGold)

/** [SashimiAccent] where the words on it stay white, because it only fills a part. */
val SashimiAccentUnderWhite: Color get() = accentShade(JellyfinPurple, PlexGoldDeep)

val SashimiLink = Color(0xFF5CADE6)
val SashimiTextPrimary = Color(0xFFFFFFFF)
val SashimiTextSecondary = Color(0xFFBFBFBF)
val SashimiTextTertiary = Color(0xFF8C8C8C)

// Quality badge purple used for the 4K chip on cover art.
val SashimiBadge: Color get() = accentShade(Color(0xFFBD3EED), PlexGold)

// Status colours shared by the stream chip, download button and offline banner.
val SashimiSuccess = Color(0xFF4CAF50)
val SashimiCaution = Color(0xFFFFC107)
val SashimiWarning = Color(0xFFFF9800)

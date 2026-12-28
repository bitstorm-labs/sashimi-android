package dev.bitstorm.sashimi.cast

import dev.bitstorm.sashimi.core.cast.CastDevices
import dev.bitstorm.sashimi.core.cast.CastPlayback

/** The TVs there are, and what plays on the one that is connected. */
class Casting(
    val devices: CastDevices,
    val playback: CastPlayback,
)

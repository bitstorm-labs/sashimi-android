package dev.bitstorm.sashimi.ui.util

import android.content.Context
import android.content.pm.PackageManager

/**
 * An Android TV, Google TV or Fire TV device. Fire TV is asked for by its own
 * feature too, since Amazon documents that one rather than Leanback.
 */
fun isTelevision(context: Context): Boolean =
    with(context.packageManager) {
        hasSystemFeature(PackageManager.FEATURE_LEANBACK) || hasSystemFeature(FEATURE_FIRE_TV)
    }

private const val FEATURE_FIRE_TV = "amazon.hardware.fire_tv"

package dev.bitstorm.sashimi.ui.wrapped

import android.content.Context
import android.content.pm.PackageManager

/** A Leanback (Android TV) device: no share sheet there. The app ships no TV UI yet (#164). */
fun isTelevision(context: Context): Boolean = context.packageManager.hasSystemFeature(PackageManager.FEATURE_LEANBACK)

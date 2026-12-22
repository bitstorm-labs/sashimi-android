package dev.bitstorm.sashimi.ui.util

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper

/** The activity hosting this (Compose) context, or null when it is not in one. */
tailrec fun Context.findActivity(): Activity? =
    when (this) {
        is Activity -> this
        is ContextWrapper -> baseContext.findActivity()
        else -> null
    }

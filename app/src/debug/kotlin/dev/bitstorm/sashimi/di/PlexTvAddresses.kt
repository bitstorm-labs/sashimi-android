package dev.bitstorm.sashimi.di

import android.content.Context
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

/**
 * Debug builds only, for trying the Plex sign-in without plex.tv: the address of a stand-in, on this
 * machine and nowhere else, in the app's own files. Read at launch.
 *
 *     adb shell "run-as dev.bitstorm.sashimi sh -c 'echo http://localhost:8099 > files/plex-stand-in'"
 */
internal fun plexTvAddresses(context: Context): PlexTvAddresses {
    val file = context.filesDir.resolve("plex-stand-in")
    val base = (if (file.exists()) file.readText().trim().toHttpUrlOrNull() else null) ?: return PlexTvAddresses()
    if (base.host !in setOf("localhost", "127.0.0.1", "10.0.2.2")) return PlexTvAddresses()
    val at = base.toString().trimEnd('/')
    return PlexTvAddresses("$at/auth/", "$at/api/v2/pins", "$at/api/v2/user", "$at/api/v2/resources")
}

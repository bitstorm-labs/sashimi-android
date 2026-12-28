package dev.bitstorm.sashimi.core.net

import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities

/**
 * What [network] can do, or null when Android won't say. Some Android 11 devices throw a SecurityException
 * here although the permission is held (b/175055271); WorkManager catches the same.
 */
internal fun ConnectivityManager.capabilitiesOrNull(network: Network): NetworkCapabilities? =
    try {
        getNetworkCapabilities(network)
    } catch (_: SecurityException) {
        null
    }

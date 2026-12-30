package dev.bitstorm.sashimi.core.settings

/**
 * Signing out removes the server entry and signing in again makes a new one, so [current]'s things may be
 * kept under an earlier entry's name: the one among [kept] for the same user that no saved server has.
 * None while [saved] doesn't list [current] itself, since then it can't tell a removed entry from another.
 * Accounts are "serverId/userId".
 */
internal fun earlierEntry(
    kept: Collection<String>,
    current: String,
    saved: Collection<String>,
): String? =
    kept
        .filter { it !in saved && it.substringAfterLast('/') == current.substringAfterLast('/') }
        .minOrNull()
        .takeIf { current in saved }

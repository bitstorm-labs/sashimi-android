package dev.bitstorm.sashimi.core.network

/**
 * What a saved server's requests are signed with: its token, and the device id the
 * token was given to. They belong together, so they are saved, passed on and
 * replaced as one.
 */
data class Credential(
    val token: String,
    val deviceId: String,
) {
    /** Never the token: this may end up in a log. */
    override fun toString() = "Credential(deviceId=$deviceId)"
}

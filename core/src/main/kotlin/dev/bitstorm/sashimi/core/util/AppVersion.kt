package dev.bitstorm.sashimi.core.util

/** The app's versionName, taken apart: "0.38.0" or "0.38.0-beta1". */
class AppVersion(
    versionName: String,
) {
    /** "0.38.0": the round of work. What servers get as the client's version. */
    val number: String = versionName.substringBefore('-')

    private val beta: String? = Regex("-beta(\\d+)").find(versionName)?.groupValues?.get(1)

    /** "0.38.0 (beta 1)", as Settings shows it. */
    val label: String = number + if (beta == null) "" else " (beta $beta)"
}

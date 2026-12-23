package dev.bitstorm.sashimi.core.util

/**
 * The app's versionName, taken apart: "0.38.0", "0.38.0-beta1", and either of
 * them with "-tv.3" on a build made for a TV tester.
 */
class AppVersion(
    versionName: String,
) {
    /** "0.38.0": the round of work. What servers get as the client's version. */
    val number: String = versionName.substringBefore('-')

    private val beta: String? = Regex("-beta(\\d+)").find(versionName)?.groupValues?.get(1)
    private val rest: String = versionName.drop(number.length).replace("-beta$beta", "")

    /** "0.38.0 (beta 1)", as Settings shows it. A tester's build keeps its own number: "0.38.0-tv.3 (beta 1)". */
    val label: String = number + rest + if (beta == null) "" else " (beta $beta)"
}

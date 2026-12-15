package dev.bitstorm.sashimi.core.browse

/** One letter's place on the strip: its centre, and whether it is drawn as text or as a dot. */
data class StripEntry(
    val letter: Char,
    val centerY: Float,
    val isLabel: Boolean,
)

/**
 * Where the alphabet strip's letters go, used for both drawing and touch, so
 * a press on a drawn letter always selects that letter.
 *
 * The strip's measured height is split into one equal slot per letter, and a
 * touch picks the slot under it. When a slot is shorter than [minLabelSlot]
 * (a landscape phone), only every [step]th letter is drawn as text with dots
 * in between, as on iOS; the dots stay touchable. The last letter is always
 * labelled so the end of the alphabet is visible. Units are whatever the
 * caller measures in (pixels in the app).
 */
class AlphabetStripLayout private constructor(
    val letters: List<Char>,
    val height: Float,
    /** Height of one letter's slot. */
    val slot: Float,
    /** Every [step]th letter is a label; 1 means all are. */
    val step: Int,
    val entries: List<StripEntry>,
) {
    /** The vertical room each label has: the text size must fit in it. */
    val labelRoom: Float get() = slot * step

    /** The letter under a touch at [y] (0 = top); outside the strip clamps to the ends. */
    fun letterAt(y: Float): Char {
        if (slot <= 0f) return letters.first()
        return letters[(y / slot).toInt().coerceIn(0, letters.lastIndex)]
    }

    companion object {
        fun of(
            height: Float,
            letters: List<Char>,
            minLabelSlot: Float,
        ): AlphabetStripLayout {
            require(letters.isNotEmpty())
            val slot = (height / letters.size).coerceAtLeast(0f)
            var step = 1
            while (slot * step < minLabelSlot && step < letters.size) step++
            val last = letters.lastIndex
            val entries =
                letters.mapIndexed { i, letter ->
                    // A label close above the last one would crowd it, so it becomes a dot.
                    val isLabel = i == last || (i % step == 0 && last - i >= step)
                    StripEntry(letter, centerY = (i + 0.5f) * slot, isLabel = isLabel)
                }
            return AlphabetStripLayout(letters, height, slot, step, entries)
        }
    }
}

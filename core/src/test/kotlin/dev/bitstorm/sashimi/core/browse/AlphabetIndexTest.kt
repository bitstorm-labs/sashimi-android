package dev.bitstorm.sashimi.core.browse

import dev.bitstorm.sashimi.core.model.BaseItemDto
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AlphabetIndexTest {
    private val asc = SortDirection.ASCENDING
    private val desc = SortDirection.DESCENDING

    @Test
    fun `letters run hash then A to Z, reversed when descending`() {
        val up = AlphabetIndex.letters(asc)
        assertEquals(27, up.size)
        assertEquals('#', up.first())
        assertEquals('A', up[1])
        assertEquals('Z', up.last())
        assertEquals(up.reversed(), AlphabetIndex.letters(desc))
    }

    @Test
    fun `an item's letter comes from its sort name, so The Matrix files under M`() {
        assertEquals('M', AlphabetIndex.letterOf(BaseItemDto(id = "1", name = "The Matrix", sortName = "matrix")))
        assertEquals('A', AlphabetIndex.letterOf(BaseItemDto(id = "2", name = "Alien", sortName = "alien")))
    }

    @Test
    fun `digits, punctuation and blanks file under hash`() {
        assertEquals('#', AlphabetIndex.letterOf("0000002001 a space odyssey"))
        assertEquals('#', AlphabetIndex.letterOf("!women art revolution"))
        assertEquals('#', AlphabetIndex.letterOf("[rec]"))
        assertEquals('#', AlphabetIndex.letterOf(""))
    }

    @Test
    fun `accented initials fold to their base letter`() {
        assertEquals('E', AlphabetIndex.letterOf("Élite"))
        assertEquals('O', AlphabetIndex.letterOf("Ötzi"))
    }

    @Test
    fun `without a sort name the leading article is dropped like the server does`() {
        assertEquals('M', AlphabetIndex.letterOf(BaseItemDto(id = "1", name = "The Matrix")))
        assertEquals('B', AlphabetIndex.letterOf(BaseItemDto(id = "2", name = "A Bug's Life")))
        assertEquals('A', AlphabetIndex.letterOf(BaseItemDto(id = "3", name = "Anora")))
    }

    @Test
    fun `available only when sorted by name, not searching, and the library is long`() {
        assertTrue(AlphabetIndex.isAvailable(LibrarySort.NAME, "", totalCount = 500, itemsPerScreen = 12))
        assertFalse(AlphabetIndex.isAvailable(LibrarySort.DATE_ADDED, "", 500, 12))
        assertFalse(AlphabetIndex.isAvailable(LibrarySort.COMMUNITY_RATING, "", 500, 12))
        // Every non-Name sort hides it, Random included.
        LibrarySort.entries.filter { it != LibrarySort.NAME }.forEach {
            assertFalse(it.name, AlphabetIndex.isAvailable(it, "", 500, 12))
        }
        assertFalse(AlphabetIndex.isAvailable(LibrarySort.NAME, "mat", 500, 12))
        // Under the floor: a short library doesn't need an index.
        assertFalse(AlphabetIndex.isAvailable(LibrarySort.NAME, "", AlphabetIndex.MIN_ITEMS - 1, 12))
        assertTrue(AlphabetIndex.isAvailable(LibrarySort.NAME, "", AlphabetIndex.MIN_ITEMS, 12))
        // A big tablet screen raises the bar to two screens' worth.
        assertFalse(AlphabetIndex.isAvailable(LibrarySort.NAME, "", 60, itemsPerScreen = 40))
        assertTrue(AlphabetIndex.isAvailable(LibrarySort.NAME, "", 80, itemsPerScreen = 40))
    }

    @Test
    fun `ascending asks for items before the letter, hash needs no query`() {
        assertNull(AlphabetIndex.nameLessThan('#', asc))
        assertEquals("a", AlphabetIndex.nameLessThan('A', asc))
        assertEquals("m", AlphabetIndex.nameLessThan('M', asc))
        assertEquals("z", AlphabetIndex.nameLessThan('Z', asc))
    }

    @Test
    fun `descending asks for items before the next letter, Z needs no query`() {
        assertEquals("a", AlphabetIndex.nameLessThan('#', desc))
        assertEquals("b", AlphabetIndex.nameLessThan('A', desc))
        assertEquals("n", AlphabetIndex.nameLessThan('M', desc))
        // Not the top: names sorting after "z" (Cyrillic, CJK) come first.
        assertEquals("{", AlphabetIndex.nameLessThan('Z', desc))
    }

    @Test
    fun `ascending index is the count of items sorting before the letter`() {
        assertEquals(0, AlphabetIndex.indexFromCount('#', asc, countBefore = 0, total = 300))
        assertEquals(120, AlphabetIndex.indexFromCount('M', asc, countBefore = 120, total = 300))
    }

    @Test
    fun `descending index counts everything after the letter`() {
        // 300 items, 130 sort before "n": the 170 from N..Z sit above M.
        assertEquals(170, AlphabetIndex.indexFromCount('M', desc, countBefore = 130, total = 300))
        // 12 items under # (before "a") sit at the bottom.
        assertEquals(288, AlphabetIndex.indexFromCount('#', desc, countBefore = 12, total = 300))
        // Everything sorts before "{": Z is the top.
        assertEquals(0, AlphabetIndex.indexFromCount('Z', desc, countBefore = 300, total = 300))
    }

    @Test
    fun `a letter past the last item lands on the last item`() {
        // Nothing at or after X: every item sorts before it.
        assertEquals(299, AlphabetIndex.indexFromCount('X', asc, countBefore = 300, total = 300))
        assertEquals(299, AlphabetIndex.indexFromCount('#', desc, countBefore = 0, total = 300))
        assertEquals(0, AlphabetIndex.indexFromCount('M', asc, countBefore = 0, total = 0))
    }

    @Test
    fun `local index finds the first item at or after the letter`() {
        val letters = listOf('#', '#', 'A', 'C', 'C', 'M', 'Z')
        assertEquals(0, AlphabetIndex.localIndex(letters, '#', asc, fullyLoaded = true))
        assertEquals(3, AlphabetIndex.localIndex(letters, 'C', asc, fullyLoaded = true))
        // No B: lands on the next one, C.
        assertEquals(3, AlphabetIndex.localIndex(letters, 'B', asc, fullyLoaded = true))
        assertEquals(6, AlphabetIndex.localIndex(letters, 'Q', asc, fullyLoaded = true))
    }

    @Test
    fun `local index in descending order lands on the next letter down`() {
        val letters = listOf('Z', 'M', 'C', 'C', 'A', '#', '#')
        assertEquals(0, AlphabetIndex.localIndex(letters, 'Z', desc, fullyLoaded = true))
        // No Q: lands on M, the next one in this order.
        assertEquals(1, AlphabetIndex.localIndex(letters, 'Q', desc, fullyLoaded = true))
        assertEquals(5, AlphabetIndex.localIndex(letters, '#', desc, fullyLoaded = true))
    }

    @Test
    fun `non-Latin names sort after Z, so descending letters skip past them`() {
        val items =
            listOf("東京物語", "Москва", "zodiac", "matrix", "alien", "2001").map {
                BaseItemDto(id = it, name = it, sortName = it)
            }
        // The strip still files them under #.
        assertEquals('#', AlphabetIndex.letterOf(items[0]))
        val letters = items.map(AlphabetIndex::sortLetterOf)
        assertEquals(listOf(AlphabetIndex.AFTER_Z, AlphabetIndex.AFTER_Z, 'Z', 'M', 'A', '#'), letters)
        assertEquals(2, AlphabetIndex.localIndex(letters, 'Z', desc, fullyLoaded = true))
        assertEquals(3, AlphabetIndex.localIndex(letters, 'M', desc, fullyLoaded = true))
        assertEquals(4, AlphabetIndex.localIndex(letters, 'B', desc, fullyLoaded = true))
        assertEquals(5, AlphabetIndex.localIndex(letters, '#', desc, fullyLoaded = true))
        // Ascending they come last: # is still the top, and Z still finds zodiac.
        val ascending = letters.reversed()
        assertEquals(0, AlphabetIndex.localIndex(ascending, '#', asc, fullyLoaded = true))
        assertEquals(3, AlphabetIndex.localIndex(ascending, 'Z', asc, fullyLoaded = true))
    }

    @Test
    fun `Z descending counts past the non-Latin names at the top`() {
        // 300 items, 20 of them sort after "z": 280 sort before "{".
        assertEquals(20, AlphabetIndex.indexFromCount('Z', desc, countBefore = 280, total = 300))
    }

    @Test
    fun `local index past what is loaded is unknown until the rest arrives`() {
        val letters = listOf('#', 'A', 'B')
        assertNull(AlphabetIndex.localIndex(letters, 'M', asc, fullyLoaded = false))
        assertEquals(2, AlphabetIndex.localIndex(letters, 'M', asc, fullyLoaded = true))
        assertNull(AlphabetIndex.localIndex(emptyList(), 'M', asc, fullyLoaded = true))
    }
}

package dev.bitstorm.sashimi.core.edit

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ItemEditTest {
    private fun json(text: String) = Json.parseToJsonElement(text) as JsonObject

    private val film =
        json(
            """
            {"Id":"f","Name":"Low Tide","OriginalTitle":"Lavvann","ForcedSortName":"","Overview":"The sea stays away.","Taglines":["Wait for it."],
            "ProductionYear":2014,"PremiereDate":"2014-05-01T22:00:00.0000000Z","OfficialRating":"PG","CommunityRating":7.2,"CriticRating":81,
            "Genres":["Drama"],"Tags":[],"Studios":[{"Name":"North Pier","Id":"s1"}],
            "People":[{"Name":"Ida Berg","Id":"p1","Role":"Keeper","Type":"Actor","PrimaryImageTag":"x"}],
            "ProviderIds":{"Tmdb":"603","TmdbCollection":"9"},"LockedFields":["Runtime"],"LockData":false,
            "PreferredMetadataLanguage":"no","MediaSources":[{"Id":"m"}],"UserData":{"Played":true}}
            """,
        )
    private val before = ItemEdit.of(film)

    /** What changes in the film when it is saved with [how]. */
    private fun changes(how: ItemEdit.() -> ItemEdit): Map<String, String> {
        val sent = before.how().over(before, film)
        assertEquals("sent only when edited", before.how().people != before.people, "People" in sent)
        return sent.filter { (field, value) -> film[field] != value }.mapValues { it.value.toString() }
    }

    @Test
    fun `what isn't edited goes back as it came, without what isn't metadata`() {
        assertEquals(film - setOf("MediaSources", "UserData", "People"), before.over(before, film).toMap())
        assertEquals("the day alone", "2014-05-01", before.premiereDate)
        assertEquals("7.2", before.communityRating)
    }

    @Test
    fun `each field changes itself alone`() {
        assertEquals(mapOf("Name" to "\"High Tide\""), changes { copy(name = " High Tide ") })
        assertEquals(mapOf("ForcedSortName" to "\"Tide\""), changes { copy(sortName = "Tide") })
        assertEquals(mapOf("OriginalTitle" to "\"\""), changes { copy(originalTitle = "") })
        assertEquals(mapOf("Overview" to "\"New\""), changes { copy(overview = "New") })
        assertEquals(mapOf("Taglines" to "[]"), changes { copy(tagline = " ") })
        assertEquals(mapOf("ProductionYear" to "2015"), changes { copy(year = "2015") })
        assertEquals(mapOf("PremiereDate" to "\"2015-01-02T00:00:00.0000000Z\""), changes { copy(premiereDate = "2015-01-02") })
        assertEquals(mapOf("OfficialRating" to "\"G\""), changes { copy(officialRating = "G") })
        assertEquals("a comma will do", mapOf("CommunityRating" to "8.5"), changes { copy(communityRating = "8,5") })
        assertEquals(mapOf("Genres" to """["Drama","Mystery"]"""), changes { copy(genres = genres + "Mystery") })
        assertEquals(mapOf("Tags" to """["sea"]"""), changes { copy(tags = listOf("sea")) })
        assertEquals(mapOf("Studios" to """[{"Name":"Attic"}]"""), changes { copy(studios = listOf("Attic")) })
        assertEquals(mapOf("LockData" to "true"), changes { copy(isLocked = true) })
    }

    @Test
    fun `numbers and dates can be taken away`() {
        assertEquals(mapOf("ProductionYear" to "null", "PremiereDate" to "null"), changes { copy(year = "", premiereDate = "") })
        assertEquals(mapOf("CommunityRating" to "null"), changes { copy(communityRating = "") })
    }

    @Test
    fun `people keep what isn't shown, and a new one needs none`() {
        val sent = changes { copy(people = people.map { it.copy(role = "Captain") } + EditedPerson("Per Dal", "", "Director")) }
        assertEquals(
            mapOf(
                "People" to
                    """[{"Name":"Ida Berg","Id":"p1","Role":"Captain","Type":"Actor","PrimaryImageTag":"x"},""" +
                    """{"Name":"Per Dal","Role":"","Type":"Director"}]""",
            ),
            sent,
        )
    }

    /** The server returns fewer people than it has, and replaces them all with what it is sent. */
    @Test
    fun `people nobody edited aren't sent, and an edited cast is sent whole`() {
        assertFalse("People" in before.copy(overview = "New").over(before, film))
        val back = before.copy(people = emptyList()).copy(people = before.people)
        assertFalse("edited and put back", "People" in back.over(before, film))
        assertEquals("[]", before.copy(people = emptyList()).over(before, film)["People"].toString())
        val added = before.copy(people = before.people + EditedPerson("Per Dal", "", "Director")).over(before, film)
        assertEquals(listOf("Ida Berg", "Per Dal"), ItemEdit.of(added).people.map { it.name })
    }

    @Test
    fun `artists are left out as well, which the server also returns in part`() {
        val album = json("""{"Name":"x","Genres":[],"Tags":[],"ProviderIds":{},"ArtistItems":[{"Name":"A"}],"AlbumArtists":[]}""")
        assertEquals("""{"Name":"x","Genres":[],"Tags":[],"ProviderIds":{}}""", before.over(before, album).toString())
    }

    @Test
    fun `decimals go back to the digit`() {
        val sent = json("""{"Name":"x","CommunityRating":7.9,"CriticRating":81.0,"AspectRatio":2.39,"Width":2.390}""")
        val found = ItemEdit.of(sent)
        val body = found.copy(overview = "New").over(found, sent).toString()
        for (number in listOf(""""CommunityRating":7.9,""", """"CriticRating":81.0,""", """"AspectRatio":2.39,""", """"Width":2.390,""")) {
            assertTrue("$number in $body", number in body)
        }
        assertEquals(mapOf("CommunityRating" to "7.9"), changes { copy(communityRating = "7.9") })
    }

    @Test
    fun `what was wrong before doesn't keep the rest from being saved`() {
        val odd = json("""{"Name":"x","ProductionYear":0,"CommunityRating":85.5,"PremiereDate":"unknown"}""")
        val found = ItemEdit.of(odd)
        val edited = found.copy(overview = "New")
        assertTrue(edited.isValid(found))
        val sent = edited.over(found, odd)
        for (field in listOf("ProductionYear", "CommunityRating", "PremiereDate")) assertEquals(odd[field], sent[field])
        assertTrue("nothing new that is wrong, though", edited.copy(year = "1").isYearWrong(found))
        assertTrue("and it can be put right", edited.copy(year = "2014", communityRating = "", premiereDate = "").isValid(found))
    }

    @Test
    fun `an emptied provider id goes, and the others stay`() {
        assertEquals(mapOf("ProviderIds" to """{"TmdbCollection":"9"}"""), changes { copy(providerIds = providerIds + ("Tmdb" to " ")) })
    }

    @Test
    fun `locks for what isn't shown here stay`() {
        val locked = before.toggleLock(LockableField.GENRES)
        assertTrue(locked.isLocked(LockableField.GENRES))
        assertEquals(mapOf("LockedFields" to """["Runtime","Genres"]"""), changes { locked })
        assertEquals(before, locked.toggleLock(LockableField.GENRES))
    }

    @Test
    fun `what changed on the server meanwhile stays, unless it was changed here`() {
        val now = JsonObject(film + json("""{"Overview":"Theirs","Name":"Theirs"}"""))
        val sent = ItemEdit.of(before.copy(name = "Mine").over(before, now))
        assertEquals("Mine", sent.name)
        assertEquals("Theirs", sent.overview)
    }

    @Test
    fun `lists the server can't do without are there`() {
        val bare = json("""{"Name":"x"}""")
        val sent = ItemEdit.of(bare).over(ItemEdit.of(bare), bare)
        assertEquals("""{"Name":"x","Genres":[],"Tags":[],"ProviderIds":{}}""", sent.toString())
    }

    @Test
    fun `what can't be saved`() {
        assertTrue(before.isValid(before))
        assertTrue(before.copy(year = "", premiereDate = "", communityRating = "").isValid(before))
        assertTrue(before.copy(name = " ").isNameMissing)
        for (year in listOf("14", "abcd", "20145")) assertTrue(year, before.copy(year = year).isYearWrong(before))
        for (date in listOf("2014", "2014-13-01", "1.5.2014")) assertTrue(date, before.copy(premiereDate = date).isDateWrong(before))
        for (rating in listOf("11", "-1", "good")) assertTrue(rating, before.copy(communityRating = rating).isRatingWrong(before))
        assertFalse(
            before.copy(name = "").isValid(before) ||
                before.copy(year = "1").isValid(before) ||
                before.copy(premiereDate = "1").isValid(before),
        )
        assertFalse(before.copy(communityRating = "99").isValid(before))
    }
}

package dev.bitstorm.sashimi.core.browse

import dev.bitstorm.sashimi.core.model.BaseItemDto
import dev.bitstorm.sashimi.core.model.Studio
import org.junit.Assert.assertEquals
import org.junit.Test

class LibraryGroupsTest {
    private fun film(
        name: String,
        year: Int? = null,
        genres: List<String>? = null,
        rating: String? = null,
        studios: List<String> = emptyList(),
    ) = BaseItemDto(
        id = name,
        name = name,
        productionYear = year,
        genres = genres,
        officialRating = rating,
        studios = studios.map(::Studio),
    )

    private fun groups(
        by: LibraryGrouping,
        vararg films: BaseItemDto,
    ) = LibraryGroups.of(films.toList(), by).associate { group -> group.name to group.items.map { it.name } }.toList()

    @Test
    fun `decades go from the newest, and what has no year is last`() {
        val premiere = film("d").copy(premiereDate = "1994-05-01T00:00:00Z")
        assertEquals(
            listOf("2020s" to listOf("a"), "1990s" to listOf("b", "d"), "1980s" to listOf("e"), "No year" to listOf("c")),
            groups(LibraryGrouping.DECADE, film("a", 2020), film("b", 1999), film("c"), premiere, film("e", 1989)),
        )
    }

    @Test
    fun `a film is in the group of each of its genres, once`() {
        assertEquals(
            listOf("Comedy" to listOf("b"), "drama" to listOf("a", "b"), "No genre" to listOf("c", "d")),
            groups(
                LibraryGrouping.GENRE,
                film("a", genres = listOf("drama", "drama")),
                film("b", genres = listOf("drama", "Comedy")),
                film("c"),
                film("d", genres = listOf("")),
            ),
        )
    }

    @Test
    fun `the studio with the most films comes first, but never the films without one`() {
        assertEquals(
            listOf("Tideline" to listOf("a", "b"), "Attic" to listOf("b"), "Zinc" to listOf("a"), "No studio" to listOf("c", "d", "e")),
            groups(
                LibraryGrouping.STUDIO,
                film("a", studios = listOf("Zinc", "Tideline")),
                film("b", studios = listOf("Tideline", "Attic")),
                film("c"),
                film("d"),
                film("e"),
            ),
        )
    }

    @Test
    fun `ratings are by name, and no grouping has no groups`() {
        val films = arrayOf(film("a", rating = "R"), film("b", rating = "PG"), film("c"))
        assertEquals(
            listOf("PG" to listOf("b"), "R" to listOf("a"), "Not rated" to listOf("c")),
            groups(LibraryGrouping.PARENTAL_RATING, *films),
        )
        assertEquals(emptyList<Any>(), groups(LibraryGrouping.NONE, *films))
    }

    @Test
    fun `each group shows a film of its own while there is one`() {
        val films = listOf(film("a", genres = listOf("Comedy", "Drama", "Horror")), film("b", genres = listOf("Drama")))
        assertEquals(listOf("a", "b", "a"), LibraryGroups.of(films, LibraryGrouping.GENRE).map { it.cover.name })
    }
}

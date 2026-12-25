package dev.bitstorm.sashimi.core.browse

import org.junit.Assert.assertEquals
import org.junit.Test

class LibraryLookStoreTest {
    private val saved = mutableMapOf<String, String>()
    private val store =
        LibraryLookStore(
            object : LibraryLookPersistence {
                override fun load(key: String): String? = saved[key]

                override fun save(
                    key: String,
                    value: String,
                ) {
                    saved[key] = value
                }
            },
        )

    private fun library(
        id: String,
        server: String = "one",
    ) = LibraryKey(server, id)

    @Test
    fun `each library keeps its own layout, and a new one has medium posters`() {
        val rows = LibraryLook(LibraryViewMode.INFO_LIST, LibraryPictureSize.LARGE, LibraryGrouping.STUDIO)
        store.save(library("shows"), rows)
        assertEquals(rows, store.load(library("shows")))
        assertEquals(LibraryLook(LibraryViewMode.POSTER, LibraryPictureSize.MEDIUM), store.load(library("movies")))
    }

    @Test
    fun `what is saved doesn't change with a label or a new case`() {
        val wires =
            LibraryViewMode.entries.map { mode ->
                store.save(library("a"), LibraryLook(mode, LibraryPictureSize.SMALL))
                saved["one/a"]
            }
        assertEquals(listOf("poster:small:none", "thumbnails:small:none", "infoList:small:none", "list:small:none"), wires)
        assertEquals(listOf("none", "decade", "genre", "rating", "studio"), LibraryGrouping.entries.map { it.wire })
    }

    @Test
    fun `what this build doesn't know reads as the default`() {
        val large = LibraryLook(size = LibraryPictureSize.LARGE)
        val expected =
            mapOf(
                "" to LibraryLook(),
                "::" to LibraryLook(),
                "banner:large" to large,
                "list" to LibraryLook(LibraryViewMode.LIST),
                "poster:large" to large,
                "poster:large:mood" to large,
                "list:huge" to LibraryLook(LibraryViewMode.LIST),
            )
        assertEquals(expected, expected.mapValues { (raw, _) -> store.load(library(raw).also { saved[it.wire] = raw }) })
    }

    @Test
    fun `two servers whose libraries have the same id are kept apart`() {
        val choice = LibraryLook(LibraryViewMode.LIST, grouping = LibraryGrouping.GENRE)
        store.save(library("movies", "one"), choice)
        assertEquals(LibraryLook(), store.load(library("movies", "two")))
        store.save(library("movies", "two"), LibraryLook())
        assertEquals(choice, store.load(library("movies", "one")))
    }
}

package dev.bitstorm.sashimi.core.browse

import org.junit.Assert.assertEquals
import org.junit.Test

class LibraryLookStoreTest {
    private val saved = mutableMapOf<String, String>()
    private val store =
        LibraryLookStore(
            object : LibraryLookPersistence {
                override fun load(libraryId: String): String? = saved[libraryId]

                override fun save(
                    libraryId: String,
                    value: String,
                ) {
                    saved[libraryId] = value
                }
            },
        )

    @Test
    fun `each library keeps its own layout, and a new one has medium posters`() {
        val rows = LibraryLook(LibraryViewMode.INFO_LIST, LibraryPictureSize.LARGE, LibraryGrouping.STUDIO)
        store.save("shows", rows)
        assertEquals(rows, store.load("shows"))
        assertEquals(LibraryLook(LibraryViewMode.POSTER, LibraryPictureSize.MEDIUM), store.load("movies"))
    }

    @Test
    fun `what is saved doesn't change with a label or a new case`() {
        val wires =
            LibraryViewMode.entries.map { mode ->
                store.save("a", LibraryLook(mode, LibraryPictureSize.SMALL))
                saved["a"]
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
        assertEquals(expected, expected.mapValues { (raw, _) -> store.load(raw.also { saved[raw] = raw }) })
    }
}

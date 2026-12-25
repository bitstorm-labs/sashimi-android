package dev.bitstorm.sashimi.core.home

import dev.bitstorm.sashimi.core.model.BaseItemDto
import org.junit.Assert.assertEquals
import org.junit.Test

class HeroTitlesTest {
    private fun titles(vararg ids: String) = ids.map { BaseItemDto(id = it, name = it) }

    private fun List<BaseItemDto>.ids() = map { it.id }

    private val reversed: (List<BaseItemDto>) -> List<BaseItemDto> = { it.reversed() }

    @Test
    fun `five from each library, shuffled the first time`() {
        val latest = listOf(titles("a1", "a2", "a3", "a4", "a5", "a6"), titles("b1"))
        assertEquals(listOf("b1", "a5", "a4", "a3", "a2", "a1"), HeroTitles.next(emptyList(), latest, reversed).ids())
    }

    @Test
    fun `a refresh keeps the order, drops what is gone and adds what is new`() {
        val current = titles("b1", "a2", "a1")
        val latest = listOf(titles("a3", "a2", "a1"), titles("b2"))
        assertEquals(listOf("a2", "a1", "a3", "b2"), HeroTitles.next(current, latest, reversed).ids())
    }

    @Test
    fun `a refresh shows the newer copy of a title`() {
        val updated = BaseItemDto(id = "a1", name = "Renamed")
        assertEquals("Renamed", HeroTitles.next(titles("a1"), listOf(listOf(updated)), reversed).single().name)
    }

    @Test
    fun `channels are spread through the titles, and none is lost`() {
        fun spread(
            titles: Int,
            channels: Int,
        ) = HeroTitles.spread(List(titles) { "t" }, List(channels) { "${it + 1}" }).joinToString("")
        assertEquals("tttt1tttt2t", spread(9, 2))
        assertEquals("tt1tt2t", spread(5, 2))
        assertEquals("t1t2345", spread(2, 5))
        assertEquals("123", spread(0, 3))
        assertEquals("tttt", spread(4, 0))
    }

    @Test
    fun `another server's titles are shuffled afresh`() {
        assertEquals(listOf("d", "c"), HeroTitles.next(titles("a", "b"), listOf(titles("c", "d")), reversed).ids())
    }

    @Test
    fun `a title in two libraries appears once, and an empty server has none`() {
        assertEquals(listOf("a"), HeroTitles.next(emptyList(), listOf(titles("a"), titles("a")), reversed).ids())
        assertEquals(emptyList<String>(), HeroTitles.next(titles("a"), emptyList(), reversed).ids())
    }
}

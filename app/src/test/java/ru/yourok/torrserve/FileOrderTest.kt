package ru.yourok.torrserve

import org.junit.Assert.assertEquals
import org.junit.Test
import ru.yourok.torrserve.server.api.SiloApi
import ru.yourok.torrserve.ui.FileOrder

/** Порядок серий по имени и выбор следующей непросмотренной серии. */
class FileOrderTest {

    private fun file(id: Int, name: String, viewed: Boolean = false) =
        SiloApi.TorrentFile(id = id, name = name, length = 100L, viewed = viewed)

    @Test
    fun sortsEpisodesNumericallyNotLexicographically() {
        val input = listOf(
            file(8, "Show.S05E08.1080p.mkv"),
            file(10, "Show.S01E10.1080p.mkv"),
            file(2, "Show.S01E02.1080p.mkv"),
            file(1, "Show.S01E01.1080p.mkv"),
        )
        assertEquals(
            listOf("Show.S01E01.1080p.mkv", "Show.S01E02.1080p.mkv", "Show.S01E10.1080p.mkv", "Show.S05E08.1080p.mkv"),
            input.sortedWith(FileOrder.comparator).map { it.name },
        )
    }

    @Test
    fun sortsUnpaddedNumbersAndIgnoresCase() {
        val input = listOf(
            file(3, "show.s1.e10.mkv"),
            file(2, "Show.S1.E2.mkv"),
            file(1, "show.s1.e1.mkv"),
        )
        assertEquals(
            listOf("show.s1.e1.mkv", "Show.S1.E2.mkv", "show.s1.e10.mkv"),
            input.sortedWith(FileOrder.comparator).map { it.name },
        )
    }

    @Test
    fun sortsFoldersAndCyrillicNames() {
        val input = listOf(
            file(3, "Сезон 2/02.mkv"),
            file(2, "Сезон 1/10.mkv"),
            file(1, "сезон 1/2.mkv"),
        )
        assertEquals(
            listOf("сезон 1/2.mkv", "Сезон 1/10.mkv", "Сезон 2/02.mkv"),
            input.sortedWith(FileOrder.comparator).map { it.name },
        )
    }

    @Test
    fun tieBreaksEqualNamesById() {
        val input = listOf(file(5, "a.mkv"), file(2, "A.mkv"))
        assertEquals(listOf(2, 5), input.sortedWith(FileOrder.comparator).map { it.id })
    }

    @Test
    fun nextToWatchPicksFirstUnwatchedAfterWatchedPrefix() {
        val files = listOf(
            file(1, "E01", viewed = true),
            file(2, "E02", viewed = true),
            file(3, "E03"),
            file(4, "E04"),
        )
        assertEquals(2, FileOrder.nextToWatchIndex(files, null))
        assertEquals(0, FileOrder.nextToWatchIndex(files.map { it.copy(viewed = false) }, null))
    }

    @Test
    fun nextToWatchUsesLastPlayedWhenServerHasNoViewedMarks() {
        val files = listOf(file(1, "E01"), file(2, "E02"), file(3, "E03"))
        assertEquals(2, FileOrder.nextToWatchIndex(files, lastPlayedId = 2))
    }

    @Test
    fun nextToWatchFallsBackToLastEpisode() {
        val files = listOf(file(1, "E01", viewed = true), file(2, "E02", viewed = true))
        assertEquals(1, FileOrder.nextToWatchIndex(files, null))
        assertEquals(1, FileOrder.nextToWatchIndex(files.map { it.copy(viewed = false) }, lastPlayedId = 2))
        assertEquals(-1, FileOrder.nextToWatchIndex(emptyList(), null))
    }
}

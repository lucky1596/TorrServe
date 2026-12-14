package ru.yourok.torrserve.ui

import ru.yourok.torrserve.server.api.SiloApi

/**
 * Принудительный порядок файлов раздачи: сервер отдаёт file_stats без гарантии порядка.
 * Сравнение по имени без учёта регистра, числа в имени сравниваются как числа (E2 раньше E10).
 */
object FileOrder {

    val comparator: Comparator<SiloApi.TorrentFile> = Comparator { a, b ->
        compareNames(a.name, b.name).takeIf { it != 0 } ?: a.id.compareTo(b.id)
    }

    /** Индекс следующей непросмотренной серии после последней просмотренной/запущенной; иначе последняя. */
    fun nextToWatchIndex(files: List<SiloApi.TorrentFile>, lastPlayedId: Int?): Int {
        if (files.isEmpty()) return -1
        val lastViewed = files.indexOfLast { it.viewed }
        val lastPlayed = files.indexOfFirst { it.id == lastPlayedId }
        val anchor = maxOf(lastViewed, lastPlayed)
        return files.indices.firstOrNull { it > anchor && !files[it].viewed } ?: files.lastIndex
    }

    fun compareNames(a: String, b: String): Int {
        var i = 0
        var j = 0
        while (i < a.length && j < b.length) {
            val ca = a[i]
            val cb = b[j]
            if (ca in '0'..'9' && cb in '0'..'9') {
                val startA = i
                val startB = j
                while (i < a.length && a[i] in '0'..'9') i++
                while (j < b.length && b[j] in '0'..'9') j++
                val digitsA = a.substring(startA, i).trimStart('0')
                val digitsB = b.substring(startB, j).trimStart('0')
                if (digitsA.length != digitsB.length) return digitsA.length.compareTo(digitsB.length)
                val cmp = digitsA.compareTo(digitsB)
                if (cmp != 0) return cmp
                val width = (i - startA).compareTo(j - startB)
                if (width != 0) return width
            } else {
                val cmp = ca.lowercaseChar().compareTo(cb.lowercaseChar())
                if (cmp != 0) return cmp
                i++
                j++
            }
        }
        return (a.length - i).compareTo(b.length - j)
    }
}

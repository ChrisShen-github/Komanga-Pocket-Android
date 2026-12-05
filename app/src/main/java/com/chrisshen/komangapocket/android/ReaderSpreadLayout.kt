package com.chrisshen.komangapocket.android

/** Indexes fixed pairs after the opening page. Splitting a pair never re-pairs later pages. */
internal class ReaderSpreadLayout(private val pageCount: Int, widePages: Set<Int>) {
    private val splitStarts = widePages.asSequence()
        .filter { it in 1 until pageCount }
        .map { if (it % 2 == 0) it - 1 else it }
        .filter { it < pageCount - 1 }
        .distinct()
        .sorted()
        .toList()

    val count: Int = if (pageCount == 0) 0 else pageCount / 2 + 1 + splitStarts.size

    fun indexOf(page: Int): Int {
        if (page == 0) return 0
        val start = if (page % 2 == 0) page - 1 else page
        val splitsBefore = firstSplit { splitStarts[it] >= start }
        val splitPartner = page != start && splitStarts.getOrNull(splitsBefore) == start
        return (start + 1) / 2 + splitsBefore + if (splitPartner) 1 else 0
    }

    fun pagesAt(index: Int): List<Int> {
        if (index !in 0 until count) return emptyList()
        if (index == 0) return listOf(0)
        val splitsBefore = firstSplit { partnerIndex(it) >= index }
        val split = splitStarts.getOrNull(splitsBefore)
        if (split != null && partnerIndex(splitsBefore) == index) return listOf(split + 1)
        val start = 2 * (index - splitsBefore) - 1
        return if (start == pageCount - 1 || start == split) listOf(start) else listOf(start, start + 1)
    }

    private fun partnerIndex(splitIndex: Int): Int = (splitStarts[splitIndex] + 1) / 2 + splitIndex + 1

    private inline fun firstSplit(predicate: (Int) -> Boolean): Int {
        var start = 0
        var end = splitStarts.size
        while (start < end) {
            val middle = start + (end - start) / 2
            if (predicate(middle)) end = middle else start = middle + 1
        }
        return start
    }
}

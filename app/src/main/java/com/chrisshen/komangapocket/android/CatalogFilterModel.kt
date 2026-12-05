package com.chrisshen.komangapocket.android

import androidx.compose.runtime.saveable.listSaver
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.text.Collator

internal enum class CatalogOrder(val label: String) {
    Shelf("默认顺序"),
    Title("按标题"),
    Author("按作者"),
}

internal enum class CatalogLayout(val label: String) {
    Standard("标准封面"),
    Large("大封面"),
    Compact("紧凑封面"),
    List("列表"),
}

internal enum class CatalogReadingStatus(val label: String) {
    Unread("未读"),
    InProgress("阅读中"),
    Read("已读完"),
}

internal data class CatalogFavoriteFolder(val id: String, val name: String, val seriesIds: Set<String>)

internal data class CatalogFilters(
    val libraryId: String? = null,
    val readingStatus: CatalogReadingStatus? = null,
    val author: String? = null,
    val tag: String? = null,
    val folderId: String? = null,
) {
    val count: Int get() = listOfNotNull(libraryId, readingStatus, author, tag, folderId).size

    companion object {
        val Saver = listSaver<CatalogFilters, String>(
            save = { listOf(it.libraryId.orEmpty(), it.readingStatus?.name.orEmpty(), it.author.orEmpty(),
                it.tag.orEmpty(), it.folderId.orEmpty()) },
            restore = {
                if (it.size != 5) null else CatalogFilters(
                    it[0].ifEmpty { null }, CatalogReadingStatus.entries.firstOrNull { status -> status.name == it[1] },
                    it[2].ifEmpty { null }, it[3].ifEmpty { null }, it[4].ifEmpty { null },
                )
            },
        )
    }
}

internal data class CatalogQuery(
    val text: String,
    val order: CatalogOrder = CatalogOrder.Shelf,
    val filters: CatalogFilters = CatalogFilters(),
) {
    val needsIndex: Boolean get() = filters.count > 0 || order != CatalogOrder.Shelf

    fun matching(items: List<KomgaSeries>, favoriteIds: Set<String>?): List<KomgaSeries> {
        val matched = items.filter { item ->
            if (filters.libraryId != null && filters.libraryId != item.libraryId) return@filter false
            if (filters.readingStatus != null && filters.readingStatus != item.catalogReadingStatus) return@filter false
            if (filters.author != null && filters.author !in item.authors) return@filter false
            if (filters.tag != null && filters.tag !in item.tags) return@filter false
            if (favoriteIds != null && item.id !in favoriteIds) return@filter false
            text.isBlank() || item.title.contains(text, ignoreCase = true) ||
                item.authors.any { it.contains(text, ignoreCase = true) } ||
                item.tags.any { it.contains(text, ignoreCase = true) }
        }
        if (order == CatalogOrder.Shelf) return matched
        val compare = Collator.getInstance()
        val byTitle = Comparator<KomgaSeries> { a, b -> compare.compare(a.title, b.title) }
        return when (order) {
            CatalogOrder.Shelf -> matched
            CatalogOrder.Title -> matched.sortedWith(byTitle)
            CatalogOrder.Author -> matched.sortedWith(compareBy<KomgaSeries> { it.author.isBlank() }
                .thenComparator { a, b -> compare.compare(a.author, b.author) }.then(byTitle))
        }
    }
}

internal val KomgaSeries.catalogReadingStatus: CatalogReadingStatus?
    get() = when {
        bookCount == 0 -> null
        readCount >= bookCount -> CatalogReadingStatus.Read
        readCount > 0 || inProgressCount > 0 -> CatalogReadingStatus.InProgress
        else -> CatalogReadingStatus.Unread
    }

// Default browsing stays paged. The full account-scoped index is shared by options and
// filters because Komga's series status and author ordering differ from the iOS catalog.
internal class PocketCatalogIndex(private val client: KomgaClient) {
    private data class Snapshot(val items: List<KomgaSeries>, val revision: Int, val loadedAt: Long)
    private class Scan(val revision: Int) {
        val items = linkedMapOf<String, KomgaSeries>()
        var next: Int? = 0
        var loadedAt = System.nanoTime()
    }

    private val mutex = Mutex()
    private var cached: Snapshot? = null
    private var unfinished: Scan? = null

    suspend fun load(revision: Int, refreshReadingStatus: Boolean): List<KomgaSeries> = mutex.withLock {
        cached?.let { snapshot ->
            if (recent(snapshot.loadedAt) && (!refreshReadingStatus || snapshot.revision == revision)) {
                return@withLock snapshot.items
            }
        }
        withContext(Dispatchers.Default) {
            val scan = unfinished?.takeIf {
                recent(it.loadedAt) && (!refreshReadingStatus || it.revision == revision)
            } ?: Scan(revision).also { unfinished = it }
            while (true) {
                val next = scan.next ?: break
                val result = client.catalogIndexPage(next)
                val oldSize = scan.items.size
                result.items.forEach { scan.items[it.id] = it }
                if (result.nextPage != null && oldSize == scan.items.size) {
                    unfinished = null
                    throw KomgaException("漫画库分页未更新，请重试。")
                }
                scan.next = result.nextPage
                scan.loadedAt = System.nanoTime()
            }
            scan.items.values.toList().also {
                cached = Snapshot(it, scan.revision, System.nanoTime())
                unfinished = null
            }
        }
    }

    private fun recent(loadedAt: Long): Boolean = System.nanoTime() - loadedAt < 120_000_000_000L
}

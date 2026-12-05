package com.chrisshen.komangapocket.android

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import java.io.File
import java.time.LocalDate
import java.util.UUID
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

internal data class PocketHistoryItem(
    val series: KomgaSeries,
    val chapter: KomgaBook,
    val page: Int,
    val completed: Boolean,
    val updated: Long,
)

internal data class PocketFavoriteFolder(val id: String, val name: String, val series: List<KomgaSeries> = emptyList())

internal data class PocketReaderBookmark(val chapterId: String, val revision: String?, val page: Int)

internal data class PocketShelf(
    val history: List<PocketHistoryItem> = emptyList(),
    val readingDays: Set<Long> = emptySet(),
    val folders: List<PocketFavoriteFolder> = emptyList(),
    val bookmarks: Set<PocketReaderBookmark> = emptySet(),
)

internal class PocketLocalCollection(context: Context, private val jobs: CoroutineScope) {
    private val directory = File(context.noBackupFilesDir, "komga-collection")
    private val lock = Mutex()
    private val erased = mutableSetOf<String>()
    private var activeScope: String? = null
    private var loaded = false

    var shelf by mutableStateOf(PocketShelf())
        private set
    var problem by mutableStateOf<String?>(null)
        private set

    fun historyFor(scope: String): List<PocketHistoryItem> {
        val snapshot = shelf
        return if (activeScope == scope) snapshot.history else emptyList()
    }

    suspend fun activate(scope: String?) {
        if (activeScope == scope && loaded) return
        activeScope = scope
        shelf = PocketShelf()
        loaded = false
        problem = null
        if (scope == null) return
        try {
            val snapshot = transaction { erased.remove(scope); read(accountFile(scope)) }
            if (activeScope == scope) {
                shelf = snapshot
                loaded = true
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            if (activeScope == scope) problem = "无法读取本机的阅读记录和收藏。"
        }
    }

    suspend fun forget(scope: String) {
        if (activeScope == scope) activate(null)
        transaction {
            erased.add(scope)
            android.util.AtomicFile(accountFile(scope)).delete()
        }
    }

    suspend fun record(scope: String, series: KomgaSeries, chapter: KomgaBook, page: Int, completed: Boolean) {
        if (page !in 1..chapter.pageCount) return
        mutate(scope) { snapshot ->
            val previous = snapshot.history.firstOrNull { it.chapter.id == chapter.id && it.chapter.revision == chapter.revision }
            val item = PocketHistoryItem(series, chapter, page, completed || previous?.completed == true,
                System.currentTimeMillis())
            snapshot.copy(
                history = listOf(item) + snapshot.history.filterNot { it.chapter.id == chapter.id },
                readingDays = snapshot.readingDays + LocalDate.now().toEpochDay(),
            )
        }
    }

    fun createFolder(name: String, series: KomgaSeries? = null) = edit { current ->
        val proposed = availableName(current, name)
        current.copy(folders = current.folders + PocketFavoriteFolder(UUID.randomUUID().toString(), proposed, listOfNotNull(series)))
    }

    fun renameFolder(id: String, name: String) = edit { current ->
        val proposed = availableName(current, name, except = id)
        current.copy(folders = current.folders.map { if (it.id == id) it.copy(name = proposed) else it })
    }

    fun removeFolder(id: String) = edit { current -> current.copy(folders = current.folders.filterNot { it.id == id }) }

    fun toggle(series: KomgaSeries, folderId: String) = edit { current ->
        current.copy(folders = current.folders.map { folder ->
            if (folder.id != folderId) return@map folder
            val members = if (folder.series.any { it.id == series.id }) {
                folder.series.filterNot { it.id == series.id }
            } else folder.series + series
            folder.copy(series = members)
        })
    }

    fun bookmarkPages(scope: String, chapter: KomgaBook): Set<Int> {
        if (activeScope != scope) return emptySet()
        return shelf.bookmarks.asSequence()
            .filter { it.chapterId == chapter.id && it.revision == chapter.revision && it.page in 1..chapter.pageCount }
            .map { it.page - 1 }.toSet()
    }

    fun toggleBookmark(scope: String, chapter: KomgaBook, page: Int) {
        if (activeScope != scope || page !in 1..chapter.pageCount) return
        val bookmark = PocketReaderBookmark(chapter.id, chapter.revision, page)
        edit(errorMessage = "无法保存书签。") { current ->
            val bookmarks = current.bookmarks.filterNot {
                it.chapterId == chapter.id && it.revision != chapter.revision
            }.toSet()
            current.copy(bookmarks = if (bookmark in bookmarks) bookmarks - bookmark else bookmarks + bookmark)
        }
    }

    fun dismissProblem() { problem = null }

    private fun availableName(shelf: PocketShelf, raw: String, except: String? = null): String {
        val name = raw.trim()
        if (name.isEmpty()) throw NameError("请输入收藏夹名称。")
        if (shelf.folders.any { it.id != except && it.name.equals(name, ignoreCase = true) }) {
            throw NameError("已经有一个同名收藏夹。")
        }
        return name
    }

    private fun edit(errorMessage: String = "无法保存收藏。", transform: (PocketShelf) -> PocketShelf) {
        val account = activeScope ?: return
        if (!loaded) return
        jobs.launch {
            try {
                mutate(account, transform)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                if (activeScope == account) problem = (failure as? NameError)?.message ?: errorMessage
            }
        }
    }

    private suspend fun mutate(account: String, transform: (PocketShelf) -> PocketShelf) {
        // Publish from inside the mutex so simultaneous edits cannot display a stale snapshot.
        lock.withLock {
            val next = withContext(Dispatchers.IO) {
                if (account in erased) return@withContext null
                val file = accountFile(account)
                transform(read(file)).also { file.writePocketJson(it.toJson()) }
            }
            if (activeScope == account && next != null) shelf = next
        }
    }

    private fun accountFile(scope: String) = File(directory, "${localDigest(scope.encodeToByteArray())}.json")

    private fun read(file: File): PocketShelf {
        val json = file.readPocketJson() ?: return PocketShelf()
        return PocketShelf(
            history = json.getJSONArray("history").localObjects().map { item ->
                PocketHistoryItem(item.getJSONObject("series").localSeries(), item.getJSONObject("chapter").localBook(),
                    item.getInt("page"), item.getBoolean("completed"), item.getLong("updated"))
            },
            readingDays = json.getJSONArray("days").let { days ->
                (0 until days.length()).mapTo(mutableSetOf(), days::getLong)
            },
            folders = json.getJSONArray("folders").localObjects().map {
                PocketFavoriteFolder(it.getString("id"), it.getString("name"),
                    it.getJSONArray("members").localObjects().map(JSONObject::localSeries))
            },
            bookmarks = json.optJSONArray("bookmarks")?.localObjects()?.mapTo(mutableSetOf()) {
                PocketReaderBookmark(it.getString("chapterId"), it.optString("revision").takeIf(String::isNotEmpty),
                    it.getInt("page"))
            }.orEmpty(),
        )
    }

    private fun PocketShelf.toJson(): JSONObject = JSONObject()
        .put("history", JSONArray(history.map {
            JSONObject().put("series", it.series.localJson()).put("chapter", it.chapter.localJson())
                .put("page", it.page).put("completed", it.completed).put("updated", it.updated)
        }))
        .put("days", JSONArray(readingDays.toList()))
        .put("bookmarks", JSONArray(bookmarks.map {
            JSONObject().put("chapterId", it.chapterId).put("revision", it.revision.orEmpty()).put("page", it.page)
        }))
        .put("folders", JSONArray(folders.map { folder ->
            JSONObject().put("id", folder.id).put("name", folder.name)
                .put("members", JSONArray(folder.series.map(KomgaSeries::localJson)))
        }))

    private suspend fun <T> transaction(work: () -> T): T = lock.withLock { withContext(Dispatchers.IO) { work() } }
    private class NameError(message: String) : IllegalArgumentException(message)
}

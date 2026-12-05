package com.chrisshen.komangapocket.android

import android.content.Context
import java.io.File
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

internal class PocketChapterCache(context: Context) {
    private val root = File(context.cacheDir, "komga-chapters")
    private val lock = Mutex()
    private val epochs = ConcurrentHashMap<String, Long>()

    fun epoch(scope: String): Long = epochs[scope] ?: 0L

    suspend fun read(scope: String, seriesId: String): List<KomgaBook>? = withContext(Dispatchers.IO) {
        lock.withLock {
            val file = entry(scope, seriesId)
            if (file.length() > MaxEntryBytes) return@withLock null
            val books = runCatching {
                file.readPocketJson()?.getJSONArray("books")?.takeIf { it.length() <= MaxBooks }
                    ?.localObjects()?.map(JSONObject::localBook)
            }.getOrNull() ?: return@withLock null
            if (books.any { it.seriesId != seriesId }) return@withLock null
            file.setLastModified(System.currentTimeMillis())
            books
        }
    }

    suspend fun save(scope: String, seriesId: String, books: List<KomgaBook>, epoch: Long) = withContext(Dispatchers.IO) {
        lock.withLock {
            if (epoch != this@PocketChapterCache.epoch(scope) || books.size > MaxBooks || books.any { it.seriesId != seriesId }) {
                return@withLock
            }
            val value = JSONObject().put("books", JSONArray(books.map(KomgaBook::localJson)))
            if (value.toString().encodeToByteArray().size > MaxEntryBytes) return@withLock
            entry(scope, seriesId).writePocketJson(value)
            scopeDirectory(scope).listFiles().orEmpty().filter { it.isFile && it.extension == "json" }
                .sortedByDescending(File::lastModified).drop(MaxEntries).forEach(File::delete)
        }
    }

    suspend fun size(scope: String): Long = withContext(Dispatchers.IO) {
        lock.withLock { scopeDirectory(scope).listFiles().orEmpty().filter(File::isFile).sumOf(File::length) }
    }

    suspend fun clear(scope: String) = withContext(Dispatchers.IO) {
        lock.withLock {
            epochs[scope] = epoch(scope) + 1
            if (!scopeDirectory(scope).deleteRecursively()) throw IOException("无法清除本机章节缓存。")
        }
    }

    private fun scopeDirectory(scope: String) = File(root, localDigest(scope.encodeToByteArray()))
    private fun entry(scope: String, seriesId: String) = File(scopeDirectory(scope), "${localDigest(seriesId.encodeToByteArray())}.json")

    private companion object {
        const val MaxBooks = 1500
        const val MaxEntryBytes = 512 * 1024
        const val MaxEntries = 24
    }
}

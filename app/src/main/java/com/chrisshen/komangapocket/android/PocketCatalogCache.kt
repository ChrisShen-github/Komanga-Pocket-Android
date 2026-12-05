package com.chrisshen.komangapocket.android

import android.content.Context
import android.util.AtomicFile
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import java.io.File
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject

internal data class PocketCatalogSnapshot(
    val scope: String,
    val libraries: List<KomgaLibrary>,
    val series: List<KomgaSeries>,
    val total: Int,
) {
    fun matches(libraries: List<KomgaLibrary>): Boolean =
        this.libraries.map(KomgaLibrary::id).toSet() == libraries.map(KomgaLibrary::id).toSet()
}

internal class PocketCatalogCache(context: Context) {
    private val directory = File(context.cacheDir, "komga-catalog")
    private val lock = Mutex()
    private val generations = ConcurrentHashMap<String, Long>()
    private var activeScope: String? = null

    var snapshot by mutableStateOf<PocketCatalogSnapshot?>(null)
        private set

    suspend fun activate(scope: String?) = lock.withLock {
        activeScope = scope
        snapshot = null
        if (scope != null) snapshot = withContext(Dispatchers.IO) { read(scope) }
    }

    fun recorder(scope: String, libraries: List<KomgaLibrary>): suspend (List<KomgaSeries>, Int, Boolean) -> Unit {
        val generation = generations[scope] ?: 0L
        return { series, total, finished ->
            val prefix = series.take(MaximumSeries)
            lock.withLock {
                if ((generations[scope] ?: 0L) == generation) {
                    val previous = if (activeScope == scope) snapshot else withContext(Dispatchers.IO) { read(scope) }
                    // A warm refresh starts at page zero; keep the previous longer prefix until it is replaced.
                    if (previous == null || !previous.matches(libraries) || previous.total != total ||
                        finished || prefix.size >= previous.series.size) {
                        val next = PocketCatalogSnapshot(scope, libraries, prefix, total.coerceAtLeast(prefix.size))
                        if (next != previous && withContext(Dispatchers.IO) { write(next) } && activeScope == scope) {
                            snapshot = next
                        }
                    }
                }
            }
        }
    }

    suspend fun size(scope: String): Long = withContext(Dispatchers.IO) { file(scope).length() }

    fun invalidateRecorders(scope: String) {
        generations.compute(scope) { _, current -> (current ?: 0L) + 1L }
    }

    suspend fun clear(scope: String) = lock.withLock {
        invalidateRecorders(scope)
        if (activeScope == scope) snapshot = null
        withContext(Dispatchers.IO) {
            val file = file(scope)
            AtomicFile(file).delete()
            if (file.exists()) throw IOException("无法清除漫画库缓存。")
        }
    }

    private fun file(scope: String) = File(directory, "${localDigest(scope.encodeToByteArray())}.json")

    private fun read(scope: String): PocketCatalogSnapshot? = try {
        val file = file(scope)
        val json = file.takeIf { it.length() <= MaximumBytes }?.readPocketJson()
        if (json?.optInt("format") == Format) {
            val entries = json.getJSONArray("series")
            val series = List(minOf(entries.length(), MaximumSeries)) { entries.getJSONObject(it).cachedSeries() }
                .distinctBy(KomgaSeries::id)
            val libraries = json.getJSONArray("libraries").localObjects().map {
                KomgaLibrary(it.getString("id"), it.getString("name"))
            }
            PocketCatalogSnapshot(scope, libraries, series, json.getInt("total").coerceAtLeast(series.size))
        } else null
    } catch (_: IOException) {
        null
    } catch (_: JSONException) {
        null
    }

    private fun write(snapshot: PocketCatalogSnapshot): Boolean = try {
        val libraries = JSONArray(snapshot.libraries.map { JSONObject().put("id", it.id).put("name", it.name) })
        val series = JSONArray(snapshot.series.map { item ->
            item.copy(summary = item.summary.take(2000)).localJson()
                .put("authors", JSONArray(item.authors.take(40).map { it.take(200) }))
                .put("tags", JSONArray(item.tags.take(80).map { it.take(200) }))
        })
        val json = JSONObject().put("format", Format).put("total", snapshot.total)
            .put("libraries", libraries).put("series", series)
        if (json.toString().encodeToByteArray().size > MaximumBytes) false else {
            file(snapshot.scope).writePocketJson(json)
            true
        }
    } catch (_: IOException) {
        false
    } catch (_: JSONException) {
        false
    }

    private fun JSONObject.cachedSeries(): KomgaSeries = localSeries().copy(
        authors = getJSONArray("authors").let { array -> List(array.length(), array::getString) },
        tags = getJSONArray("tags").let { array -> List(array.length(), array::getString) },
    )

    private companion object {
        const val Format = 1
        const val MaximumSeries = 240
        const val MaximumBytes = 4 * 1024 * 1024L
    }
}

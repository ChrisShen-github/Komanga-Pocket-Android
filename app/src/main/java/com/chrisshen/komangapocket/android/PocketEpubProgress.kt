package com.chrisshen.komangapocket.android

import android.content.Context
import androidx.core.content.edit
import java.time.Instant
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONObject

internal data class PocketEpubResume(val location: EpubLocation?, val recordInitialProgress: Boolean = false)

internal class PocketEpubProgress(context: Context, scope: String, private val client: KomgaClient) {
    private val preferences = context.applicationContext.getSharedPreferences(storeName(scope), Context.MODE_PRIVATE)
    private val requests = networkLocks.computeIfAbsent(scope) { Mutex() }

    suspend fun resume(book: KomgaBook): PocketEpubResume {
        val saved = entry(book.id)?.takeIf { it.revision == book.revision }
        return try {
            val remote = client.epubProgression(book.id)
            val remoteDate = remote?.modified
            if (saved == null) return PocketEpubResume(remote, remote == null && book.progress == null)
            if (remoteDate == saved.modified) return PocketEpubResume(saved.location)
            if (!saved.pending) return PocketEpubResume(remote)
            if (remoteDate == null || remoteDate < saved.modified) return PocketEpubResume(saved.location)
            replace(saved, saved.copy(location = remote.copy(modified = null), modified = remoteDate, pending = false))
            PocketEpubResume(remote)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            PocketEpubResume(saved?.location)
        }
    }

    fun record(book: KomgaBook, location: EpubLocation) {
        if (!book.isTextEpub || location.href.isBlank() || location.progression !in 0.0..1.0) return
        val position = location.copy(modified = null)
        synchronized(preferences) {
            val saved = entry(book.id)
            if (saved?.location == position && saved.revision == book.revision) return
            save(Entry(book.id, book.revision, position, Instant.now(), pending = true))
        }
    }

    suspend fun flush(bookId: String? = null) = requests.withLock {
        val pending = if (bookId == null) {
            preferences.all.values.mapNotNull { parse(it as? String) }.filter(Entry::pending)
        } else listOfNotNull(entry(bookId)?.takeIf(Entry::pending))
        for (record in pending) {
            try {
                val book = client.book(record.bookId)
                if (!book.isTextEpub || book.revision != record.revision) {
                    replace(record, null)
                    continue
                }
                client.writeEpubProgression(record.bookId, record.location, record.modified)
                replace(record, record.copy(pending = false))
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: KomgaException) {
                when (failure.status) {
                    404 -> replace(record, null)
                    409 -> restoreNewerPosition(record)
                }
            } catch (_: Exception) {
                // The next session or foreground transition can submit the saved position.
            }
        }
    }

    private suspend fun restoreNewerPosition(record: Entry) {
        try {
            val remote = client.epubProgression(record.bookId) ?: return
            replace(record, record.copy(location = remote.copy(modified = null),
                modified = remote.modified ?: record.modified, pending = false))
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            // Retain the local position until Komga can return its newer position.
        }
    }

    private fun entry(bookId: String): Entry? = parse(preferences.getString(key(bookId), null))

    private fun replace(old: Entry, replacement: Entry?) {
        synchronized(preferences) {
            if (entry(old.bookId) != old) return
            if (replacement == null) preferences.edit { remove(key(old.bookId)) }
            else save(replacement)
        }
    }

    private fun save(entry: Entry) {
        val locator = entry.location
        val json = JSONObject()
            .put("bookId", entry.bookId)
            .put("revision", entry.revision)
            .put("href", locator.href)
            .put("progression", locator.progression)
            .put("fragment", locator.fragment)
            .put("type", locator.type)
            .put("title", locator.title)
            .put("modified", entry.modified.toString())
            .put("pending", entry.pending)
        preferences.edit { putString(key(entry.bookId), json.toString()) }
    }

    private fun key(bookId: String): String = localDigest(bookId.encodeToByteArray())

    private data class Entry(
        val bookId: String,
        val revision: String?,
        val location: EpubLocation,
        val modified: Instant,
        val pending: Boolean,
    )

    companion object {
        private val networkLocks = ConcurrentHashMap<String, Mutex>()

        suspend fun discard(context: Context, scope: String) {
            networkLocks.computeIfAbsent(scope) { Mutex() }.withLock {
                withContext(Dispatchers.IO) { context.deleteSharedPreferences(storeName(scope)) }
            }
        }

        private fun storeName(scope: String): String = "komga_epub_positions_v1_$scope"

        private fun parse(raw: String?): Entry? = raw?.let {
            runCatching {
                val json = JSONObject(it)
                val progression = json.getDouble("progression")
                check(progression in 0.0..1.0)
                Entry(
                    bookId = json.getString("bookId"),
                    revision = json.optString("revision").takeIf(String::isNotBlank),
                    location = EpubLocation(
                        href = json.getString("href"),
                        progression = progression,
                        fragment = json.optString("fragment").takeIf(String::isNotBlank),
                        type = json.getString("type"),
                        title = json.optString("title").takeIf(String::isNotBlank),
                    ),
                    modified = Instant.parse(json.getString("modified")),
                    pending = json.getBoolean("pending"),
                )
            }.getOrNull()
        }
    }
}

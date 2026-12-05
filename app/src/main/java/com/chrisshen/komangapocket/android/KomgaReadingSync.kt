package com.chrisshen.komangapocket.android

import android.content.Context
import android.util.Base64
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.security.MessageDigest
import java.time.Instant
import java.time.OffsetDateTime
import java.time.format.DateTimeParseException
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong

internal data class KomgaSyncResult(val conflict: KomgaSyncConflict? = null, val pending: Boolean = false)

internal data class KomgaSyncConflict(
    val bookId: String,
    val title: String,
    val local: KomgaProgress,
    val remote: KomgaProgress?,
    internal val token: String,
)

internal class KomgaReadingSync(context: Context, scope: String, private val client: KomgaClient) {
    private val preferences = context.applicationContext.getSharedPreferences("komga_reading_v1_$scope", Context.MODE_PRIVATE)
    private val mutexes = locks.computeIfAbsent(scope) { ScopeLocks() }
    private val epoch = mutexes.epoch.get()
    private val updates = mutexes.updates
    private val network = mutexes.network

    fun current(book: KomgaBook): KomgaProgress? {
        if (mutexes.epoch.get() != epoch) return book.progress
        val saved = entry(book.id)?.takeIf { it.matchesVersion(book) } ?: return book.progress
        val catalog = book.progress
        if (!saved.pending && catalog?.readDate.asInstant().isLaterThan(saved.baseline?.readDate.asInstant())) {
            return catalog
        }
        val position = saved.position ?: return null
        val completed = position.completed || saved.rereading || catalog?.completed == true && saved.pending
        return position.copy(completed = completed)
    }

    fun localResume(book: KomgaBook): KomgaProgress? {
        val saved = entry(book.id)?.takeIf { mutexes.epoch.get() == epoch && it.matchesVersion(book) }
        return if (saved == null) book.progress else saved.position
    }

    fun isPending(book: KomgaBook): Boolean = mutexes.epoch.get() == epoch &&
        entry(book.id)?.let { it.matchesVersion(book) && it.canWrite } == true

    suspend fun prepare(book: KomgaBook): KomgaProgress? = network.withLock {
        val result = attempt { client.progress(book.id) }
        readingOperation {
            val saved = entry(book.id)?.takeIf { it.matchesVersion(book) }
            if (result.isFailure || saved?.pending == true) {
                return@readingOperation if (saved == null) book.progress else saved.position
            }

            val remote = result.getOrNull()
            if (saved?.rereading == true && saved.baseline == remote) return@readingOperation saved.position
            val position = remote?.takeIf { it.page in 1..book.pageCount }
            save(book.id, ReadingRecord(book.title, book.pageCount, position, remote,
                baselineKnown = true, revision = book.revision))
            position
        }
    }

    suspend fun record(book: KomgaBook, page: Int, completed: Boolean = false) {
        if (page !in 1..book.pageCount) return
        readingOperation {
            val previous = entry(book.id)?.takeIf { it.matchesVersion(book) }
            val position = KomgaProgress(page, completed && page == book.pageCount)
            if (previous?.position.matches(position) && previous?.revision == book.revision) return@readingOperation
            if (previous?.pending == true && previous.position?.completed == true && !position.completed) return@readingOperation

            val baselineKnown = previous?.baselineKnown == true || book.progress != null
            val baseline = if (previous?.baselineKnown == true) previous.baseline else book.progress
            val rereading = baseline?.completed == true && !position.completed
            save(
                book.id,
                ReadingRecord(
                    title = book.title,
                    pageCount = book.pageCount,
                    position = position,
                    baseline = baseline,
                    baselineKnown = baselineKnown,
                    pending = !rereading && (previous?.pending == true || !baseline.matches(position)),
                    rereading = rereading,
                    revision = book.revision,
                ),
            )
        }
    }

    suspend fun flush(bookId: String? = null): KomgaSyncResult = network.withLock {
        val bookIds = readingOperation {
            if (bookId != null) listOf(bookId) else pendingBooks()
        }
        var conflict: KomgaSyncConflict? = null
        var failed = false
        for (id in bookIds) {
            val result = syncBook(id) ?: continue
            if (conflict == null) conflict = result.conflict
            failed = failed || result.pending
        }
        KomgaSyncResult(conflict, pending = failed || readingOperation { pendingBooks().isNotEmpty() })
    }

    suspend fun resolve(conflict: KomgaSyncConflict, keepLocal: Boolean): KomgaSyncResult = network.withLock {
        val pending = readingOperation { entry(conflict.bookId) } ?: return@withLock KomgaSyncResult()
        val result = attempt { lookup(conflict.bookId, pending) }
        if (result.isFailure) return@withLock KomgaSyncResult(conflict = conflict, pending = true)

        val state = result.getOrThrow()
        if (state.replaced) {
            finishObsolete(conflict.bookId, pending)
            return@withLock KomgaSyncResult(pending = readingOperation { pendingBooks().isNotEmpty() })
        }
        val remote = state.progress
        val replacement = readingOperation {
            val saved = entry(conflict.bookId) ?: return@readingOperation null
            if (!saved.canWrite) return@readingOperation null
            if (!saved.sameGeneration(pending)) return@readingOperation null
            if (saved.token != conflict.token || remote != conflict.remote) {
                return@readingOperation saved.conflict(conflict.bookId, remote)
            }

            if (!keepLocal) {
                val position = remote?.takeIf { it.page in 1..saved.pageCount }
                save(conflict.bookId, ReadingRecord(saved.title, saved.pageCount, position, remote,
                    baselineKnown = true, revision = saved.revision))
            } else {
                val rereading = remote?.completed == true && saved.position?.completed != true
                save(conflict.bookId, saved.copy(baseline = remote, baselineKnown = true, pending = !rereading, rereading = rereading))
            }
            null
        }
        if (replacement != null) return@withLock KomgaSyncResult(conflict = replacement, pending = true)

        syncBook(conflict.bookId) ?: KomgaSyncResult(pending = readingOperation { pendingBooks().isNotEmpty() })
    }

    private suspend fun syncBook(bookId: String): KomgaSyncResult? {
        val pending = readingOperation { entry(bookId)?.takeIf { it.canWrite } } ?: return null
        val result = attempt { lookup(bookId, pending) }
        if (result.isFailure) return KomgaSyncResult(pending = true)
        val state = result.getOrThrow()
        if (state.replaced) {
            finishObsolete(bookId, pending)
            return null
        }
        val remote = state.progress

        val saved = readingOperation { entry(bookId)?.takeIf { it.canWrite } } ?: return null
        if (!saved.sameGeneration(pending)) return KomgaSyncResult(pending = true)
        val position = requireNotNull(saved.position)
        if (remote.matches(position)) {
            confirm(bookId, remote, saved)
            return null
        }
        val baselineMatches = if (saved.baselineKnown) remote == saved.baseline else remote == null
        if (!baselineMatches || remote?.completed == true && !position.completed) {
            return KomgaSyncResult(conflict = saved.conflict(bookId, remote), pending = true)
        }

        // Komga does not expose an atomic compare-and-set, so re-read and verify the receipt.
        val written = attempt {
            client.writeProgress(bookId, position.page, position.completed)
            client.progress(bookId)
        }
        if (written.isFailure) return KomgaSyncResult(pending = true)
        val receipt = written.getOrNull()
        if (!receipt.matches(position)) {
            val latest = readingOperation { entry(bookId)?.takeIf { it.canWrite } }
            return KomgaSyncResult(conflict = latest?.takeIf { it.sameGeneration(saved) }?.conflict(bookId, receipt),
                pending = latest != null)
        }
        confirm(bookId, receipt, saved)
        return null
    }

    private suspend fun lookup(bookId: String, record: ReadingRecord): RemoteState {
        val revision = record.revision
        val chapter = client.book(bookId)
        if (revision != null && chapter.revision == null) throw KomgaException("无法确认服务器章节版本，请稍后同步。")
        return RemoteState(chapter.progress,
            revision != null && chapter.revision != revision || chapter.pageCount != record.pageCount)
    }

    private suspend fun finishObsolete(bookId: String, expected: ReadingRecord) = readingOperation {
        val latest = entry(bookId)
        if (latest?.token == expected.token) save(bookId, latest.copy(pending = false))
    }

    private suspend fun confirm(bookId: String, remote: KomgaProgress?, expected: ReadingRecord) = readingOperation {
        val latest = entry(bookId) ?: return@readingOperation
        if (!latest.sameGeneration(expected)) return@readingOperation
        val position = latest.position
        val matches = position != null && remote.matches(position)
        val rereading = latest.rereading || remote?.completed == true && position?.completed != true
        save(
            bookId,
            latest.copy(
                position = if (matches) remote else position,
                baseline = remote,
                baselineKnown = true,
                pending = !matches && !rereading && position != null,
                rereading = rereading,
            ),
        )
    }

    private fun entry(bookId: String): ReadingRecord? = parse(preferences.getString(bookId, null))

    private fun pendingBooks(): List<String> = preferences.all.mapNotNull { (id, value) ->
        id.takeIf { parse(value as? String)?.canWrite == true }
    }.sorted()

    private fun save(bookId: String, record: ReadingRecord) {
        val json = JSONObject()
            .put("title", record.title)
            .put("pageCount", record.pageCount)
            .put("position", record.position?.json())
            .put("baseline", record.baseline?.json())
            .put("baselineKnown", record.baselineKnown)
            .put("pending", record.pending)
            .put("rereading", record.rereading)
            .put("token", record.token)
            .put("revision", record.revision)
        if (!preferences.edit().putString(bookId, json.toString()).commit()) {
            throw KomgaStoreException("无法保存本机阅读进度。")
        }
    }

    private suspend fun <T> readingOperation(action: () -> T): T = updates.withLock {
        withContext(Dispatchers.IO) {
            if (mutexes.epoch.get() != epoch) throw CancellationException("Komga account was removed")
            action()
        }
    }

    private data class ReadingRecord(
        val title: String,
        val pageCount: Int,
        val position: KomgaProgress?,
        val baseline: KomgaProgress?,
        val baselineKnown: Boolean = false,
        val pending: Boolean = false,
        val rereading: Boolean = false,
        val token: String = UUID.randomUUID().toString(),
        val revision: String? = null,
    ) {
        // Sending an unfinished final page can mark it complete on Komga.
        val canWrite: Boolean get() = pending && position != null && (position.completed || position.page < pageCount)

        fun conflict(bookId: String, remote: KomgaProgress?) =
            KomgaSyncConflict(bookId, title, requireNotNull(position), remote, token)

        fun matchesVersion(book: KomgaBook): Boolean =
            pageCount == book.pageCount && (revision == null || revision == book.revision)

        fun sameGeneration(other: ReadingRecord): Boolean = pageCount == other.pageCount && revision == other.revision
    }

    private class ScopeLocks(val updates: Mutex = Mutex(), val network: Mutex = Mutex(), val epoch: AtomicLong = AtomicLong())
    private data class RemoteState(val progress: KomgaProgress?, val replaced: Boolean)

    companion object {
        private val locks = ConcurrentHashMap<String, ScopeLocks>()

        suspend fun discard(context: Context, scope: String) {
            val mutexes = locks.computeIfAbsent(scope) { ScopeLocks() }
            mutexes.network.withLock {
                mutexes.updates.withLock {
                    withContext(Dispatchers.IO) {
                        mutexes.epoch.incrementAndGet()
                        context.deleteSharedPreferences("komga_reading_v1_$scope")
                    }
                }
            }
        }

        fun scope(address: String, userId: String): String {
            val digest = MessageDigest.getInstance("SHA-256").digest("$address\u0000$userId".toByteArray())
            return Base64.encodeToString(digest, Base64.URL_SAFE or Base64.NO_WRAP or Base64.NO_PADDING)
        }

        private fun parse(raw: String?): ReadingRecord? {
            if (raw == null) return null
            return runCatching {
                val json = JSONObject(raw)
                val count = json.getInt("pageCount")
                val position = json.optJSONObject("position")?.asProgress()
                check(position == null || position.page in 1..count)
                ReadingRecord(
                    title = json.getString("title"),
                    pageCount = count,
                    position = position,
                    baseline = json.optJSONObject("baseline")?.asProgress(),
                    baselineKnown = json.getBoolean("baselineKnown"),
                    pending = json.getBoolean("pending"),
                    rereading = json.getBoolean("rereading"),
                    token = json.getString("token"),
                    revision = json.optString("revision").takeIf { !json.isNull("revision") && it.isNotBlank() },
                )
            }.getOrNull()
        }

        private fun JSONObject.asProgress() = KomgaProgress(
            page = getInt("page"),
            completed = getBoolean("completed"),
            readDate = optString("readDate").takeIf { it.isNotEmpty() },
        )

        private fun KomgaProgress.json() = JSONObject().put("page", page).put("completed", completed).put("readDate", readDate)

        private fun KomgaProgress?.matches(position: KomgaProgress): Boolean =
            this != null && page == position.page && completed == position.completed

        private fun String?.asInstant(): Instant? {
            if (this == null) return null
            return try {
                OffsetDateTime.parse(this).toInstant()
            } catch (_: DateTimeParseException) {
                null
            }
        }

        private fun Instant?.isLaterThan(other: Instant?): Boolean = this != null && (other == null || isAfter(other))

        private suspend fun <T> attempt(action: suspend () -> T): Result<T> = try {
            Result.success(action())
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            Result.failure(error)
        }
    }
}

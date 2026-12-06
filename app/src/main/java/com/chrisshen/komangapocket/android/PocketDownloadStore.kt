package com.chrisshen.komangapocket.android

import android.content.Context
import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import android.os.Build
import android.util.AtomicFile
import java.io.File
import java.io.IOException
import java.nio.ByteBuffer
import java.util.UUID
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

internal data class PocketDownloadPage(val bytes: Int, val digest: String)

internal class PocketDownloadPageFailure(message: String, val damaged: PocketDownload? = null) : IOException(message)

internal fun KomgaBook.matchesPageVersion(other: KomgaBook): Boolean =
    id == other.id && seriesId == other.seriesId && pageCount == other.pageCount &&
        revision != null && revision == other.revision && isEpub == other.isEpub &&
        canReadImages && other.canReadImages

internal data class PocketDownload(
    val series: KomgaSeries,
    val chapter: KomgaBook,
    val generation: String,
    val pages: Map<Int, PocketDownloadPage> = emptyMap(),
    val queuedAt: Long? = null,
    val outdated: Boolean = false,
    val damaged: Boolean = false,
    val updated: Long = 0L,
) {
    val id: String get() = chapter.id
    val complete: Boolean get() = pages.size == chapter.pageCount
    val totalBytes: Long get() = pages.values.sumOf { it.bytes.toLong() }

    fun matches(book: KomgaBook): Boolean = chapter.matchesPageVersion(book)
}

internal class PocketDownloadStore(context: Context) {
    private val root = File(context.noBackupFilesDir, "komga-downloads")
    private val lock = Mutex()

    suspend fun list(scope: String): List<PocketDownload> = operation {
        directory(scope).listFiles().orEmpty().filter(File::isDirectory).mapNotNull { folder ->
            runCatching { readRecord(folder) }.getOrNull()?.let { verifyPages(folder, it, verifyChecksum = false) }
        }.sortedByDescending(PocketDownload::updated)
    }

    suspend fun inspect(scope: String, id: String, generation: String): PocketDownload? = operation {
        val folder = chapterDirectory(scope, id)
        readRecord(folder)?.takeIf { it.generation == generation }?.let {
            verifyPages(folder, it, verifyChecksum = true)
        }
    }

    suspend fun enqueue(
        scope: String,
        series: KomgaSeries,
        book: KomgaBook,
        replaceOutdated: Boolean,
    ): PocketDownload = operation {
        if (book.seriesId != series.id || !book.canReadImages || book.pageCount > MaxPages || book.revision == null) {
            throw IOException("Komga 没有提供可校验的章节版本。")
        }
        val folder = chapterDirectory(scope, book.id)
        val old = readRecord(folder)
        if (old != null && !old.outdated && old.matches(book)) {
            val checked = verifyPages(folder, old, verifyChecksum = true)
            if (checked.complete) return@operation checked
            return@operation save(folder, checked.copy(queuedAt = checked.queuedAt ?: now(), updated = now()))
        }
        if (old != null && !replaceOutdated) {
            return@operation save(folder, old.copy(outdated = true, queuedAt = null, updated = now()))
        }
        val fresh = PocketDownload(series, book, UUID.randomUUID().toString(), queuedAt = now(), updated = now())
        save(folder, fresh)
        folder.listFiles().orEmpty().filter { it.isDirectory && it.name != fresh.generation }.forEach {
            it.deleteRecursively()
        }
        fresh
    }

    suspend fun savePage(
        scope: String, id: String, generation: String, number: Int, bytes: ByteArray,
    ): PocketDownload? {
        validateImage(bytes)
        return operation {
            val folder = chapterDirectory(scope, id)
            val current = readRecord(folder)?.takeIf {
                it.generation == generation && !it.outdated && it.queuedAt != null
            } ?: return@operation null
            require(number in 1..current.chapter.pageCount)
            currentCoroutineActive()
            val file = AtomicFile(pageFile(folder, current, number))
            val output = file.startWrite()
            try {
                output.write(bytes)
                file.finishWrite(output)
            } catch (failure: Exception) {
                file.failWrite(output)
                throw failure
            }
            val pages = current.pages + (number to PocketDownloadPage(bytes.size, localDigest(bytes)))
            val completed = pages.size == current.chapter.pageCount
            save(folder, current.copy(
                pages = pages, queuedAt = if (completed) null else current.queuedAt,
                damaged = current.damaged && !completed, updated = now(),
            ))
        }
    }

    suspend fun pause(scope: String, id: String, generation: String): PocketDownload? =
        alter(scope, id, generation) { it.copy(queuedAt = null, updated = now()) }

    suspend fun markOutdated(scope: String, id: String, generation: String): PocketDownload? =
        alter(scope, id, generation) { it.copy(outdated = true, queuedAt = null, updated = now()) }

    suspend fun readPage(scope: String, id: String, generation: String, number: Int): ByteArray = operation {
        val folder = chapterDirectory(scope, id)
        val current = readRecord(folder)?.takeIf { it.generation == generation && !it.outdated }
            ?: throw PocketDownloadPageFailure("这份下载已更换版本，请重新打开章节。")
        val expected = current.pages[number] ?: throw PocketDownloadPageFailure("这一页需要重新下载。")
        val file = pageFile(folder, current, number)
        checkedBytes(file, expected)?.let { return@operation it }
        quarantine(file)
        val damaged = save(folder, current.copy(pages = current.pages - number, damaged = true, updated = now()))
        throw PocketDownloadPageFailure("这一页已损坏，可在下载列表中修复。", damaged)
    }

    suspend fun remove(scope: String, id: String, generation: String) = operation {
        val folder = chapterDirectory(scope, id)
        if (readRecord(folder)?.generation != generation) return@operation
        AtomicFile(manifest(folder)).delete()
        folder.deleteRecursively()
        Unit
    }

    suspend fun discardScope(scope: String) = operation { directory(scope).deleteRecursively(); Unit }

    private suspend fun alter(
        scope: String, id: String, generation: String, transform: (PocketDownload) -> PocketDownload,
    ): PocketDownload? = operation {
        val folder = chapterDirectory(scope, id)
        val current = readRecord(folder)?.takeIf { it.generation == generation } ?: return@operation null
        save(folder, transform(current))
    }

    private fun verifyPages(folder: File, entry: PocketDownload, verifyChecksum: Boolean): PocketDownload {
        val invalid = entry.pages.filter { (number, expected) ->
            val file = pageFile(folder, entry, number)
            val damaged = file.length() != expected.bytes.toLong() || verifyChecksum && checkedBytes(file, expected) == null
            if (damaged) quarantine(file)
            damaged
        }.keys
        if (invalid.isEmpty()) return entry
        return save(folder, entry.copy(pages = entry.pages - invalid, damaged = true, updated = now()))
    }

    private fun checkedBytes(file: File, expected: PocketDownloadPage): ByteArray? {
        if (expected.bytes !in 1..MaxPageBytes || file.length() != expected.bytes.toLong()) return null
        return try {
            AtomicFile(file).readFully().takeIf { it.size == expected.bytes && localDigest(it) == expected.digest }
        } catch (_: IOException) {
            null
        }
    }

    private fun quarantine(file: File) {
        if (file.isFile) {
            val quarantine = File(file.parentFile, "${file.name}.damaged")
            if (quarantine.exists()) quarantine.delete()
            if (!file.renameTo(quarantine)) file.delete()
        }
        AtomicFile(file).delete()
    }

    private fun readRecord(folder: File): PocketDownload? {
        val json = manifest(folder).readPocketJson() ?: return null
        val book = json.getJSONObject("chapter").localBook()
        val generation = json.getString("generation")
        if (json.getInt("format") != Format || !book.canReadImages || book.pageCount > MaxPages ||
            book.revision == null || runCatching { UUID.fromString(generation) }.isFailure
        ) throw IOException("下载清单格式无效。")
        val pages = json.getJSONArray("pages").localObjects().associate {
            val number = it.getInt("number")
            val bytes = it.getInt("bytes")
            val hash = it.getString("digest")
            if (number !in 1..book.pageCount || bytes !in 1..MaxPageBytes || !Hash.matches(hash)) {
                throw IOException("下载清单中的页面记录无效。")
            }
            number to PocketDownloadPage(bytes, hash)
        }
        return PocketDownload(
            series = json.getJSONObject("series").localSeries(), chapter = book, generation = generation,
            pages = pages, queuedAt = json.optLong("queuedAt").takeIf { it > 0 },
            outdated = json.optBoolean("outdated"), damaged = json.optBoolean("damaged"), updated = json.getLong("updated"),
        )
    }

    private fun save(folder: File, item: PocketDownload): PocketDownload {
        val pages = JSONArray()
        item.pages.forEach { (number, page) ->
            pages.put(JSONObject().put("number", number).put("bytes", page.bytes).put("digest", page.digest))
        }
        manifest(folder).writePocketJson(JSONObject().put("format", Format)
            .put("series", item.series.localJson()).put("chapter", item.chapter.localJson())
            .put("generation", item.generation).put("pages", pages).put("queuedAt", item.queuedAt)
            .put("outdated", item.outdated).put("damaged", item.damaged).put("updated", item.updated))
        return item
    }

    private fun directory(scope: String) = File(root, localDigest(scope.encodeToByteArray()))
    private fun chapterDirectory(scope: String, id: String) = File(directory(scope), localDigest(id.encodeToByteArray()))
    private fun manifest(folder: File) = File(folder, "manifest.json")
    private fun pageFile(folder: File, item: PocketDownload, number: Int) = File(File(folder, item.generation), "$number.page")
    private fun now(): Long = System.currentTimeMillis()

    private suspend fun currentCoroutineActive() = kotlin.coroutines.coroutineContext.ensureActive()

    private suspend fun <T> operation(action: suspend () -> T): T = withContext(Dispatchers.IO) { lock.withLock { action() } }

    private suspend fun validateImage(bytes: ByteArray) = withContext(Dispatchers.IO) {
        if (bytes.size !in 1..MaxPageBytes) throw IOException("Komga 返回的页面大小无效。")
        if (Build.VERSION.SDK_INT >= 28) {
            val image = ImageDecoder.decodeBitmap(ImageDecoder.createSource(ByteBuffer.wrap(bytes))) { decoder, info, _ ->
                val sample = (maxOf(info.size.width, info.size.height) / 512).coerceAtLeast(1)
                decoder.setTargetSampleSize(sample)
                decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
                decoder.setOnPartialImageListener { false }
            }
            image.recycle()
        } else {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) throw IOException("Komga 返回了损坏的页面。")
            val options = BitmapFactory.Options().apply {
                inSampleSize = Integer.highestOneBit((maxOf(bounds.outWidth, bounds.outHeight) / 512).coerceAtLeast(1))
            }
            val image = BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options)
                ?: throw IOException("Komga 返回了损坏的页面。")
            image.recycle()
        }
    }

    private companion object {
        const val Format = 1
        const val MaxPages = 10_000
        const val MaxPageBytes = 24 * 1024 * 1024
        val Hash = Regex("[0-9a-f]{64}")
    }
}

package com.chrisshen.komangapocket.android

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.AtomicFile
import android.util.LruCache
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import java.io.File
import java.io.IOException
import java.security.MessageDigest
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext

internal class PocketImages(context: Context, private val scope: String, private val client: KomgaClient) {
    private val coverRequests = Semaphore(4)
    private val visibleCoverRequests = MutableStateFlow(0)
    private val coverLocks = Array(64) { Mutex() }
    private val covers = object : LruCache<String, CoverBitmap>(24 * 1024 * 1024) {
        override fun sizeOf(key: String, value: CoverBitmap): Int = value.bitmap.allocationByteCount
    }
    private val cacheRoot = File(context.cacheDir, "komga-pages")
    private val scopeDirectory = scopedDirectory(context, scope)
    @Volatile private var generation = 0L

    fun cachedCover(id: String): ImageBitmap? = covers.get(id)?.image

    suspend fun awaitVisibleCovers() {
        visibleCoverRequests.first { it == 0 }
    }

    suspend fun cover(id: String, onCached: (ImageBitmap) -> Unit = {}): ImageBitmap? {
        val entry = coverFile(id)
        val requestGeneration = generation
        val cached = covers.get(id) ?: readCover(id, entry, requestGeneration)
        if (requestGeneration != generation) return null
        if (cached?.isFresh == true) return cached.image
        cached?.let { onCached(it.image) }

        return coverLock(id).withLock {
            if (requestGeneration != generation) return@withLock null
            // Prewarm saves to disk, so check again if it was fetching when this card appeared.
            val latest = covers.get(id) ?: cached ?: readCover(id, entry, requestGeneration)
            if (requestGeneration != generation) return@withLock null
            if (latest?.isFresh == true) return@withLock latest.image
            if (latest !== cached) latest?.let { onCached(it.image) }
            val bytes = try {
                fetchVisibleCover(id)
            } catch (failure: KomgaException) {
                if (requestGeneration != generation) return@withLock null
                if (latest != null && failure.isTransientCoverFailure()) return@withLock latest.image
                throw failure
            }
            storeCover(id, entry, bytes, requestGeneration, prewarm = false)
                ?: latest?.image?.takeIf { requestGeneration == generation }
        }
    }

    suspend fun prewarmCover(id: String) {
        if (cachedCover(id) != null) return
        val lock = coverLock(id)
        if (!lock.tryLock()) return
        try {
            val requestGeneration = generation
            val entry = coverFile(id)
            val canStore = withContext(Dispatchers.IO) {
                diskLock.withLock { !entry.baseFile.exists() && coverRoomFor(0) }
            }
            if (!canStore || generation != requestGeneration || visibleCoverRequests.value != 0 ||
                coverRequests.availablePermits < 2 ||
                !coverRequests.tryAcquire()) return
            val bytes = try {
                client.cover(id)
            } catch (_: KomgaException) {
                return
            } finally {
                coverRequests.release()
            }
            storeCover(id, entry, bytes, requestGeneration, prewarm = true)
        } finally {
            lock.unlock()
        }
    }

    private fun coverFile(id: String) = AtomicFile(File(scopeDirectory, "${key(id)}.cover"))

    private suspend fun fetchVisibleCover(id: String): ByteArray {
        visibleCoverRequests.update { it + 1 }
        try {
            return coverRequests.withPermit { client.cover(id) }
        } finally {
            visibleCoverRequests.update { it - 1 }
        }
    }

    // Stripes bound the lock count while ensuring visible and prewarm requests for one image serialize.
    private fun coverLock(id: String) = coverLocks[(id.hashCode() and Int.MAX_VALUE) % coverLocks.size]

    private suspend fun readCover(id: String, entry: AtomicFile, requestGeneration: Long): CoverBitmap? =
        withContext(Dispatchers.IO) {
            val stored = diskLock.withLock {
                val receivedAt = entry.baseFile.lastModified()
                readPage(entry, updateAccessTime = false)?.let { it to receivedAt }
            } ?: return@withContext null
            val bitmap = decodeCover(stored.first) ?: return@withContext null
            diskLock.withLock {
                if (generation != requestGeneration) return@withLock null
                covers.get(id)?.takeIf { it.receivedAt >= stored.second }
                    ?: CoverBitmap(bitmap, stored.second).also { covers.put(id, it) }
            }
        }

    private suspend fun storeCover(
        id: String, entry: AtomicFile, bytes: ByteArray, requestGeneration: Long, prewarm: Boolean,
    ): ImageBitmap? = withContext(Dispatchers.IO) {
        val bitmap = decodeCover(bytes) ?: return@withContext null
        diskLock.withLock {
            if (generation != requestGeneration) return@withLock null
            if (prewarm) {
                // A background fill may use free disk space, but never evict a visible cover.
                if (coverRoomFor(bytes.size + digestBytes)) savePage(entry, bytes)
                return@withLock null
            }
            val stored = CoverBitmap(bitmap, System.currentTimeMillis())
            covers.put(id, stored)
            if (savePage(entry, bytes)) trimCache(cacheRoot, ".cover", maximumCoverBytes, maximumCoverFiles)
            stored.image
        }
    }

    private fun coverRoomFor(bytes: Int): Boolean {
        var count = 0
        var occupied = bytes.toLong()
        for (file in cacheRoot.walkTopDown().filter { it.isFile && it.name.endsWith(".cover") }) {
            occupied += file.length()
            if (++count >= maximumCoverFiles || occupied > maximumCoverBytes) return false
        }
        return true
    }

    private class CoverBitmap(val bitmap: Bitmap, val receivedAt: Long) {
        val image = bitmap.asImageBitmap()
        val isFresh: Boolean get() = System.currentTimeMillis() - receivedAt in 0..coverMaxAgeMillis
    }

    suspend fun page(
        book: KomgaBook,
        number: Int,
        load: suspend () -> ByteArray = { client.page(book.id, number) },
    ): ByteArray {
        val name = pageName(book, number) ?: return load()
        val entry = AtomicFile(File(scopeDirectory, name))
        val requestGeneration = generation
        withContext(Dispatchers.IO) {
            diskLock.withLock {
                readPage(entry) ?: legacyPage(scopeDirectory, name)?.let { legacy ->
                    readPage(legacy)?.also { bytes ->
                        if (generation == requestGeneration && savePage(entry, bytes)) legacy.delete()
                    }
                }
            }
        }?.let { return it }
        val bytes = load()
        if (bytes.size in 1..maximumPageBytes) {
            withContext(Dispatchers.IO) {
                diskLock.withLock {
                    if (generation == requestGeneration && savePage(entry, bytes)) {
                        trimCache(cacheRoot, ".page", maximumCacheBytes, maximumCachePages)
                    }
                }
            }
        }
        return bytes
    }

    suspend fun invalidatePage(book: KomgaBook, number: Int) {
        val name = pageName(book, number) ?: return
        withContext(Dispatchers.IO) {
            diskLock.withLock {
                AtomicFile(File(scopeDirectory, name)).delete()
                legacyPage(scopeDirectory, name)?.delete()
            }
        }
    }

    private fun pageName(book: KomgaBook, number: Int): String? {
        val revision = book.revision ?: return null
        return "${key("$scope\n${book.id}\n$revision\n$number")}.page"
    }

    private fun legacyPage(directory: File, name: String): AtomicFile? {
        if (File(directory, ".cleared").exists()) return null
        return AtomicFile(File(cacheRoot, name))
    }

    suspend fun clearCache() = withContext(Dispatchers.IO) {
        diskLock.withLock {
            generation++
            covers.evictAll()
            clearFiles(scopeDirectory)
        }
    }

    private fun savePage(entry: AtomicFile, bytes: ByteArray): Boolean {
        val output = try {
            entry.startWrite()
        } catch (_: IOException) {
            return false
        }
        try {
            output.write(digest(bytes))
            output.write(bytes)
            entry.finishWrite(output)
        } catch (_: IOException) {
            entry.failWrite(output)
            return false
        }
        return true
    }

    private fun trimCache(root: File, suffix: String, maximumBytes: Long, maximumCount: Int) {
        val files = root.walkTopDown().filter { it.isFile && it.name.endsWith(suffix) }.toList()
        var total = files.sumOf(File::length)
        var count = files.size
        if (total <= maximumBytes && count <= maximumCount) return
        for (file in files.sortedBy(File::lastModified)) {
            if (total <= maximumBytes && count <= maximumCount) break
            val length = file.length()
            if (file.delete()) {
                total -= length
                count--
            }
        }
    }

    companion object {
        private val diskLock = Mutex()
        private const val digestBytes = 32
        private const val coverMaxAgeMillis = 24 * 60 * 60 * 1000L
        private const val maximumCoverBytes = 64L * 1024 * 1024
        private const val maximumCoverFiles = 240
        private const val maximumPageBytes = 24 * 1024 * 1024
        private const val maximumCacheBytes = 192L * 1024 * 1024
        private const val maximumCachePages = 400

        private fun digest(bytes: ByteArray): ByteArray = MessageDigest.getInstance("SHA-256").digest(bytes)

        private fun key(value: String): String = digest(value.encodeToByteArray())
            .joinToString("") { (it.toInt() and 0xff).toString(16).padStart(2, '0') }

        private fun scopedDirectory(context: Context, scope: String) = File(context.cacheDir, "komga-pages/account-$scope")

        suspend fun cachedDiskCover(context: Context, scope: String, id: String): ImageBitmap? = withContext(Dispatchers.IO) {
            val entry = AtomicFile(File(scopedDirectory(context, scope), "${key(id)}.cover"))
            val bytes = diskLock.withLock { readPage(entry, updateAccessTime = false) } ?: return@withContext null
            decodeCover(bytes)?.asImageBitmap()
        }

        private fun decodeCover(bytes: ByteArray): Bitmap? {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
            if (bounds.outWidth < 1 || bounds.outHeight < 1) return null
            val longestSide = maxOf(bounds.outWidth, bounds.outHeight)
            return BitmapFactory.decodeByteArray(bytes, 0, bytes.size, BitmapFactory.Options().apply {
                inSampleSize = Integer.highestOneBit((longestSide / 768).coerceAtLeast(1))
            })
        }

        private fun readPage(entry: AtomicFile, updateAccessTime: Boolean = true): ByteArray? {
            if (!entry.baseFile.exists()) return null
            val content = try {
                if (entry.baseFile.length() !in (digestBytes + 1L)..(maximumPageBytes + digestBytes).toLong()) {
                    entry.delete()
                    return null
                }
                entry.readFully()
            } catch (_: IOException) {
                return null
            }
            val bytes = content.copyOfRange(digestBytes, content.size)
            if (!MessageDigest.isEqual(content.copyOf(digestBytes), digest(bytes))) {
                entry.delete()
                return null
            }
            if (updateAccessTime) entry.baseFile.setLastModified(System.currentTimeMillis())
            return bytes
        }

        private fun clearFiles(directory: File) {
            if (!directory.isDirectory && !directory.mkdirs()) throw IOException("无法打开本机缓存。")
            // Files from older versions had no account folder. Skip their lazy migration after an explicit clear.
            File(directory, ".cleared").createNewFile()
            directory.listFiles().orEmpty().filter { it.isFile && it.name != ".cleared" }.forEach {
                if (!it.delete()) throw IOException("部分本机缓存暂时无法清除。")
            }
        }

        suspend fun size(context: Context, scope: String): Long = withContext(Dispatchers.IO) {
            diskLock.withLock { scopedDirectory(context, scope).listFiles().orEmpty().filter(File::isFile).sumOf(File::length) }
        }

        suspend fun clear(context: Context, scope: String) = withContext(Dispatchers.IO) {
            diskLock.withLock { clearFiles(scopedDirectory(context, scope)) }
        }
    }
}

internal fun KomgaException.isTransientCoverFailure(): Boolean =
    isTransportFailure || status == 408 || status == 429 || (status ?: 0) in 500..599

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
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext

internal class PocketImages(context: Context, private val scope: String, private val client: KomgaClient) {
    private val coverRequests = Semaphore(4)
    private val covers = object : LruCache<String, Bitmap>(24 * 1024 * 1024) {
        override fun sizeOf(key: String, value: Bitmap): Int = value.allocationByteCount
    }
    private val cacheRoot = File(context.cacheDir, "komga-pages")
    private val scopeDirectory = scopedDirectory(context, scope)
    @Volatile private var generation = 0L

    fun cachedCover(id: String): ImageBitmap? = covers.get(id)?.asImageBitmap()

    suspend fun cover(id: String): ImageBitmap? = coverRequests.withPermit {
        cachedCover(id)?.let { return@withPermit it }
        val entry = AtomicFile(File(scopeDirectory, "${key(id)}.cover"))
        val requestGeneration = generation
        val stored = withContext(Dispatchers.IO) {
            diskLock.withLock {
                val age = System.currentTimeMillis() - entry.baseFile.lastModified()
                if (age in 0..coverMaxAgeMillis) readPage(entry, updateAccessTime = false) else null
            }
        }
        val bytes = stored ?: client.cover(id)
        withContext(Dispatchers.IO) {
            val bitmap = decodeCover(bytes) ?: return@withContext null
            diskLock.withLock {
                if (generation == requestGeneration) {
                    covers.put(id, bitmap)
                    if (stored == null && savePage(entry, bytes)) {
                        trimCache(cacheRoot, ".cover", 64L * 1024 * 1024, 240)
                    }
                }
            }
            bitmap.asImageBitmap()
        }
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

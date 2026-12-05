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
    private val pageDirectory = File(context.cacheDir, "komga-pages")

    fun cachedCover(id: String): ImageBitmap? = covers.get(id)?.asImageBitmap()

    suspend fun cover(id: String): ImageBitmap? = coverRequests.withPermit {
        cachedCover(id)?.let { return@withPermit it }
        val bytes = client.cover(id)
        withContext(Dispatchers.IO) {
            val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options)
            if (options.outWidth < 1 || options.outHeight < 1) return@withContext null
            val longestSide = maxOf(options.outWidth, options.outHeight)
            val sample = Integer.highestOneBit((longestSide / 768).coerceAtLeast(1))
            val bitmap = BitmapFactory.decodeByteArray(bytes, 0, bytes.size, BitmapFactory.Options().apply {
                inSampleSize = sample
            }) ?: return@withContext null
            covers.put(id, bitmap)
            bitmap.asImageBitmap()
        }
    }

    suspend fun page(book: KomgaBook, number: Int): ByteArray {
        val entry = cacheEntry(book, number) ?: return client.page(book.id, number)
        withContext(Dispatchers.IO) { diskLock.withLock { readPage(entry) } }?.let { return it }
        val bytes = client.page(book.id, number)
        if (bytes.size in 1..maximumPageBytes) {
            withContext(Dispatchers.IO) { diskLock.withLock { savePage(entry, bytes) } }
        }
        return bytes
    }

    suspend fun invalidatePage(book: KomgaBook, number: Int) {
        val entry = cacheEntry(book, number) ?: return
        withContext(Dispatchers.IO) { diskLock.withLock { entry.delete() } }
    }

    private fun cacheEntry(book: KomgaBook, number: Int): AtomicFile? {
        val revision = book.revision ?: return null
        val key = digest("$scope\n${book.id}\n$revision\n$number".encodeToByteArray())
            .joinToString("") { (it.toInt() and 0xff).toString(16).padStart(2, '0') }
        return AtomicFile(File(pageDirectory, "$key.page"))
    }

    private fun readPage(entry: AtomicFile): ByteArray? {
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
        entry.baseFile.setLastModified(System.currentTimeMillis())
        return bytes
    }

    private fun savePage(entry: AtomicFile, bytes: ByteArray) {
        val output = try {
            entry.startWrite()
        } catch (_: IOException) {
            return
        }
        try {
            output.write(digest(bytes))
            output.write(bytes)
            entry.finishWrite(output)
        } catch (_: IOException) {
            entry.failWrite(output)
            return
        }

        val files = pageDirectory.listFiles { file -> file.name.endsWith(".page") }.orEmpty()
        var total = files.sumOf(File::length)
        var count = files.size
        if (total <= maximumCacheBytes && count <= maximumCachePages) return
        for (file in files.sortedBy(File::lastModified)) {
            if (total <= maximumCacheBytes && count <= maximumCachePages) break
            val length = file.length()
            if (file.delete()) {
                total -= length
                count--
            }
        }
    }

    private companion object {
        val diskLock = Mutex()
        const val digestBytes = 32
        const val maximumPageBytes = 24 * 1024 * 1024
        const val maximumCacheBytes = 192L * 1024 * 1024
        const val maximumCachePages = 400

        fun digest(bytes: ByteArray): ByteArray = MessageDigest.getInstance("SHA-256").digest(bytes)
    }
}

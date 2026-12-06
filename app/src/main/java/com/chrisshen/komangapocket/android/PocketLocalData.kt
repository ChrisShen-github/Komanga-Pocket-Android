package com.chrisshen.komangapocket.android

import android.util.AtomicFile
import java.io.File
import java.io.FileNotFoundException
import java.security.MessageDigest
import org.json.JSONArray
import org.json.JSONObject

internal fun localDigest(bytes: ByteArray): String =
    MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") {
        (it.toInt() and 0xff).toString(16).padStart(2, '0')
    }

internal fun File.readPocketJson(): JSONObject? = try {
    JSONObject(AtomicFile(this).readFully().decodeToString())
} catch (_: FileNotFoundException) {
    null
}

internal fun File.writePocketJson(value: JSONObject) {
    val atomic = AtomicFile(this)
    val stream = atomic.startWrite()
    try {
        stream.write(value.toString().encodeToByteArray())
        atomic.finishWrite(stream)
    } catch (failure: Exception) {
        atomic.failWrite(stream)
        throw failure
    }
}

internal fun JSONArray.localObjects(): List<JSONObject> = List(length()) { getJSONObject(it) }

internal fun JSONObject.localSeries(): KomgaSeries = KomgaSeries(
    id = getString("id"),
    title = getString("title"),
    author = optString("author"),
    summary = optString("summary"),
    libraryId = optString("libraryId"),
    bookCount = optInt("bookCount"),
    readCount = optInt("readCount"),
    inProgressCount = optInt("inProgressCount"),
)

internal fun KomgaSeries.localJson(): JSONObject = JSONObject()
    .put("id", id).put("title", title).put("author", author).put("summary", summary)
    .put("libraryId", libraryId).put("bookCount", bookCount).put("readCount", readCount)
    .put("inProgressCount", inProgressCount)

internal fun JSONObject.localBook(): KomgaBook = KomgaBook(
    id = getString("id"),
    seriesId = getString("seriesId"),
    title = getString("title"),
    pageCount = getInt("pageCount"),
    progress = optJSONObject("progress")?.let {
        KomgaProgress(it.getInt("page"), it.getBoolean("completed"), it.optionalString("readDate"))
    },
    revision = optionalString("revision"),
    isEpub = optBoolean("isEpub"),
    epubDivinaCompatible = optBoolean("epubDivinaCompatible"),
)

internal fun KomgaBook.localJson(): JSONObject = JSONObject()
    .put("id", id).put("seriesId", seriesId).put("title", title).put("pageCount", pageCount)
    .put("revision", revision).put("isEpub", isEpub)
    .put("epubDivinaCompatible", epubDivinaCompatible)
    .put("progress", progress?.let {
        JSONObject().put("page", it.page).put("completed", it.completed).put("readDate", it.readDate)
    })

private fun JSONObject.optionalString(key: String): String? = if (isNull(key)) null else getString(key)

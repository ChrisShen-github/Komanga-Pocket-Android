package com.chrisshen.komangapocket.android

import org.json.JSONArray
import org.json.JSONObject
import java.net.URI
import java.net.URISyntaxException
import java.time.Instant
import java.time.format.DateTimeParseException
import java.util.Locale
import kotlin.math.abs

internal data class EpubLink(val href: String, val title: String, val type: String)

internal data class EpubPublication(val readingOrder: List<EpubLink>, val toc: List<EpubLink>)

internal data class EpubLocation(
    val href: String,
    val progression: Double,
    val fragment: String? = null,
    val type: String = "application/xhtml+xml",
    val title: String? = null,
    val modified: Instant? = null,
)

internal data class EpubResource(val mediaType: String, val bytes: ByteArray)

private const val XHTML = "application/xhtml+xml"
private val encodedOctet = Regex("%[0-9a-fA-F]{2}")

internal fun epubResourceType(path: String): String = when (path.substringAfterLast('.').lowercase(Locale.ROOT)) {
    "xhtml", "xht" -> XHTML
    "html", "htm" -> "text/html"
    "css" -> "text/css"
    "svg" -> "image/svg+xml"
    "jpeg", "jpg" -> "image/jpeg"
    "png" -> "image/png"
    "gif" -> "image/gif"
    "webp" -> "image/webp"
    "avif" -> "image/avif"
    "woff2" -> "font/woff2"
    "woff" -> "font/woff"
    "ttf" -> "font/ttf"
    "otf" -> "font/otf"
    else -> "application/octet-stream"
}

internal fun epubResourcePath(value: String): String? {
    val uri = epubUri(value) ?: return null
    if (uri.isAbsolute || uri.rawAuthority != null || uri.rawQuery != null || uri.rawFragment != null) return null
    val path = uri.rawPath ?: return null
    return path.split('/').map { segment ->
        val decoded = epubUri("/$segment")?.path?.removePrefix("/") ?: return null
        if (decoded.isEmpty() || decoded == "." || decoded == ".." || decoded.any {
                it == '/' || it == '\\' || it == '\uFFFD' || it.isISOControl()
            } || encodedOctet.containsMatchIn(decoded)) return null
        // The progression API uses form-style decoding, where a literal + means a space.
        URI(null, null, "/$decoded", null).toASCIIString().removePrefix("/").replace("+", "%2B")
    }.joinToString("/")
}

internal fun parseEpubManifest(value: JSONObject, address: String, bookId: String): EpubPublication {
    val server = URI(address)
    val endpoint = "/api/v1/books/$bookId/resource/"
    val resourcePrefixes = listOf("${server.rawPath.orEmpty().trimEnd('/')}$endpoint", endpoint).distinct()
    val rawOrder = value.optJSONArray("readingOrder") ?: throw KomgaException("Komga 没有返回 EPUB 阅读顺序。")
    val order = buildList {
        for (index in 0 until rawOrder.length()) {
            val entry = rawOrder.optJSONObject(index) ?: continue
            val href = manifestHref(entry.epubText("href"), server, resourcePrefixes)?.substringBefore('#') ?: continue
            add(EpubLink(href, entry.epubText("title").ifBlank { "第 ${index + 1} 节" }, entry.epubText("type").ifBlank { XHTML }))
        }
    }.distinctBy(EpubLink::href)
    if (order.isEmpty()) throw KomgaException("这本 EPUB 暂无可读取的内容。")
    val sections = order.associateBy(EpubLink::href)
    val toc = buildList {
        val queue = ArrayDeque<JSONObject>()
        fun addChildren(items: JSONArray?) {
            if (items == null) return
            for (index in items.length() - 1 downTo 0) {
                items.optJSONObject(index)?.let(queue::addFirst)
            }
        }
        addChildren(value.optJSONArray("toc"))
        while (queue.isNotEmpty()) {
            val item = queue.removeFirst()
            val href = manifestHref(item.epubText("href"), server, resourcePrefixes)
            if (href != null) {
                val section = sections[href.substringBefore('#')]
                if (section != null) add(section.copy(href = href, title = item.epubText("title").ifBlank { section.title }))
            }
            addChildren(item.optJSONArray("children"))
        }
    }.distinctBy(EpubLink::href)
    return EpubPublication(order, toc)
}

internal fun parseEpubLocation(value: JSONObject): EpubLocation? {
    val locator = value.optJSONObject("locator") ?: return null
    val location = epubLocator(locator) ?: return null
    return location.copy(modified = try {
        value.epubText("modified").takeIf(String::isNotBlank)?.let(Instant::parse)
    } catch (_: DateTimeParseException) {
        null
    })
}

internal fun makeEpubProgression(location: EpubLocation, modified: Instant): JSONObject {
    val href = epubResourcePath(location.href) ?: throw KomgaException("EPUB 阅读位置无效。")
    if (!location.progression.isFinite() || location.progression !in 0.0..1.0) throw KomgaException("EPUB 阅读位置无效。")
    val locations = JSONObject().put("progression", location.progression)
    // Komga preserves locator fragments. Store the decoded fragment as a plain anchor id.
    location.fragment?.let(::epubFragment)?.let {
        locations.put("fragments", JSONArray().put(epubUri("#$it")?.fragment))
    }
    val locator = JSONObject().put("href", href).put("type", location.type).put("locations", locations)
    location.title?.takeIf(String::isNotBlank)?.let { locator.put("title", it) }
    return JSONObject()
        .put("modified", modified.toString())
        .put("device", JSONObject().put("id", "komanga-pocket-android").put("name", "Komanga Pocket"))
        .put("locator", locator)
}

internal fun nearestEpubProgression(value: JSONObject, current: EpubLocation): EpubLocation? {
    val positions = value.optJSONArray("positions") ?: return null
    val href = epubResourcePath(current.href) ?: return null
    var nearest: EpubLocation? = null
    var distance = Double.POSITIVE_INFINITY
    for (index in 0 until positions.length()) {
        val position = positions.optJSONObject(index)?.let(::epubLocator) ?: continue
        val difference = abs(position.progression - current.progression)
        if (position.href == href && difference < distance) {
            nearest = position
            distance = difference
        }
    }
    return nearest?.let { current.copy(href = href, progression = it.progression, type = it.type) }
}

private fun epubLocator(locator: JSONObject): EpubLocation? {
    val raw = locator.epubText("href")
    if (raw.isEmpty() || raw.startsWith('/') || raw.contains("://")) return null
    val href = raw.substringBefore('#')
    val path = epubResourcePath(href) ?: if (epubUri(href) == null) {
        // Some Komga versions return literal filenames from inside the archive.
        epubResourcePath(URI(null, null, "/$href", null).rawPath.removePrefix("/"))
    } else null
    val locations = locator.optJSONObject("locations") ?: return null
    val progression = locations.optDouble("progression", 0.0)
    if (path == null || !progression.isFinite() || progression !in 0.0..1.0) return null
    val fragment = locations.optJSONArray("fragments")?.optString(0).orEmpty().ifBlank { raw.substringAfter('#', "") }
    return EpubLocation(path, progression, epubFragment(fragment), locator.epubText("type").ifBlank { XHTML },
        locator.epubText("title").takeIf(String::isNotBlank))
}

private fun manifestHref(value: String, server: URI, prefixes: List<String>): String? {
    val uri = epubUri(value) ?: return null
    if (uri.rawQuery != null || uri.rawUserInfo != null) return null
    val path = uri.rawPath ?: return null
    if (uri.isAbsolute || uri.rawAuthority != null) {
        if (!uri.scheme.equals(server.scheme, ignoreCase = true) ||
            !uri.host.equals(server.host, ignoreCase = true) ||
            uri.effectivePort() != server.effectivePort()) return null
    }
    val rooted = if (path.startsWith('/')) path else "/$path"
    val prefix = prefixes.firstOrNull(rooted::startsWith)
    val relative = when {
        prefix != null -> rooted.removePrefix(prefix)
        path.startsWith('/') || uri.isAbsolute || uri.rawAuthority != null || rooted.startsWith("/api/v1/books/") -> return null
        path.startsWith("resource/") -> path.removePrefix("resource/")
        else -> path
    }
    val resource = epubResourcePath(relative) ?: return null
    return resource + (epubFragment(uri.rawFragment.orEmpty())?.let { "#$it" } ?: "")
}

private fun epubFragment(value: String): String? {
    if (value.isEmpty() || value.length > 1024) return null
    val decoded = epubUri("#$value")?.fragment ?: value
    if (decoded.any { it == '\uFFFD' || it.isISOControl() }) return null
    return URI(null, null, "", null, decoded).toASCIIString().removePrefix("#")
}

private fun epubUri(value: String): URI? {
    if (value.isEmpty() || value.length > 8192 || value.any { it.isISOControl() || it == '\\' }) return null
    return try {
        URI(value)
    } catch (_: URISyntaxException) {
        null
    }
}

private fun URI.effectivePort(): Int = if (port != -1) port else if (scheme.equals("https", ignoreCase = true)) 443 else 80

private fun JSONObject.epubText(name: String): String = (opt(name) as? String).orEmpty()

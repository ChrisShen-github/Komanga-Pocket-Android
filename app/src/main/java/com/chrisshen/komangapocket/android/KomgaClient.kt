package com.chrisshen.komangapocket.android

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import org.json.JSONTokener
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.SocketException
import java.net.SocketTimeoutException
import java.net.URI
import java.net.URISyntaxException
import java.net.URLEncoder
import java.net.UnknownHostException
import java.time.Instant
import java.util.Base64
import java.util.Locale
import javax.net.ssl.SSLException
import kotlin.coroutines.CoroutineContext

class KomgaException(
    message: String,
    val status: Int? = null,
    internal val isTransportFailure: Boolean = false,
) : IOException(message)

internal data class KomgaCollection(val id: String, val name: String)

class KomgaClient(credentials: KomgaCredentials) {
    val address = canonicalAddress(credentials.address)
    private val authorization = makeAuthorization(credentials)
    @Volatile private var legacySeriesList = false
    @Volatile private var legacyBookList = false

    suspend fun connect(): KomgaConnection {
        val account = getObject("api/v2/users/me", Target.Identity)
        val identity = KomgaIdentity(
            id = account.text("id").ifEmpty { invalidResponse() },
            name = account.text("email").ifEmpty { account.text("name") }.ifEmpty { invalidResponse() },
        )
        val libraries = json("api/v1/libraries", Target.Libraries) as? JSONArray ?: invalidResponse()
        return KomgaConnection(identity, libraries.objects().map { library ->
            KomgaLibrary(library.identifier("id"), library.text("name").ifEmpty { invalidResponse() })
        })
    }

    suspend fun series(query: String, page: Int, sortByTitle: Boolean): KomgaSeriesPage =
        seriesPage(query, page, sortByTitle, SERIES_PAGE_SIZE)

    internal suspend fun catalogIndexPage(page: Int): KomgaSeriesPage =
        seriesPage("", page, false, CATALOG_INDEX_PAGE_SIZE)

    internal suspend fun recentSeries(updated: Boolean): List<KomgaSeries> {
        val feed = if (updated) "updated" else "new"
        val result = getObject("api/v1/series/$feed", Target.Listing,
            paging(0, 12, emptyList()) + ("deleted" to "false"))
        return result.pageContent(0).seriesItems()
    }

    internal suspend fun collections(): List<KomgaCollection> {
        val result = getObject("api/v1/collections", Target.Listing, paging(0, 12, emptyList()))
        return result.pageContent(0).objects().mapNotNull { item ->
            val id = runCatching { item.identifier("id") }.getOrNull() ?: return@mapNotNull null
            val name = item.text("name").trim().takeIf(String::isNotEmpty) ?: return@mapNotNull null
            KomgaCollection(id, name)
        }.distinctBy(KomgaCollection::id)
    }

    internal suspend fun collectionSeries(collectionId: String): List<KomgaSeries> {
        val path = "api/v1/collections/${validatedIdentifier(collectionId)}/series"
        val collected = linkedMapOf<String, KomgaSeries>()
        var page = 0
        while (true) {
            val result = getObject(path, Target.Listing, paging(page, 50, emptyList()) + ("deleted" to "false"))
            val content = result.pageContent(page)
            val oldSize = collected.size
            content.seriesItems().forEach { collected.putIfAbsent(it.id, it) }
            page = result.nextPage(page, content) ?: return collected.values.toList()
            if (oldSize == collected.size) invalidResponse()
        }
    }

    private suspend fun seriesPage(query: String, page: Int, sortByTitle: Boolean, pageSize: Int): KomgaSeriesPage {
        if (page < 0) throw KomgaException("漫画库分页无效，请刷新后重试。")
        val search = catalogSearch(query)
        val primarySort = if (sortByTitle) "metadata.titleSort,asc" else "created,desc"
        val parameters = paging(page, pageSize, listOf(primarySort, "name,asc"))
        val body = JSONObject().put("condition", deletedFilter())
        if (search != null) body.put("fullTextSearch", search)
        val legacyParameters = parameters + ("deleted" to "false") +
            listOfNotNull(search?.let { "search" to it })

        val result = list(
            "api/v1/series/list", "api/v1/series", parameters, body, legacyParameters,
            legacy = legacySeriesList, rememberLegacy = { legacySeriesList = true },
        )
        val content = result.pageContent(page)
        val items = content.seriesItems()
        val total = result.optLong("totalElements", page.toLong() * pageSize + items.size)
        return KomgaSeriesPage(items, total.coerceIn(0L, Int.MAX_VALUE.toLong()).toInt(), result.nextPage(page, content))
    }

    suspend fun series(id: String): KomgaSeries {
        val result = getObject("api/v1/series/${validatedIdentifier(id)}", Target.Content)
        if (result.identifier("id") != id) invalidResponse()
        if (result.optBoolean("deleted")) throw KomgaException("这部作品在 Komga 上已不可用。", 404)
        return result.toSeries()
    }

    suspend fun chapters(seriesId: String): List<KomgaBook> {
        val pathId = validatedIdentifier(seriesId)
        val chapters = linkedMapOf<String, KomgaBook>()
        val body = JSONObject().put("condition", equalityFilter("seriesId", seriesId))
        var page = 0
        while (true) {
            val parameters = paging(page, CHAPTER_PAGE_SIZE, listOf("metadata.numberSort,asc"))
            val result = list(
                "api/v1/books/list", "api/v1/series/$pathId/books", parameters, body,
                parameters + ("deleted" to "false"),
                legacy = legacyBookList, rememberLegacy = { legacyBookList = true },
            )
            val content = result.pageContent(page)
            val visible = content.objects().filterNot { it.optBoolean("deleted") }
            val oldCount = chapters.size
            visible.forEach { data ->
                val chapter = data.toBook()
                if (chapter.seriesId != seriesId) invalidResponse()
                chapters.putIfAbsent(chapter.id, chapter)
            }
            page = result.nextPage(page, content) ?: return chapters.values.toList()
            if (chapters.size == oldCount && visible.isNotEmpty()) invalidResponse()
        }
    }

    suspend fun recentlyRead(): List<KomgaBook> {
        val parameters = paging(0, 32, listOf("readProgress.readDate,desc"))
        val condition = JSONObject().put("allOf", JSONArray()
            .put(equalityFilter("readStatus", "IN_PROGRESS"))
            .put(deletedFilter()))
        val result = list(
            "api/v1/books/list", "api/v1/books", parameters, JSONObject().put("condition", condition),
            parameters + ("read_status" to "IN_PROGRESS"),
            legacy = legacyBookList, rememberLegacy = { legacyBookList = true },
        )
        return result.pageContent(0).objects().asSequence()
            .filterNot { it.optBoolean("deleted") }
            .map { it.toBook() }
            .filter { book ->
                book.progress?.let { progress ->
                    !progress.completed && (book.isTextEpub || (book.canReadImages && progress.page in 1..book.pageCount))
                } == true
            }
            .distinctBy { it.seriesId }
            .toList()
    }

    suspend fun cover(seriesId: String): ByteArray = request(
        "api/v1/series/${validatedIdentifier(seriesId)}/thumbnail", Target.Cover,
    )

    suspend fun page(bookId: String, page: Int): ByteArray {
        if (page < 1) throw KomgaException("页码无效，请重新打开章节。")
        return request("api/v1/books/${validatedIdentifier(bookId)}/pages/$page", Target.Page, listOf("convert" to "jpeg"))
    }

    suspend fun book(bookId: String): KomgaBook = bookObject(bookId).toBook()

    suspend fun progress(bookId: String): KomgaProgress? = bookObject(bookId).progress()

    private suspend fun bookObject(bookId: String): JSONObject {
        val book = getObject("api/v1/books/${validatedIdentifier(bookId)}", Target.Content)
        if (book.identifier("id") != bookId) invalidResponse()
        if (book.optBoolean("deleted")) throw KomgaException("这话在 Komga 上已不可用。", 404)
        return book
    }

    suspend fun writeProgress(bookId: String, page: Int, completed: Boolean) {
        if (!completed && page < 1) throw KomgaException("阅读进度无效，请重新打开章节。")
        val body = if (completed) JSONObject().put("completed", true) else JSONObject().put("page", page)
        request("api/v1/books/${validatedIdentifier(bookId)}/read-progress", Target.Progress, body = body, method = "PATCH")
    }

    internal suspend fun epubManifest(bookId: String): EpubPublication = withContext(Dispatchers.IO) {
        val id = validatedIdentifier(bookId)
        val manifest = try {
            getObject("api/v1/books/$id/manifest/epub", Target.EpubManifest)
        } catch (error: KomgaException) {
            if (error.status !in setOf(404, 405)) throw error
            getObject("api/v1/books/$id/manifest", Target.EpubManifest)
        }
        parseEpubManifest(manifest, address, id)
    }

    internal suspend fun epubResource(bookId: String, href: String): EpubResource {
        val path = epubResourcePath(href) ?: throw KomgaException("EPUB 资源路径无效。")
        val resource = requestResponse("api/v1/books/${validatedIdentifier(bookId)}/resource/$path", Target.EpubResource)
        val mediaType = resource.contentType?.substringBefore(';')?.trim()?.lowercase(Locale.ROOT)
        return EpubResource(
            mediaType?.takeUnless { it.isBlank() || it == "application/octet-stream" } ?: epubResourceType(path),
            resource.value,
        )
    }

    internal suspend fun epubProgression(bookId: String): EpubLocation? = withContext(Dispatchers.IO) {
        val response = request("api/v1/books/${validatedIdentifier(bookId)}/progression", Target.EpubProgression)
        if (response.isEmpty()) return@withContext null
        parseEpubLocation(parseJson(response) as? JSONObject ?: invalidResponse()) ?: invalidResponse()
    }

    internal suspend fun writeEpubProgression(bookId: String, location: EpubLocation, modified: Instant) {
        val id = validatedIdentifier(bookId)
        val path = "api/v1/books/$id/progression"
        try {
            request(path, Target.EpubProgression, body = makeEpubProgression(location, modified), method = "PUT")
        } catch (error: KomgaException) {
            // Some books have one position per short section. Komga only accepts positions
            // it can match, so retry a rejected scroll fraction at the nearest known point.
            if (error.status != 400) throw error
            val positions = getObject("api/v1/books/$id/positions", Target.EpubPositions)
            val closest = withContext(Dispatchers.IO) { nearestEpubProgression(positions, location) }
                ?: throw error
            if (closest == location) throw error
            request(path, Target.EpubProgression, body = makeEpubProgression(closest, modified), method = "PUT")
        }
    }

    private suspend fun list(
        path: String,
        legacyPath: String,
        query: List<Pair<String, String>>,
        body: JSONObject,
        legacyQuery: List<Pair<String, String>>,
        legacy: Boolean,
        rememberLegacy: () -> Unit,
    ): JSONObject {
        if (!legacy) {
            try {
                return json(path, Target.Listing, query, body) as? JSONObject ?: invalidResponse()
            } catch (error: KomgaException) {
                if (error.status !in setOf(404, 405, 410, 501)) throw error
            }
        }
        val fallback = json(legacyPath, Target.Listing, legacyQuery) as? JSONObject ?: invalidResponse()
        rememberLegacy()
        return fallback
    }

    private suspend fun getObject(
        path: String,
        target: Target,
        query: List<Pair<String, String>> = emptyList(),
    ): JSONObject = json(path, target, query) as? JSONObject ?: invalidResponse()

    private suspend fun json(
        path: String,
        target: Target,
        query: List<Pair<String, String>> = emptyList(),
        body: JSONObject? = null,
    ): Any = withContext(Dispatchers.IO) {
        val bytes = request(path, target, query, body, method = if (body == null) "GET" else "POST")
        parseJson(bytes)
    }

    private fun parseJson(bytes: ByteArray): Any = try {
        val parser = JSONTokener(bytes.decodeToString())
        val value = parser.nextValue()
        if (parser.nextClean() != '\u0000') invalidResponse()
        value
    } catch (_: JSONException) {
        invalidResponse()
    }

    private suspend fun request(
        path: String,
        target: Target,
        query: List<Pair<String, String>> = emptyList(),
        body: JSONObject? = null,
        method: String = "GET",
    ): ByteArray = requestResponse(path, target, query, body, method).value

    private suspend fun requestResponse(
        path: String,
        target: Target,
        query: List<Pair<String, String>> = emptyList(),
        body: JSONObject? = null,
        method: String = "GET",
    ): Response.Bytes = withContext(Dispatchers.IO) {
        val queryString = query.joinToString("&") { (key, value) -> "${encodeQuery(key)}=${encodeQuery(value)}" }
        val endpoint = URI.create("$address/$path" + if (queryString.isEmpty()) "" else "?$queryString")
        val payload = body?.toString()?.encodeToByteArray()
        try {
            val first = send(endpoint, target, method, payload)
            when (first) {
                is Response.Bytes -> first
                is Response.Redirect -> {
                    if (target == Target.EpubResource) refusedRedirect()
                    when (val second = send(trailingSlashRedirect(endpoint, first.location), target, method, payload)) {
                        is Response.Bytes -> second
                        is Response.Redirect -> refusedRedirect()
                    }
                }
            }
        } catch (error: KomgaException) {
            throw error
        } catch (_: SocketTimeoutException) {
            ensureActive()
            throw KomgaException("连接 Komga 超时。请确认服务器在线后重试。", isTransportFailure = true)
        } catch (_: SSLException) {
            ensureActive()
            throw KomgaException("无法建立安全连接。请检查服务器的 HTTPS 证书。")
        } catch (error: IOException) {
            ensureActive()
            throw KomgaException(
                "无法连接到 Komga。请检查服务器地址和网络。",
                isTransportFailure = error is SocketException || error is UnknownHostException,
            )
        }
    }

    private suspend fun send(endpoint: URI, target: Target, method: String, body: ByteArray?): Response =
        suspendCancellableCoroutine { continuation ->
            val connection = endpoint.toURL().openConnection() as HttpURLConnection
            // A superseded search or prefetch must release its socket while a read is in flight.
            continuation.invokeOnCancellation { connection.disconnect() }
            val outcome = try {
                Result.success(readResponse(connection, target, method, body, continuation.context))
            } catch (failure: Exception) {
                Result.failure(failure)
            } finally {
                connection.disconnect()
            }
            continuation.resumeWith(outcome)
        }

    private fun readResponse(
        connection: HttpURLConnection,
        target: Target,
        method: String,
        body: ByteArray?,
        context: CoroutineContext,
    ): Response {
        context.ensureActive()
        connection.requestMethod = method
        connection.instanceFollowRedirects = false
        connection.useCaches = false
        connection.connectTimeout = TIMEOUT_MS
        connection.readTimeout = TIMEOUT_MS
        connection.setRequestProperty("Accept", target.accept)
        connection.setRequestProperty(authorization.first, authorization.second)
        if (body != null) {
            connection.doOutput = true
            connection.setFixedLengthStreamingMode(body.size)
            connection.setRequestProperty("Content-Type", "application/json")
            context.ensureActive()
            connection.outputStream.use { it.write(body) }
        }

        context.ensureActive()
        val status = connection.responseCode
        context.ensureActive()
        if (status in 300..399) return Response.Redirect(connection.getHeaderField("Location"))
        if (status == 204 && (method == "PATCH" || target == Target.EpubProgression)) return Response.Bytes(ByteArray(0), null)
        if (status != 200 || method == "PATCH" || method == "PUT") throw statusError(status, target)
        if (target.isImage && connection.contentType?.startsWith("image/", ignoreCase = true) != true) invalidResponse()
        val size = connection.getHeaderFieldLong("Content-Length", -1)
        if (size > target.maxBytes) oversizedResponse()
        val bytes = connection.inputStream.use { input ->
            val output = ByteArrayOutputStream(size.takeIf { it >= 0 }?.toInt() ?: 8 * 1024)
            val buffer = ByteArray(8 * 1024)
            while (true) {
                context.ensureActive()
                val count = input.read(buffer)
                if (count < 0) break
                if (output.size() + count > target.maxBytes) oversizedResponse()
                output.write(buffer, 0, count)
            }
            output.toByteArray()
        }
        if (bytes.isEmpty()) invalidResponse()
        return Response.Bytes(bytes, connection.contentType)
    }

    private sealed interface Response {
        data class Bytes(val value: ByteArray, val contentType: String?) : Response
        data class Redirect(val location: String?) : Response
    }

    private enum class Target(
        val maxBytes: Int = 4 * 1024 * 1024,
        val isImage: Boolean = false,
        val accept: String = if (isImage) "image/*" else "application/json",
    ) {
        Identity, Libraries, Listing, Content, Progress,
        Cover(8 * 1024 * 1024, true), Page(24 * 1024 * 1024, true),
        EpubManifest(accept = "application/webpub+json, application/json"),
        EpubProgression(accept = "application/vnd.readium.progression+json, application/json"),
        EpubPositions(8 * 1024 * 1024, accept = "application/vnd.readium.position-list+json, application/json"),
        EpubResource(24 * 1024 * 1024, accept = "*/*"),
    }

    private fun statusError(status: Int, target: Target): KomgaException {
        val message = when (status) {
            401 -> "Komga 未接受登录凭据。请检查账号、密码或 API Key。"
            403 -> when (target) {
                Target.Identity -> "Komga 拒绝了这次登录。请检查账号权限。"
                Target.Libraries -> "账号已验证。请检查这个账号的漫画库访问权限。"
                Target.Page -> "Komga 拒绝读取页图。请检查账号的在线阅读权限。"
                Target.EpubManifest, Target.EpubResource -> "Komga 拒绝读取 EPUB。请检查账号的在线阅读权限。"
                else -> "Komga 拒绝访问这项内容。请检查账号的漫画库权限。"
            }
            400, 422 -> when (target) {
                Target.Page -> "这页在 Komga 上不可用。"
                Target.Progress -> "Komga 未接受这次进度更新。请重新打开漫画后再试。"
                else -> "Komga 未接受请求。请检查服务器版本后重试。"
            }
            404, 405, 410, 501 -> when (target) {
                Target.Identity, Target.Libraries, Target.Listing -> "找不到可用的 Komga API。请检查服务器地址、安装路径和版本。"
                Target.Page -> "这页在 Komga 上不可用。"
                else -> "这项内容在 Komga 上已不可用。"
            }
            408, 504 -> "连接 Komga 超时。请确认服务器在线后重试。"
            else -> "Komga 返回 HTTP $status。请检查服务器状态后重试。"
        }
        return KomgaException(message, status)
    }

    private companion object {
        const val SERIES_PAGE_SIZE = 40
        const val CATALOG_INDEX_PAGE_SIZE = 100
        const val CHAPTER_PAGE_SIZE = 100
        const val TIMEOUT_MS = 15_000

        fun paging(page: Int, size: Int, sorts: List<String>): List<Pair<String, String>> =
            listOf("page" to page.toString(), "size" to size.toString()) + sorts.map { "sort" to it }

        fun encodeQuery(value: String): String = URLEncoder.encode(value, "UTF-8")

        fun deletedFilter(): JSONObject = JSONObject().put("deleted", JSONObject().put("operator", "isFalse"))

        fun equalityFilter(name: String, value: String): JSONObject =
            JSONObject().put(name, JSONObject().put("operator", "is").put("value", value))

        fun invalidAddress(): Nothing = throw KomgaException("请输入有效的 Komga 地址，可包含端口和反向代理路径。")

        fun canonicalAddress(input: String): String {
            val supplied = input.trim()
            if (supplied.isEmpty() || supplied.startsWith('/') || '\\' in supplied || supplied.any { it.isISOControl() }) invalidAddress()
            val absolute = if ("://" in supplied) supplied else "https://$supplied"
            val uri = try { URI(absolute) } catch (_: URISyntaxException) { invalidAddress() }
            val scheme = uri.scheme?.lowercase(Locale.ROOT) ?: invalidAddress()
            val host = uri.host?.lowercase(Locale.ROOT) ?: invalidAddress()
            if (scheme !in setOf("http", "https") || uri.rawUserInfo != null || uri.rawQuery != null || uri.rawFragment != null) invalidAddress()
            if (uri.port != -1 && uri.port !in 1..65535) invalidAddress()
            val path = uri.rawPath.orEmpty().trimEnd('/')
            if (path.split('/').any { segment ->
                    val decoded = URI("/$segment").path.removePrefix("/")
                    decoded == "." || decoded == ".." || decoded.any { it == '/' || it == '\\' || it.isISOControl() }
                }) invalidAddress()
            val port = if (uri.port == -1 || uri.port == defaultPort(scheme)) "" else ":${uri.port}"
            val authority = if (':' in host && !host.startsWith('[')) "[$host]" else host
            return URI("$scheme://$authority$port$path").toASCIIString()
        }

        fun defaultPort(scheme: String?): Int = if (scheme == "https") 443 else 80

        fun trailingSlashRedirect(original: URI, location: String?): URI {
            val redirect = try { original.resolve(location ?: refusedRedirect()) }
            catch (_: IllegalArgumentException) { refusedRedirect() }
            val samePort = redirect.port.takeIf { it >= 0 } ?: defaultPort(redirect.scheme)
            val originalPort = original.port.takeIf { it >= 0 } ?: defaultPort(original.scheme)
            if (!original.scheme.equals(redirect.scheme, ignoreCase = true) || !original.host.equals(redirect.host, ignoreCase = true) ||
                samePort != originalPort || redirect.rawUserInfo != null || redirect.rawFragment != null ||
                redirect.rawPath != "${original.rawPath}/" || redirect.rawQuery != original.rawQuery
            ) refusedRedirect()
            return redirect
        }

        fun makeAuthorization(credentials: KomgaCredentials): Pair<String, String> = when (credentials.auth) {
            KomgaAuth.Password -> {
                val username = credentials.username.trim()
                if (username.isEmpty() || ':' in username || username.any { it.isISOControl() } || credentials.secret.isEmpty()) {
                    throw KomgaException("请输入有效的 Komga 账号和密码。")
                }
                val encoded = Base64.getEncoder().encodeToString("$username:${credentials.secret}".encodeToByteArray())
                "Authorization" to "Basic $encoded"
            }
            KomgaAuth.ApiKey -> {
                val key = credentials.secret.trim()
                if (key.isEmpty() || key.any { it.code !in 33..126 }) throw KomgaException("请输入有效的 Komga API Key。")
                "X-API-Key" to key
            }
        }
    }
}

private fun JSONObject.toSeries(): KomgaSeries {
    val metadata = optJSONObject("metadata") ?: invalidResponse()
    val books = optJSONObject("booksMetadata")
    val authors = books?.optJSONArray("authors")?.objects().orEmpty()
    val writers = authors.filter { it.text("role").equals("writer", ignoreCase = true) }
    val names = writers.ifEmpty { authors }.mapNotNull { it.text("name").ifEmpty { null } }.distinct()
    val allNames = authors.mapNotNull { it.text("name").ifEmpty { null } }.distinct()
    val tags = (metadata.optJSONArray("tags").stringValues() + books?.optJSONArray("tags").stringValues()).distinct()
    return KomgaSeries(
        id = identifier("id"),
        title = metadata.text("title").ifEmpty { text("name") }.ifEmpty { invalidResponse() },
        author = names.joinToString("、"),
        summary = metadata.text("summary").ifEmpty { books?.text("summary").orEmpty() },
        libraryId = identifier("libraryId"),
        bookCount = optInt("booksCount").coerceAtLeast(0),
        readCount = optInt("booksReadCount").coerceAtLeast(0),
        inProgressCount = optInt("booksInProgressCount").coerceAtLeast(0),
        authors = allNames,
        tags = tags,
    )
}

private fun JSONObject.toBook(): KomgaBook {
    val metadata = optJSONObject("metadata") ?: invalidResponse()
    val media = optJSONObject("media") ?: invalidResponse()
    val hash = text("fileHash")
    val modified = text("fileLastModified")
    val revision = if (hash.isEmpty() && modified.isEmpty()) null else JSONArray().put(hash).put(modified).put(optLong("sizeBytes", -1)).toString()
    val isEpub = media.text("mediaType").equals("application/epub+zip", ignoreCase = true) ||
        media.text("mediaProfile").equals("EPUB", ignoreCase = true)
    val epubDivinaCompatible = media.optBoolean("epubDivinaCompatible")
    return KomgaBook(
        id = identifier("id"),
        seriesId = identifier("seriesId"),
        title = metadata.text("title").ifEmpty { text("name") }.ifEmpty { invalidResponse() },
        pageCount = media.optInt("pagesCount").coerceAtLeast(0),
        progress = progress(acceptPageZero = isEpub && !epubDivinaCompatible),
        revision = revision,
        isEpub = isEpub,
        epubDivinaCompatible = epubDivinaCompatible,
    )
}

private fun JSONObject.progress(acceptPageZero: Boolean = false): KomgaProgress? {
    val value = optJSONObject("readProgress") ?: return null
    val page = value.optInt("page", -1)
    val completed = value.optBoolean("completed")
    if (!completed && page < (if (acceptPageZero) 0 else 1)) return null
    return KomgaProgress(page.coerceAtLeast(1), completed,
        value.text("readDate").ifEmpty { value.text("lastModified") }.ifEmpty { null })
}

private fun JSONObject.text(field: String): String = (opt(field) as? String)?.trim().orEmpty()

// Komga indexes authors explicitly but its default series search uses only title fields.
private fun catalogSearch(query: String): String? {
    val trimmed = query.trim().ifEmpty { return null }
    val literal = trimmed.replace("\\", "\\\\").replace("\"", "\\\"")
    return "(title:\"$literal\" OR author:\"$literal\" OR tag:\"$literal\")"
}

private fun JSONArray?.stringValues(): List<String> = this?.let { array ->
    (0 until array.length()).mapNotNull { index ->
        (array.opt(index) as? String)?.trim()?.takeIf(String::isNotEmpty)
    }
}.orEmpty()

private val validIdentifier = Regex("[A-Za-z0-9_-]+")

private fun validatedIdentifier(value: String): String = value.takeIf(validIdentifier::matches)
    ?: throw KomgaException("Komga 返回了无效的内容编号。")

private fun JSONObject.identifier(field: String): String = validatedIdentifier(text(field))

private fun JSONArray.objects(): List<JSONObject> = List(length()) { index -> optJSONObject(index) ?: invalidResponse() }

private fun JSONArray.seriesItems(): List<KomgaSeries> = objects().filterNot { it.optBoolean("deleted") }.map { it.toSeries() }

private fun JSONObject.pageContent(page: Int): JSONArray {
    if (!isNull("number") && optInt("number", -1) != page) invalidResponse()
    return optJSONArray("content") ?: invalidResponse()
}

private fun JSONObject.nextPage(page: Int, content: JSONArray): Int? {
    if (content.length() == 0 || optBoolean("last") || page == Int.MAX_VALUE) return null
    val totalPages = optInt("totalPages", -1)
    val next = page + 1
    return if (totalPages >= 0) next.takeIf { it < totalPages } else next.takeIf { !isNull("last") }
}

private fun invalidResponse(): Nothing = throw KomgaException("服务器响应与 Komga 格式不符。请检查地址是否指向 Komga。")

private fun oversizedResponse(): Nothing = throw KomgaException("Komga 返回的内容过大。请刷新后重试。")

private fun refusedRedirect(): Nothing = throw KomgaException("服务器把请求转到了其他地址。请填写可直接访问 Komga 的地址。")

package com.chrisshen.komangapocket.android

import android.app.Application
import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.util.LruCache
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import java.util.UUID
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch

internal sealed interface PocketLoad<out T> {
    data object Loading : PocketLoad<Nothing>
    data class Ready<T>(val value: T) : PocketLoad<T>
    data class Failed(val message: String) : PocketLoad<Nothing>
}

internal data class PocketResume(val series: KomgaSeries, val chapter: KomgaBook)

internal data class PocketHomeData(
    val recent: List<KomgaSeries>,
    val resume: List<PocketResume>,
    val updated: List<KomgaSeries> = emptyList(),
    val collections: List<KomgaCollection> = emptyList(),
)

internal data class PocketDetailData(
    val series: KomgaSeries,
    val chapters: PocketLoad<List<KomgaBook>>,
    val refreshing: Boolean = false,
    val refreshError: String? = null,
    val chapterOrderKnown: Boolean = true,
)

internal class PocketReading(
    val session: PocketOnline,
    val series: KomgaSeries,
    val chapter: KomgaBook,
    val startPage: Int,
    val download: PocketDownload? = null,
    chapters: List<KomgaBook> = emptyList(),
) {
    var completedHere by mutableStateOf(false)
    var chapters by mutableStateOf(chapters)

    fun adjacentChapter(offset: Int): KomgaBook? {
        val readable = chapters.filter { it.canReadImages || it.isTextEpub }
        val current = readable.indexOfFirst { it.id == chapter.id }
        return if (current >= 0) readable.getOrNull(current + offset) else null
    }
}

internal class PocketEpubReading(
    val session: PocketOnline,
    val chapter: KomgaBook,
    val publication: EpubPublication,
    val resume: PocketEpubResume,
)

internal class PocketCatalogList(
    private val client: KomgaClient,
    private val query: CatalogQuery,
    private val recordCatalog: (suspend (List<KomgaSeries>, Int, Boolean) -> Unit)? = null,
) {
    var series by mutableStateOf<List<KomgaSeries>>(emptyList())
        private set
    var total by mutableStateOf<Int?>(null)
        private set
    var nextPage by mutableStateOf<Int?>(0)
        private set
    var loading by mutableStateOf(false)
        private set
    var error by mutableStateOf<String?>(null)
        private set

    suspend fun loadNext() {
        val number = nextPage ?: return
        if (loading) return
        loading = true
        error = null
        try {
            val page = client.series(query.text, number, sortByTitle = false)
            val merged = (series + page.items).distinctBy(KomgaSeries::id)
            val next = page.nextPage?.takeIf { it > number }
            if (next != null && merged.size == series.size) {
                throw KomgaException("漫画库分页未更新，请重试。")
            }
            series = merged
            total = page.total
            nextPage = next
            recordCatalog?.invoke(series, page.total, nextPage == null)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (failure: Exception) {
            error = failure.komgaMessage("漫画库加载失败，请重试。")
        } finally {
            loading = false
        }
    }
}

internal class PocketOnline(
    val client: KomgaClient,
    val connection: KomgaConnection,
    context: Context,
    private val catalogCache: PocketCatalogCache? = null,
) {
    val scope = KomgaReadingSync.scope(client.address, connection.identity.id)
    val images = PocketImages(context, scope, client)
    val sync = KomgaReadingSync(context, scope, client)
    val epubProgress = PocketEpubProgress(context, scope, client)
    var catalogIndex by mutableStateOf(PocketCatalogIndex(client))
        private set
    var readingRevision by mutableIntStateOf(0)
    var catalogRevision by mutableIntStateOf(0)
        private set
    private val catalogViews = LruCache<CatalogQuery, PocketCatalogList>(6)

    fun catalog(query: CatalogQuery): PocketCatalogList = catalogViews.get(query) ?: run {
        val recorder = if (query == CatalogQuery("")) catalogCache?.recorder(scope, connection.libraries) else null
        PocketCatalogList(client, query, recorder).also { catalogViews.put(query, it) }
    }

    fun clearCatalogCache() {
        catalogCache?.invalidateRecorders(scope)
        catalogViews.evictAll()
        catalogIndex = PocketCatalogIndex(client)
        catalogRevision++
    }
}

internal class PocketModel(private val app: Application) : AndroidViewModel(app) {
    val settings = PocketSettings(app)
    val downloads = (app as PocketApplication).downloads
    val localCollection = PocketLocalCollection(app, viewModelScope)
    private val catalogCache = PocketCatalogCache(app)
    val chapterCache = PocketChapterCache(app)
    private val serverStore = KomgaStore(app)
    private val connectivity = app.getSystemService(ConnectivityManager::class.java)
    private val networkChanges = object : ConnectivityManager.NetworkCallback() {
        override fun onAvailable(network: Network) {
            viewModelScope.launch { returnToForeground() }
        }
    }
    private var homeJob: Job? = null
    private var detailJob: Job? = null
    private var openingJob: Job? = null
    private var scheduledSync: Job? = null
    private var scheduledEpubSync: Job? = null
    private var openingGeneration = 0L

    var online by mutableStateOf<PocketOnline?>(null)
        private set
    private var savedConnections by mutableStateOf(SavedKomgaConnections())
    val savedServer: SavedKomgaServer? get() = savedConnections.active
    val savedServers: List<SavedKomgaServer> get() = savedConnections.profiles
    val cachedCatalog: PocketCatalogSnapshot? get() = catalogCache.snapshot?.takeIf { it.scope == activeAccountScope() }
    var connecting by mutableStateOf(true)
        private set
    var connectionError by mutableStateOf<String?>(null)
        private set
    var serverManagementError by mutableStateOf<String?>(null)
        private set
    var completedConnectionId by mutableStateOf<String?>(null)
        private set
    var home by mutableStateOf<PocketLoad<PocketHomeData>>(PocketLoad.Loading)
        private set
    var homeRefreshing by mutableStateOf(false)
        private set
    var detail by mutableStateOf<PocketDetailData?>(null)
        private set
    var reading by mutableStateOf<PocketReading?>(null)
        private set
    var epubReading by mutableStateOf<PocketEpubReading?>(null)
        private set
    var openingReader by mutableStateOf(false)
        private set
    var problem by mutableStateOf<String?>(null)
        private set
    var syncPending by mutableStateOf(false)
        private set
    var syncConflict by mutableStateOf<KomgaSyncConflict?>(null)
        private set
    var showSyncConflict by mutableStateOf(false)
        private set

    init {
        connectivity?.registerDefaultNetworkCallback(networkChanges)
        viewModelScope.launch {
            try {
                savedConnections = serverStore.load()
                savedServer?.let { activate(connectSaved(it)) }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                connectionError = failure.komgaMessage("无法恢复 Komga 连接，请重试或重新登录。")
            } finally {
                connecting = false
            }
        }
    }

    fun connect(credentials: KomgaCredentials) = changeServer {
        val client = KomgaClient(credentials)
        val connection = client.connect()
        val canonical = KomgaCredentials(client.address, credentials.auth, credentials.username, credentials.secret)
        savedConnections = serverStore.save(canonical, connection.identity)
        activate(PocketOnline(client, connection, app, catalogCache))
        completedConnectionId = UUID.randomUUID().toString()
    }

    fun reconnect() {
        val saved = savedServer ?: return
        changeServer { activate(connectSaved(saved)) }
    }

    fun selectServer(id: String) {
        val selected = savedServers.firstOrNull { it.id == id } ?: return
        if (savedServer?.id == id && online != null) return
        changeServer(managing = true) {
            val session = try {
                connectSaved(selected)
            } catch (failure: KomgaException) {
                if (online != null || !failure.isTransportFailure) throw failure
                savedConnections = serverStore.select(id)
                activate(null)
                connectionError = "服务器暂时不可用，已切换到该服务器的本机资料。"
                return@changeServer
            }
            savedConnections = serverStore.select(id)
            activate(session)
        }
    }

    fun renameServer(id: String, name: String) = changeServer(managing = true) {
        savedConnections = serverStore.rename(id, name)
    }

    fun removeServer(id: String) {
        val removed = savedServers.firstOrNull { it.id == id } ?: return
        changeServer(managing = true) {
            val wasActive = savedServer?.id == id
            savedConnections = serverStore.remove(id)
            if (wasActive) activate(null)
            if (savedServers.none { it.scope == removed.scope }) discardLocalAccount(removed.scope)
            if (wasActive) {
                val next = savedServer ?: return@changeServer
                try {
                    activate(connectSaved(next))
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (failure: Exception) {
                    connectionError = failure.komgaMessage("无法连接下一个服务器，请重试。")
                }
            }
        }
    }

    fun clearConnectionError() {
        connectionError = null
        serverManagementError = null
    }

    private fun changeServer(managing: Boolean = false, operation: suspend () -> Unit) {
        if (connecting) return
        connecting = true
        if (managing) serverManagementError = null else clearConnectionError()
        viewModelScope.launch {
            try {
                operation()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                val error = failure.komgaMessage("服务器操作失败，请检查地址和登录信息后重试。")
                if (managing) serverManagementError = error else connectionError = error
            } finally {
                connecting = false
            }
        }
    }

    private suspend fun connectSaved(server: SavedKomgaServer): PocketOnline {
        val client = KomgaClient(server.credentials)
        val connection = client.connect()
        if (connection.identity.id != server.identity.id) {
            throw KomgaStoreException("保存的登录信息对应了其他账号，请重新登录。")
        }
        return PocketOnline(client, connection, app, catalogCache)
    }

    private fun activate(session: PocketOnline?) {
        homeJob?.cancel()
        homeJob = null
        homeRefreshing = false
        scheduledSync?.cancel()
        scheduledSync = null
        scheduledEpubSync?.cancel()
        scheduledEpubSync = null
        closeDetail()
        reading = null
        epubReading = null
        online = session
        home = PocketLoad.Loading
        syncPending = false
        syncConflict = null
        showSyncConflict = false
        if (session != null) {
            connectionError = null
            reloadHome()
            flushProgress()
        }
    }

    init {
        viewModelScope.launch {
            snapshotFlow { activeAccountScope() }.collectLatest { catalogCache.activate(it) }
        }
        viewModelScope.launch {
            snapshotFlow {
                val account = activeAccountScope()
                account to online?.takeIf { it.scope == account }?.client
            }.collectLatest { (account, client) ->
                coroutineScope {
                    launch { downloads.activate(account, client) }
                    launch { localCollection.activate(account) }
                }
            }
        }
    }

    private fun activeAccountScope(): String? = savedServer?.let {
        KomgaReadingSync.scope(it.credentials.address, it.identity.id)
    } ?: online?.scope

    private suspend fun discardLocalAccount(serverScope: String) {
        for (purge in listOf<suspend () -> Unit>(
            { downloads.forget(serverScope) }, { localCollection.forget(serverScope) },
            { KomgaReadingSync.discard(app, serverScope) },
            { PocketEpubProgress.discard(app, serverScope) },
            { PocketImages.clear(app, serverScope) },
            { catalogCache.clear(serverScope) },
            { chapterCache.clear(serverScope) },
        )) {
            try {
                purge()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                problem = "登录已移除，有些本机资料暂时无法删除。"
            }
        }
    }

    suspend fun cacheSize(scope: String): Long =
        PocketImages.size(app, scope) + catalogCache.size(scope) + chapterCache.size(scope)

    suspend fun clearCache(scope: String) {
        val session = online?.takeIf { it.scope == scope }
        if (scope != activeAccountScope()) return
        catalogCache.clear(scope)
        chapterCache.clear(scope)
        if (session != null) session.images.clearCache() else PocketImages.clear(app, scope)
        if (online === session && session != null) {
            session.clearCatalogCache()
            homeJob?.cancel()
            homeJob = null
            homeRefreshing = false
            home = PocketLoad.Loading
            reloadHome()
        }
    }

    fun refreshHome() {
        if (online == null || homeJob?.isActive == true) return
        homeRefreshing = true
        reloadHome()
    }

    fun reloadHome() {
        val session = online ?: return
        if (homeJob?.isActive == true) return
        if (home !is PocketLoad.Ready) home = PocketLoad.Loading
        homeJob = viewModelScope.launch {
            val result = try {
                coroutineScope {
                    val books = async {
                        optionalHomeFeed { session.client.recentSeries(updated = false) }
                            ?: session.client.series("", 0, false).items.take(12)
                    }
                    val resume = async { serverResume(session) }
                    val updated = async { optionalHomeFeed { session.client.recentSeries(updated = true) }.orEmpty() }
                    val collections = async { optionalHomeFeed { session.client.collections() }.orEmpty() }
                    val previous = (home as? PocketLoad.Ready)?.value
                    val initial = PocketHomeData(books.await(), resume.await(), previous?.updated.orEmpty(),
                        previous?.collections.orEmpty())
                    if (online === session) home = PocketLoad.Ready(initial)
                    PocketLoad.Ready(initial.copy(updated = updated.await(), collections = collections.await()))
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                PocketLoad.Failed(failure.komgaMessage("首页加载失败，请重试。"))
            }
            if (online === session) {
                if (homeRefreshing && home is PocketLoad.Ready && result is PocketLoad.Failed) {
                    problem = result.message
                } else {
                    home = result
                }
                homeRefreshing = false
            }
        }
    }

    private suspend fun serverResume(session: PocketOnline): List<PocketResume> = coroutineScope {
        val chapters = optionalHomeFeed { session.client.recentlyRead() }.orEmpty()
            .filter { it.canReadImages || it.isTextEpub }.distinctBy(KomgaBook::seriesId).take(6)
        chapters.map { chapter ->
            async {
                optionalHomeFeed { PocketResume(session.client.series(chapter.seriesId), chapter) }
            }
        }.mapNotNull { it.await() }
    }

    private suspend fun <T> optionalHomeFeed(load: suspend () -> T): T? = try {
        load()
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (_: Exception) {
        null
    }

    fun openDetail(series: KomgaSeries) {
        val account = activeAccountScope() ?: return
        val session = online?.takeIf { it.scope == account }
        val epoch = chapterCache.epoch(account)
        val open = detail?.takeIf { it.series.id == series.id && it.chapters is PocketLoad.Ready }
        detailJob?.cancel()
        detail = open?.copy(series = series, refreshing = session != null, refreshError = null)
            ?: PocketDetailData(series, PocketLoad.Loading)
        detailJob = viewModelScope.launch {
            fun isCurrent() = activeAccountScope() == account && online === session && detail?.series?.id == series.id
            val cached = open ?: chapterCache.read(account, series.id)?.let {
                PocketDetailData(series, PocketLoad.Ready(it), refreshing = session != null)
            }
            if (!isCurrent()) return@launch
            if (cached != null) detail = cached.copy(refreshing = session != null, refreshError = null)
            if (session == null) {
                if (cached == null) {
                    val saved = downloads.items.filter { it.series.id == series.id && it.complete && !it.outdated }
                        .map(PocketDownload::chapter).sortedBy(KomgaBook::title)
                    val result = if (saved.isEmpty()) PocketLoad.Failed("连接服务器后可加载章节。") else PocketLoad.Ready(saved)
                    detail = PocketDetailData(series, result, chapterOrderKnown = false)
                }
                return@launch
            }
            var canKeepCache = true
            val chapters = try {
                PocketLoad.Ready(session.client.chapters(series.id))
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                canKeepCache = (failure as? KomgaException)?.status !in listOf(401, 403, 404)
                PocketLoad.Failed(failure.komgaMessage("章节加载失败，请重试。"))
            }
            if (isCurrent()) {
                detail = if (canKeepCache && cached != null && chapters is PocketLoad.Failed) {
                    cached.copy(series = series, refreshing = false, refreshError = chapters.message)
                } else PocketDetailData(series, chapters)
                if (chapters is PocketLoad.Ready) {
                    try {
                        chapterCache.save(account, series.id, chapters.value, epoch)
                    } catch (cancelled: CancellationException) {
                        throw cancelled
                    } catch (_: Exception) {
                        // Failure to save an optional chapter list does not stop online reading.
                    }
                }
            }
        }
    }

    fun closeDetail() {
        detailJob?.cancel()
        cancelOpeningReader()
        detail = null
    }

    fun openHistory(item: PocketHistoryItem) {
        val downloaded = downloads.items.firstOrNull { it.complete && !it.outdated && it.matches(item.chapter) }
        when {
            downloaded != null -> openDownloaded(downloaded)
            online != null -> openReader(item.series, item.chapter, refreshChapter = true)
            else -> problem = "请连接服务器后打开这话。"
        }
    }

    fun openFavorite(series: KomgaSeries) {
        if (online != null) {
            openDetail(series)
            return
        }
        val downloaded = downloads.items.firstOrNull { it.series.id == series.id && it.complete && !it.outdated }
        if (downloaded != null) openDownloaded(downloaded)
        else problem = "连接服务器后可打开这部收藏作品。"
    }

    fun openDownloaded(item: PocketDownload, chapters: List<KomgaBook> = knownReaderChapters(item.series.id)) {
        val saved = savedServer ?: return
        val account = activeAccountScope() ?: return
        if (openingReader) return
        val generation = ++openingGeneration
        openingReader = true
        openingJob = viewModelScope.launch {
            try {
                val selection = downloads.prepareRead(account, item)
                val availableChapters = if (chapters.isNotEmpty()) chapters
                    else chapterCache.read(account, selection.series.id).orEmpty()
                if (activeAccountScope() != account || generation != openingGeneration) return@launch
                val session = online?.takeIf { it.scope == account } ?: PocketOnline(
                    KomgaClient(saved.credentials), KomgaConnection(saved.identity, emptyList()), app,
                )
                val position = session.sync.localResume(selection.chapter)
                val page = if (position?.completed == true) 0 else (position?.page ?: 1) - 1
                showReader(PocketReading(session, selection.series, selection.chapter,
                    page.coerceIn(0, selection.chapter.pageCount - 1), selection, availableChapters))
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                if (generation == openingGeneration) {
                    problem = failure.komgaMessage(failure.message ?: "无法打开下载的章节。")
                }
            } finally {
                if (generation == openingGeneration) openingReader = false
            }
        }
    }

    fun openReader(
        series: KomgaSeries,
        chapter: KomgaBook,
        refreshChapter: Boolean = false,
        chapters: List<KomgaBook> = knownReaderChapters(series.id),
    ) {
        val session = online ?: return
        if (openingReader || !chapter.canReadImages && !chapter.isTextEpub) return
        val generation = ++openingGeneration
        openingReader = true
        openingJob = viewModelScope.launch {
            try {
                val savedDownload = downloads.downloadForReader(session.scope, chapter.id)
                val selected = if (refreshChapter || savedDownload != null || chapter.isEpub) {
                    session.client.book(chapter.id)
                } else chapter
                require(selected.seriesId == series.id)
                if (selected.isTextEpub) {
                    val publication = session.client.epubManifest(selected.id)
                    val resume = session.epubProgress.resume(selected)
                    if (online === session && generation == openingGeneration) {
                        showEpubReader(PocketEpubReading(session, selected, publication, resume))
                    }
                    return@launch
                }
                require(selected.canReadImages)
                if (savedDownload != null && !savedDownload.outdated && selected.revision != null && !savedDownload.matches(selected)) {
                    downloads.markVersionChanged(session.scope, savedDownload)
                }
                val progress = session.sync.prepare(selected)
                val position = if (progress?.completed == true) 0 else (progress?.page ?: 1) - 1
                if (online === session && generation == openingGeneration) {
                    showReader(PocketReading(session, series, selected, position.coerceIn(0, selected.pageCount - 1),
                        download = downloads.reusableDownload(session.scope, selected),
                        chapters = chapters))
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                if (generation == openingGeneration) problem = failure.komgaMessage("无法打开章节，请重试。")
            } finally {
                if (generation == openingGeneration) openingReader = false
            }
        }
    }

    private fun knownReaderChapters(seriesId: String): List<KomgaBook> {
        val current = reading?.takeIf { it.series.id == seriesId }?.chapters.orEmpty()
        if (current.isNotEmpty()) return current
        val opened = detail?.takeIf { it.series.id == seriesId && it.chapterOrderKnown }?.chapters
        return (opened as? PocketLoad.Ready)?.value.orEmpty()
    }

    suspend fun loadReaderChapters(request: PocketReading) {
        if (request.chapters.isNotEmpty()) return
        val account = request.session.scope
        val seriesId = request.series.id
        val epoch = chapterCache.epoch(account)
        try {
            val cached = chapterCache.read(account, seriesId)
            if (reading !== request || activeAccountScope() != account) return
            if (cached != null) request.chapters = cached
            val session = online?.takeIf { it.scope == account } ?: return
            val chapters = session.client.chapters(seriesId)
            if (reading === request && online === session) {
                request.chapters = chapters
                chapterCache.save(account, seriesId, chapters, epoch)
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            // Page images and progress remain available when only the chapter list fails.
        }
    }

    suspend fun loadReaderPage(request: PocketReading, number: Int): ByteArray {
        ensureCurrentReader(request)
        val chapter = request.chapter
        val download = request.download
        val bytes = if (download == null) {
            request.session.images.page(chapter, number)
        } else {
            try {
                downloads.page(request.session.scope, download, number)
            } catch (failure: PocketDownloadPageFailure) {
                request.session.images.page(chapter, number) {
                    val source = online?.takeIf { it.scope == request.session.scope } ?: throw failure
                    verifyReaderDownload(source, request, download)
                    val recovered = source.client.page(chapter.id, number)
                    verifyReaderDownload(source, request, download)
                    recovered
                }
            }
        }
        ensureCurrentReader(request)
        return bytes
    }

    private suspend fun verifyReaderDownload(source: PocketOnline, request: PocketReading, download: PocketDownload) {
        ensureCurrentReader(request, source)
        val current = source.client.book(request.chapter.id)
        ensureCurrentReader(request, source)
        if (!request.chapter.matchesPageVersion(current)) {
            if (current.revision != null) downloads.markVersionChanged(source.scope, download)
            throw KomgaException("服务器上的章节已更新，请重新打开章节。", 409)
        }
    }

    private suspend fun ensureCurrentReader(request: PocketReading, source: PocketOnline? = null) {
        currentCoroutineContext().ensureActive()
        if (reading !== request || activeAccountScope() != request.session.scope || source != null && online !== source) {
            throw CancellationException("Reader account or chapter changed")
        }
    }

    fun openAdjacentChapter(request: PocketReading, target: KomgaBook) {
        if (reading !== request || openingReader || target.seriesId != request.series.id) return
        val download = downloads.items.firstOrNull { it.complete && !it.outdated && it.matches(target) }
        when {
            download != null -> openDownloaded(download, request.chapters)
            online?.scope == request.session.scope -> openReader(request.series, target, refreshChapter = true, chapters = request.chapters)
            else -> problem = "请连接服务器或先下载这一章。"
        }
    }

    private fun showReader(next: PocketReading) {
        val previous = reading
        val previousEpub = epubReading
        epubReading = null
        reading = next
        if (previous != null) flushReader(previous, refreshHome = false)
        if (previousEpub != null) flushEpubReader(previousEpub, refreshHome = false)
    }

    private fun showEpubReader(next: PocketEpubReading) {
        val previous = reading
        val previousEpub = epubReading
        reading = null
        epubReading = next
        if (previous != null) flushReader(previous, refreshHome = false)
        if (previousEpub != null) flushEpubReader(previousEpub, refreshHome = false)
    }

    suspend fun loadEpubResource(request: PocketEpubReading, href: String): EpubResource {
        if (epubReading !== request || online !== request.session) throw CancellationException("EPUB reader closed")
        val resource = request.session.client.epubResource(request.chapter.id, href)
        if (epubReading !== request || online !== request.session) throw CancellationException("EPUB reader closed")
        return resource
    }

    fun markEpubLocation(request: PocketEpubReading, location: EpubLocation) {
        if (epubReading !== request || online !== request.session) return
        request.session.epubProgress.record(request.chapter, location)
        if (scheduledEpubSync?.isActive != true) {
            scheduledEpubSync = viewModelScope.launch {
                delay(15_000)
                request.session.epubProgress.flush(request.chapter.id)
            }
        }
    }

    fun cancelOpeningReader() {
        openingGeneration++
        openingJob?.cancel()
        openingReader = false
    }

    fun closeReader() {
        val previous = reading
        val previousEpub = epubReading
        if (previous == null && previousEpub == null) return
        cancelOpeningReader()
        reading = null
        epubReading = null
        if (previous != null) flushReader(previous, refreshHome = true)
        if (previousEpub != null) flushEpubReader(previousEpub, refreshHome = true)
    }

    private fun flushEpubReader(previous: PocketEpubReading, refreshHome: Boolean) {
        scheduledEpubSync?.cancel()
        scheduledEpubSync = null
        viewModelScope.launch {
            if (online !== previous.session) return@launch
            previous.session.epubProgress.flush(previous.chapter.id)
            if (refreshHome && online === previous.session) {
                homeJob?.cancel()
                homeJob = null
                reloadHome()
            }
        }
    }

    private fun flushReader(previous: PocketReading, refreshHome: Boolean) {
        scheduledSync?.cancel()
        scheduledSync = null
        viewModelScope.launch {
            val active = online?.takeIf { it.scope == previous.session.scope }
            if (active != null) {
                sync(active, previous.chapter.id)
                if (refreshHome) {
                    homeJob?.cancel()
                    homeJob = null
                    reloadHome()
                }
            }
        }
    }

    fun markPage(request: PocketReading, page: Int, completed: Boolean = false) {
        if (activeAccountScope() != request.session.scope || reading !== request) return
        viewModelScope.launch {
            try {
                request.session.sync.record(request.chapter, page, completed)
                request.session.readingRevision++
                try {
                    localCollection.record(request.session.scope, request.series, request.chapter, page, completed)
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (_: Exception) {
                    // A history write failure does not prevent the progress already saved from syncing.
                }
                if (completed) request.completedHere = true
                val active = online?.takeIf { it.scope == request.session.scope } ?: return@launch
                if (completed || reading !== request) {
                    scheduledSync?.cancel()
                    scheduledSync = null
                    sync(active, request.chapter.id)
                } else if (scheduledSync?.isActive != true) {
                    scheduledSync = viewModelScope.launch {
                        delay(15_000)
                        sync(active, request.chapter.id)
                    }
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                problem = "本机阅读进度保存失败。"
            }
        }
    }

    fun flushProgress() {
        val session = online ?: return
        viewModelScope.launch { sync(session) }
        viewModelScope.launch { session.epubProgress.flush() }
    }

    fun readerSyncStatus(request: PocketReading): String? {
        if (reading !== request || activeAccountScope() != request.session.scope) return null
        val active = online?.takeIf { it.scope == request.session.scope }
        active?.readingRevision
        request.session.readingRevision
        if (!(active ?: request.session).sync.isPending(request.chapter)) return null
        return if (active != null && syncConflict?.bookId == request.chapter.id) "阅读位置不同"
        else "已存到本机，等待同步"
    }

    fun returnToForeground() {
        if (online == null && savedServer != null && !connecting) {
            reconnect()
            return
        }
        downloads.resumeQueued()
        flushProgress()
        if (reading == null && epubReading == null) reloadHome()
    }

    override fun onCleared() {
        connectivity?.unregisterNetworkCallback(networkChanges)
        super.onCleared()
    }

    private suspend fun sync(session: PocketOnline, bookId: String? = null) {
        try {
            applySyncResult(session, session.sync.flush(bookId))
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            if (online === session) syncPending = true
        }
    }

    private fun applySyncResult(session: PocketOnline, result: KomgaSyncResult) {
        if (online !== session) return
        session.readingRevision++
        syncPending = result.pending
        if (result.conflict != syncConflict) showSyncConflict = result.conflict != null
        syncConflict = result.conflict
    }

    fun presentConflict() { showSyncConflict = syncConflict != null }
    fun dismissConflict() { showSyncConflict = false }
    fun dismissProblem() { problem = null }

    fun resolveConflict(conflict: KomgaSyncConflict, keepLocal: Boolean) {
        val session = online ?: return
        showSyncConflict = false
        viewModelScope.launch {
            try {
                val result = session.sync.resolve(conflict, keepLocal)
                applySyncResult(session, result)
                val activeReader = reading
                if (!keepLocal && result.conflict?.bookId != conflict.bookId &&
                    activeReader?.session === session && activeReader.chapter.id == conflict.bookId) {
                    val chapter = activeReader.chapter.copy(progress = conflict.remote)
                    val page = conflict.remote?.page?.takeUnless { conflict.remote.completed } ?: 1
                    reading = PocketReading(session, activeReader.series, chapter, (page - 1).coerceIn(0, chapter.pageCount - 1),
                        download = activeReader.download, chapters = activeReader.chapters)
                }
                reloadHome()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                if (online === session) {
                    syncPending = true
                    showSyncConflict = true
                }
            }
        }
    }
}

internal fun Exception.komgaMessage(fallback: String): String = when (this) {
    is KomgaException, is KomgaStoreException -> message ?: fallback
    else -> fallback
}

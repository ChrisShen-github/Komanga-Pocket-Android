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
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch

internal sealed interface PocketLoad<out T> {
    data object Loading : PocketLoad<Nothing>
    data class Ready<T>(val value: T) : PocketLoad<T>
    data class Failed(val message: String) : PocketLoad<Nothing>
}

internal data class PocketResume(val series: KomgaSeries, val chapter: KomgaBook)

internal data class PocketHomeData(val recent: List<KomgaSeries>, val resume: PocketResume?)

internal data class PocketDetailData(val series: KomgaSeries, val chapters: PocketLoad<List<KomgaBook>>)

internal class PocketReading(
    val session: PocketOnline,
    val series: KomgaSeries,
    val chapter: KomgaBook,
    val startPage: Int,
    val download: PocketDownload? = null,
) {
    var completedHere by mutableStateOf(false)
}

internal class PocketCatalogList(private val client: KomgaClient, private val query: CatalogQuery) {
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
            series = (series + page.items).distinctBy(KomgaSeries::id)
            total = page.total
            nextPage = page.nextPage?.takeIf { it > number }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (failure: Exception) {
            error = failure.komgaMessage("漫画库加载失败，请重试。")
        } finally {
            loading = false
        }
    }
}

internal class PocketOnline(val client: KomgaClient, val connection: KomgaConnection, context: Context) {
    val scope = KomgaReadingSync.scope(client.address, connection.identity.id)
    val images = PocketImages(context, scope, client)
    val sync = KomgaReadingSync(context, scope, client)
    val catalogIndex = PocketCatalogIndex(client)
    var readingRevision by mutableIntStateOf(0)
    private val catalogViews = LruCache<CatalogQuery, PocketCatalogList>(6)

    fun catalog(query: CatalogQuery): PocketCatalogList = catalogViews.get(query)
        ?: PocketCatalogList(client, query).also { catalogViews.put(query, it) }
}

internal class PocketModel(private val app: Application) : AndroidViewModel(app) {
    val settings = PocketSettings(app)
    val downloads = PocketDownloads(app, viewModelScope)
    val localCollection = PocketLocalCollection(app, viewModelScope)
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
    private var openingGeneration = 0L

    var online by mutableStateOf<PocketOnline?>(null)
        private set
    private var savedConnections by mutableStateOf(SavedKomgaConnections())
    val savedServer: SavedKomgaServer? get() = savedConnections.active
    val savedServers: List<SavedKomgaServer> get() = savedConnections.profiles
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
    var detail by mutableStateOf<PocketDetailData?>(null)
        private set
    var reading by mutableStateOf<PocketReading?>(null)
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
        activate(PocketOnline(client, connection, app))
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
        return PocketOnline(client, connection, app)
    }

    private fun activate(session: PocketOnline?) {
        homeJob?.cancel()
        homeJob = null
        scheduledSync?.cancel()
        scheduledSync = null
        closeDetail()
        reading = null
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

    fun reloadHome() {
        val session = online ?: return
        if (homeJob?.isActive == true) return
        if (home !is PocketLoad.Ready) home = PocketLoad.Loading
        homeJob = viewModelScope.launch {
            val result = try {
                coroutineScope {
                    val books = async { session.client.series("", 0, false).items.take(12) }
                    val resume = async { serverResume(session) }
                    PocketLoad.Ready(PocketHomeData(books.await(), resume.await()))
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                PocketLoad.Failed(failure.komgaMessage("首页加载失败，请重试。"))
            }
            if (online === session) home = result
        }
    }

    private suspend fun serverResume(session: PocketOnline): PocketResume? = try {
        val chapter = session.client.recentlyRead().firstOrNull { it.pageCount > 0 && !it.isEpub }
        chapter?.let { PocketResume(session.client.series(it.seriesId), it) }
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (_: Exception) {
        null
    }

    fun openDetail(series: KomgaSeries) {
        val session = online ?: return
        detailJob?.cancel()
        detail = PocketDetailData(series, PocketLoad.Loading)
        detailJob = viewModelScope.launch {
            val chapters = try {
                PocketLoad.Ready(session.client.chapters(series.id))
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                PocketLoad.Failed(failure.komgaMessage("章节加载失败，请重试。"))
            }
            if (online === session && detail?.series?.id == series.id) detail = PocketDetailData(series, chapters)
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

    fun openDownloaded(item: PocketDownload) {
        val saved = savedServer ?: return
        val account = activeAccountScope() ?: return
        if (openingReader) return
        val generation = ++openingGeneration
        openingReader = true
        openingJob = viewModelScope.launch {
            try {
                val selection = downloads.prepareRead(account, item)
                if (activeAccountScope() != account || generation != openingGeneration) return@launch
                val session = online?.takeIf { it.scope == account } ?: PocketOnline(
                    KomgaClient(saved.credentials), KomgaConnection(saved.identity, emptyList()), app,
                )
                val position = session.sync.localResume(selection.chapter)
                val page = if (position?.completed == true) 0 else (position?.page ?: 1) - 1
                reading = PocketReading(session, selection.series, selection.chapter,
                    page.coerceIn(0, selection.chapter.pageCount - 1), selection)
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

    fun openReader(series: KomgaSeries, chapter: KomgaBook, refreshChapter: Boolean = false) {
        val session = online ?: return
        if (openingReader || chapter.pageCount < 1 || chapter.isEpub) return
        val generation = ++openingGeneration
        openingReader = true
        openingJob = viewModelScope.launch {
            try {
                val selected = if (refreshChapter) session.client.book(chapter.id) else chapter
                require(selected.seriesId == series.id && !selected.isEpub && selected.pageCount > 0)
                val progress = session.sync.prepare(selected)
                val position = if (progress?.completed == true) 0 else (progress?.page ?: 1) - 1
                if (online === session && generation == openingGeneration) {
                    reading = PocketReading(session, series, selected, position.coerceIn(0, selected.pageCount - 1))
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

    fun cancelOpeningReader() {
        openingGeneration++
        openingJob?.cancel()
        openingReader = false
    }

    fun closeReader() {
        val previous = reading ?: return
        reading = null
        scheduledSync?.cancel()
        scheduledSync = null
        viewModelScope.launch {
            val active = online?.takeIf { it.scope == previous.session.scope }
            if (active != null) {
                sync(active, previous.chapter.id)
                homeJob?.cancel()
                reloadHome()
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
    }

    fun returnToForeground() {
        if (online == null && savedServer != null && !connecting) {
            reconnect()
            return
        }
        downloads.resumeQueued()
        flushProgress()
        if (reading == null) reloadHome()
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
                    reading = PocketReading(session, activeReader.series, chapter, (page - 1).coerceIn(0, chapter.pageCount - 1))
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

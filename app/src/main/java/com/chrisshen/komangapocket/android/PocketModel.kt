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
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import java.util.UUID
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

internal sealed interface PocketLoad<out T> {
    data object Loading : PocketLoad<Nothing>
    data class Ready<T>(val value: T) : PocketLoad<T>
    data class Failed(val message: String) : PocketLoad<Nothing>
}

internal data class PocketResume(val series: KomgaSeries, val chapter: KomgaBook)

internal data class PocketHomeData(val recent: List<KomgaSeries>, val resume: PocketResume?)

internal data class PocketDetailData(val series: KomgaSeries, val chapters: PocketLoad<List<KomgaBook>>)

internal class PocketReading(val session: PocketOnline, val series: KomgaSeries, val chapter: KomgaBook, val startPage: Int) {
    var completedHere by mutableStateOf(false)
}

internal data class CatalogQuery(val text: String, val sortByTitle: Boolean)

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
            val page = client.series(query.text, number, query.sortByTitle)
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
    var readingRevision by mutableIntStateOf(0)
    private val catalogViews = LruCache<CatalogQuery, PocketCatalogList>(6)

    fun catalog(query: CatalogQuery): PocketCatalogList = catalogViews.get(query)
        ?: PocketCatalogList(client, query).also { catalogViews.put(query, it) }
}

internal class PocketModel(private val app: Application) : AndroidViewModel(app) {
    val settings = PocketSettings(app)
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
    var savedServer by mutableStateOf<SavedKomgaServer?>(null)
        private set
    var connecting by mutableStateOf(true)
        private set
    var connectionError by mutableStateOf<String?>(null)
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
                val saved = serverStore.load() ?: return@launch
                savedServer = saved
                establish(saved.credentials, saved.identity.id, save = false)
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
        establish(credentials, expectedUser = null, save = true)
        completedConnectionId = UUID.randomUUID().toString()
    }

    fun reconnect() {
        val saved = savedServer ?: return
        changeServer { establish(saved.credentials, saved.identity.id, save = false) }
    }

    fun disconnect() = changeServer {
        serverStore.clear()
        savedServer = null
        activate(null)
    }

    fun clearConnectionError() {
        connectionError = null
    }

    private fun changeServer(operation: suspend () -> Unit) {
        if (connecting) return
        connecting = true
        connectionError = null
        viewModelScope.launch {
            try {
                operation()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                connectionError = failure.komgaMessage("服务器操作失败，请检查地址和登录信息后重试。")
            } finally {
                connecting = false
            }
        }
    }

    private suspend fun establish(credentials: KomgaCredentials, expectedUser: String?, save: Boolean) {
        val client = KomgaClient(credentials)
        val connection = client.connect()
        if (expectedUser != null && connection.identity.id != expectedUser) {
            connectionError = "保存的登录信息对应了其他账号，请重新登录。"
            return
        }
        if (save) {
            val canonical = KomgaCredentials(client.address, credentials.auth, credentials.username, credentials.secret)
            serverStore.save(canonical, connection.identity)
            savedServer = SavedKomgaServer(canonical, connection.identity)
        }
        activate(PocketOnline(client, connection, app))
    }

    private fun activate(session: PocketOnline?) {
        homeJob?.cancel()
        scheduledSync?.cancel()
        closeDetail()
        reading = null
        online = session
        home = PocketLoad.Loading
        syncPending = false
        syncConflict = null
        showSyncConflict = false
        if (session != null) {
            reloadHome()
            flushProgress()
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

    fun openReader(series: KomgaSeries, chapter: KomgaBook) {
        val session = online ?: return
        if (openingReader || chapter.pageCount < 1 || chapter.isEpub) return
        val generation = ++openingGeneration
        openingReader = true
        openingJob = viewModelScope.launch {
            try {
                val progress = session.sync.prepare(chapter)
                val position = if (progress?.completed == true) 0 else (progress?.page ?: 1) - 1
                if (online === session && generation == openingGeneration) {
                    reading = PocketReading(session, series, chapter, position.coerceIn(0, chapter.pageCount - 1))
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
            sync(previous.session, previous.chapter.id)
            if (online === previous.session) {
                homeJob?.cancel()
                reloadHome()
            }
        }
    }

    fun markPage(request: PocketReading, page: Int, completed: Boolean = false) {
        if (online !== request.session || reading !== request) return
        viewModelScope.launch {
            try {
                request.session.sync.record(request.chapter, page, completed)
                request.session.readingRevision++
                if (completed) request.completedHere = true
                if (completed || reading !== request) {
                    scheduledSync?.cancel()
                    scheduledSync = null
                    sync(request.session, request.chapter.id)
                } else if (scheduledSync?.isActive != true) {
                    scheduledSync = viewModelScope.launch {
                        delay(15_000)
                        sync(request.session, request.chapter.id)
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

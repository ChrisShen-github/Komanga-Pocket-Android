package com.chrisshen.komangapocket.android

import android.content.Context
import android.content.Intent
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import java.io.IOException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch

internal class PocketDownloads(context: Context, private val jobs: CoroutineScope) {
    private val application = context.applicationContext
    private val store = PocketDownloadStore(context)
    private var scope: String? = null
    private var client: KomgaClient? = null
    private var worker: Job? = null
    private var workingToken: Any? = null
    private val commands = mutableMapOf<String, Any>()
    private var restoring = false
    private var loaded = false
    private var windowVisible = false
    private var pausedBySystem = false
    private var serviceRequested = false
    private var preparingDownloads by mutableIntStateOf(0)

    var items by mutableStateOf<List<PocketDownload>>(emptyList())
        private set
    var transferring by mutableStateOf<String?>(null)
        private set
    var failures by mutableStateOf<Map<String, String>>(emptyMap())
        private set
    var problem by mutableStateOf<String?>(null)
        private set

    suspend fun activate(accountScope: String?, connection: KomgaClient?) {
        client = connection
        if (scope != accountScope) {
            stopWorker()
            commands.clear()
            scope = accountScope
            loaded = false
            items = emptyList()
            failures = emptyMap()
            problem = null
        }
        if (loaded) {
            start()
            return
        }
        restoring = true
        try {
            if (accountScope != null) {
                val saved = store.list(accountScope)
                if (scope == accountScope) {
                    items = saved
                    loaded = true
                }
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            problem = "无法读取下载清单。"
        } finally {
            restoring = false
        }
        start()
    }

    suspend fun forget(accountScope: String) {
        if (scope == accountScope) activate(null, null)
        store.discardScope(accountScope)
    }

    fun request(series: KomgaSeries, chapter: KomgaBook, replaceOutdated: Boolean = false) {
        if (items.any { it.id == chapter.id && it.queuedAt != null && it.id !in failures }) return
        command(chapter.id, preparesDownload = true) { account, currentCommand ->
            val current = client?.book(chapter.id) ?: chapter
            currentCoroutineContext().ensureActive()
            if (!currentCommand()) return@command
            val entry = store.enqueue(account, series, current, replaceOutdated)
            if (!currentCommand()) return@command
            failures = failures - chapter.id
            update(entry)
            if (entry.outdated) problem = "服务器上的章节已更新。可在下载列表中重新下载。"
        }
    }

    fun pause(item: PocketDownload) {
        command(item.id) { account, _ ->
            if (transferring == item.id) stopWorker()
            store.pause(account, item.id, item.generation)?.let { if (scope == account) update(it) }
            if (scope == account) failures = failures - item.id
        }
    }

    fun remove(item: PocketDownload) {
        command(item.id) { account, _ ->
            if (transferring == item.id) stopWorker()
            store.remove(account, item.id, item.generation)
            if (scope != account) return@command
            items = items.filterNot { it.id == item.id && it.generation == item.generation }
            failures = failures - item.id
        }
    }

    fun resumeQueued() {
        if (client == null) return
        failures = emptyMap()
        start()
    }

    fun dismissProblem() { problem = null }

    fun setWindowVisible(visible: Boolean) {
        windowVisible = visible
        if (visible) {
            pausedBySystem = false
            start()
            requestService()
        }
    }

    fun foregroundProgress(): PocketTransferProgress? {
        val item = items.firstOrNull { it.id == transferring }
        return when {
            item != null -> PocketTransferProgress(item.pages.size, item.chapter.pageCount)
            transferring != null || preparingDownloads > 0 -> PocketTransferProgress()
            else -> null
        }
    }

    fun onServiceStopped() {
        serviceRequested = false
        requestService()
    }

    fun onServiceTimeout() {
        pausedBySystem = true
        stopWorker()
    }

    private fun requestService() {
        if (serviceRequested || !windowVisible || pausedBySystem || foregroundProgress() == null) return
        try {
            application.startForegroundService(Intent(application, PocketDownloadService::class.java))
            serviceRequested = true
        } catch (_: IllegalStateException) {
            // The window can leave the foreground before the system processes the request.
        }
    }

    suspend fun prepareRead(account: String, item: PocketDownload): PocketDownload {
        if (scope != account) throw IOException("当前服务器已切换。")
        val checked = store.inspect(account, item.id, item.generation)
            ?: throw IOException("找不到这份下载，请刷新列表。")
        if (scope != account) throw IOException("当前服务器已切换。")
        update(checked)
        if (checked.outdated) throw IOException("服务器上的章节已更新，请重新下载。")
        if (!checked.complete && !item.complete) throw IOException("有些页面需要先修复或继续下载。")
        val onlineClient = client
        val latest = if (onlineClient != null) {
            try {
                onlineClient.book(checked.id)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: KomgaException) {
                if (!failure.isTransportFailure) throw failure
                null
            } catch (_: IOException) {
                null
            }
        } else null
        if (scope != account || client !== onlineClient) throw CancellationException("Download account changed")
        if (latest != null && !checked.matches(latest)) {
            if (latest.revision != null) markVersionChanged(account, checked)
            throw IOException("服务器的章节版本有变化，请先验证或重新下载。")
        }
        if (!checked.complete && latest == null) throw IOException("有些页面需要先修复或继续下载。")
        return checked
    }

    fun downloadForReader(account: String, bookId: String): PocketDownload? {
        if (scope != account) return null
        return items.firstOrNull { it.id == bookId }
    }

    fun reusableDownload(account: String, chapter: KomgaBook): PocketDownload? {
        if (scope != account) return null
        return items.firstOrNull { !it.outdated && it.pages.isNotEmpty() && it.matches(chapter) }
    }

    suspend fun markVersionChanged(account: String, item: PocketDownload) {
        if (scope != account) return
        val changed = store.markOutdated(account, item.id, item.generation) ?: return
        if (scope == account && items.any { it.id == changed.id && it.generation == changed.generation }) update(changed)
    }

    suspend fun page(account: String, item: PocketDownload, number: Int): ByteArray {
        if (scope != account) throw CancellationException("Download account changed")
        return try {
            val bytes = store.readPage(account, item.id, item.generation, number)
            if (scope != account) throw CancellationException("Download account changed")
            bytes
        } catch (failure: PocketDownloadPageFailure) {
            val damaged = failure.damaged
            if (scope == account && damaged != null && items.any {
                    it.id == damaged.id && it.generation == damaged.generation && it.updated <= damaged.updated
                }) {
                update(damaged)
            }
            throw failure
        }
    }

    private fun command(id: String, preparesDownload: Boolean = false, action: suspend (String, () -> Boolean) -> Unit) {
        val account = scope ?: return
        if (restoring || id in commands) return
        val token = Any()
        commands[id] = token
        if (preparesDownload) {
            preparingDownloads++
            requestService()
        }
        val current = { scope == account && commands[id] === token }
        jobs.launch {
            try {
                if (current()) action(account, current)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                if (scope == account) problem = failure.komgaMessage(
                    if (failure is IOException) failure.message ?: "无法写入下载。" else "无法更新下载。",
                )
            } finally {
                if (commands[id] === token) commands.remove(id)
                if (preparesDownload) preparingDownloads--
                start()
            }
        }
    }

    private fun start() {
        val account = scope ?: return
        val source = client ?: return
        if (restoring || worker != null || pausedBySystem) return
        val target = items.filter { it.queuedAt != null && !it.complete && !it.outdated &&
            it.id !in failures && it.id !in commands }.minByOrNull { requireNotNull(it.queuedAt) } ?: return
        val token = Any()
        workingToken = token
        transferring = target.id
        requestService()
        worker = jobs.launch {
            try {
                transfer(account, source, target, token)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                if (scope == account && workingToken === token) {
                    failures = failures + (target.id to failure.komgaMessage("传输中断或页面无法保存。"))
                }
            } finally {
                if (workingToken === token) {
                    worker = null
                    workingToken = null
                    transferring = null
                    start()
                }
            }
        }
    }

    private suspend fun transfer(account: String, source: KomgaClient, original: PocketDownload, token: Any) {
        var entry = store.inspect(account, original.id, original.generation) ?: return
        if (scope != account || workingToken !== token) return
        update(entry)
        if (!checkVersion(account, source, entry, token)) return
        for (number in 1..entry.chapter.pageCount) {
            if (number in entry.pages) continue
            currentCoroutineContext().ensureActive()
            if (scope != account || workingToken !== token) return
            val bytes = source.page(entry.id, number)
            // This check also brackets the request for the next page.
            if (!checkVersion(account, source, entry, token)) return
            entry = store.savePage(account, entry.id, entry.generation, number, bytes) ?: return
            if (scope != account || workingToken !== token) return
            update(entry)
        }
    }

    private suspend fun checkVersion(account: String, source: KomgaClient, entry: PocketDownload, token: Any): Boolean {
        val current = source.book(entry.id)
        currentCoroutineContext().ensureActive()
        if (scope != account || workingToken !== token) return false
        if (current.revision == null) throw IOException("服务器没有提供章节版本。")
        if (entry.matches(current)) return true
        store.markOutdated(account, entry.id, entry.generation)?.let {
            if (scope == account && workingToken === token) update(it)
        }
        return false
    }

    private fun stopWorker() {
        workingToken = null
        worker?.cancel()
        worker = null
        transferring = null
    }

    private fun update(item: PocketDownload) {
        val index = items.indexOfFirst { it.id == item.id }
        items = if (index < 0) listOf(item) + items else items.toMutableList().apply { this[index] = item }
    }
}

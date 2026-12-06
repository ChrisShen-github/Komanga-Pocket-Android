package com.chrisshen.komangapocket.android

import android.content.Context
import android.net.Uri
import android.os.Bundle
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.accessibility.AccessibilityNodeInfo
import android.webkit.RenderProcessGoneDetail
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.filled.AutoStories
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.FormatSize
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.net.toUri
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.runBlocking
import java.nio.charset.Charset
import kotlin.math.roundToInt

private const val EpubReaderHost = "reader.epub.invalid"
private const val EpubScrollSettleMillis = 250L
private val EpubHtmlTypes = setOf("text/html", "application/xhtml+xml")
private val EpubHeadTag = Regex("<head(?:\\s[^>]*)?>", RegexOption.IGNORE_CASE)
private val EpubHeadEndTag = Regex("</head\\s*>", RegexOption.IGNORE_CASE)
private val EpubHtmlTag = Regex("<html(?:\\s[^>]*)?>", RegexOption.IGNORE_CASE)
private val EpubCharset = Regex("encoding\\s*=\\s*[\"']([a-z0-9._-]+)[\"']", RegexOption.IGNORE_CASE)

private val EpubHeaders = mapOf(
    "Cache-Control" to "no-store",
    "Content-Security-Policy" to "default-src 'none'; img-src 'self' data:; " +
        "style-src 'self' 'unsafe-inline'; font-src 'self' data:; media-src 'self'; " +
        "script-src 'none'; connect-src 'none'; frame-src 'none'; object-src 'none'; " +
        "base-uri 'none'; form-action 'none'; worker-src 'none'",
    "Referrer-Policy" to "no-referrer",
    "X-Content-Type-Options" to "nosniff",
)

private val EpubLocationSaver = listSaver<EpubLocation, Any>(
    save = { listOf(it.href, it.progression, it.fragment.orEmpty(), it.type, it.title.orEmpty()) },
    restore = {
        EpubLocation(it[0] as String, it[1] as Double, (it[2] as String).ifEmpty { null },
            it[3] as String, (it[4] as String).ifEmpty { null })
    },
)

private data class EpubNavigation(
    val location: EpubLocation,
    val generation: Int = 0,
    val recordOnLoad: Boolean = false,
)

private enum class EpubDocumentState { Loading, Ready, Failed, RendererFailed }

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun PocketEpubReader(
    title: String,
    publication: EpubPublication,
    settings: PocketSettings,
    initialLocation: EpubLocation?,
    loadResource: suspend (String) -> EpubResource,
    onLocationChanged: (EpubLocation) -> Unit,
    onBack: () -> Unit,
    recordInitialProgress: Boolean = true,
) {
    val order = publication.readingOrder
    if (order.isEmpty()) {
        BackHandler(onBack = onBack)
        Box(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing), contentAlignment = Alignment.Center) {
            Column(Modifier.padding(PocketMetrics.gutter), horizontalAlignment = Alignment.CenterHorizontally) {
                Text("这本 EPUB 没有可阅读的内容")
                TextButton(onClick = onBack) { Text("返回") }
            }
        }
        return
    }

    val currentOnLocationChanged by rememberUpdatedState(onLocationChanged)
    val currentLoadResource by rememberUpdatedState(loadResource)
    val startingLocation = initialLocation?.takeIf { order.sectionIndex(it.href) >= 0 } ?: order.first().location()
    var lastPosition by rememberSaveable(stateSaver = EpubLocationSaver) { mutableStateOf(startingLocation) }
    var hasShownSection by rememberSaveable { mutableStateOf(false) }
    var navigation by remember {
        mutableStateOf(EpubNavigation(lastPosition,
            recordOnLoad = recordInitialProgress && initialLocation == null && !hasShownSection))
    }
    var textZoom by rememberSaveable { mutableIntStateOf(100) }
    var showingToc by rememberSaveable { mutableStateOf(false) }
    var showingTextSize by remember { mutableStateOf(false) }
    var showingModes by remember { mutableStateOf(false) }
    var reader by remember { mutableStateOf<EpubWebView?>(null) }
    var pageTurnHost by remember { mutableStateOf<PocketEpubPageTurnHost?>(null) }
    var page by remember { mutableStateOf<PocketEpubPagePosition?>(null) }
    val paged = settings.epubPagedReading
    val showSize = (textZoom * LocalDensity.current.fontScale).roundToInt().coerceIn(70, 400)
    val currentIndex = order.sectionIndex(navigation.location.href).coerceAtLeast(0)
    val sectionTitle = order[currentIndex].title.ifBlank { "第 ${currentIndex + 1} 节" }
    val colors = MaterialTheme.colorScheme
    val appearance = EpubColors(colors.background, colors.onBackground, colors.primary)
    val close = {
        reader?.flushProgress()
        onBack()
    }
    fun openLocation(location: EpubLocation) {
        if (order.sectionIndex(location.href) < 0) return
        reader?.flushProgress()
        page = null
        navigation = EpubNavigation(location, navigation.generation + 1, recordOnLoad = true)
    }
    fun changeSection(direction: Int) {
        val link = order.getOrNull(currentIndex + direction) ?: return
        val location = link.location()
        openLocation(if (paged && direction < 0) location.copy(progression = 1.0) else location)
    }
    fun changeMode(newPaged: Boolean) {
        showingModes = false
        if (newPaged == paged) return
        reader?.flushProgress()
        page = null
        settings.updateEpubPagedReading(newPaged)
        navigation = EpubNavigation(lastPosition, navigation.generation + 1)
    }
    fun canTurn(direction: Int): Boolean {
        val position = page
        if (paged && position == null) return false
        if (paged && position != null && position.page + direction in 0 until position.pageCount) return true
        return currentIndex + direction in order.indices
    }
    fun turn(direction: Int) {
        if (paged) pageTurnHost?.turn(direction) else changeSection(direction)
    }
    BackHandler(enabled = !showingToc && !showingTextSize && !showingModes, onBack = close)

    Scaffold(
        containerColor = colors.background,
        contentWindowInsets = WindowInsets.safeDrawing,
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text(title, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(sectionTitle, style = MaterialTheme.typography.bodySmall,
                            color = colors.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                },
                navigationIcon = {
                    IconButton(onClick = close) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "退出 EPUB 阅读") }
                },
                actions = {
                    IconButton(onClick = { showingToc = true }) { Icon(Icons.AutoMirrored.Filled.List, "目录") }
                    Box {
                        IconButton(onClick = { showingModes = true }) { Icon(Icons.Filled.AutoStories, "翻页方式") }
                        DropdownMenu(expanded = showingModes, onDismissRequest = { showingModes = false }) {
                            DropdownMenuItem(text = { Text("叠页翻动") },
                                leadingIcon = { if (paged) Icon(Icons.Filled.Check, "已选") },
                                onClick = { changeMode(true) })
                            DropdownMenuItem(text = { Text("连续滚动") },
                                leadingIcon = { if (!paged) Icon(Icons.Filled.Check, "已选") },
                                onClick = { changeMode(false) })
                        }
                    }
                    Box {
                        IconButton(onClick = { showingTextSize = true }) { Icon(Icons.Filled.FormatSize, "字号") }
                        DropdownMenu(expanded = showingTextSize, onDismissRequest = { showingTextSize = false }) {
                            DropdownMenuItem(text = { Text("缩小字号") }, enabled = textZoom > 80,
                                onClick = { textZoom -= 10 })
                            DropdownMenuItem(text = { Text("恢复默认字号") }, enabled = textZoom != 100,
                                onClick = { textZoom = 100; showingTextSize = false })
                            DropdownMenuItem(text = { Text("放大字号") }, enabled = textZoom < 180,
                                onClick = { textZoom += 10 })
                        }
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = colors.background),
            )
        },
        bottomBar = {
            Surface(color = colors.background) {
                Box(Modifier.fillMaxWidth().windowInsetsPadding(
                    WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal + WindowInsetsSides.Bottom),
                ), contentAlignment = Alignment.Center) {
                    Row(Modifier.widthIn(max = PocketMetrics.homeMax).fillMaxWidth().padding(horizontal = PocketMetrics.sm),
                        horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        TextButton(enabled = canTurn(-1), onClick = { turn(-1) }) {
                            Text(if (paged) "上一页" else "上一节")
                        }
                        val position = page
                        val count = if (paged && position != null) "${position.page + 1} / ${position.pageCount} 页"
                            else "${currentIndex + 1} / ${order.size}"
                        Text(count, style = MaterialTheme.typography.labelMedium,
                            color = colors.onSurfaceVariant)
                        TextButton(enabled = canTurn(1), onClick = { turn(1) }) {
                            Text(if (paged) "下一页" else "下一节")
                        }
                    }
                }
            }
        },
    ) { padding ->
        Box(Modifier.fillMaxSize().padding(padding), contentAlignment = Alignment.Center) {
            val request = navigation
            key(request.generation, paged) {
                var state by remember { mutableStateOf(EpubDocumentState.Loading) }
                if (state != EpubDocumentState.RendererFailed) AndroidView(
                    modifier = Modifier.widthIn(max = PocketMetrics.homeMax).fillMaxWidth().fillMaxHeight(),
                    factory = { context ->
                        val web = EpubWebView(
                            context, request, appearance, paged, { href -> currentLoadResource(href) },
                            onState = { state = it },
                            onPage = { page = it },
                            onPosition = { position, report ->
                                hasShownSection = true
                                lastPosition = position
                                if (report) currentOnLocationChanged(position)
                            },
                            onLink = { href, fragment ->
                                val section = order.getOrNull(order.sectionIndex(href))
                                if (section != null) openLocation(section.location().copy(fragment = fragment))
                            },
                        )
                        reader = web
                        val host = PocketEpubPageTurnHost(
                            context, web, colors.background.toArgb(),
                            position = web::pagePosition,
                            previewPage = web::previewPage,
                            afterDrawReady = web::afterDrawReady,
                            commitPage = web::commitPage,
                            canChangeSection = { direction -> currentIndex + direction in order.indices },
                            changeSection = ::changeSection,
                        )
                        pageTurnHost = host
                        web.requestPageTurn = host::turn
                        web.setReaderTextZoom(showSize)
                        web.open()
                        host
                    },
                    update = { (it.content as EpubWebView).setReaderTextZoom(showSize) },
                    onRelease = {
                        val web = it.content as EpubWebView
                        if (reader === web) reader = null
                        if (pageTurnHost === it) pageTurnHost = null
                        it.release()
                        web.release()
                    },
                )
                when (state) {
                    EpubDocumentState.Loading -> Box(Modifier.fillMaxSize().background(colors.background)
                        .padding(PocketMetrics.gutter), contentAlignment = Alignment.Center) {
                        Box(Modifier.widthIn(max = PocketMetrics.compactGrid).fillMaxWidth()) {
                            PocketLoading("正在载入章节")
                        }
                    }
                    EpubDocumentState.Failed, EpubDocumentState.RendererFailed -> Box(
                        Modifier.fillMaxSize().background(colors.background)
                        .padding(PocketMetrics.gutter), contentAlignment = Alignment.Center) {
                        PocketRetry("无法载入此章节。请检查与 Komga 的连接后重试。") {
                            navigation = request.copy(generation = request.generation + 1)
                        }
                    }
                    EpubDocumentState.Ready -> Unit
                }
            }
        }
    }

    if (showingToc) {
        val toc = publication.toc.filter { order.sectionIndex(it.href) >= 0 }.ifEmpty { order }
        ModalBottomSheet(
            onDismissRequest = { showingToc = false },
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
            containerColor = colors.background,
        ) {
            Text("目录", Modifier.padding(horizontal = PocketMetrics.gutter, vertical = PocketMetrics.sm),
                style = MaterialTheme.typography.titleLarge)
            LazyColumn(Modifier.fillMaxWidth().weight(1f, fill = false)) {
                items(toc) { entry ->
                    val chapter = order.sectionIndex(entry.href)
                    ListItem(
                        headlineContent = { Text(entry.title.ifBlank { "第 ${chapter + 1} 节" }) },
                        modifier = Modifier.clickable {
                            openLocation(order[chapter].location().copy(fragment = entry.href.fragment()))
                            showingToc = false
                        },
                    )
                }
            }
        }
    }
}

private fun List<EpubLink>.sectionIndex(href: String): Int {
    val path = epubResourcePath(href.substringBefore('#')) ?: return -1
    return indexOfFirst { it.href.substringBefore('#') == path }
}

private fun String.fragment(): String? = substringAfter('#', "").takeIf(String::isNotEmpty)

private fun EpubLink.location(): EpubLocation =
    EpubLocation(href.substringBefore('#'), 0.0, href.fragment(), type, title.ifBlank { null })

private data class EpubColors(val paper: Color, val ink: Color, val link: Color) {
    fun style(paged: Boolean): String = """
            <meta name="viewport" content="width=device-width, initial-scale=1" />
            <style>
            :root { color-scheme: ${if (paper.luminance() < 0.5f) "dark" else "light"}; }
            html, body { color: ${ink.cssHex()} !important; background-color: ${paper.cssHex()} !important; }
            body { margin: ${PocketMetrics.gutter.value}px !important; overflow-wrap: anywhere; }
            a { color: ${link.cssHex()}; }
            img, svg, video { max-width: 100%; }
            ${if (paged) pocketEpubPagedCss else ""}
            </style>
        """.trimIndent()
}

private fun Color.cssHex(): String = "#${(toArgb() and 0xffffff).toString(16).padStart(6, '0')}"

private fun epubHtml(resource: EpubResource, colors: EpubColors, paged: Boolean): ByteArray {
    val mediaCharset = resource.mediaType.split(';').drop(1).firstNotNullOfOrNull {
        val parameter = it.split('=', limit = 2)
        parameter.getOrNull(1)?.trim()?.trim('"', '\'')?.takeIf { _ ->
            parameter[0].trim().equals("charset", ignoreCase = true)
        }
    }
    val bytes = resource.bytes
    val possibleUtf16 = if (bytes.size >= 2) {
        val first = bytes[0].toInt() and 255
        val second = bytes[1].toInt() and 255
        (first == 255 && second == 254) || (first == 254 && second == 255)
    } else false
    val charsetName = mediaCharset ?: EpubCharset.find(bytes.copyOfRange(0, minOf(bytes.size, 128))
        .toString(Charsets.US_ASCII))?.groupValues?.get(1)
    val charset = if (possibleUtf16) Charsets.UTF_16 else
        charsetName?.let { runCatching { Charset.forName(it) }.getOrNull() } ?: Charsets.UTF_8
    val html = bytes.toString(charset).removePrefix("\uFEFF")
    val style = colors.style(paged)
    val headEnd = EpubHeadEndTag.find(html)
    val head = EpubHeadTag.find(html)
    val document = EpubHtmlTag.find(html)
    return when {
        headEnd != null -> html.replaceRange(headEnd.range.first, headEnd.range.first, style)
        head != null -> html.replaceRange(head.range.last + 1, head.range.last + 1, style)
        document != null -> html.replaceRange(document.range.last + 1, document.range.last + 1, "<head>$style</head>")
        else -> "<!doctype html><html><head>$style</head><body>$html</body></html>"
    }.toByteArray(Charsets.UTF_8)
}

// AndroidView creates this WebView with the book's resource loader and callbacks.
@android.annotation.SuppressLint("ViewConstructor")
private class EpubWebView(
    context: Context,
    private val navigation: EpubNavigation,
    private val colors: EpubColors,
    private val paged: Boolean,
    private val loadResource: suspend (String) -> EpubResource,
    private val onState: (EpubDocumentState) -> Unit,
    private val onPage: (PocketEpubPagePosition?) -> Unit,
    private val onPosition: (EpubLocation, Boolean) -> Unit,
    private val onLink: (String, String?) -> Unit,
) : WebView(context) {
    private val resourceJob = SupervisorJob()
    private var ready = false
    private var finishingInitialLoad = false
    private var failed = false
    private var restoring = false
    private var interacted = false
    private var hasUnreportedScroll = false
    private var released = false
    private var rendererGone = false
    private var restoreId = 0L
    private var drawId = 0L
    private var lastProgress = navigation.location.progression.takeIf(Double::isFinite)?.coerceIn(0.0, 1.0) ?: 0.0
    private val reportScroll = Runnable { flushProgress() }
    var requestPageTurn: ((Int) -> Unit)? = null

    init {
        setBackgroundColor(colors.paper.toArgb())
        if (paged) {
            isHorizontalScrollBarEnabled = false
            isVerticalScrollBarEnabled = false
            overScrollMode = OVER_SCROLL_NEVER
        }
        with(settings) {
            javaScriptEnabled = false
            allowFileAccess = false
            allowContentAccess = false
            blockNetworkLoads = true
            domStorageEnabled = false
            setSupportMultipleWindows(false)
            cacheMode = WebSettings.LOAD_NO_CACHE
            useWideViewPort = true
            loadWithOverviewMode = false
            if (paged) setSupportZoom(false)
        }
        webViewClient = object : WebViewClient() {
            override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse? {
                if (!request.isForMainFrame && request.url.scheme == "data") return null
                val href = request.url.bookHref()
                if (href == null || request.method != "GET") return rejected(403, "Forbidden")
                return try {
                    val resource = runBlocking(resourceJob) { loadResource(href) }
                    if (request.isForMainFrame && resource.bytes.isEmpty()) return rejected(502, "Empty document")
                    val mimeType = resource.mediaType.substringBefore(';').trim().lowercase()
                    val document = request.isForMainFrame && (
                        mimeType in EpubHtmlTypes ||
                            mimeType == "application/octet-stream" && navigation.location.type in EpubHtmlTypes
                        )
                    if (request.isForMainFrame && !document && !mimeType.startsWith("image/")) {
                        return rejected(415, "Unsupported document")
                    }
                    val charset = if (document) "UTF-8" else resource.mediaType.substringAfter("charset=", "")
                        .substringBefore(';').trim().trim('"', '\'').ifEmpty { null }
                    val bytes = if (document) epubHtml(resource, colors, paged) else resource.bytes
                    WebResourceResponse(if (document) "text/html" else mimeType, charset, 200, "OK",
                        EpubHeaders, bytes.inputStream())
                } catch (_: CancellationException) {
                    rejected(503, "Unavailable")
                } catch (_: Exception) {
                    rejected(502, "Unavailable")
                }
            }

            override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                if (request.isForMainFrame && request.hasGesture() && request.method == "GET") {
                    request.url.bookHref()?.let { onLink(it, request.url.encodedFragment) }
                }
                return true
            }

            override fun onPageFinished(view: WebView, url: String) {
                if (released || failed || finishingInitialLoad || url.toUri().bookHref() == null) return
                finishingInitialLoad = true
                restore(lastProgress, preserveFragment = lastProgress == 0.0 && navigation.location.fragment != null) {
                    ready = true
                    onState(EpubDocumentState.Ready)
                    onPage(pagePosition())
                    onPosition(navigation.location.copy(progression = lastProgress), navigation.recordOnLoad)
                }
            }

            override fun onReceivedError(view: WebView, request: WebResourceRequest, error: WebResourceError) {
                if (request.isForMainFrame) fail()
            }

            override fun onReceivedHttpError(view: WebView, request: WebResourceRequest, response: WebResourceResponse) {
                if (request.isForMainFrame) fail()
            }

            override fun onRenderProcessGone(view: WebView, detail: RenderProcessGoneDetail): Boolean {
                rendererGone = true
                fail()
                return true
            }
        }
    }

    fun open() {
        val location = navigation.location
        val address = Uri.Builder().scheme("https").authority(EpubReaderHost)
            .encodedPath("/" + location.href.substringBefore('#').trimStart('/')).encodedFragment(location.fragment).build()
        if (address.bookHref() == null) fail() else loadUrl(address.toString())
    }

    fun setReaderTextZoom(zoom: Int) {
        if (released || failed || settings.textZoom == zoom) return
        flushProgress()
        if (ready) restoring = true
        settings.textZoom = zoom
        if (ready) restore(lastProgress)
    }

    fun pagePosition(): PocketEpubPagePosition? {
        if (!paged || !ready || restoring || failed || released || width == 0) return null
        val layout = horizontalLayout
        return PocketEpubPagePosition(layout.pageAtX(scrollX), layout.pageCount)
    }

    fun previewPage(page: Int) {
        if (!paged || failed || released) return
        scrollTo(horizontalLayout.xForPage(page), 0)
    }

    fun afterDrawReady(action: () -> Unit) {
        if (released || failed) return
        postVisualStateCallback(++drawId, object : VisualStateCallback() {
            override fun onComplete(id: Long) {
                if (!released && !failed) action()
            }
        })
    }

    fun commitPage(page: Int) {
        if (pagePosition() == null) return
        val layout = horizontalLayout
        previewPage(page)
        lastProgress = layout.progressAtX(scrollX)
        onPage(pagePosition())
        onPosition(navigation.location.copy(progression = lastProgress, fragment = null), true)
    }

    private fun restore(progression: Double, preserveFragment: Boolean = false, onRestored: () -> Unit = {}) {
        restoring = true
        interacted = false
        val requestId = ++restoreId
        postVisualStateCallback(requestId, object : WebView.VisualStateCallback() {
            override fun onComplete(id: Long) {
                post {
                    if (released || failed || requestId != restoreId) return@post
                    if (paged) {
                        val layout = horizontalLayout
                        val x = if (preserveFragment) layout.xForPage(layout.pageAtX(scrollX))
                            else layout.xForProgress(progression)
                        scrollTo(x, 0)
                    } else if (!preserveFragment) scrollTo(0, (progression * scrollLimit).roundToInt())
                    lastProgress = measuredProgress ?: progression
                    restoring = false
                    if (ready) onPage(pagePosition())
                    onRestored()
                }
            }
        })
    }

    override fun onSizeChanged(width: Int, height: Int, oldWidth: Int, oldHeight: Int) {
        val changed = ready && !failed && !released && !restoring && oldWidth > 0 && oldHeight > 0
        if (changed) {
            flushProgress()
            restoring = true
        }
        super.onSizeChanged(width, height, oldWidth, oldHeight)
        if (changed) restore(lastProgress)
    }

    override fun dispatchTouchEvent(event: MotionEvent): Boolean {
        if (ready && !restoring && event.actionMasked == MotionEvent.ACTION_DOWN) interacted = true
        return super.dispatchTouchEvent(event)
    }

    override fun onGenericMotionEvent(event: MotionEvent): Boolean {
        if (ready && !restoring && event.actionMasked == MotionEvent.ACTION_SCROLL) interacted = true
        return super.onGenericMotionEvent(event)
    }

    override fun onKeyDown(keyCode: Int, event: KeyEvent): Boolean {
        if (paged && pagePosition() != null) {
            val direction = when (keyCode) {
                KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_PAGE_UP -> -1
                KeyEvent.KEYCODE_DPAD_RIGHT, KeyEvent.KEYCODE_PAGE_DOWN -> 1
                else -> 0
            }
            val turn = requestPageTurn
            if (direction != 0 && turn != null) {
                turn(direction)
                return true
            }
        }
        if (ready && !restoring) interacted = true
        return super.onKeyDown(keyCode, event)
    }

    override fun performAccessibilityAction(action: Int, arguments: Bundle?): Boolean {
        if (paged && pagePosition() != null) {
            val turn = requestPageTurn
            if (turn != null && (action == AccessibilityNodeInfo.ACTION_SCROLL_FORWARD ||
                    action == AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD)) {
                turn(if (action == AccessibilityNodeInfo.ACTION_SCROLL_FORWARD) 1 else -1)
                return true
            }
        }
        if (ready && !restoring && (action == AccessibilityNodeInfo.ACTION_SCROLL_FORWARD ||
                action == AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD)) interacted = true
        return super.performAccessibilityAction(action, arguments)
    }

    override fun onScrollChanged(left: Int, top: Int, oldLeft: Int, oldTop: Int) {
        super.onScrollChanged(left, top, oldLeft, oldTop)
        if (paged || top == oldTop || !ready || restoring || !interacted || failed || released) return
        lastProgress = measuredProgress ?: return
        hasUnreportedScroll = true
        removeCallbacks(reportScroll)
        postDelayed(reportScroll, EpubScrollSettleMillis)
    }

    fun flushProgress() {
        removeCallbacks(reportScroll)
        if (!hasUnreportedScroll || released || failed) return
        hasUnreportedScroll = false
        onPosition(navigation.location.copy(progression = lastProgress, fragment = null), true)
    }

    fun release() {
        flushProgress()
        released = true
        requestPageTurn = null
        removeCallbacks(reportScroll)
        resourceJob.cancel()
        if (!rendererGone) stopLoading()
        destroy()
    }

    private fun fail() {
        if (released || failed && !rendererGone) return
        failed = true
        removeCallbacks(reportScroll)
        onState(if (rendererGone) EpubDocumentState.RendererFailed else EpubDocumentState.Failed)
    }

    private val scrollLimit: Int
        get() = (computeVerticalScrollRange() - computeVerticalScrollExtent()).coerceAtLeast(0)

    private val horizontalLayout: EpubPageLayout
        get() = EpubPageLayout(width, (computeHorizontalScrollRange() - computeHorizontalScrollExtent()).coerceAtLeast(0))

    private val measuredProgress: Double?
        get() = if (paged) horizontalLayout.takeIf { it.pageCount > 1 }?.progressAtX(scrollX)
        else scrollLimit.takeIf { it > 0 }?.let { (scrollY.toDouble() / it).coerceIn(0.0, 1.0) }
}

private fun Uri.bookHref(): String? {
    if (scheme != "https" || encodedAuthority != EpubReaderHost) return null
    return encodedPath?.removePrefix("/")?.let(::epubResourcePath)
}

private fun rejected(status: Int, reason: String): WebResourceResponse =
    WebResourceResponse("text/plain", "UTF-8", status, reason, EpubHeaders, ByteArray(0).inputStream())

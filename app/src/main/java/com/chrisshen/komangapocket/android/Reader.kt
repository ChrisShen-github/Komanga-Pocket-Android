package com.chrisshen.komangapocket.android

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.pm.ApplicationInfo
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.Log
import android.util.LruCache
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PagerDefaults
import androidx.compose.foundation.pager.PagerSnapDistance
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.KeyboardArrowLeft
import androidx.compose.material.icons.filled.KeyboardArrowRight
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import kotlin.coroutines.coroutineContext
import kotlin.math.roundToInt

private object ReaderStyle {
    val canvas = Color(0xFF1F1C1F)
    val ink = Color(0xFFFAF1ED)
    val secondaryInk = ink.copy(alpha = 0.76f)
    val separator = ink.copy(alpha = 0.15f)
    val padding = 16.dp
    val smallPadding = 8.dp
    val compactPadding = 4.dp
    const val centerTapArea = 0.60f
    const val slowDragThreshold = 0.24f
    const val adjacentPages = 1
    const val positionSettleMillis = 350L
}

private const val ReaderCacheTag = "KomangaReader"

@Composable
fun PocketReader(
    title: String,
    chapter: String,
    pages: List<Int>,
    startPage: Int,
    onPageChanged: (Int) -> Unit,
    onBack: () -> Unit,
) {
    val resources = LocalResources.current
    val scope = rememberCoroutineScope()
    val debugBuild = (LocalContext.current.applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE) != 0
    val pageCache = remember(resources, pages, scope, debugBuild) {
        ReaderPageCache(scope, debugBuild, { resources.getResourceEntryName(pages[it]) }) { page ->
            withContext(Dispatchers.IO) {
                val options = BitmapFactory.Options().apply { inScaled = false }
                BitmapFactory.decodeResource(resources, pages[page], options)
            }
        }
    }
    ReaderContent(title, chapter, pages.size, startPage, pageCache, onPageChanged, onBack)
}

@Composable
fun PocketReader(
    title: String,
    chapter: String,
    pageCount: Int,
    startPage: Int,
    loadPage: suspend (Int) -> ByteArray,
    onPageChanged: (Int) -> Unit,
    onBack: () -> Unit,
    onCompleted: (() -> Unit)? = null,
    beforeRetry: suspend (Int) -> Unit = {},
) {
    val currentLoader by rememberUpdatedState(loadPage)
    val size = LocalWindowInfo.current.containerSize
    val decodeLongEdge by rememberUpdatedState((maxOf(size.width, size.height) * 1.25f).toInt().coerceIn(1600, 4096))
    val scope = rememberCoroutineScope()
    val debugBuild = (LocalContext.current.applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE) != 0
    val pageCache = remember(scope, debugBuild) {
        ReaderPageCache(scope, debugBuild, { "page ${it + 1}" }) { page ->
            val bytes = currentLoader(page)
            val targetEdge = decodeLongEdge
            withContext(Dispatchers.IO) { decodeReaderPage(bytes, targetEdge) }
        }
    }
    ReaderContent(title, chapter, pageCount, startPage, pageCache, onPageChanged, onBack, onCompleted, beforeRetry)
}

@Composable
private fun ReaderContent(
    title: String,
    chapter: String,
    pageCount: Int,
    startPage: Int,
    pageCache: ReaderPageCache,
    onPageChanged: (Int) -> Unit,
    onBack: () -> Unit,
    onCompleted: (() -> Unit)? = null,
    beforeRetry: suspend (Int) -> Unit = {},
) {
    var showControls by remember { mutableStateOf(false) }
    ReaderSystemBars(showControls)

    if (pageCount <= 0) {
        Box(
            modifier = Modifier.fillMaxSize().background(ReaderStyle.canvas),
            contentAlignment = Alignment.Center,
        ) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text("这一章暂无可读页面", color = ReaderStyle.ink)
                TextButton(onClick = onBack) { Text("返回", color = ReaderStyle.ink) }
            }
        }
        return
    }

    val pager = rememberPagerState(initialPage = startPage.coerceIn(0 until pageCount)) { pageCount }
    val coroutineScope = rememberCoroutineScope()
    val reportPosition by rememberUpdatedState(onPageChanged)
    val prepareRetry by rememberUpdatedState(beforeRetry)
    var lastReportedPage by remember { mutableIntStateOf(-1) }
    var completionRequested by remember { mutableStateOf(false) }

    val current = pager.currentPage
    val prefetch = remember(pageCache) { ReaderPrefetchWindow(current) }
    LaunchedEffect(pageCache, current, pageCount) {
        val adjacent = prefetch.neighbors(current, pageCount)
        pageCache.cancelExcept(adjacent + current)
        // Let the current slot submit its visible load before starting speculative work.
        withFrameNanos { }
        for (page in adjacent) pageCache.load(page, speculative = true)
    }

    val goToPage: (Int) -> Unit = { target ->
        coroutineScope.launch { pager.animateScrollToPage(target.coerceIn(0 until pageCount)) }
    }

    Box(Modifier.fillMaxSize().background(ReaderStyle.canvas)) {
        // Manga order is independent of the device's interface language.
        CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
            HorizontalPager(
                state = pager,
                modifier = Modifier.fillMaxSize(),
                reverseLayout = true,
                beyondViewportPageCount = ReaderStyle.adjacentPages,
                flingBehavior = PagerDefaults.flingBehavior(
                    state = pager,
                    pagerSnapDistance = PagerSnapDistance.atMost(1),
                    snapPositionalThreshold = ReaderStyle.slowDragThreshold,
                ),
            ) { page ->
                ReaderPage(
                    page = page,
                    cache = pageCache,
                    focused = page == current,
                    settled = !pager.isScrollInProgress && pager.settledPage == page,
                    controlsVisible = showControls,
                    beforeRetry = { prepareRetry(page) },
                    onToggleControls = { showControls = !showControls },
                    onDisplayed = {
                        if (lastReportedPage != page) {
                            lastReportedPage = page
                            pageCache.traceSettled(page)
                            reportPosition(page)
                        }
                    },
                )
            }
        }

        if (showControls) {
            ReaderHeader(title, chapter, onBack, Modifier.align(Alignment.TopCenter))
            val completeLastPage = onCompleted?.takeIf {
                current == pageCount - 1 && lastReportedPage == current && !pager.isScrollInProgress && !completionRequested
            }
            ReaderFooter(
                page = current,
                pageCount = pageCount,
                onPageSelected = goToPage,
                modifier = Modifier.align(Alignment.BottomCenter),
                onComplete = completeLastPage?.let { markRead ->
                    {
                        completionRequested = true
                        markRead()
                    }
                },
            )
        }
    }
}

@Composable
private fun ReaderPage(
    page: Int,
    cache: ReaderPageCache,
    focused: Boolean,
    settled: Boolean,
    controlsVisible: Boolean,
    beforeRetry: suspend () -> Unit,
    onToggleControls: () -> Unit,
    onDisplayed: () -> Unit,
) {
    var retry by remember(cache, page) { mutableIntStateOf(0) }
    var preparedRetry by remember(cache, page) { mutableIntStateOf(0) }
    var failed by remember(cache, page) { mutableStateOf(false) }
    val image = remember(cache, page, cache.revision) { cache.peek(page) }
    val prepareRetry by rememberUpdatedState(beforeRetry)
    LaunchedEffect(cache, page, focused, retry, image != null) {
        if (!focused || image != null || failed) return@LaunchedEffect
        if (retry != preparedRetry) {
            try {
                prepareRetry()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                // Disk cache invalidation is best effort. The page request still gets a retry.
            }
            cache.allowRetry(page)
            preparedRetry = retry
        }
        failed = cache.load(page, speculative = false) == null
    }

    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        // Keep the tap region inside the pager item, behind any interactive error affordance.
        val controlsLabel = if (controlsVisible) "隐藏阅读工具栏" else "显示阅读工具栏"
        Box(
            Modifier.fillMaxSize(ReaderStyle.centerTapArea)
                .semantics { contentDescription = controlsLabel }
                .clickable(
                    interactionSource = null,
                    indication = null,
                    onClickLabel = controlsLabel,
                    onClick = onToggleControls,
                ),
        )
        when {
            image == null && failed -> Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text("这一页加载失败", color = ReaderStyle.ink)
                TextButton(onClick = {
                    failed = false
                    retry++
                }) { Text("重试本页", color = ReaderStyle.ink) }
            }
            image == null -> CircularProgressIndicator(color = ReaderStyle.ink)
            else -> {
                val bitmap = remember(image) { image.asImageBitmap() }
                Image(
                    bitmap = bitmap,
                    contentDescription = "第 ${page + 1} 页",
                    contentScale = ContentScale.Fit,
                    modifier = Modifier.fillMaxSize().semantics {
                        onClick(label = controlsLabel) {
                            onToggleControls()
                            true
                        }
                    },
                )
                val reportDisplayed by rememberUpdatedState(onDisplayed)
                LaunchedEffect(settled, bitmap) {
                    if (settled) {
                        withFrameNanos { }
                        delay(ReaderStyle.positionSettleMillis)
                        reportDisplayed()
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ReaderHeader(title: String, chapter: String, onBack: () -> Unit, modifier: Modifier) {
    Column(modifier.fillMaxWidth()) {
        TopAppBar(
            title = {
                Column(verticalArrangement = Arrangement.spacedBy(ReaderStyle.compactPadding)) {
                    Text(title, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(
                        chapter,
                        style = MaterialTheme.typography.bodyMedium,
                        color = ReaderStyle.secondaryInk,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            },
            navigationIcon = {
                IconButton(onClick = onBack) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "退出阅读")
                }
            },
            colors = TopAppBarDefaults.topAppBarColors(
                containerColor = ReaderStyle.canvas,
                navigationIconContentColor = ReaderStyle.ink,
                titleContentColor = ReaderStyle.ink,
            ),
            windowInsets = WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal),
        )
        HorizontalDivider(color = ReaderStyle.separator)
    }
}

@Composable
private fun ReaderFooter(
    page: Int,
    pageCount: Int,
    onPageSelected: (Int) -> Unit,
    modifier: Modifier,
    onComplete: (() -> Unit)?,
) {
    var previewPage by remember { mutableStateOf<Float?>(null) }
    val shownPage = previewPage?.roundToInt() ?: page

    Surface(modifier = modifier.fillMaxWidth(), color = ReaderStyle.canvas, contentColor = ReaderStyle.ink) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            HorizontalDivider(color = ReaderStyle.separator)
            Column(
                modifier = Modifier.fillMaxWidth()
                    .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Bottom + WindowInsetsSides.Horizontal))
                    .padding(horizontal = ReaderStyle.padding, vertical = ReaderStyle.smallPadding),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text(
                    "${shownPage + 1} / $pageCount",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.semantics { contentDescription = "第 ${shownPage + 1} 页，共 $pageCount 页" },
                )
                Row(verticalAlignment = Alignment.CenterVertically) {
                    ReaderPageAction(
                        label = "下一页",
                        forward = true,
                        enabled = page < pageCount - 1,
                        onClick = { onPageSelected(page + 1) },
                    )
                    Slider(
                        value = previewPage ?: page.toFloat(),
                        valueRange = 0f..(pageCount - 1).coerceAtLeast(1).toFloat(),
                        onValueChange = { previewPage = it },
                        onValueChangeFinished = {
                            previewPage?.roundToInt()?.let(onPageSelected)
                            previewPage = null
                        },
                        enabled = pageCount > 1,
                        modifier = Modifier.weight(1f).padding(horizontal = ReaderStyle.smallPadding)
                            .semantics {
                                contentDescription = "阅读进度"
                                stateDescription = "第 ${shownPage + 1} 页，共 $pageCount 页"
                            },
                        colors = SliderDefaults.colors(
                            thumbColor = ReaderStyle.ink,
                            activeTrackColor = ReaderStyle.ink,
                            inactiveTrackColor = ReaderStyle.separator,
                        ),
                    )
                    ReaderPageAction(
                        label = "上一页",
                        forward = false,
                        enabled = page > 0,
                        onClick = { onPageSelected(page - 1) },
                    )
                }
                if (onComplete != null) {
                    TextButton(onClick = onComplete) { Text("标为已读", color = ReaderStyle.ink) }
                }
            }
        }
    }
}

@Composable
private fun ReaderPageAction(label: String, forward: Boolean, enabled: Boolean, onClick: () -> Unit) {
    TextButton(onClick = onClick, enabled = enabled) {
        val tint = if (enabled) ReaderStyle.ink else ReaderStyle.secondaryInk.copy(alpha = 0.40f)
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Icon(
                if (forward) Icons.Filled.KeyboardArrowLeft else Icons.Filled.KeyboardArrowRight,
                contentDescription = null,
                tint = tint,
            )
            Text(label, color = tint, style = MaterialTheme.typography.labelMedium)
        }
    }
}

@Composable
private fun ReaderSystemBars(controlsVisible: Boolean) {
    val view = LocalView.current
    val window = view.context.readerActivity()?.window ?: return
    val controller = remember(window, view) { WindowCompat.getInsetsController(window, view) }
    val bars = WindowInsetsCompat.Type.systemBars()

    DisposableEffect(controller) {
        val previousBehavior = controller.systemBarsBehavior
        val wasLightStatusBar = controller.isAppearanceLightStatusBars
        val wasLightNavigationBar = controller.isAppearanceLightNavigationBars
        controller.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        controller.isAppearanceLightStatusBars = false
        controller.isAppearanceLightNavigationBars = false
        onDispose {
            controller.show(bars)
            controller.systemBarsBehavior = previousBehavior
            controller.isAppearanceLightStatusBars = wasLightStatusBar
            controller.isAppearanceLightNavigationBars = wasLightNavigationBar
        }
    }

    LaunchedEffect(controller, controlsVisible) {
        if (controlsVisible) controller.show(bars) else controller.hide(bars)
    }
}

private tailrec fun Context.readerActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.readerActivity()
    else -> null
}

private class ReaderPrefetchWindow(private var anchor: Int, private var direction: Int = 1) {
    fun neighbors(page: Int, pageCount: Int): List<Int> {
        if (page != anchor) direction = if (page > anchor) 1 else -1
        anchor = page
        return listOf(page + direction, page - direction).filter { it in 0 until pageCount }
    }
}

/** Decode page images once, keep image lookups on Main, and reserve capacity for visible pages. */
private class ReaderPageCache(
    private val scope: CoroutineScope,
    private val debugBuild: Boolean,
    private val pageLabel: (Int) -> String,
    private val decode: suspend (Int) -> Bitmap?,
) {
    private class Request(val speculative: Boolean) {
        var loading = false
        lateinit var result: Deferred<Bitmap?>
    }

    private val visibleSlots = Semaphore(2)
    private val speculativeSlot = Semaphore(1)
    private val requests = mutableMapOf<Int, Request>()
    private val failedVisiblePages = mutableSetOf<Int>()
    private val images = object : LruCache<Int, Bitmap>(48 * 1024 * 1024) {
        override fun sizeOf(key: Int, value: Bitmap) = value.allocationByteCount
    }
    var revision by mutableIntStateOf(0)
        private set

    fun peek(page: Int): Bitmap? = images.get(page)

    suspend fun load(page: Int, speculative: Boolean): Bitmap? {
        peek(page)?.let {
            trace(page, "memory-hit")
            return it
        }
        if (page in failedVisiblePages) return null
        val existing = requests[page]
        // Promote a queued prefetch when this page becomes visible. Keep an active fetch shared.
        if (!speculative && existing?.speculative == true && !existing.loading) {
            requests.remove(page)
            existing.result.cancel()
        }
        val request = requests[page] ?: newRequest(page, speculative)
        val image = try {
            request.result.await()
        } catch (cancelled: CancellationException) {
            coroutineContext.ensureActive()
            return null
        }
        if (image == null && !speculative) failedVisiblePages.add(page)
        return image
    }

    fun allowRetry(page: Int) { failedVisiblePages.remove(page) }

    fun cancelExcept(nearby: List<Int>) {
        for (page in requests.keys.toList()) {
            if (page !in nearby) requests.remove(page)?.result?.cancel()
        }
    }

    fun traceSettled(page: Int) = trace(page, "settled memory=${peek(page) != null}")

    private fun newRequest(page: Int, speculative: Boolean): Request {
        val request = Request(speculative)
        request.result = scope.async(start = CoroutineStart.LAZY) {
            try {
                val slot = if (speculative) speculativeSlot else visibleSlots
                slot.withPermit {
                    request.loading = true
                    decode(page)?.also { image ->
                        ensureActive()
                        images.put(page, image)
                        revision++
                        trace(page, "decoded")
                    }
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                null
            } finally {
                if (requests[page] === request) requests.remove(page)
            }
        }
        requests[page] = request
        return request
    }

    private fun trace(page: Int, action: String) {
        if (debugBuild && Log.isLoggable(ReaderCacheTag, Log.DEBUG)) {
            Log.d(ReaderCacheTag, "$action ${pageLabel(page)}")
        }
    }
}

private fun decodeReaderPage(bytes: ByteArray, longEdge: Int): Bitmap? {
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
    val width = bounds.outWidth.toLong()
    val height = bounds.outHeight.toLong()
    if (width <= 0 || height <= 0) return null

    var sample = 1
    while ((width / sample + 1) * (height / sample + 1) > 3_145_728L || maxOf(width, height) / sample > longEdge) {
        sample *= 2
    }
    val options = BitmapFactory.Options().apply { inSampleSize = sample }
    return BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options)
}

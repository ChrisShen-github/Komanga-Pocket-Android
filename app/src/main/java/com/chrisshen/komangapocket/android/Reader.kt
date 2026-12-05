package com.chrisshen.komangapocket.android

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.pm.ApplicationInfo
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.Log
import android.util.LruCache
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsDraggedAsState
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsIgnoringVisibility
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PagerDefaults
import androidx.compose.foundation.pager.PagerSnapDistance
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.hideFromAccessibility
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.semantics.text
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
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
    val separator = ink.copy(alpha = 0.09f)
    val timeline = ink.copy(alpha = 0.28f)
    val headerShade = Brush.verticalGradient(listOf(canvas.copy(alpha = 0.97f), canvas.copy(alpha = 0.81f)))
    val footerShade = Brush.verticalGradient(listOf(canvas.copy(alpha = 0.81f), canvas.copy(alpha = 0.97f)))
    val padding = 16.dp
    val smallPadding = 8.dp
    val compactPadding = 4.dp
    const val centerTapArea = 0.60f
    const val slowDragThreshold = 0.24f
    const val positionSettleMillis = 350L
}

private const val ReaderCacheTag = "KomangaReader"

internal enum class PocketReaderFit(val label: String) {
    Automatic("显示整页"),
    Original("原始比例（不放大）"),
    Width("适应宽度"),
    Height("适应高度"),
}

internal enum class PocketReaderMode(val label: String) {
    Single("单页"),
    Spread("双页"),
    Continuous("连续滚动"),
}

internal data class PocketReaderPreferences(
    val rightToLeft: Boolean = true,
    val fit: PocketReaderFit = PocketReaderFit.Automatic,
    val readAhead: Int = 2,
    val mode: PocketReaderMode = PocketReaderMode.Single,
)

@Composable
internal fun PocketReader(
    title: String,
    chapter: String,
    pages: List<Int>,
    startPage: Int,
    onPageChanged: (Int) -> Unit,
    onBack: () -> Unit,
    preferences: PocketReaderPreferences = PocketReaderPreferences(),
    onSettings: (() -> Unit)? = null,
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
    ReaderContent(title, chapter, pages.size, startPage, pageCache, onPageChanged, onBack,
        preferences, onSettings)
}

@Composable
internal fun PocketReader(
    title: String,
    chapter: String,
    pageCount: Int,
    startPage: Int,
    loadPage: suspend (Int) -> ByteArray,
    onPageChanged: (Int) -> Unit,
    onBack: () -> Unit,
    onCompleted: (() -> Unit)? = null,
    beforeRetry: suspend (Int) -> Unit = {},
    preferences: PocketReaderPreferences = PocketReaderPreferences(),
    onSettings: (() -> Unit)? = null,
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
    ReaderContent(title, chapter, pageCount, startPage, pageCache, onPageChanged, onBack,
        preferences, onSettings, onCompleted, beforeRetry)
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
    preferences: PocketReaderPreferences,
    onSettings: (() -> Unit)?,
    onCompleted: (() -> Unit)? = null,
    beforeRetry: suspend (Int) -> Unit = {},
) {
    var showControls by rememberSaveable { mutableStateOf(false) }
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

    var logicalPage by rememberSaveable { mutableIntStateOf(startPage.coerceIn(0 until pageCount)) }
    var savedSeparation by rememberSaveable { mutableStateOf(IntArray(0)) }
    val separatedPages = remember(savedSeparation, pageCache.separatedPages) {
        savedSeparation.toSet() + pageCache.separatedPages
    }
    LaunchedEffect(separatedPages) {
        if (separatedPages.size != savedSeparation.size) savedSeparation = separatedPages.toIntArray()
    }
    var observed by remember { mutableStateOf<ReaderPosition?>(null) }
    var request by remember { mutableStateOf<ReaderJump?>(null) }
    val reportPosition by rememberUpdatedState(onPageChanged)
    val prepareRetry by rememberUpdatedState(beforeRetry)
    var lastReportedPage by rememberSaveable { mutableIntStateOf(-1) }
    var completionRequested by rememberSaveable { mutableStateOf(false) }
    val position = observed?.takeIf { it.mode == preferences.mode }
    val displayed = position?.displayedPage
    LaunchedEffect(displayed) {
        if (displayed != null && lastReportedPage != displayed) {
            withFrameNanos { }
            delay(ReaderStyle.positionSettleMillis)
            lastReportedPage = displayed
            pageCache.traceSettled(displayed)
            reportPosition(displayed)
        }
    }
    val goToPage: (Int) -> Unit = { target ->
        val page = target.coerceIn(0 until pageCount)
        logicalPage = page
        observed = null
        request = ReaderJump(page, (request?.sequence ?: 0) + 1)
    }

    Box(Modifier.fillMaxSize().background(ReaderStyle.canvas)) {
        key(preferences.mode) {
            val start = remember { logicalPage }
            val onToggleControls = { showControls = !showControls }
            val onPosition: (ReaderPosition) -> Unit = {
                if (it.jumpSequence == request?.sequence) {
                    observed = it
                    if (it.settled) logicalPage = it.page
                }
            }
            if (preferences.mode == PocketReaderMode.Continuous) {
                ContinuousReader(pageCount, start, request, pageCache, preferences, showControls, prepareRetry,
                    onToggleControls, onPosition)
            } else {
                HorizontalReader(pageCount, start, request, separatedPages, pageCache, preferences, showControls, prepareRetry,
                    onToggleControls, onPosition)
            }
        }

        val chromeSemantics = if (showControls) Modifier else Modifier.clearAndSetSemantics { hideFromAccessibility() }
        AnimatedVisibility(
            visible = showControls,
            modifier = Modifier.align(Alignment.TopCenter).then(chromeSemantics),
            enter = fadeIn(PocketMotion.reveal()),
            exit = fadeOut(PocketMotion.reveal()),
        ) {
            ReaderHeader(title, chapter, onBack, onSettings, interactive = showControls)
        }
        AnimatedVisibility(
            visible = showControls,
            modifier = Modifier.align(Alignment.BottomCenter).then(chromeSemantics),
            enter = fadeIn(PocketMotion.reveal()),
            exit = fadeOut(PocketMotion.reveal()),
        ) {
            val completeLastPage = onCompleted?.takeIf {
                position?.lastPageVisible == true && displayed != null &&
                    lastReportedPage == displayed && !completionRequested
            }
            ReaderFooter(
                page = position?.page ?: logicalPage,
                pageCount = pageCount,
                rightToLeft = preferences.rightToLeft,
                previous = position?.previous,
                next = position?.next,
                onPageSelected = goToPage,
                interactive = showControls,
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

private data class ReaderJump(val page: Int, val sequence: Int)

private data class ReaderPosition(
    val mode: PocketReaderMode,
    val page: Int,
    val settled: Boolean,
    val displayedPage: Int?,
    val previous: Int?,
    val next: Int?,
    val lastPageVisible: Boolean,
    val jumpSequence: Int?,
)

@Composable
private fun HorizontalReader(
    pageCount: Int,
    start: Int,
    jump: ReaderJump?,
    detectedSeparation: Set<Int>,
    cache: ReaderPageCache,
    preferences: PocketReaderPreferences,
    showControls: Boolean,
    beforeRetry: suspend (Int) -> Unit,
    onToggleControls: () -> Unit,
    onPosition: (ReaderPosition) -> Unit,
) {
    val spread = preferences.mode == PocketReaderMode.Spread
    val separatedPages = if (spread) detectedSeparation else emptySet()
    var appliedSeparatedPages by remember { mutableStateOf(separatedPages) }
    val layout = remember(pageCount, appliedSeparatedPages) { ReaderSpreadLayout(pageCount, appliedSeparatedPages) }
    val pager = rememberPagerState(initialPage = if (spread) layout.indexOf(start) else start) {
        if (spread) layout.count else pageCount
    }
    var appliedJump by remember { mutableStateOf(jump) }
    var preferredPage by remember { mutableIntStateOf(start) }
    var landingPage by remember { mutableStateOf<Int?>(start) }
    var initialized by remember { mutableStateOf(false) }
    val slot = pager.currentPage
    val pages = if (spread) layout.pagesAt(slot) else listOf(slot)
    val selected = preferredPage.takeIf { it in pages } ?: pages.firstOrNull() ?: start
    val moving = pager.isScrollInProgress
    val pendingLayout = separatedPages != appliedSeparatedPages
    val pendingJump = jump != appliedJump

    LaunchedEffect(initialized, pendingLayout, separatedPages, jump, moving) {
        if (moving && !pendingJump) return@LaunchedEffect
        if (initialized && !pendingLayout && !pendingJump) return@LaunchedEffect
        val target = when {
            pendingJump -> jump?.page ?: start
            !initialized -> start
            else -> selected
        }
        val newLayout = if (pendingLayout) ReaderSpreadLayout(pageCount, separatedPages) else layout
        preferredPage = target
        landingPage = target
        appliedJump = jump
        // Ask the pager to align to the logical page on the same remeasure as the slot change.
        pager.requestScrollToPage(if (spread) newLayout.indexOf(target) else target)
        appliedSeparatedPages = separatedPages
        initialized = true
    }
    LaunchedEffect(initialized, slot, appliedSeparatedPages, landingPage, moving) {
        if (!initialized) return@LaunchedEffect
        if (!moving && landingPage?.let { it in pages } == true) landingPage = null
        if (!moving && landingPage == null && !pendingLayout && !pendingJump) preferredPage = selected
    }
    val settled = initialized && !moving && !pendingLayout && !pendingJump && landingPage == null
    val ready = pages.isNotEmpty() && pages.all { cache.cached(it) != null }
    val lastPageVisible = pages.lastOrNull() == pageCount - 1 && ready
    val next = if (spread) layout.pagesAt(slot + 1).firstOrNull() else (slot + 1).takeIf { it < pageCount }
    val previous = if (spread) layout.pagesAt(slot - 1).firstOrNull() else (slot - 1).takeIf { it >= 0 }
    val position = ReaderPosition(preferences.mode, selected, settled, selected.takeIf { settled && ready },
        previous, next, settled && ready && lastPageVisible, appliedJump?.sequence)
    val publish by rememberUpdatedState(onPosition)
    LaunchedEffect(position) { publish(position) }

    ReaderPrefetch(cache, selected, pages, pageCount, preferences.readAhead)
    // Keep manga order consistent when Android itself uses a right-to-left language.
    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
        HorizontalPager(
            state = pager,
            modifier = Modifier.fillMaxSize(),
            reverseLayout = preferences.rightToLeft,
            beyondViewportPageCount = if (preferences.readAhead > 0) 1 else 0,
            flingBehavior = PagerDefaults.flingBehavior(
                state = pager,
                pagerSnapDistance = PagerSnapDistance.atMost(1),
                snapPositionalThreshold = ReaderStyle.slowDragThreshold,
            ),
            key = { index -> if (spread) layout.pagesAt(index).firstOrNull() ?: index else index },
        ) { index ->
            val unit = if (spread) layout.pagesAt(index) else listOf(index)
            val focused = index == slot
            if (unit.size == 1) {
                val page = unit.single()
                val loaded = readerPage(cache, page, focused) { beforeRetry(page) }
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    ReaderToolbarTouchTarget(showControls, onToggleControls)
                    if (loaded.image == null) {
                        ReaderPageStatus(loaded)
                    } else {
                        val image = remember(loaded.image) { loaded.image.asImageBitmap() }
                        ReaderArtwork(image, page, preferences.fit, readerControlsLabel(showControls), onToggleControls)
                    }
                }
            } else if (unit.size == 2) {
                SpreadReaderPage(unit, focused, cache, preferences, showControls, beforeRetry, onToggleControls)
            }
        }
    }
}

@Composable
private fun ContinuousReader(
    pageCount: Int,
    start: Int,
    jump: ReaderJump?,
    cache: ReaderPageCache,
    preferences: PocketReaderPreferences,
    showControls: Boolean,
    beforeRetry: suspend (Int) -> Unit,
    onToggleControls: () -> Unit,
    onPosition: (ReaderPosition) -> Unit,
) {
    val list = rememberLazyListState(initialFirstVisibleItemIndex = start)
    var pinnedPage by remember { mutableStateOf<Int?>(start) }
    var appliedJump by remember { mutableStateOf(jump) }
    var initialized by remember { mutableStateOf(false) }
    val moving = list.isScrollInProgress
    val pendingJump = jump != appliedJump
    LaunchedEffect(initialized, jump, moving) {
        if (!initialized || pendingJump) {
            val target = if (pendingJump) jump?.page ?: start else start
            pinnedPage = target
            list.requestScrollToItem(target)
            appliedJump = jump
            initialized = true
        } else if (moving) {
            pinnedPage = null
        }
    }
    val viewport = list.layoutInfo
    val visible = viewport.visibleItemsInfo
    val visiblePages = visible.map { it.index }
    val anchor = pinnedPage ?: when {
        !list.canScrollForward && pageCount - 1 in visiblePages -> pageCount - 1
        else -> visible.maxByOrNull { item ->
            minOf(item.offset + item.size, viewport.viewportEndOffset) - maxOf(item.offset, viewport.viewportStartOffset)
        }?.index ?: list.firstVisibleItemIndex
    }
    val ready = anchor in visiblePages && cache.cached(anchor) != null
    val settled = initialized && !moving && !pendingJump
    val lastPageVisible = pageCount - 1 in visiblePages && cache.cached(pageCount - 1) != null
    val position = ReaderPosition(PocketReaderMode.Continuous, anchor, settled, anchor.takeIf { settled && ready },
        (anchor - 1).takeIf { it >= 0 }, (anchor + 1).takeIf { it < pageCount },
        settled && anchor == pageCount - 1 && lastPageVisible, appliedJump?.sequence)
    val publish by rememberUpdatedState(onPosition)
    LaunchedEffect(position) { publish(position) }
    ReaderPrefetch(cache, anchor, visiblePages + anchor, pageCount, preferences.readAhead)

    BoxWithConstraints(Modifier.fillMaxSize()) {
        val viewportWidth = maxWidth
        val viewportHeight = maxHeight
        val density = LocalDensity.current
        LazyColumn(
            state = list,
            modifier = Modifier.fillMaxSize(),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            items(pageCount, key = { it }) { page ->
                val loaded = readerPage(cache, page, page in visiblePages || page == anchor) { beforeRetry(page) }
                val size = cache.pageDimensions(page)
                val aspect = size?.let { it.width.toFloat() / it.height } ?: 0.69f
                val width = when (preferences.fit) {
                    PocketReaderFit.Height -> minOf(viewportWidth, viewportHeight * aspect)
                    PocketReaderFit.Original -> minOf(viewportWidth,
                        size?.let { with(density) { it.width.toDp() } } ?: viewportWidth)
                    else -> viewportWidth
                }
                Box(Modifier.fillMaxWidth().height(maxOf(120.dp, width / aspect)),
                    contentAlignment = Alignment.Center) {
                    ReaderToolbarTouchTarget(showControls, onToggleControls, wholeHeight = true)
                    val bitmap = loaded.image
                    if (bitmap != null) {
                        Image(remember(bitmap) { bitmap.asImageBitmap() }, "第 ${page + 1} 页",
                            Modifier.width(width).height(width / aspect), contentScale = ContentScale.Fit)
                    } else if (page in visiblePages || page == anchor) ReaderPageStatus(loaded)
                }
            }
        }
    }
}

@Composable
private fun ReaderPrefetch(cache: ReaderPageCache, anchor: Int, active: List<Int>, pageCount: Int, readAhead: Int) {
    val prefetch = remember(cache) { ReaderPrefetchWindow(anchor) }
    LaunchedEffect(cache, anchor, active, pageCount, readAhead) {
        val adjacent = prefetch.neighbors(anchor, pageCount, readAhead.coerceIn(0, 12))
        cache.cancelExcept(adjacent + active)
        // Leave the current slot priority for visible requests before speculative loading.
        withFrameNanos { }
        for (page in adjacent) if (page !in active) cache.load(page, speculative = true)
    }
}

private data class ReaderPageLoad(val image: Bitmap?, val failed: Boolean, val retry: () -> Unit)

@Composable
private fun readerPage(
    cache: ReaderPageCache,
    page: Int,
    focused: Boolean,
    beforeRetry: suspend () -> Unit,
): ReaderPageLoad {
    var retry by remember(cache, page) { mutableIntStateOf(0) }
    var preparedRetry by remember(cache, page) { mutableIntStateOf(0) }
    var failed by remember(cache, page) { mutableStateOf(false) }
    val image = cache.cached(page)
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

    return ReaderPageLoad(image, failed) {
        failed = false
        retry++
    }
}

private fun readerControlsLabel(visible: Boolean): String = if (visible) "隐藏阅读工具栏" else "显示阅读工具栏"

@Composable
private fun ReaderToolbarTouchTarget(show: Boolean, onToggle: () -> Unit, wholeHeight: Boolean = false) {
    val label = readerControlsLabel(show)
    Box(
        Modifier.fillMaxWidth(ReaderStyle.centerTapArea)
            .then(if (wholeHeight) Modifier.fillMaxHeight() else Modifier.fillMaxHeight(ReaderStyle.centerTapArea))
            .semantics { contentDescription = label }
            .clickable(interactionSource = null, indication = null, onClickLabel = label, onClick = onToggle),
    )
}

@Composable
private fun ReaderPageStatus(load: ReaderPageLoad) {
    if (load.failed) {
        Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.padding(ReaderStyle.smallPadding)) {
            Text("这一页加载失败", color = ReaderStyle.ink)
            TextButton(onClick = load.retry) { Text("重试本页", color = ReaderStyle.ink) }
        }
    } else CircularProgressIndicator(color = ReaderStyle.ink)
}

@Composable
private fun SpreadReaderPage(
    pages: List<Int>,
    focused: Boolean,
    cache: ReaderPageCache,
    preferences: PocketReaderPreferences,
    showControls: Boolean,
    beforeRetry: suspend (Int) -> Unit,
    onToggle: () -> Unit,
) {
    val pair = if (preferences.rightToLeft) pages.asReversed() else pages
    val first = readerPage(cache, pair[0], focused) { beforeRetry(pair[0]) }
    val second = readerPage(cache, pair[1], focused) { beforeRetry(pair[1]) }
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        ReaderToolbarTouchTarget(showControls, onToggle)
        val left = first.image
        val right = second.image
        if (pair.any { it in cache.separatedPages }) {
            // Keep wide scans and failed pages out of a pair while an active swipe settles.
            CircularProgressIndicator(color = ReaderStyle.ink)
        } else if (left != null && right != null) {
            BoxWithConstraints(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                val leftAspect = left.width.toFloat() / left.height
                val rightAspect = right.width.toFloat() / right.height
                val naturalHeight = maxWidth / (leftAspect + rightAspect)
                val height = when (preferences.fit) {
                    PocketReaderFit.Width -> naturalHeight
                    PocketReaderFit.Original -> minOf(maxHeight, naturalHeight,
                        with(LocalDensity.current) { minOf(left.height, right.height).toDp() })
                    else -> minOf(maxHeight, naturalHeight)
                }
                val scrolling = if (height > maxHeight) Modifier.verticalScroll(rememberScrollState()) else Modifier
                Column(scrolling) {
                    Row {
                        Image(remember(left) { left.asImageBitmap() }, "第 ${pair[0] + 1} 页",
                            Modifier.width(height * leftAspect).height(height))
                        Image(remember(right) { right.asImageBitmap() }, "第 ${pair[1] + 1} 页",
                            Modifier.width(height * rightAspect).height(height))
                    }
                }
            }
        } else {
            Row(Modifier.fillMaxSize(), verticalAlignment = Alignment.CenterVertically) {
                for (load in listOf(first, second)) {
                    Box(Modifier.weight(1f), contentAlignment = Alignment.Center) {
                        if (load.image == null) ReaderPageStatus(load)
                    }
                }
            }
        }
    }
}

@Composable
private fun ReaderArtwork(
    image: ImageBitmap,
    page: Int,
    fit: PocketReaderFit,
    controlsLabel: String,
    onToggleControls: () -> Unit,
) {
    val description = "第 ${page + 1} 页"
    val artworkAction = Modifier.semantics {
        onClick(label = controlsLabel) {
            onToggleControls()
            true
        }
    }
    // Wide scans and the height mode stay contained, as in the iOS single-page reader.
    if (fit != PocketReaderFit.Width || image.width >= image.height) {
        val scale = if (fit == PocketReaderFit.Original) ContentScale.Inside else ContentScale.Fit
        Image(image, description, artworkAction.fillMaxSize(), contentScale = scale)
        return
    }
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val pageHeight = maxWidth * (image.height.toFloat() / image.width)
        if (pageHeight <= maxHeight) {
            Image(image, description, artworkAction.fillMaxSize(), contentScale = ContentScale.Fit)
        } else {
            val toggleControls by rememberUpdatedState(onToggleControls)
            Column(
                Modifier.fillMaxSize().pointerInput(Unit) {
                    awaitEachGesture {
                        val down = awaitFirstDown()
                        val margin = (1f - ReaderStyle.centerTapArea) / 2
                        val insideHorizontal = down.position.x in (size.width * margin)..(size.width * (1 - margin))
                        val insideVertical = down.position.y in (size.height * margin)..(size.height * (1 - margin))
                        if (insideHorizontal && insideVertical) {
                            waitForUpOrCancellation()?.let { up ->
                                up.consume()
                                toggleControls()
                            }
                        }
                    }
                }.verticalScroll(rememberScrollState()),
            ) {
                Image(image, description, artworkAction.fillMaxWidth().height(pageHeight),
                    contentScale = ContentScale.FillWidth)
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ReaderHeader(
    title: String,
    chapter: String,
    onBack: () -> Unit,
    onSettings: (() -> Unit)?,
    interactive: Boolean,
) {
    Surface(Modifier.fillMaxWidth(), color = Color.Transparent, contentColor = ReaderStyle.ink) {
        Column(Modifier.background(ReaderStyle.headerShade)) {
            Row(
                Modifier.fillMaxWidth()
                    .windowInsetsPadding(
                        WindowInsets.safeDrawing.union(WindowInsets.systemBarsIgnoringVisibility)
                            .only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal),
                    )
                    .padding(horizontal = ReaderStyle.smallPadding)
                    .heightIn(min = PocketMetrics.touch),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                ReaderToolbarButton(onClick = onBack, interactive = interactive) {
                    Icon(Icons.AutoMirrored.Filled.KeyboardArrowLeft, contentDescription = "退出阅读")
                }
                Column(
                    Modifier.weight(1f).padding(horizontal = ReaderStyle.smallPadding, vertical = ReaderStyle.compactPadding),
                ) {
                    Text(title, style = MaterialTheme.typography.titleMedium.copy(fontSize = 17.sp),
                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(
                        chapter,
                        style = MaterialTheme.typography.bodySmall,
                        color = ReaderStyle.secondaryInk,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                if (onSettings != null) {
                    ReaderToolbarButton(onClick = onSettings, interactive = interactive) {
                        Icon(Icons.Filled.Tune, contentDescription = "阅读设置", modifier = Modifier.size(21.dp))
                    }
                }
            }
            HorizontalDivider(color = ReaderStyle.separator)
        }
    }
}

@Composable
private fun ReaderToolbarButton(onClick: () -> Unit, interactive: Boolean, content: @Composable () -> Unit) {
    val interactions = remember { MutableInteractionSource() }
    IconButton(
        onClick = onClick,
        enabled = interactive,
        modifier = Modifier.pocketPress(interactions, scale = 0.95f),
        colors = IconButtonDefaults.iconButtonColors(disabledContentColor = ReaderStyle.ink),
        interactionSource = interactions,
        content = content,
    )
}

@OptIn(ExperimentalLayoutApi::class, ExperimentalMaterial3Api::class)
@Composable
private fun ReaderFooter(
    page: Int,
    pageCount: Int,
    rightToLeft: Boolean,
    previous: Int?,
    next: Int?,
    onPageSelected: (Int) -> Unit,
    interactive: Boolean,
    onComplete: (() -> Unit)?,
) {
    var previewPage by remember { mutableStateOf<Float?>(null) }
    val shownPage = previewPage?.roundToInt() ?: page
    val progress = previewPage ?: page.toFloat()
    val lastPage = (pageCount - 1).coerceAtLeast(1).toFloat()
    val sliderInteractions = remember { MutableInteractionSource() }
    val pressed by sliderInteractions.collectIsPressedAsState()
    val dragged by sliderInteractions.collectIsDraggedAsState()
    val thumbScale by animateFloatAsState(
        targetValue = if (pressed || dragged) 1.25f else 1f,
        animationSpec = PocketMotion.selection(),
        label = "Reader progress thumb",
    )
    LaunchedEffect(interactive) {
        if (!interactive) previewPage = null
    }

    Surface(Modifier.fillMaxWidth(), color = Color.Transparent, contentColor = ReaderStyle.ink) {
        Column(Modifier.background(ReaderStyle.footerShade), horizontalAlignment = Alignment.CenterHorizontally) {
            HorizontalDivider(color = ReaderStyle.separator)
            Column(
                modifier = Modifier.fillMaxWidth()
                    .windowInsetsPadding(
                        WindowInsets.safeDrawing.union(WindowInsets.systemBarsIgnoringVisibility)
                            .only(WindowInsetsSides.Bottom + WindowInsetsSides.Horizontal),
                    )
                    .padding(horizontal = ReaderStyle.padding, vertical = ReaderStyle.compactPadding),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                    val leftTarget = if (rightToLeft) next else previous
                    val rightTarget = if (rightToLeft) previous else next
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        ReaderPageAction(
                            label = if (rightToLeft) "下一页" else "上一页",
                            pointsLeft = true,
                            available = leftTarget != null,
                            interactive = interactive,
                            onClick = { leftTarget?.let(onPageSelected) },
                        )
                        Column(Modifier.weight(1f).padding(horizontal = ReaderStyle.compactPadding),
                            horizontalAlignment = Alignment.CenterHorizontally) {
                            ReaderPageCounter(shownPage + 1, pageCount, previewPage != null)
                            Slider(
                                value = progress,
                                valueRange = 0f..lastPage,
                                onValueChange = { previewPage = it },
                                onValueChangeFinished = {
                                    previewPage?.roundToInt()?.let(onPageSelected)
                                    previewPage = null
                                },
                                enabled = interactive && pageCount > 1,
                                interactionSource = sliderInteractions,
                                modifier = Modifier.fillMaxWidth().semantics {
                                    contentDescription = "阅读进度"
                                    stateDescription = "第 ${shownPage + 1} 页，共 $pageCount 页"
                                },
                                thumb = {
                                    Box(
                                        Modifier.size(13.dp)
                                            .graphicsLayer {
                                                scaleX = thumbScale
                                                scaleY = thumbScale
                                            }
                                            .background(ReaderStyle.ink, CircleShape),
                                    )
                                },
                                track = {
                                    Box(
                                        Modifier.fillMaxWidth().height(4.dp).background(ReaderStyle.timeline, CircleShape),
                                    ) {
                                        Box(
                                            Modifier.fillMaxWidth(progress.coerceIn(0f, lastPage) / lastPage)
                                                .fillMaxHeight()
                                                .background(ReaderStyle.ink, CircleShape),
                                        )
                                    }
                                },
                            )
                        }
                        ReaderPageAction(
                            label = if (rightToLeft) "上一页" else "下一页",
                            pointsLeft = false,
                            available = rightTarget != null,
                            interactive = interactive,
                            onClick = { rightTarget?.let(onPageSelected) },
                        )
                    }
                }
                if (onComplete != null) {
                    val interactions = remember { MutableInteractionSource() }
                    TextButton(
                        onClick = onComplete,
                        enabled = interactive,
                        modifier = Modifier.pocketPress(interactions, scale = 0.95f),
                        interactionSource = interactions,
                    ) { Text("标为已读", color = ReaderStyle.ink) }
                }
            }
        }
    }
}

@Composable
private fun ReaderPageCounter(number: Int, pageCount: Int, previewing: Boolean) {
    val style = MaterialTheme.typography.titleMedium.copy(
        fontWeight = FontWeight.SemiBold,
        fontFeatureSettings = "tnum",
    )
    Row(
        modifier = Modifier.clearAndSetSemantics { text = AnnotatedString("$number / $pageCount") },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (previewing) {
            Text(number.toString(), style = style)
        } else {
            AnimatedContent(
                targetState = number,
                modifier = Modifier.clipToBounds(),
                label = "Reader page number",
                transitionSpec = {
                    val direction = if (targetState > initialState) 1 else -1
                    ((fadeIn(PocketMotion.selection()) +
                        slideInVertically(PocketMotion.selection()) { direction * it / 3 }) togetherWith
                        (fadeOut(PocketMotion.selection()) +
                            slideOutVertically(PocketMotion.selection()) { -direction * it / 3 })).using(null)
                },
            ) { pageNumber ->
                Text(pageNumber.toString(), style = style)
            }
        }
        Text(" / $pageCount", style = style)
    }
}

@Composable
private fun ReaderPageAction(
    label: String,
    pointsLeft: Boolean,
    available: Boolean,
    interactive: Boolean,
    onClick: () -> Unit,
) {
    val interactions = remember { MutableInteractionSource() }
    TextButton(onClick = onClick, enabled = available && interactive,
        modifier = Modifier.widthIn(min = PocketMetrics.touch).heightIn(min = PocketMetrics.touch)
            .pocketPress(interactions, scale = 0.95f),
        interactionSource = interactions,
        contentPadding = PaddingValues(ReaderStyle.compactPadding)) {
        val tint = if (available) ReaderStyle.ink else ReaderStyle.secondaryInk.copy(alpha = 0.40f)
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Icon(
                if (pointsLeft) Icons.AutoMirrored.Filled.KeyboardArrowLeft else Icons.AutoMirrored.Filled.KeyboardArrowRight,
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
    fun neighbors(page: Int, pageCount: Int, readAhead: Int): List<Int> {
        if (page != anchor) direction = if (page > anchor) 1 else -1
        anchor = page
        if (readAhead == 0) return emptyList()
        val offsets = when (readAhead) {
            1 -> listOf(1)
            2 -> listOf(1, -1)
            else -> listOf(1, -1) + (2..readAhead)
        }
        return offsets.map { page + direction * it }.filter { it in 0 until pageCount }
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
    private val dimensions = mutableStateMapOf<Int, IntSize>()
    private val images = object : LruCache<Int, Bitmap>(48 * 1024 * 1024) {
        override fun sizeOf(key: Int, value: Bitmap) = value.allocationByteCount
    }
    var revision by mutableIntStateOf(0)
        private set
    var separatedPages by mutableStateOf(emptySet<Int>())
        private set

    private fun peek(page: Int): Bitmap? = images.get(page)

    @Composable
    fun cached(page: Int): Bitmap? = remember(this, page, revision) { peek(page) }

    fun pageDimensions(page: Int): IntSize? = dimensions[page]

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
        if (image == null && !speculative) {
            failedVisiblePages.add(page)
            separatedPages = separatedPages + page
        }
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
                        dimensions[page] = IntSize(image.width, image.height)
                        if (image.width > image.height) separatedPages = separatedPages + page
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

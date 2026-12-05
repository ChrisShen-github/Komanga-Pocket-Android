package com.chrisshen.komangapocket.android

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.pm.ApplicationInfo
import android.content.res.Resources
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
import androidx.compose.runtime.produceState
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
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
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
    var showControls by remember { mutableStateOf(false) }
    ReaderSystemBars(showControls)

    if (pages.isEmpty()) {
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

    val context = LocalContext.current
    val resources = LocalResources.current
    val pageCache = remember(resources, context) {
        val debugBuild = (context.applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE) != 0
        ReaderPageCache(resources, debugBuild)
    }
    val pager = rememberPagerState(initialPage = startPage.coerceIn(pages.indices)) { pages.size }
    val coroutineScope = rememberCoroutineScope()
    val reportPosition by rememberUpdatedState(onPageChanged)
    var lastReportedPage by remember { mutableIntStateOf(-1) }

    val goToPage: (Int) -> Unit = { target ->
        coroutineScope.launch { pager.animateScrollToPage(target.coerceIn(pages.indices)) }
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
                    asset = pages[page],
                    cache = pageCache,
                    settled = !pager.isScrollInProgress && pager.settledPage == page,
                    controlsVisible = showControls,
                    onToggleControls = { showControls = !showControls },
                    onDisplayed = {
                        if (lastReportedPage != page) {
                            lastReportedPage = page
                            pageCache.traceSettled(pages[page])
                            reportPosition(page)
                        }
                    },
                )
            }
        }

        if (showControls) {
            ReaderHeader(title, chapter, onBack, Modifier.align(Alignment.TopCenter))
            ReaderFooter(
                page = pager.currentPage,
                pageCount = pages.size,
                onPageSelected = goToPage,
                modifier = Modifier.align(Alignment.BottomCenter),
            )
        }
    }
}

@Composable
private fun ReaderPage(
    page: Int,
    asset: Int,
    cache: ReaderPageCache,
    settled: Boolean,
    controlsVisible: Boolean,
    onToggleControls: () -> Unit,
    onDisplayed: () -> Unit,
) {
    var retry by remember(asset) { mutableIntStateOf(0) }
    val cached = remember(cache, asset) { cache.peek(asset) }
    val state by produceState<ReaderPageImage>(
        cached?.let { ReaderPageImage.Ready(it) } ?: ReaderPageImage.Loading,
        cache, asset, retry,
    ) {
        if (value is ReaderPageImage.Ready) return@produceState
        value = ReaderPageImage.Loading
        value = cache.load(asset)?.let { ReaderPageImage.Ready(it) } ?: ReaderPageImage.Failed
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
        when (val image = state) {
            ReaderPageImage.Loading -> CircularProgressIndicator(color = ReaderStyle.ink)
            ReaderPageImage.Failed -> Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text("这一页加载失败", color = ReaderStyle.ink)
                TextButton(onClick = { retry++ }) { Text("重试本页", color = ReaderStyle.ink) }
            }
            is ReaderPageImage.Ready -> {
                val bitmap = remember(image.bitmap) { image.bitmap.asImageBitmap() }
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
private fun ReaderFooter(page: Int, pageCount: Int, onPageSelected: (Int) -> Unit, modifier: Modifier) {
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

private sealed interface ReaderPageImage {
    data object Loading : ReaderPageImage
    data object Failed : ReaderPageImage
    data class Ready(val bitmap: Bitmap) : ReaderPageImage
}

/** The prototype decodes the bundled fixture off the UI thread and retains recent images for reversals. */
private class ReaderPageCache(private val resources: Resources, private val debugBuild: Boolean) {
    private val lock = Mutex()
    private val images = object : LruCache<Int, Bitmap>(32 * 1024 * 1024) {
        override fun sizeOf(key: Int, value: Bitmap) = value.allocationByteCount
    }

    fun peek(asset: Int): Bitmap? = images.get(asset)

    suspend fun load(asset: Int): Bitmap? = withContext(Dispatchers.IO) {
        lock.withLock {
            images.get(asset)?.let {
                trace(asset, "memory-hit")
                return@withLock it
            }
            val options = BitmapFactory.Options().apply { inScaled = false }
            BitmapFactory.decodeResource(resources, asset, options)?.also {
                images.put(asset, it)
                trace(asset, "decoded")
            }
        }
    }

    fun traceSettled(asset: Int) = trace(asset, "settled memory=${peek(asset) != null}")

    private fun trace(asset: Int, action: String) {
        if (debugBuild && Log.isLoggable(ReaderCacheTag, Log.DEBUG)) {
            Log.d(ReaderCacheTag, "$action ${resources.getResourceEntryName(asset)}")
        }
    }
}

package com.chrisshen.komangapocket.android

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.CornerSize
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.automirrored.filled.MenuBook
import androidx.compose.material.icons.filled.Bookmark
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.ChevronLeft
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.RadioButtonUnchecked
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.SwapVert
import androidx.compose.material.icons.automirrored.outlined.MenuBook
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.hideFromAccessibility
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    private val pocket: PocketModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            val dark = pocket.settings.appearance.isDark()
            LaunchedEffect(dark) {
                val bars = WindowCompat.getInsetsController(window, window.decorView)
                bars.isAppearanceLightStatusBars = !dark
                bars.isAppearanceLightNavigationBars = !dark
            }
            PocketTheme(dark) { PocketApp(pocket) }
        }
    }

    override fun onStart() {
        super.onStart()
        pocket.returnToForeground()
    }

    override fun onStop() {
        pocket.flushProgress()
        super.onStop()
    }
}

private object DemoCatalog {
    val series = listOf(
        KomgaSeries("rain", "雨后电车", "森川遥", "雨停之前，他们搭上了同一班电车。一段路的时间，陌生人各自看着车窗外亮起来的街道。", "demo", 2, 1, 1),
        KomgaSeries("post", "山间邮局", "白石铃", "一间藏在山坡下的小邮局，收留了寄错地址的信。", "demo", 0, 0, 0),
        KomgaSeries("ferry", "夜航", "夏目岚", "最后一班渡轮驶向天亮前的港口。", "demo", 0, 0, 0),
        KomgaSeries("diner", "海边食堂", "野田绫", "临海的小食堂，在每天涨潮时点起门口的灯。", "demo", 0, 0, 0),
        KomgaSeries("paper", "纸月亮", "藤井柊", "她把一路见过的月亮剪成纸，放进信封。", "demo", 0, 0, 0),
        KomgaSeries("sky", "青空来信", "朝仓悠", "夏天结束前，一封信到了教学楼屋顶。", "demo", 0, 0, 0),
    )
    val covers = mapOf(
        "rain" to R.drawable.cover_rain, "post" to R.drawable.cover_post, "ferry" to R.drawable.cover_ferry,
        "diner" to R.drawable.cover_diner, "paper" to R.drawable.cover_paper, "sky" to R.drawable.cover_sky,
    )
    val pages = listOf(R.drawable.page_01, R.drawable.page_02)

    fun chapters(seriesId: String, page: Int): List<KomgaBook> {
        if (seriesId != "rain") return emptyList()
        return listOf(
            KomgaBook("rain-1", "rain", "第 1 话　有雨的站台", 2, KomgaProgress(2, true), null, false),
            KomgaBook("rain-2", "rain", "第 2 话　雨后电车", 2, KomgaProgress(page, false), null, false),
        )
    }
}

private val LocalPocketOnline = staticCompositionLocalOf<PocketOnline?> { null }

@Composable
private fun PocketApp(model: PocketModel? = null, settings: PocketSettings? = model?.settings) {
    var selectedTab by rememberSaveable { mutableStateOf(PocketTab.Home) }
    var demoMode by rememberSaveable { mutableStateOf(model == null) }
    var demoBookId by rememberSaveable { mutableStateOf<String?>(null) }
    var demoChapterId by rememberSaveable { mutableStateOf<String?>(null) }
    var demoStart by rememberSaveable { mutableStateOf(0) }
    var demoPage by rememberSaveable { mutableStateOf(1) }
    var showingForm by rememberSaveable { mutableStateOf(false) }
    var connectionIdAtOpen by rememberSaveable { mutableStateOf<String?>(null) }
    var accountPage by rememberSaveable { mutableStateOf<PocketAccountPage?>(null) }
    var readerSettingsOpen by rememberSaveable { mutableStateOf(false) }
    var searchRequest by rememberSaveable { mutableStateOf(false) }
    val stateHolder = rememberSaveableStateHolder()
    val colors = MaterialTheme.colorScheme
    val online = model?.online
    val readerPreferences = settings?.reader ?: PocketReaderPreferences()
    val completedConnectionId = model?.completedConnectionId
    val demo = online == null && demoMode
    val onlineDetail = model?.detail
    val demoDetail = if (demo) DemoCatalog.series.firstOrNull { it.id == demoBookId } else null
    val detail = onlineDetail ?: demoDetail?.let {
        PocketDetailData(it, PocketLoad.Ready(DemoCatalog.chapters(it.id, demoPage)))
    }
    val reading = model?.reading
    val demoChapter = if (demo) DemoCatalog.chapters("rain", demoPage).firstOrNull { it.id == demoChapterId } else null
    val routeScope = online?.scope ?: if (demo) "demo" else "offline"

    LaunchedEffect(online) {
        if (online != null) demoMode = false
    }
    LaunchedEffect(completedConnectionId) {
        if (completedConnectionId != null && completedConnectionId != connectionIdAtOpen) showingForm = false
    }
    LaunchedEffect(reading, demoChapter?.id) {
        if (reading == null && demoChapter == null) readerSettingsOpen = false
    }

    fun openConnection() {
        model?.clearConnectionError()
        connectionIdAtOpen = model?.completedConnectionId
        showingForm = true
    }

    fun closeDetail() {
        model?.closeDetail()
        demoBookId = null
    }

    fun openDetails(series: KomgaSeries) {
        if (demo) demoBookId = series.id else model?.openDetail(series)
    }

    fun openChapter(series: KomgaSeries, chapter: KomgaBook) {
        if (demo) {
            demoStart = if (chapter.id == "rain-2") demoPage - 1 else 0
            demoChapterId = chapter.id
        } else {
            model?.openReader(series, chapter)
        }
    }

    BackHandler(!showingForm && !readerSettingsOpen && (reading != null || demoChapter != null || detail != null ||
        model?.openingReader == true || selectedTab != PocketTab.Home || demo && model != null)) {
        when {
            reading != null -> model.closeReader()
            demoChapter != null -> demoChapterId = null
            model?.openingReader == true -> model.cancelOpeningReader()
            detail != null -> closeDetail()
            selectedTab == PocketTab.Me && accountPage != null -> accountPage = null
            selectedTab != PocketTab.Home -> selectedTab = PocketTab.Home
            else -> demoMode = false
        }
    }

    if (model != null) PocketConnectionDialogs(model)

    if (reading != null) {
        key(reading) {
            PocketReader(
                title = reading.series.title,
                chapter = reading.chapter.title,
                pageCount = reading.chapter.pageCount,
                startPage = reading.startPage,
                preferences = readerPreferences,
                onSettings = { readerSettingsOpen = true },
                loadPage = { reading.session.images.page(reading.chapter, it + 1) },
                onPageChanged = { model.markPage(reading, it + 1) },
                onBack = model::closeReader,
                onCompleted = if (reading.chapter.progress?.completed == true || reading.completedHere) null
                    else ({ model.markPage(reading, reading.chapter.pageCount, completed = true) }),
                beforeRetry = { reading.session.images.invalidatePage(reading.chapter, it + 1) },
            )
        }
        if (readerSettingsOpen && settings != null) {
            PocketReaderSettingsSheet(settings, onDismiss = { readerSettingsOpen = false })
        }
        return
    }
    if (demoChapter != null) {
        key(demoChapter.id) {
            PocketReader(
                title = DemoCatalog.series.first().title, chapter = demoChapter.title,
                pages = DemoCatalog.pages, startPage = demoStart,
                preferences = readerPreferences,
                onSettings = if (settings == null) null else ({ readerSettingsOpen = true }),
                onPageChanged = { if (demoChapter.id == "rain-2") demoPage = it + 1 },
                onBack = { demoChapterId = null },
            )
        }
        if (readerSettingsOpen && settings != null) {
            PocketReaderSettingsSheet(settings, onDismiss = { readerSettingsOpen = false })
        }
        return
    }

    fun selectTab(tab: PocketTab) {
        selectedTab = tab
        closeDetail()
    }

    fun showDemo() {
        demoMode = true
        selectTab(PocketTab.Home)
    }

    BoxWithConstraints(Modifier.fillMaxSize().background(colors.background)) {
        val wide = maxWidth >= PocketMetrics.expandedWindow
        val sidebar = maxWidth >= PocketMetrics.mediumWindow
        val keyboardVisible = WindowInsets.ime.getBottom(LocalDensity.current) > 0
        val floatingNavigation = !sidebar && detail == null && !keyboardVisible
        Scaffold(
            containerColor = colors.background,
            contentWindowInsets = WindowInsets.safeDrawing,
            bottomBar = {
                if (floatingNavigation) PocketFloatingNavigation(selectedTab, ::selectTab)
            },
        ) { insets ->
            val layoutDirection = LocalLayoutDirection.current
            // Scrollable pages extend under the capsule and clear it at the end of the list.
            val scrollClearance = if (floatingNavigation) insets.calculateBottomPadding() else 0.dp
            Row(Modifier.fillMaxSize().padding(
                start = insets.calculateStartPadding(layoutDirection), top = insets.calculateTopPadding(),
                end = insets.calculateEndPadding(layoutDirection),
                bottom = if (floatingNavigation) 0.dp else insets.calculateBottomPadding(),
            ).consumeWindowInsets(insets)) {
                if (sidebar) PocketSidebar(selectedTab, wide, ::selectTab)
                Box(Modifier.weight(1f).fillMaxHeight(), contentAlignment = Alignment.TopCenter) {
                    CompositionLocalProvider(LocalPocketOnline provides online) {
                        if (detail != null) {
                            stateHolder.SaveableStateProvider("$routeScope-detail-${detail.series.id}") {
                                PocketDetail(detail, model?.openingReader == true, ::closeDetail,
                                    onRetry = { model?.openDetail(detail.series) },
                                    onRead = { openChapter(detail.series, it) },
                                )
                            }
                        } else stateHolder.SaveableStateProvider("$routeScope-${selectedTab.name}") {
                            when (selectedTab) {
                                PocketTab.Home -> when {
                                    demo -> PocketHome(
                                        PocketLoad.Ready(PocketHomeData(
                                            DemoCatalog.series.drop(1),
                                            PocketResume(DemoCatalog.series.first(), DemoCatalog.chapters("rain", demoPage).last()),
                                        )), scrollClearance, false,
                                        onSearch = { searchRequest = true; selectTab(PocketTab.Library) },
                                        onLibrary = { selectTab(PocketTab.Library) }, onDetails = ::openDetails,
                                        onResume = ::openChapter, onRetry = {},
                                    )
                                    online != null -> PocketHome(
                                        model.home, scrollClearance, model.openingReader,
                                        onSearch = { searchRequest = true; selectTab(PocketTab.Library) },
                                        onLibrary = { selectTab(PocketTab.Library) }, onDetails = ::openDetails,
                                        onResume = ::openChapter, onRetry = model::reloadHome,
                                    )
                                    else -> PocketWelcome(scrollClearance, model, ::openConnection, ::showDemo)
                                }
                                PocketTab.Library -> if (demo || online != null) {
                                    PocketLibrary(searchRequest, scrollClearance, { searchRequest = false }, ::openDetails)
                                } else PocketWelcome(scrollClearance, model, ::openConnection, ::showDemo)
                                PocketTab.Me -> {
                                    val page = accountPage
                                    if (page != null && model != null) {
                                        stateHolder.SaveableStateProvider("account-${page.name}") {
                                            PocketAccountDestination(page, scrollClearance, model,
                                                onBack = { accountPage = null }, onConnect = ::openConnection)
                                        }
                                    } else {
                                        PocketAccount(scrollClearance, model, demo, ::openConnection, ::showDemo) {
                                            accountPage = it
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
    if (showingForm && model != null) {
        KomgaServerSheet(model, onDismiss = {
            showingForm = false
            model.clearConnectionError()
        })
    }
}

@Composable
private fun PocketSidebar(selected: PocketTab, expanded: Boolean, onSelect: (PocketTab) -> Unit) {
    val colors = MaterialTheme.colorScheme
    if (expanded) {
        Row(Modifier.fillMaxHeight()) {
            Column(
                Modifier.width(PocketMetrics.sidebar).fillMaxHeight().background(colors.surface)
                    .padding(PocketMetrics.md),
                verticalArrangement = Arrangement.spacedBy(PocketMetrics.xs),
            ) {
                Text("Komanga Pocket", style = MaterialTheme.typography.displaySmall.copy(
                    fontSize = MaterialTheme.typography.titleLarge.fontSize,
                    lineHeight = MaterialTheme.typography.titleLarge.lineHeight,
                ), modifier = Modifier.padding(horizontal = PocketMetrics.sm, vertical = PocketMetrics.lg))
                PocketTab.entries.forEach { tab ->
                    NavigationDrawerItem(
                        label = { Text(tab.label) }, selected = selected == tab, onClick = { onSelect(tab) },
                        icon = { Icon(painterResource(tab.icon), contentDescription = null) },
                        colors = NavigationDrawerItemDefaults.colors(
                            selectedContainerColor = colors.primaryContainer,
                            selectedIconColor = colors.primary, selectedTextColor = colors.primary,
                        ),
                    )
                }
            }
            VerticalDivider(color = colors.outlineVariant)
        }
    } else {
        NavigationRail(containerColor = colors.surface, windowInsets = WindowInsets(0, 0, 0, 0)) {
            PocketTab.entries.forEach { tab ->
                NavigationRailItem(
                    selected = selected == tab, onClick = { onSelect(tab) },
                    icon = { Icon(painterResource(tab.icon), contentDescription = null) }, label = { Text(tab.label) },
                )
            }
        }
        VerticalDivider(color = colors.outlineVariant)
    }
}

@Composable
internal fun Masthead(onSearch: (() -> Unit)? = null, editorial: Boolean = false) {
    val colors = MaterialTheme.colorScheme
    Column(verticalArrangement = Arrangement.spacedBy(PocketMetrics.sm)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(PocketMetrics.xs)) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(PocketMetrics.xxs)) {
                Text("Komanga Pocket", style = MaterialTheme.typography.displaySmall,
                    modifier = Modifier.semantics { heading() })
                if (editorial) {
                    Text("MANGA COLLECTION", style = MaterialTheme.typography.labelMedium.copy(
                        letterSpacing = PocketMetrics.mastheadTracking), color = colors.primary)
                }
            }
            if (onSearch != null) {
                OutlinedIconButton(onClick = onSearch, modifier = Modifier.size(PocketMetrics.touch),
                    shape = CircleShape, border = androidx.compose.foundation.BorderStroke(PocketMetrics.hairline, colors.outlineVariant)) {
                    Icon(Icons.Default.Search, contentDescription = "搜索漫画库")
                }
            }
        }
        if (editorial) {
            Box(Modifier.fillMaxWidth().height(PocketMetrics.hairline).background(colors.outlineVariant)) {
                Box(Modifier.width(PocketMetrics.touch).fillMaxHeight().background(colors.primary))
            }
        }
    }
}

@Composable
private fun PocketHome(
    state: PocketLoad<PocketHomeData>,
    scrollClearance: Dp,
    openingReader: Boolean,
    onSearch: () -> Unit,
    onLibrary: () -> Unit,
    onDetails: (KomgaSeries) -> Unit,
    onResume: (KomgaSeries, KomgaBook) -> Unit,
    onRetry: () -> Unit,
) {
    val online = LocalPocketOnline.current
    val data = (state as? PocketLoad.Ready<PocketHomeData>)?.value
    val resume = data?.resume?.let { entry ->
        online?.readingRevision
        entry.copy(chapter = entry.chapter.copy(progress = online?.sync?.current(entry.chapter) ?: entry.chapter.progress))
    }?.takeIf { it.chapter.progress?.completed != true }
    LazyColumn(
        Modifier.widthIn(max = PocketMetrics.homeMax).fillMaxSize(),
        contentPadding = PaddingValues(
            start = PocketMetrics.gutter, end = PocketMetrics.gutter, top = PocketMetrics.lg,
            bottom = PocketMetrics.lg + scrollClearance,
        ),
        verticalArrangement = Arrangement.spacedBy(PocketMetrics.xl),
    ) {
        item { Masthead(onSearch, editorial = true) }
        when (state) {
            PocketLoad.Loading -> item { PocketLoading("正在加载首页") }
            is PocketLoad.Failed -> item { PocketRetry(state.message, onRetry) }
            is PocketLoad.Ready -> if (state.value.recent.isEmpty() && resume == null) {
                item { Text("这个账号的漫画库暂无作品。", color = MaterialTheme.colorScheme.onSurfaceVariant) }
            }
        }
        if (resume != null) item {
            val featured = resume.series
            val onRead = { onResume(featured, resume.chapter) }
            Column(verticalArrangement = Arrangement.spacedBy(PocketMetrics.md)) {
                SectionTitle("继续阅读", accent = true)
                BoxWithConstraints {
                    val coverWidth = if (maxWidth >= PocketMetrics.mediumWindow) PocketMetrics.wideCover else PocketMetrics.homeCover
                    if (maxWidth < PocketMetrics.compactGrid || LocalDensity.current.fontScale >= 1.45f) {
                        Column(verticalArrangement = Arrangement.spacedBy(PocketMetrics.md)) {
                            FeaturedCover(featured, Modifier.width(PocketMetrics.homeCover), { onDetails(featured) })
                            FinishHero(resume, openingReader, onRead)
                        }
                    } else {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(PocketMetrics.lg)) {
                            FeaturedCover(featured, Modifier.width(coverWidth), { onDetails(featured) })
                            Column(Modifier.weight(1f).widthIn(max = PocketMetrics.compactGrid)) {
                                FinishHero(resume, openingReader, onRead)
                            }
                        }
                    }
                }
            }
        }
        val recent = data?.recent.orEmpty()
        if (recent.isNotEmpty()) item { CoverShelf(recent, online != null, onDetails, onLibrary) }
    }
}

@Composable
private fun FeaturedCover(book: KomgaSeries, modifier: Modifier, onClick: () -> Unit) {
    val shape = MaterialTheme.shapes.small
    Box(modifier) {
        Box(Modifier.matchParentSize().offset(PocketMetrics.xs, PocketMetrics.xs)
            .background(MaterialTheme.colorScheme.primaryContainer, shape))
        Cover(book, Modifier.fillMaxWidth(), onClick)
    }
}

@Composable
private fun FinishHero(resume: PocketResume, openingReader: Boolean, onResume: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val page = resume.chapter.progress?.page?.coerceIn(1, resume.chapter.pageCount) ?: 1
    Column(verticalArrangement = Arrangement.spacedBy(PocketMetrics.xs)) {
        Row(horizontalArrangement = Arrangement.spacedBy(PocketMetrics.xxs), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Default.Bookmark, null, Modifier.size(PocketMetrics.md), tint = colors.primary)
            Text("阅读中", style = MaterialTheme.typography.labelMedium, color = colors.primary)
        }
        Text(resume.series.title, style = MaterialTheme.typography.headlineSmall)
        Text(resume.chapter.title, color = colors.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium)
        LinearProgressIndicator(
            progress = { page.toFloat() / resume.chapter.pageCount }, modifier = Modifier.fillMaxWidth().height(PocketMetrics.xxs),
            trackColor = colors.outlineVariant, drawStopIndicator = {}, gapSize = 0.dp,
        )
        Text("第 $page 页 / 共 ${resume.chapter.pageCount} 页", color = colors.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium)
        Button(onClick = onResume, enabled = !openingReader, shape = MaterialTheme.shapes.medium,
            modifier = Modifier.heightIn(min = PocketMetrics.touch)) {
            Icon(Icons.AutoMirrored.Filled.ArrowForward, null, Modifier.size(PocketMetrics.gutter))
            Spacer(Modifier.width(PocketMetrics.xs))
            Text(if (openingReader) "正在打开" else "继续阅读")
        }
    }
}

@Composable
private fun CoverShelf(books: List<KomgaSeries>, live: Boolean, onDetails: (KomgaSeries) -> Unit, onLibrary: () -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(PocketMetrics.md)) {
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween) {
            SectionTitle(if (live) "最近入库" else "漫画库")
            TextButton(onClick = onLibrary) {
                Icon(Icons.Default.ChevronRight, null, Modifier.size(PocketMetrics.md))
                Spacer(Modifier.width(PocketMetrics.xxs))
                Text("查看全部")
            }
        }
        LazyRow(horizontalArrangement = Arrangement.spacedBy(PocketMetrics.sm)) {
            items(books, key = { it.id }) { book ->
                CoverTile(book, Modifier.width(PocketMetrics.coverShelf), showAuthor = false, onClick = { onDetails(book) })
            }
        }
    }
}

@Composable
private fun SectionTitle(title: String, accent: Boolean = false) {
    Row(horizontalArrangement = Arrangement.spacedBy(PocketMetrics.xs), verticalAlignment = Alignment.CenterVertically) {
        if (accent) Box(Modifier.width(PocketMetrics.marker).height(PocketMetrics.md)
            .background(MaterialTheme.colorScheme.primary, CircleShape))
        Text(title, style = MaterialTheme.typography.titleLarge, modifier = Modifier.semantics { heading() })
    }
}

@Composable
private fun PocketLibrary(focusSearch: Boolean, scrollClearance: Dp, onFocused: () -> Unit, onDetails: (KomgaSeries) -> Unit) {
    var query by rememberSaveable { mutableStateOf("") }
    var sortByTitle by rememberSaveable { mutableStateOf(false) }
    var sortMenu by remember { mutableStateOf(false) }
    val searchFocus = remember { FocusRequester() }
    val keyboard = LocalSoftwareKeyboardController.current
    val colors = MaterialTheme.colorScheme
    val online = LocalPocketOnline.current
    val request = CatalogQuery(query.trim(), sortByTitle)
    val remote = remember(online, request) { online?.catalog(request) }
    val coroutineScope = rememberCoroutineScope()
    val gridState = rememberLazyGridState()
    var lastQuery by rememberSaveable { mutableStateOf("") }
    var lastSort by rememberSaveable { mutableStateOf(false) }
    val results = if (remote != null) remote.series else DemoCatalog.series
        .filter { it.title.contains(request.text, ignoreCase = true) || it.author.contains(request.text, ignoreCase = true) }
        .let { if (sortByTitle) it.sortedBy(KomgaSeries::title) else it }
    val total = if (remote == null) results.size else remote.total

    LaunchedEffect(focusSearch) {
        if (focusSearch) gridState.scrollToItem(0)
    }
    LaunchedEffect(remote, request) {
        if (request.text != lastQuery || request.sortByTitle != lastSort) {
            gridState.scrollToItem(0)
            lastQuery = request.text
            lastSort = request.sortByTitle
        }
        if (remote != null && remote.nextPage == 0 && remote.error == null) {
            if (request.text.isNotEmpty()) delay(280)
            remote.loadNext()
        }
    }
    BoxWithConstraints(Modifier.widthIn(max = PocketMetrics.libraryMax).fillMaxSize()) {
        val textScale = LocalDensity.current.fontScale
        val inlineDemoBadge = maxWidth >= 390.dp && textScale <= 1.1f
        val columns = when {
            textScale >= 1.8f -> 1
            maxWidth < PocketMetrics.compactGrid || textScale >= 1.35f -> 2
            maxWidth >= PocketMetrics.expandedWindow -> 6
            maxWidth >= PocketMetrics.mediumWindow -> 5
            maxWidth >= PocketMetrics.mediumGrid -> 4
            else -> 3
        }
        LazyVerticalGrid(
            columns = GridCells.Fixed(columns), modifier = Modifier.fillMaxSize(), state = gridState,
            contentPadding = PaddingValues(
                start = PocketMetrics.gutter, end = PocketMetrics.gutter, top = PocketMetrics.xs,
                bottom = PocketMetrics.gutter + scrollClearance,
            ),
            horizontalArrangement = Arrangement.spacedBy(PocketMetrics.sm),
            verticalArrangement = Arrangement.spacedBy(PocketMetrics.lg),
        ) {
            item(span = { GridItemSpan(maxLineSpan) }) {
                Column(verticalArrangement = Arrangement.spacedBy(PocketMetrics.sm)) {
                    if (online == null && inlineDemoBadge) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(PocketMetrics.xs)) {
                            Box(Modifier.weight(1f)) { Masthead() }
                            CatalogDemoBadge()
                        }
                    } else {
                        Masthead()
                        if (online == null) CatalogDemoBadge()
                    }
                    CatalogSearch(query, { query = it }, searchFocus)
                    LaunchedEffect(focusSearch) {
                        if (focusSearch) {
                            searchFocus.requestFocus()
                            keyboard?.show()
                            onFocused()
                        }
                    }
                    Box {
                        OutlinedButton(
                            onClick = { sortMenu = true },
                            shape = RoundedCornerShape(14.dp),
                            border = androidx.compose.foundation.BorderStroke(
                                PocketMetrics.hairline, if (sortByTitle) colors.primaryContainer else colors.outlineVariant,
                            ),
                            colors = ButtonDefaults.outlinedButtonColors(
                                containerColor = if (sortByTitle) colors.primaryContainer else colors.surface,
                                contentColor = if (sortByTitle) colors.primary else colors.onSurface,
                            ),
                            contentPadding = PaddingValues(horizontal = PocketMetrics.sm),
                        ) {
                            Icon(Icons.Default.SwapVert, null, Modifier.size(PocketMetrics.md))
                            Spacer(Modifier.width(PocketMetrics.xs))
                            Text("排序", style = MaterialTheme.typography.labelMedium)
                        }
                        DropdownMenu(expanded = sortMenu, onDismissRequest = { sortMenu = false }) {
                            DropdownMenuItem(text = { Text("默认顺序") }, onClick = { sortByTitle = false; sortMenu = false })
                            DropdownMenuItem(text = { Text("按标题") }, onClick = { sortByTitle = true; sortMenu = false })
                        }
                    }
                    HorizontalDivider(color = colors.outlineVariant)
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(PocketMetrics.sm)) {
                        if (total != null) Text("$total 部作品",
                            style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                            color = colors.onSurfaceVariant)
                        HorizontalDivider(Modifier.weight(1f), color = colors.outlineVariant)
                    }
                }
            }
            if (results.isEmpty() && total == 0) {
                item(span = { GridItemSpan(maxLineSpan) }) {
                    Text("没有找到匹配的作品", style = MaterialTheme.typography.bodyLarge, color = colors.onSurfaceVariant)
                }
            }
            items(results, key = { it.id }) { book ->
                CoverTile(book, Modifier.fillMaxWidth()) { onDetails(book) }
            }
            if (remote != null && remote.nextPage != null) {
                item(key = "catalog-page", span = { GridItemSpan(maxLineSpan) }) {
                    val error = remote.error
                    if (error != null) {
                        PocketRetry(error) { coroutineScope.launch { remote.loadNext() } }
                    } else {
                        PocketLoading(if (remote.nextPage == 0) "正在加载漫画库" else "正在加载更多作品")
                        LaunchedEffect(remote.nextPage) {
                            if (remote.nextPage != 0) remote.loadNext()
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun CatalogDemoBadge() {
    val colors = MaterialTheme.colorScheme
    Text(
        "演示数据", style = MaterialTheme.typography.labelMedium, color = colors.onSurfaceVariant,
        modifier = Modifier.background(colors.surfaceVariant, CircleShape)
            .padding(horizontal = PocketMetrics.xs, vertical = PocketMetrics.xxs),
    )
}

@Composable
private fun CatalogSearch(value: String, onValueChange: (String) -> Unit, focusRequester: FocusRequester) {
    val colors = MaterialTheme.colorScheme
    val type = MaterialTheme.typography.bodyLarge
    val focusManager = LocalFocusManager.current
    val keyboard = LocalSoftwareKeyboardController.current
    val shape = RoundedCornerShape(14.dp)
    val label = "搜索标题或作者"
    var focused by remember { mutableStateOf(false) }
    BasicTextField(
        value = value, onValueChange = onValueChange, singleLine = true,
        modifier = Modifier.fillMaxWidth().focusRequester(focusRequester)
            .onFocusChanged { focused = it.isFocused }
            .semantics { contentDescription = label },
        textStyle = type.copy(color = colors.onSurface),
        cursorBrush = SolidColor(colors.primary),
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search, autoCorrectEnabled = false),
        keyboardActions = KeyboardActions(onSearch = {
            focusManager.clearFocus()
            keyboard?.hide()
        }),
        decorationBox = { innerField ->
            Row(
                Modifier.fillMaxWidth().heightIn(min = PocketMetrics.touch)
                    .background(colors.surface, shape)
                    .border(PocketMetrics.hairline, if (focused) colors.primary else colors.outlineVariant, shape)
                    .padding(start = PocketMetrics.sm, end = if (value.isEmpty()) PocketMetrics.sm else 0.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(PocketMetrics.xs),
            ) {
                Icon(Icons.Default.Search, null, Modifier.size(PocketMetrics.gutter), tint = colors.onSurfaceVariant)
                Box(Modifier.weight(1f).padding(vertical = PocketMetrics.xs), contentAlignment = Alignment.CenterStart) {
                    if (value.isEmpty()) Text(label, color = colors.quietInk, style = type, maxLines = 1,
                        overflow = TextOverflow.Ellipsis, modifier = Modifier.semantics { hideFromAccessibility() })
                    innerField()
                }
                if (value.isNotEmpty()) {
                    IconButton(onClick = { onValueChange("") }) {
                        Icon(Icons.Default.Clear, "清除搜索", Modifier.size(PocketMetrics.gutter), tint = colors.onSurfaceVariant)
                    }
                }
            }
        },
    )
}

@Composable
private fun CoverTile(
    book: KomgaSeries,
    modifier: Modifier,
    showAuthor: Boolean = true,
    onClick: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    Column(modifier.clickable(role = Role.Button, onClick = onClick), verticalArrangement = Arrangement.spacedBy(PocketMetrics.xs)) {
        Box {
            Cover(book, Modifier.fillMaxWidth().then(
                if (showAuthor) Modifier.shadow(5.dp, MaterialTheme.shapes.small) else Modifier,
            ))
            val reading = book.inProgressCount > 0
            val finished = book.bookCount > 0 && book.readCount >= book.bookCount
            if (showAuthor && (reading || finished)) {
                Surface(Modifier.align(Alignment.BottomEnd).padding(PocketMetrics.xxs),
                    shape = RoundedCornerShape(9.dp), color = colors.surface) {
                    Icon(if (reading) Icons.AutoMirrored.Filled.MenuBook else Icons.Default.CheckCircle,
                        if (reading) "阅读中" else "已读", Modifier.padding(PocketMetrics.xxs).size(14.dp),
                        tint = if (reading) colors.primary else colors.onSurfaceVariant)
                }
            }
        }
        Column(verticalArrangement = Arrangement.spacedBy(PocketMetrics.xxs)) {
            Text(book.title, style = MaterialTheme.typography.titleMedium, maxLines = 2,
                overflow = TextOverflow.Ellipsis)
            if (showAuthor && book.author.isNotBlank()) {
                Text(book.author, style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant,
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

@Composable
private fun Cover(book: KomgaSeries, modifier: Modifier, onClick: (() -> Unit)? = null) {
    val shape = MaterialTheme.shapes.small
    val colors = MaterialTheme.colorScheme
    val online = LocalPocketOnline.current
    val cover = if (online == null) DemoCatalog.covers[book.id] else null
    val bitmap by produceState(online?.images?.cachedCover(book.id), online, book.id) {
        value = try {
            online?.images?.cachedCover(book.id) ?: online?.images?.cover(book.id)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            null
        }
    }
    Box(modifier.aspectRatio(2f / 3f).clip(shape).background(colors.surfaceVariant)
        .border(PocketMetrics.hairline, colors.outlineVariant, shape)
        .then(if (onClick != null) Modifier.clickable(role = Role.Button, onClick = onClick) else Modifier),
        contentAlignment = Alignment.Center,
    ) {
        val description = book.title.takeIf { onClick != null }
        val decoded = bitmap
        when {
            cover != null -> Image(painterResource(cover), description, Modifier.fillMaxSize(), contentScale = ContentScale.Fit)
            decoded != null -> Image(decoded, description, Modifier.fillMaxSize(), contentScale = ContentScale.Fit)
            else -> Icon(Icons.AutoMirrored.Filled.MenuBook, description, Modifier.size(PocketMetrics.lg), tint = colors.onSurfaceVariant)
        }
    }
}

@Composable
private fun PocketDetail(
    detail: PocketDetailData,
    openingReader: Boolean,
    onBack: () -> Unit,
    onRetry: () -> Unit,
    onRead: (KomgaBook) -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val book = detail.series
    val online = LocalPocketOnline.current
    online?.readingRevision
    val chapters = (detail.chapters as? PocketLoad.Ready<List<KomgaBook>>)?.value.orEmpty().map {
        it.copy(progress = online?.sync?.current(it) ?: it.progress)
    }
    val readable = chapters.filter { it.pageCount > 0 && !it.isEpub }
    val recent = readable.firstOrNull { it.progress?.let { position -> !position.completed && position.page > 0 } == true }
    val unread = readable.firstOrNull { it.progress?.completed != true }
    val target = recent ?: unread ?: readable.firstOrNull()
    val cta = when {
        openingReader -> "正在打开"
        recent != null -> "继续阅读"
        unread != null -> "开始阅读"
        else -> "重新阅读"
    }
    val chapterShape = RoundedCornerShape(14.dp)
    LazyColumn(
        Modifier.widthIn(max = PocketMetrics.detailMax).fillMaxSize(),
        contentPadding = PaddingValues(horizontal = PocketMetrics.gutter, vertical = PocketMetrics.sm),
    ) {
        item {
            IconButton(
                onClick = onBack,
                colors = IconButtonDefaults.iconButtonColors(containerColor = colors.surface),
            ) {
                val mirror = if (LocalLayoutDirection.current == LayoutDirection.Rtl) -1f else 1f
                Icon(Icons.Default.ChevronLeft, "返回", Modifier.scale(scaleX = mirror, scaleY = 1f))
            }
            Spacer(Modifier.height(PocketMetrics.lg))
        }
        item {
            BoxWithConstraints {
                val largeText = LocalDensity.current.fontScale >= 1.45f
                val expanded = maxWidth >= 580.dp && !largeText
                if (expanded) {
                    val coverWidth = (maxWidth * 0.27f).coerceIn(180.dp, 210.dp)
                    Row(horizontalArrangement = Arrangement.spacedBy(PocketMetrics.xl)) {
                        Cover(book, Modifier.width(coverWidth).shadow(8.dp, MaterialTheme.shapes.small))
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(PocketMetrics.md)) {
                            BookHeading(book)
                            Synopsis(book)
                            if (target != null) ResumeButton(cta, !openingReader,
                                Modifier.widthIn(max = PocketMetrics.compactGrid)) { onRead(target) }
                        }
                    }
                } else {
                    val stacked = maxWidth < 322.dp || largeText
                    val coverWidth = (maxWidth * 0.415f).coerceIn(140.dp, 160.dp)
                    val shape = RoundedCornerShape(22.dp)
                    val tint = Brush.linearGradient(
                        listOf(colors.apricot.copy(alpha = 0.52f), Color.Transparent),
                    )
                    Column(verticalArrangement = Arrangement.spacedBy(PocketMetrics.lg)) {
                        Surface(color = colors.surface, shape = shape,
                            border = androidx.compose.foundation.BorderStroke(PocketMetrics.hairline, colors.outlineVariant)) {
                            val body = Modifier.fillMaxWidth().background(tint).padding(PocketMetrics.md)
                            val coverModifier = Modifier.width(coverWidth).shadow(8.dp, MaterialTheme.shapes.small)
                            if (stacked) {
                                Column(body, verticalArrangement = Arrangement.spacedBy(PocketMetrics.md)) {
                                    Cover(book, coverModifier)
                                    BookHeading(book)
                                }
                            } else {
                                Row(body, verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(PocketMetrics.md)) {
                                    Cover(book, coverModifier)
                                    Column(Modifier.weight(1f)) { BookHeading(book) }
                                }
                            }
                        }
                        if (target != null) ResumeButton(cta, !openingReader, Modifier.fillMaxWidth()) { onRead(target) }
                        Synopsis(book)
                    }
                }
            }
            Spacer(Modifier.height(PocketMetrics.lg))
        }
        item {
            HorizontalDivider(color = colors.outlineVariant)
            Spacer(Modifier.height(PocketMetrics.sm))
            FlowRow(horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth()) {
                SectionTitle("章节")
                if (chapters.isNotEmpty()) {
                    Text("已读 ${chapters.count { it.progress?.completed == true }} / ${chapters.size} 章",
                        modifier = Modifier.align(Alignment.CenterVertically), color = colors.onSurfaceVariant,
                        style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace))
                }
            }
            Spacer(Modifier.height(PocketMetrics.sm))
            when (val status = detail.chapters) {
                PocketLoad.Loading -> PocketLoading("正在加载章节")
                is PocketLoad.Failed -> PocketRetry(status.message, onRetry)
                is PocketLoad.Ready -> if (chapters.isEmpty()) {
                    Text("暂无可阅读章节", style = MaterialTheme.typography.bodyLarge, color = colors.onSurfaceVariant)
                }
            }
        }
        itemsIndexed(chapters, key = { _, chapter -> chapter.id }) { index, chapter ->
            val shape = when {
                chapters.size == 1 -> chapterShape
                index == 0 -> RoundedCornerShape(chapterShape.topStart, chapterShape.topEnd, CornerSize(0.dp), CornerSize(0.dp))
                index == chapters.lastIndex -> RoundedCornerShape(CornerSize(0.dp), CornerSize(0.dp), chapterShape.bottomEnd, chapterShape.bottomStart)
                else -> RectangleShape
            }
            Surface(shape = shape, color = colors.surface,
                border = androidx.compose.foundation.BorderStroke(PocketMetrics.hairline, colors.outlineVariant)) {
                ChapterRow(chapter, recent?.id == chapter.id, !openingReader) { onRead(chapter) }
            }
        }
    }
}

@Composable
private fun BookHeading(book: KomgaSeries) {
    val colors = MaterialTheme.colorScheme
    val online = LocalPocketOnline.current
    val library = if (online == null) "演示漫画库" else online.connection.libraries.firstOrNull { it.id == book.libraryId }?.name
    Column(verticalArrangement = Arrangement.spacedBy(PocketMetrics.xs)) {
        if (!library.isNullOrBlank()) {
            Text(library, style = MaterialTheme.typography.labelMedium,
                color = colors.onPrimaryContainer,
                modifier = Modifier.background(colors.primaryContainer, RoundedCornerShape(9.dp))
                    .padding(horizontal = PocketMetrics.xs, vertical = PocketMetrics.xxs))
        }
        Text(book.title, style = MaterialTheme.typography.headlineSmall, modifier = Modifier.semantics { heading() })
        if (book.author.isNotBlank()) Text(book.author, style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant)
    }
}

@Composable
private fun ResumeButton(label: String, enabled: Boolean, modifier: Modifier, onClick: () -> Unit) {
    Button(onClick = onClick, enabled = enabled, modifier = modifier.heightIn(min = PocketMetrics.touch), shape = RoundedCornerShape(14.dp)) {
        Icon(Icons.AutoMirrored.Outlined.MenuBook, null, Modifier.size(PocketMetrics.gutter))
        Spacer(Modifier.width(PocketMetrics.xs))
        Text(label)
    }
}

@Composable
private fun Synopsis(book: KomgaSeries) {
    if (book.summary.isBlank()) return
    var expanded by rememberSaveable(book.id) { mutableStateOf(false) }
    var overflows by remember(book.id, book.summary) { mutableStateOf(expanded) }
    Column(verticalArrangement = Arrangement.spacedBy(PocketMetrics.xs)) {
        SectionTitle("简介")
        Text(
            book.summary, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = if (expanded) Int.MAX_VALUE else 4, overflow = TextOverflow.Ellipsis,
            onTextLayout = { if (!expanded) overflows = it.hasVisualOverflow },
        )
        if (overflows) {
            TextButton(
                onClick = { expanded = !expanded }, contentPadding = PaddingValues(0.dp),
                modifier = Modifier.heightIn(min = PocketMetrics.touch),
            ) {
                Icon(if (expanded) Icons.Default.ExpandLess else Icons.Default.ExpandMore, null,
                    Modifier.size(PocketMetrics.md))
                Spacer(Modifier.width(PocketMetrics.xs))
                Text(if (expanded) "收起简介" else "展开简介")
            }
        }
    }
}

@Composable
private fun ChapterRow(chapter: KomgaBook, current: Boolean, enabled: Boolean, onRead: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val canRead = !chapter.isEpub && chapter.pageCount > 0
    val progress = chapter.progress
    val status = when {
        chapter.isEpub -> "EPUB · 暂不支持"
        chapter.pageCount < 1 -> "暂无页图"
        progress?.completed == true -> "已读"
        progress != null && progress.page > 0 -> "已读至第 ${progress.page} 页"
        else -> "未读"
    }
    val marker = when {
        progress?.completed == true -> Icons.Default.CheckCircle
        progress != null && progress.page > 0 -> Icons.Default.Bookmark
        else -> Icons.Default.RadioButtonUnchecked
    }
    Row(
        Modifier.fillMaxWidth().background(if (current) colors.primaryContainer else colors.surface)
            .clickable(enabled = canRead && enabled, role = Role.Button, onClick = onRead)
            .heightIn(min = PocketMetrics.touch).padding(horizontal = PocketMetrics.sm, vertical = PocketMetrics.xs),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(PocketMetrics.xs),
    ) {
        Box(Modifier.width(PocketMetrics.gutter), contentAlignment = Alignment.Center) {
            Icon(marker, null, Modifier.size(PocketMetrics.md),
                tint = if (progress?.completed == true || (progress?.page ?: 0) > 0) colors.primary else colors.quietInk)
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(PocketMetrics.xxs)) {
            Text(chapter.title, style = MaterialTheme.typography.titleMedium)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(PocketMetrics.xs)) {
                if (canRead) Text("${chapter.pageCount} 页",
                    style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                    color = colors.onSurfaceVariant)
                Text(status, style = MaterialTheme.typography.bodySmall,
                    color = if (current) colors.primary else colors.onSurfaceVariant)
            }
        }
        if (canRead && LocalDensity.current.fontScale < 1.45f)
            Icon(Icons.Default.ChevronRight, null, Modifier.size(PocketMetrics.md), tint = colors.quietInk)
    }
}

@Preview(showBackground = true, widthDp = 402, heightDp = 874, locale = "zh-rCN")
@Preview(showBackground = true, widthDp = 1024, heightDp = 768, locale = "zh-rCN")
@Composable
private fun PocketPreview() {
    val context = LocalContext.current
    val settings = remember(context) { PocketSettings(context, storeName = null) }
    PocketTheme { PocketApp(settings = settings) }
}

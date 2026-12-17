package com.chrisshen.komangapocket.android

import android.os.Bundle
import android.view.Window
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedContentTransitionScope
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.AnimatedVisibilityScope
import androidx.compose.animation.Crossfade
import androidx.compose.animation.SharedTransitionLayout
import androidx.compose.animation.SharedTransitionScope
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Image
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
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
import androidx.compose.material.icons.filled.CollectionsBookmark
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.ChevronLeft
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.MoreHoriz
import androidx.compose.material.icons.filled.RadioButtonUnchecked
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.NorthEast
import androidx.compose.material.icons.automirrored.outlined.MenuBook
import androidx.compose.material3.*
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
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
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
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
import androidx.core.content.edit
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    private val model = viewModels<PocketModel>()
    private val session: PocketLockSession by viewModels()
    private lateinit var appLock: PocketAppLock

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        appLock = PocketAppLock(this, session) { model.value.returnToForeground() }
        setContent {
            val screens = rememberSaveableStateHolder()
            if (appLock.covered) {
                val appearance = remember { PocketSettings(application).appearance }
                PocketTheme(appearance.isDark()) { PocketLockScreen(appLock) }
            } else {
                // Remove sheets and dialogs as well as the reader while locked.
                // Restore navigation and reading position only after verification.
                screens.SaveableStateProvider("pocket") {
                    val pocket = model.value
                    PocketTheme(pocket.settings.appearance.isDark()) {
                        PocketApp(pocket, window = window, appLock = appLock)
                    }
                }
            }
        }
    }

    override fun onStart() {
        super.onStart()
        (application as PocketApplication).downloads.setWindowVisible(true)
        if (!session.locked) model.value.returnToForeground()
    }

    override fun onResume() {
        super.onResume()
        appLock.resume()
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (::appLock.isInitialized) appLock.focusChanged(hasFocus)
    }

    override fun onPause() {
        appLock.pause()
        super.onPause()
    }

    override fun onStop() {
        appLock.stop()
        (application as PocketApplication).downloads.setWindowVisible(false)
        if (model.isInitialized()) model.value.flushProgress()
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
private val LocalCatalogCoverScope = staticCompositionLocalOf<String?> { null }
private val LocalOfflineLibraryNames = staticCompositionLocalOf<Map<String, String>> { emptyMap() }
private val LocalCoverVisibility = compositionLocalOf<AnimatedVisibilityScope?> { null }
private val LocalSharedCovers = compositionLocalOf<SharedTransitionScope?> { null }

private data class PocketPane(
    val tab: PocketTab,
    val detail: PocketDetailData?,
    val account: PocketAccountPage?,
    val collection: KomgaCollection?,
) {
    val key = when {
        detail != null -> "detail-${detail.series.id}"
        account != null -> "account-${account.name}"
        collection != null -> "collection-${collection.id}"
        else -> tab.name
    }
    val depth = when {
        detail != null -> 2
        account != null || collection != null -> 1
        else -> 0
    }
}

@Composable
private fun PocketApp(model: PocketModel? = null, settings: PocketSettings? = model?.settings,
                      window: Window? = null, appLock: PocketAppLock? = null) {
    var selectedTab by rememberSaveable { mutableStateOf(PocketTab.Home) }
    var demoMode by rememberSaveable { mutableStateOf(model == null) }
    var demoBookId by rememberSaveable { mutableStateOf<String?>(null) }
    var demoChapterId by rememberSaveable { mutableStateOf<String?>(null) }
    var demoStart by rememberSaveable { mutableStateOf(0) }
    var demoPage by rememberSaveable { mutableStateOf(1) }
    var showingForm by rememberSaveable { mutableStateOf(false) }
    var editingServerId by rememberSaveable { mutableStateOf<String?>(null) }
    var connectionIdAtOpen by rememberSaveable { mutableStateOf<String?>(null) }
    var accountPage by rememberSaveable { mutableStateOf<PocketAccountPage?>(null) }
    var favoritesOpen by rememberSaveable { mutableStateOf(false) }
    var favoritesForDetail by rememberSaveable { mutableStateOf(false) }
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
    val epubReading = model?.epubReading
    val demoChapter = if (demo) DemoCatalog.chapters("rain", demoPage).firstOrNull { it.id == demoChapterId } else null
    val routeScope = if (demo) "demo" else online?.scope ?: model?.savedServer?.scope ?: "offline"
    val cachedCatalog = model?.cachedCatalog?.takeIf { cached ->
        !demo && (online == null || cached.matches(online.connection.libraries))
    }
    val offlineCoverScope = model?.savedServer?.scope?.takeIf { !demo && online == null }
    var collectionId by rememberSaveable(routeScope) { mutableStateOf<String?>(null) }
    var collectionName by rememberSaveable(routeScope) { mutableStateOf("") }
    val collection = collectionId?.takeIf { selectedTab == PocketTab.Home && online != null }
        ?.let { KomgaCollection(it, collectionName) }
    val readerActive = reading != null || epubReading != null || demoChapter != null
    val lightChrome = colors.background.luminance() > 0.5f
    val focus = LocalFocusManager.current
    val keyboard = LocalSoftwareKeyboardController.current

    LaunchedEffect(window, readerActive, lightChrome) {
        if (window != null && !readerActive) {
            val bars = WindowCompat.getInsetsController(window, window.decorView)
            bars.isAppearanceLightStatusBars = lightChrome
            bars.isAppearanceLightNavigationBars = lightChrome
        }
    }

    LaunchedEffect(online) {
        if (online != null) demoMode = false
    }
    LaunchedEffect(routeScope) {
        favoritesOpen = false
    }
    LaunchedEffect(completedConnectionId) {
        if (completedConnectionId != null && completedConnectionId != connectionIdAtOpen) showingForm = false
    }

    fun openConnection(serverId: String? = model?.savedServer?.id) {
        model?.clearConnectionError()
        connectionIdAtOpen = model?.completedConnectionId
        editingServerId = serverId
        showingForm = true
    }

    fun closeDetail() {
        model?.closeDetail()
        demoBookId = null
    }

    fun openDetails(series: KomgaSeries) {
        if (selectedTab == PocketTab.Library) {
            focus.clearFocus()
            keyboard?.hide()
        }
        if (demo) demoBookId = series.id else model?.openDetail(series)
    }

    fun openChapter(series: KomgaSeries, chapter: KomgaBook) {
        if (demo) {
            demoStart = if (chapter.id == "rain-2") demoPage - 1 else 0
            demoChapterId = chapter.id
        } else {
            val downloaded = model?.downloads?.items?.firstOrNull { it.complete && !it.outdated && it.matches(chapter) }
            if (downloaded != null) model.openDownloaded(downloaded) else model?.openReader(series, chapter)
        }
    }

    BackHandler(!showingForm && !favoritesOpen && (readerActive || detail != null || collection != null ||
        model?.openingReader == true || selectedTab != PocketTab.Home || demo && model != null)) {
        when {
            reading != null -> model.closeReader()
            epubReading != null -> model.closeReader()
            demoChapter != null -> demoChapterId = null
            model?.openingReader == true -> model.cancelOpeningReader()
            detail != null -> closeDetail()
            collection != null -> collectionId = null
            selectedTab == PocketTab.Me && accountPage != null -> accountPage = null
            selectedTab != PocketTab.Home -> selectedTab = PocketTab.Home
            else -> demoMode = false
        }
    }

    if (model != null) PocketConnectionDialogs(model)

    if (epubReading != null) {
        key(epubReading) {
            PocketReaderEntrance {
                PocketEpubReader(
                    title = epubReading.chapter.title,
                    publication = epubReading.publication,
                    settings = model.settings,
                    initialLocation = epubReading.resume.location,
                    recordInitialProgress = epubReading.resume.recordInitialProgress,
                    loadResource = { model.loadEpubResource(epubReading, it) },
                    onLocationChanged = { model.markEpubLocation(epubReading, it) },
                    onBack = model::closeReader,
                )
            }
        }
        return
    }

    if (reading != null) {
        LaunchedEffect(reading, online) { model.loadReaderChapters(reading) }
        key(reading) {
            PocketReaderEntrance {
                PocketReader(
                    title = reading.series.title,
                    chapter = reading.chapter.title,
                    pageCount = reading.chapter.pageCount,
                    startPage = reading.startPage,
                    preferences = readerPreferences,
                    settings = settings,
                    actions = PocketReaderActions(
                        previousChapter = reading.adjacentChapter(-1)?.let { { model.openAdjacentChapter(reading, it) } },
                        nextChapter = reading.adjacentChapter(1)?.let { { model.openAdjacentChapter(reading, it) } },
                        switchingChapter = model.openingReader,
                        syncStatus = model.readerSyncStatus(reading),
                        bookmarks = model.localCollection.bookmarkPages(reading.session.scope, reading.chapter),
                        toggleBookmark = { page -> model.localCollection.toggleBookmark(reading.session.scope, reading.chapter, page + 1) },
                    ),
                    loadPage = { page -> model.loadReaderPage(reading, page + 1) },
                    onPageChanged = { model.markPage(reading, it + 1) },
                    onBack = model::closeReader,
                    onCompleted = if (reading.chapter.progress?.completed == true || reading.completedHere) null
                        else ({ model.markPage(reading, reading.chapter.pageCount, completed = true) }),
                    beforeRetry = { reading.session.images.invalidatePage(reading.chapter, it + 1) },
                )
            }
        }
        return
    }
    if (demoChapter != null) {
        val demoSeries = DemoCatalog.series.first()
        val chapters = DemoCatalog.chapters(demoSeries.id, demoPage)
        val index = chapters.indexOfFirst { it.id == demoChapter.id }
        key(demoChapter.id) {
            PocketReaderEntrance {
                PocketReader(
                    title = demoSeries.title, chapter = demoChapter.title,
                    pages = DemoCatalog.pages, startPage = demoStart,
                    preferences = readerPreferences,
                    settings = settings,
                    actions = PocketReaderActions(
                        previousChapter = chapters.getOrNull(index - 1)?.let { { openChapter(demoSeries, it) } },
                        nextChapter = chapters.getOrNull(index + 1)?.let { { openChapter(demoSeries, it) } },
                    ),
                    onPageChanged = { if (demoChapter.id == "rain-2") demoPage = it + 1 },
                    onBack = { demoChapterId = null },
                )
            }
        }
        return
    }

    fun selectTab(tab: PocketTab) {
        selectedTab = tab
        collectionId = null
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
        val floatingNavigation = !sidebar && detail == null && collection == null && !keyboardVisible
        val pane = PocketPane(selectedTab, detail, accountPage.takeIf { selectedTab == PocketTab.Me && model != null }, collection)
        Scaffold(
            containerColor = colors.background,
            contentWindowInsets = WindowInsets.safeDrawing,
            bottomBar = {
                if (!sidebar && !keyboardVisible) {
                    AnimatedVisibility(
                        visible = floatingNavigation,
                        enter = fadeIn(PocketMotion.reveal()) + slideInVertically(PocketMotion.layout()) { it / 3 },
                        exit = fadeOut(PocketMotion.reveal()) + slideOutVertically(PocketMotion.layout()) { it / 3 },
                    ) {
                        PocketFloatingNavigation(selectedTab, ::selectTab)
                    }
                }
            },
        ) { insets ->
            val layoutDirection = LocalLayoutDirection.current
            // Scrollable pages extend under the capsule and clear it at the end of the list.
            val scrollClearance = if (floatingNavigation) insets.calculateBottomPadding() else 0.dp
            Row(Modifier.fillMaxSize().padding(
                start = insets.calculateStartPadding(layoutDirection), top = insets.calculateTopPadding(),
                end = insets.calculateEndPadding(layoutDirection),
                bottom = if (floatingNavigation) 0.dp else WindowInsets.safeDrawing.asPaddingValues().calculateBottomPadding(),
            ).consumeWindowInsets(insets)) {
                if (sidebar) PocketSidebar(selectedTab, wide, ::selectTab)
                Box(Modifier.weight(1f).fillMaxHeight(), contentAlignment = Alignment.TopCenter) {
                    val offlineLibraries = cachedCatalog?.libraries.orEmpty()
                    val libraryNames = remember(offlineLibraries) { offlineLibraries.associate { it.id to it.name } }
                    CompositionLocalProvider(
                        LocalPocketOnline provides online,
                        LocalCatalogCoverScope provides offlineCoverScope,
                        LocalOfflineLibraryNames provides libraryNames,
                    ) {
                        key(routeScope) {
                            PocketPaneTransition(pane) { visiblePane ->
                                stateHolder.SaveableStateProvider("$routeScope-${visiblePane.key}") {
                                    val visibleDetail = visiblePane.detail
                                    val page = visiblePane.account
                                    val visibleCollection = visiblePane.collection
                                    if (visibleDetail != null) {
                                        PocketDetail(visibleDetail, model?.openingReader == true, ::closeDetail,
                                            onRetry = { model?.openDetail(visibleDetail.series) },
                                            onRead = { openChapter(visibleDetail.series, it) },
                                            canRefresh = online != null,
                                            offline = online == null && !demo,
                                            onFavorite = if (online == null) null else ({
                                                favoritesForDetail = true
                                                favoritesOpen = true
                                            }),
                                            favorite = model?.localCollection?.shelf?.folders.orEmpty().any { folder ->
                                                folder.series.any { it.id == visibleDetail.series.id }
                                            },
                                            downloads = model?.downloads?.takeUnless { demo },
                                            onDownloads = {
                                                selectTab(PocketTab.Me)
                                                accountPage = PocketAccountPage.Downloads
                                            },
                                        )
                                    } else when (visiblePane.tab) {
                                        PocketTab.Home -> when {
                                            visibleCollection != null && online != null -> PocketCollection(
                                                visibleCollection, online.client, onBack = { collectionId = null },
                                                onDetails = ::openDetails,
                                            )
                                            demo -> PocketHome(
                                                PocketLoad.Ready(PocketHomeData(
                                                    DemoCatalog.series.drop(1),
                                                    listOf(PocketResume(DemoCatalog.series.first(), DemoCatalog.chapters("rain", demoPage).last())),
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
                                                refreshing = model.homeRefreshing, onRefresh = model::refreshHome,
                                                localResumes = pendingHomeResumes(model, online),
                                                onCollection = { selected ->
                                                    collectionId = selected.id
                                                    collectionName = selected.name
                                                },
                                            )
                                            else -> PocketWelcome(scrollClearance, model, { openConnection() }, ::showDemo)
                                        }
                                        PocketTab.Library -> if (demo || online != null || cachedCatalog?.series?.isNotEmpty() == true) {
                                            PocketLibrary(searchRequest, scrollClearance, { searchRequest = false }, ::openDetails,
                                                favoriteFolders = model?.localCollection?.shelf?.folders.orEmpty().map {
                                                    CatalogFavoriteFolder(it.id, it.name, it.series.map(KomgaSeries::id).toSet())
                                                },
                                                cachedCatalog = cachedCatalog,
                                                reconnect = model?.takeIf { online == null && !demo && !it.connecting }?.let { it::reconnect },
                                            )
                                        } else PocketWelcome(scrollClearance, model, { openConnection() }, ::showDemo)
                                        PocketTab.Me -> {
                                            if (page != null && model != null) {
                                                PocketAccountDestination(page, scrollClearance, model,
                                                    onBack = { accountPage = null }, onConnect = ::openConnection)
                                            } else {
                                                PocketAccount(scrollClearance, model, demo, { openConnection(null) }, ::showDemo,
                                                    appLock = appLock,
                                                    onPage = { accountPage = it },
                                                    onFavorites = {
                                                        favoritesForDetail = false
                                                        favoritesOpen = true
                                                    },
                                                )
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
    }
    if (showingForm && model != null) {
        KomgaServerSheet(model, editingServerId = editingServerId, onDismiss = {
            showingForm = false
            model.clearConnectionError()
        })
    }
    if (favoritesOpen && model != null) {
        val subject = if (favoritesForDetail) detail?.series else null
        if (subject != null || !favoritesForDetail) {
            PocketFavoritesSheet(model.localCollection, subject,
                onOpen = { series -> favoritesOpen = false; model.openFavorite(series) },
                onDismiss = { favoritesOpen = false },
            )
        }
    }
    if (model != null) {
        val downloadProblem = model.downloads.problem
        val shelfProblem = model.localCollection.problem
        val error = downloadProblem ?: shelfProblem
        if (error != null) {
            val dismiss = if (downloadProblem != null) model.downloads::dismissProblem else model.localCollection::dismissProblem
            AlertDialog(onDismissRequest = dismiss, text = { Text(error) },
                confirmButton = { TextButton(onClick = dismiss) { Text("确定") } })
        }
    }
}

@Composable
private fun PocketPaneTransition(pane: PocketPane, content: @Composable (PocketPane) -> Unit) {
    SharedTransitionLayout(Modifier.fillMaxSize().clip(RectangleShape)) {
        val sharedCovers = this
        AnimatedContent(
            targetState = pane,
            modifier = Modifier.fillMaxSize(),
            contentKey = PocketPane::key,
            transitionSpec = {
                if (targetState.depth == initialState.depth) {
                    fadeIn(PocketMotion.reveal()) togetherWith fadeOut(PocketMotion.reveal())
                } else {
                    val direction = if (targetState.depth > initialState.depth) {
                        AnimatedContentTransitionScope.SlideDirection.Start
                    } else {
                        AnimatedContentTransitionScope.SlideDirection.End
                    }
                    (slideIntoContainer(direction, PocketMotion.layout()) { it / 3 } +
                        fadeIn(PocketMotion.reveal())) togetherWith
                        (slideOutOfContainer(direction, PocketMotion.layout()) { it / 5 } +
                            fadeOut(PocketMotion.reveal()))
                }
            },
            label = "Pocket navigation",
        ) { visiblePane ->
            val library = visiblePane.tab == PocketTab.Library
            CompositionLocalProvider(
                LocalCoverVisibility provides this.takeIf { library },
                LocalSharedCovers provides sharedCovers.takeIf { library },
            ) {
                val paneInput = if (visiblePane.key == pane.key) Modifier else Modifier
                    .clearAndSetSemantics { hideFromAccessibility() }
                    .pointerInput(Unit) {
                        awaitPointerEventScope {
                            while (true) {
                                awaitPointerEvent(PointerEventPass.Initial).changes.forEach { it.consume() }
                            }
                        }
                    }
                Box(Modifier.fillMaxSize().then(paneInput)) { content(visiblePane) }
            }
        }
    }
}

@Composable
private fun Modifier.pocketSharedCover(id: String): Modifier {
    val shared = LocalSharedCovers.current ?: return this
    val visibility = LocalCoverVisibility.current ?: return this
    val shape = MaterialTheme.shapes.small
    return with(shared) {
        sharedElement(
            sharedContentState = rememberSharedContentState(id),
            animatedVisibilityScope = visibility,
            boundsTransform = { _, _ -> PocketMotion.layout() },
            clipInOverlayDuringTransition = OverlayClip(shape),
        )
    }
}

@Composable
private fun PocketReaderEntrance(content: @Composable () -> Unit) {
    val opening = remember { MutableTransitionState(false).apply { targetState = true } }
    Box(Modifier.fillMaxSize().background(Color.Black)) {
        AnimatedVisibility(
            visibleState = opening,
            modifier = Modifier.fillMaxSize(),
            enter = fadeIn(PocketMotion.reveal()) + slideInVertically(PocketMotion.layout()) { it / 8 },
        ) {
            content()
        }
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
    onCollection: (KomgaCollection) -> Unit = {},
    refreshing: Boolean = false,
    onRefresh: (() -> Unit)? = null,
    localResumes: List<PocketResume> = emptyList(),
) {
    val online = LocalPocketOnline.current
    val data = (state as? PocketLoad.Ready<PocketHomeData>)?.value
    online?.readingRevision
    val resumes = (localResumes + data?.resume.orEmpty()).map { entry ->
        val chapter = entry.chapter
        if (chapter.canReadImages) entry.copy(chapter = chapter.copy(progress = online?.sync?.current(chapter) ?: chapter.progress))
        else entry
    }.filter { entry ->
        entry.chapter.progress?.let { !it.completed && (entry.chapter.isTextEpub || it.page > 0) } == true
    }
        .distinctBy { it.series.id }.take(6)
    val resume = resumes.firstOrNull()
    PocketRefresh(Modifier.widthIn(max = PocketMetrics.homeMax).fillMaxSize(), refreshing, onRefresh) {
        LazyColumn(
            Modifier.fillMaxSize(),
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
                is PocketLoad.Ready -> if (state.value.recent.isEmpty() && state.value.updated.isEmpty() &&
                    state.value.collections.isEmpty() && resume == null) {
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
            if (resumes.size > 1) item {
                CoverShelf("正在阅读", resumes.drop(1).map(PocketResume::series), onDetails)
            }
            val recent = data?.recent.orEmpty()
            if (recent.isNotEmpty()) item {
                val library = if (online == null) onLibrary else null
                CoverShelf(if (library == null) "最近入库" else "漫画库", recent, onDetails, library, divider = true)
            }
            val collections = data?.collections.orEmpty()
            if (collections.isNotEmpty()) item { FeaturedCollections(collections, onCollection) }
            val updated = data?.updated.orEmpty()
            if (updated.isNotEmpty()) item {
                if (updated.size > 3) CoverShelf("最近更新", updated, onDetails)
                else RecentUpdates(updated, onDetails)
            }
        }
    }
}

@Composable
private fun pendingHomeResumes(model: PocketModel, session: PocketOnline): List<PocketResume> {
    session.readingRevision
    return model.localCollection.historyFor(session.scope).asSequence().take(24)
        .filter { !it.completed && session.sync.isPending(it.chapter) }
        .map { PocketResume(it.series, it.chapter) }
        .take(6).toList()
}

@Composable
private fun FeaturedCover(book: KomgaSeries, modifier: Modifier, onClick: () -> Unit) {
    val shape = MaterialTheme.shapes.small
    val interactions = remember { MutableInteractionSource() }
    Box(modifier.pocketPress(interactions)
        .clickable(interactions, LocalIndication.current, role = Role.Button, onClick = onClick)
        .semantics { contentDescription = book.title }) {
        Box(Modifier.matchParentSize().offset(PocketMetrics.xs, PocketMetrics.xs)
            .background(MaterialTheme.colorScheme.primaryContainer, shape))
        Cover(book, Modifier.fillMaxWidth())
    }
}

@Composable
private fun FinishHero(resume: PocketResume, openingReader: Boolean, onResume: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val chapter = resume.chapter
    val interactions = remember { MutableInteractionSource() }
    Column(verticalArrangement = Arrangement.spacedBy(PocketMetrics.xs)) {
        Row(horizontalArrangement = Arrangement.spacedBy(PocketMetrics.xxs), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Default.Bookmark, null, Modifier.size(PocketMetrics.md), tint = colors.primary)
            Text("阅读中", style = MaterialTheme.typography.labelMedium, color = colors.primary)
        }
        Text(resume.series.title, style = MaterialTheme.typography.headlineSmall)
        Text(chapter.title, color = colors.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium)
        if (chapter.canReadImages) {
            val page = chapter.progress?.page?.coerceIn(1, chapter.pageCount) ?: 1
            LinearProgressIndicator(
                progress = { page.toFloat() / chapter.pageCount }, modifier = Modifier.fillMaxWidth().height(PocketMetrics.xxs),
                trackColor = colors.outlineVariant, drawStopIndicator = {}, gapSize = 0.dp,
            )
            Text("第 $page 页 / 共 ${chapter.pageCount} 页", color = colors.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium)
        } else if (chapter.isTextEpub) {
            Text("EPUB", color = colors.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium)
        }
        Button(onClick = onResume, enabled = !openingReader, shape = MaterialTheme.shapes.medium,
            modifier = Modifier.heightIn(min = PocketMetrics.touch).pocketPress(interactions),
            interactionSource = interactions,
        ) {
            Icon(Icons.AutoMirrored.Filled.ArrowForward, null, Modifier.size(PocketMetrics.gutter))
            Spacer(Modifier.width(PocketMetrics.xs))
            Text(if (openingReader) "正在打开" else "继续阅读")
        }
    }
}

@Composable
private fun CoverShelf(
    title: String,
    books: List<KomgaSeries>,
    onDetails: (KomgaSeries) -> Unit,
    onLibrary: (() -> Unit)? = null,
    divider: Boolean = false,
) {
    Column(verticalArrangement = Arrangement.spacedBy(PocketMetrics.md)) {
        if (divider) HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween) {
            SectionTitle(title)
            if (onLibrary != null) {
                val libraryInteractions = remember { MutableInteractionSource() }
                TextButton(onClick = onLibrary, interactionSource = libraryInteractions,
                    modifier = Modifier.pocketPress(libraryInteractions)) {
                    Icon(Icons.Default.ChevronRight, null, Modifier.size(PocketMetrics.md))
                    Spacer(Modifier.width(PocketMetrics.xxs))
                    Text("查看全部")
                }
            }
        }
        LazyRow(horizontalArrangement = Arrangement.spacedBy(PocketMetrics.sm)) {
            items(books.take(10), key = { it.id }) { book ->
                CoverTile(book, Modifier.width(PocketMetrics.coverShelf), showAuthor = false, onClick = { onDetails(book) })
            }
        }
    }
}

@Composable
private fun FeaturedCollections(collections: List<KomgaCollection>, onOpen: (KomgaCollection) -> Unit) {
    val colors = MaterialTheme.colorScheme
    val largeText = LocalDensity.current.fontScale >= 1.45f
    Column(verticalArrangement = Arrangement.spacedBy(PocketMetrics.sm)) {
        SectionTitle("精选专题")
        LazyRow(horizontalArrangement = Arrangement.spacedBy(PocketMetrics.sm)) {
            items(collections, key = KomgaCollection::id) { collection ->
                val interaction = remember { MutableInteractionSource() }
                Column(
                    Modifier.width(if (largeText) 232.dp else 168.dp).pocketPress(interaction)
                        .clip(MaterialTheme.shapes.medium).background(colors.lilac)
                        .clickable(interaction, LocalIndication.current, role = Role.Button, onClick = { onOpen(collection) })
                        .padding(PocketMetrics.md),
                    verticalArrangement = Arrangement.spacedBy(PocketMetrics.xs),
                ) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Icon(Icons.Default.CollectionsBookmark, null, Modifier.size(PocketMetrics.gutter), tint = colors.primary)
                        Icon(Icons.Default.NorthEast, null, Modifier.size(PocketMetrics.md), tint = colors.quietInk)
                    }
                    Text(collection.name, style = MaterialTheme.typography.titleMedium,
                        maxLines = if (largeText) Int.MAX_VALUE else 2, overflow = TextOverflow.Ellipsis)
                }
            }
        }
    }
}

@Composable
private fun RecentUpdates(books: List<KomgaSeries>, onDetails: (KomgaSeries) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(PocketMetrics.sm)) {
        SectionTitle("最近更新")
        BoxWithConstraints {
            val columns = if (maxWidth >= PocketMetrics.mediumWindow && LocalDensity.current.fontScale < 1.45f) 2 else 1
            Column(Modifier.widthIn(max = if (columns == 1) 416.dp else PocketMetrics.homeMax),
                verticalArrangement = Arrangement.spacedBy(PocketMetrics.xs)) {
                books.chunked(columns).forEach { row ->
                    Row(horizontalArrangement = Arrangement.spacedBy(PocketMetrics.sm)) {
                        for (book in row) {
                            RecentUpdateRow(book, Modifier.weight(1f)) { onDetails(book) }
                        }
                        if (row.size < columns) Spacer(Modifier.weight(1f))
                    }
                }
            }
        }
    }
}

@Composable
private fun RecentUpdateRow(book: KomgaSeries, modifier: Modifier, onDetails: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val interaction = remember { MutableInteractionSource() }
    val largeText = LocalDensity.current.fontScale >= 1.45f
    Row(
        modifier.pocketPress(interaction).clip(MaterialTheme.shapes.medium).background(colors.surface)
            .clickable(interaction, LocalIndication.current, role = Role.Button, onClick = onDetails)
            .padding(PocketMetrics.xs),
        horizontalArrangement = Arrangement.spacedBy(PocketMetrics.sm),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Cover(book, Modifier.width(60.dp))
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(PocketMetrics.xxs)) {
            Text(book.title, style = MaterialTheme.typography.titleMedium,
                maxLines = if (largeText) Int.MAX_VALUE else 2, overflow = TextOverflow.Ellipsis)
            if (book.author.isNotBlank()) {
                Text(book.author, color = colors.quietInk, style = MaterialTheme.typography.bodySmall,
                    maxLines = if (largeText) Int.MAX_VALUE else 1, overflow = TextOverflow.Ellipsis)
            }
        }
        Icon(Icons.Default.ChevronRight, null, Modifier.size(PocketMetrics.md), tint = colors.primary)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun PocketCollection(
    collection: KomgaCollection,
    client: KomgaClient,
    onBack: () -> Unit,
    onDetails: (KomgaSeries) -> Unit,
) {
    var reload by remember { mutableIntStateOf(0) }
    val state by produceState<PocketLoad<List<KomgaSeries>>>(PocketLoad.Loading, client, collection.id, reload) {
        value = PocketLoad.Loading
        value = try {
            PocketLoad.Ready(client.collectionSeries(collection.id))
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (failure: Exception) {
            PocketLoad.Failed(failure.komgaMessage("专题加载失败，请重试。"))
        }
    }
    androidx.compose.material3.pulltorefresh.PullToRefreshBox(
        isRefreshing = state is PocketLoad.Loading && reload > 0,
        onRefresh = { if (state !is PocketLoad.Loading) reload++ },
        modifier = Modifier.widthIn(max = PocketMetrics.detailMax).fillMaxSize(),
    ) {
        LazyVerticalGrid(
            GridCells.Adaptive(if (LocalDensity.current.fontScale >= 1.45f) 146.dp else 100.dp),
            contentPadding = PaddingValues(PocketMetrics.gutter),
            horizontalArrangement = Arrangement.spacedBy(PocketMetrics.sm),
            verticalArrangement = Arrangement.spacedBy(PocketMetrics.md),
        ) {
            item(span = { GridItemSpan(maxLineSpan) }) { AccountTitleBar(collection.name, onBack = onBack) }
            when (val result = state) {
                PocketLoad.Loading -> item(span = { GridItemSpan(maxLineSpan) }) { PocketLoading("正在加载专题") }
                is PocketLoad.Failed -> item(span = { GridItemSpan(maxLineSpan) }) { PocketRetry(result.message) { reload++ } }
                is PocketLoad.Ready -> if (result.value.isEmpty()) {
                    item(span = { GridItemSpan(maxLineSpan) }) {
                        Text("专题暂无漫画", color = MaterialTheme.colorScheme.quietInk)
                    }
                } else {
                    items(result.value, key = KomgaSeries::id) { book ->
                        CoverTile(book, Modifier.fillMaxWidth()) { onDetails(book) }
                    }
                }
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

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun PocketLibrary(
    focusSearch: Boolean,
    scrollClearance: Dp,
    onFocused: () -> Unit,
    onDetails: (KomgaSeries) -> Unit,
    favoriteFolders: List<CatalogFavoriteFolder> = emptyList(),
    cachedCatalog: PocketCatalogSnapshot? = null,
    reconnect: (() -> Unit)? = null,
) {
    var query by rememberSaveable { mutableStateOf("") }
    var order by key("catalog-order") { rememberSaveable { mutableStateOf(CatalogOrder.Shelf) } }
    var filters by rememberSaveable(stateSaver = CatalogFilters.Saver) { mutableStateOf(CatalogFilters()) }
    var sheet by rememberSaveable { mutableStateOf<CatalogSheet?>(null) }
    var retryIndex by remember { mutableIntStateOf(0) }
    val searchFocus = remember { FocusRequester() }
    val focusManager = LocalFocusManager.current
    val keyboard = LocalSoftwareKeyboardController.current
    val colors = MaterialTheme.colorScheme
    val online = LocalPocketOnline.current
    val demo = online == null && cachedCatalog == null
    val catalogRevision = online?.catalogRevision
    var refreshRevision by remember(online) { mutableStateOf<Int?>(null) }
    val refreshing = refreshRevision != null && refreshRevision == catalogRevision
    val refreshCatalog: (() -> Unit)? = online?.let { catalog ->
        {
            if (!refreshing) {
                catalog.clearCatalogCache()
                refreshRevision = catalog.catalogRevision
            }
        }
    }
    val context = LocalContext.current
    val layoutStore = remember(context, demo) {
        if (demo) null else context.getSharedPreferences("pocket_catalog", android.content.Context.MODE_PRIVATE)
    }
    var savedLayout by remember(layoutStore) {
        val savedLayout = layoutStore?.getString("layout", null)
        mutableStateOf(CatalogLayout.entries.firstOrNull { it.name == savedLayout } ?: CatalogLayout.Standard)
    }
    var demoLayout by rememberSaveable { mutableStateOf(CatalogLayout.Standard) }
    val layout = if (demo) demoLayout else savedLayout
    val request = CatalogQuery(query.trim(), order, filters)
    val remote = remember(online, request, catalogRevision) { if (request.needsIndex) null else online?.catalog(request) }
    val coroutineScope = rememberCoroutineScope()
    val gridState = rememberLazyGridState()
    var lastRequest by remember { mutableStateOf(request) }
    val libraries = online?.connection?.libraries ?: cachedCatalog?.libraries ?: listOf(KomgaLibrary(DemoCatalogLibraryId, "演示漫画库"))
    val favoriteIds = remember(favoriteFolders) { favoriteFolders.flatMap { it.seriesIds }.toSet() }
    val matchingFavoriteIds = favoriteFolders.firstOrNull { it.id == filters.folderId }?.seriesIds
    val usesIndex = request.needsIndex || sheet == CatalogSheet.Filters
    val statusRevision = if (filters.readingStatus != null) online?.readingRevision else null
    val index by produceState<PocketLoad<List<KomgaSeries>>>(
        PocketLoad.Loading, online, cachedCatalog.takeIf { online == null }, usesIndex, statusRevision, retryIndex, catalogRevision,
    ) {
        if (online == null) {
            value = PocketLoad.Ready(cachedCatalog?.series ?: DemoCatalog.series)
        } else if (usesIndex) {
            value = PocketLoad.Loading
            value = try {
                PocketLoad.Ready(online.catalogIndex.load(statusRevision ?: online.readingRevision, filters.readingStatus != null))
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                PocketLoad.Failed(error.komgaMessage("无法加载筛选所需的漫画数据。"))
            }
            if (request.needsIndex && refreshRevision == catalogRevision) refreshRevision = null
        }
    }
    val indexedSeries = (index as? PocketLoad.Ready)?.value
    val showingCache = cachedCatalog?.series?.isNotEmpty() == true && (online == null ||
        (request == CatalogQuery("") && remote?.total == null && remote?.series.isNullOrEmpty()))
    val shownSnapshot = cachedCatalog?.takeIf { showingCache }
    val cachedResults = shownSnapshot?.series
    val results = when {
        cachedResults != null -> remember(request, cachedResults, matchingFavoriteIds) {
            request.matching(cachedResults, matchingFavoriteIds)
        }
        remote != null -> remote.series
        online == null -> remember(request, matchingFavoriteIds) { request.matching(DemoCatalog.series, matchingFavoriteIds) }
        indexedSeries != null -> remember(request, indexedSeries, matchingFavoriteIds) {
            request.matching(indexedSeries, matchingFavoriteIds)
        }
        else -> emptyList()
    }
    val total = when {
        showingCache -> results.size
        remote != null -> remote.total
        else -> results.size.takeIf { online == null || indexedSeries != null }
    }

    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val coverIds = remember(results) { results.map(KomgaSeries::id) }
    LaunchedEffect(online, gridState, coverIds, lifecycle, catalogRevision) {
        val images = online?.images ?: return@LaunchedEffect
        if (coverIds.isEmpty()) return@LaunchedEffect
        val positions = coverIds.withIndex().associate { it.value to it.index }
        lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            snapshotFlow {
                if (gridState.isScrollInProgress) null
                else gridState.layoutInfo.visibleItemsInfo.mapNotNull { item ->
                    (item.key as? String)?.let(positions::get)
                }.maxOrNull()
            }.collectLatest { lastVisible ->
                if (lastVisible == null) return@collectLatest
                delay(350)
                // One request at a time for the two rows below a standard phone viewport.
                for (index in lastVisible + 1..minOf(lastVisible + 6, coverIds.lastIndex)) {
                    images.awaitVisibleCovers()
                    images.prewarmCover(coverIds[index])
                }
            }
        }
    }

    fun openSheet(destination: CatalogSheet) {
        focusManager.clearFocus()
        keyboard?.hide()
        sheet = destination
    }

    fun pageFooterKey(page: Int) = "catalog-page-$catalogRevision-$page"

    LaunchedEffect(focusSearch) {
        if (focusSearch) gridState.scrollToItem(0)
    }
    LaunchedEffect(libraries, favoriteFolders) {
        if (filters.libraryId != null && libraries.none { it.id == filters.libraryId }) filters = filters.copy(libraryId = null)
        if (filters.folderId != null && favoriteFolders.none { it.id == filters.folderId }) filters = filters.copy(folderId = null)
    }
    LaunchedEffect(remote, request) {
        if (request != lastRequest) {
            gridState.scrollToItem(0)
            lastRequest = request
        }
        if (remote != null && remote.nextPage == 0 && remote.error == null) {
            if (request.text.isNotEmpty()) delay(280)
            remote.loadNext()
        }
        if (remote != null && refreshRevision == catalogRevision) refreshRevision = null
    }
    LaunchedEffect(remote, gridState) {
        if (remote == null) return@LaunchedEffect
        snapshotFlow {
            val page = remote.nextPage
            if (page == null || page == 0 || remote.loading || remote.error != null) {
                null
            } else {
                val layoutInfo = gridState.layoutInfo
                val contentEnd = layoutInfo.viewportEndOffset - layoutInfo.afterContentPadding
                page.takeIf {
                    layoutInfo.visibleItemsInfo.any { item -> item.key == pageFooterKey(page) && item.offset.y < contentEnd }
                }
            }
        }.collect { page ->
            if (page != null && remote.nextPage == page) remote.loadNext()
        }
    }
    BoxWithConstraints(Modifier.widthIn(max = PocketMetrics.libraryMax).fillMaxSize()) {
        val textScale = LocalDensity.current.fontScale
        val inlineDemoBadge = maxWidth >= 390.dp && textScale <= 1.1f
        val columns = when {
            layout == CatalogLayout.List -> 1
            textScale >= 1.8f -> 1
            layout == CatalogLayout.Standard -> when {
                maxWidth < PocketMetrics.compactGrid || textScale >= 1.35f -> 2
                maxWidth >= PocketMetrics.expandedWindow -> 6
                maxWidth >= PocketMetrics.mediumWindow -> 5
                maxWidth >= PocketMetrics.mediumGrid -> 4
                else -> 3
            }
            else -> {
                val wide = maxWidth >= PocketMetrics.mediumWindow
                val minimum = when {
                    textScale >= 1.35f -> 142.dp
                    layout == CatalogLayout.Large -> if (wide) 164.dp else 140.dp
                    else -> if (wide) 96.dp else 75.dp
                }
                ((maxWidth - PocketMetrics.gutter * 2 + PocketMetrics.sm) / (minimum + PocketMetrics.sm))
                    .toInt().coerceAtLeast(1)
            }
        }
        val catalogGrid: @Composable () -> Unit = {
            LazyVerticalGrid(
                columns = GridCells.Fixed(columns), modifier = Modifier.fillMaxSize(), state = gridState,
                contentPadding = PaddingValues(
                    start = PocketMetrics.gutter, end = PocketMetrics.gutter, top = PocketMetrics.xs,
                    bottom = PocketMetrics.gutter + scrollClearance,
                ),
                horizontalArrangement = Arrangement.spacedBy(PocketMetrics.sm),
                verticalArrangement = Arrangement.spacedBy(if (layout == CatalogLayout.List) PocketMetrics.xxs else PocketMetrics.lg),
            ) {
                item(span = { GridItemSpan(maxLineSpan) }) {
                    Column(verticalArrangement = Arrangement.spacedBy(PocketMetrics.sm)) {
                        if (demo && inlineDemoBadge) {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(PocketMetrics.xs)) {
                                Box(Modifier.weight(1f)) { Masthead() }
                                CatalogDemoBadge()
                            }
                        } else {
                            Masthead()
                            if (demo) CatalogDemoBadge()
                        }
                        shownSnapshot?.let { snapshot ->
                            val source = if (online == null) "离线缓存" else "本机缓存"
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(PocketMetrics.xs)) {
                                Text("$source · ${snapshot.series.size} / ${snapshot.total} 部作品",
                                    style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
                                if (reconnect != null) TextButton(onClick = reconnect) { Text("重新连接") }
                            }
                        }
                        CatalogSearch(query, { query = it }, searchFocus)
                        LaunchedEffect(focusSearch) {
                            if (focusSearch) {
                                searchFocus.requestFocus()
                                keyboard?.show()
                                onFocused()
                            }
                        }
                        CatalogToolButtons(filters, order, layout, ::openSheet)
                        if (filters.count > 0) {
                            AppliedCatalogFilters(filters, libraries, favoriteFolders) { filters = it }
                        }
                        HorizontalDivider(color = colors.outlineVariant)
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(PocketMetrics.sm)) {
                            if (total != null) Text("$total 部作品",
                                style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                                color = colors.onSurfaceVariant)
                            HorizontalDivider(Modifier.weight(1f), color = colors.outlineVariant)
                            if (refreshCatalog != null) {
                                IconButton(onClick = refreshCatalog, enabled = !refreshing) {
                                    Icon(Icons.Default.Refresh, "刷新漫画库", tint = colors.onSurfaceVariant)
                                }
                            }
                        }
                    }
                }
                if (results.isEmpty() && total == 0) {
                    item(span = { GridItemSpan(maxLineSpan) }) {
                        Column {
                            Text(if (showingCache) "缓存中没有匹配的作品" else "没有找到匹配的作品",
                                style = MaterialTheme.typography.bodyLarge, color = colors.onSurfaceVariant)
                            if (filters.count > 0 || query.isNotEmpty()) {
                                TextButton(onClick = { query = ""; filters = CatalogFilters() }) { Text("清除筛选") }
                            }
                        }
                    }
                }
                items(results, key = { it.id }) { book ->
                    val placement = Modifier.animateItem(
                        fadeInSpec = null,
                        placementSpec = PocketMotion.layout(),
                        fadeOutSpec = null,
                    )
                    if (layout == CatalogLayout.List) {
                        CatalogListTile(book, book.id in favoriteIds, placement) { onDetails(book) }
                    } else {
                        CoverTile(book, placement.fillMaxWidth(), isFavorite = book.id in favoriteIds) { onDetails(book) }
                    }
                }
                if (online != null && request.needsIndex && indexedSeries == null) {
                    item(span = { GridItemSpan(maxLineSpan) }) {
                        when (val load = index) {
                            is PocketLoad.Failed -> PocketRetry(load.message) { retryIndex++ }
                            else -> PocketLoading("正在加载漫画库")
                        }
                    }
                }
                val nextPage = remote?.nextPage
                if (remote != null && nextPage != null) {
                    item(key = pageFooterKey(nextPage), span = { GridItemSpan(maxLineSpan) }) {
                        val error = remote.error
                        when {
                            error != null -> PocketRetry(error) { coroutineScope.launch { remote.loadNext() } }
                            remote.loading || nextPage == 0 ->
                                PocketLoading(if (nextPage == 0) "正在加载漫画库" else "正在加载更多作品")
                            else -> TextButton(onClick = { coroutineScope.launch { remote.loadNext() } }) {
                                Text("加载更多")
                            }
                        }
                    }
                }
            }
        }
        if (refreshCatalog == null) {
            catalogGrid()
        } else {
            PullToRefreshBox(
                isRefreshing = refreshing,
                onRefresh = refreshCatalog,
                modifier = Modifier.fillMaxSize(),
            ) { catalogGrid() }
        }
    }
    when (sheet) {
        CatalogSheet.Filters -> CatalogFilterSheet(filters, libraries, favoriteFolders, index,
            onRetry = { retryIndex++ }, onApply = { filters = it; sheet = null }, onDismiss = { sheet = null })
        CatalogSheet.Order -> CatalogChoiceSheet("排序", CatalogOrder.entries, order, CatalogOrder::label,
            onSelect = { order = it; sheet = null }, onDismiss = { sheet = null })
        CatalogSheet.Layout -> CatalogChoiceSheet("布局", CatalogLayout.entries, layout, CatalogLayout::label,
            onSelect = {
                if (layoutStore == null) {
                    demoLayout = it
                } else {
                    savedLayout = it
                    layoutStore.edit { putString("layout", it.name) }
                }
                sheet = null
            }, onDismiss = { sheet = null })
        null -> Unit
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
    val label = "搜索标题、作者或标签"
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
    isFavorite: Boolean = false,
    onClick: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val interactions = remember { MutableInteractionSource() }
    Column(
        modifier.pocketPress(interactions)
            .clickable(interactions, LocalIndication.current, role = Role.Button, onClick = onClick),
        verticalArrangement = Arrangement.spacedBy(PocketMetrics.xs),
    ) {
        Box {
            Cover(book, Modifier.fillMaxWidth().pocketSharedCover(book.id).then(
                if (showAuthor) Modifier.shadow(5.dp, MaterialTheme.shapes.small) else Modifier,
            ))
            val reading = book.catalogReadingStatus == CatalogReadingStatus.InProgress
            val finished = book.catalogReadingStatus == CatalogReadingStatus.Read
            if (showAuthor && isFavorite) {
                Surface(Modifier.align(Alignment.TopEnd).padding(PocketMetrics.xxs),
                    shape = RoundedCornerShape(9.dp), color = colors.surface) {
                    Icon(Icons.Filled.Bookmark, "已收藏", Modifier.padding(PocketMetrics.xxs).size(14.dp),
                        tint = colors.primary)
                }
            }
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
private fun CatalogListTile(book: KomgaSeries, isFavorite: Boolean, modifier: Modifier, onClick: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val interactions = remember { MutableInteractionSource() }
    Column(modifier) {
        Row(Modifier.fillMaxWidth().pocketPress(interactions, scale = 0.99f)
            .clickable(interactions, LocalIndication.current, role = Role.Button, onClick = onClick)
            .heightIn(min = PocketMetrics.touch).padding(vertical = PocketMetrics.xs),
            horizontalArrangement = Arrangement.spacedBy(PocketMetrics.sm), verticalAlignment = Alignment.CenterVertically) {
            Cover(book, Modifier.width(54.dp).pocketSharedCover(book.id))
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(PocketMetrics.xxs)) {
                Text(book.title, style = MaterialTheme.typography.titleMedium)
                if (book.author.isNotBlank()) Text(book.author, style = MaterialTheme.typography.bodyMedium,
                    color = colors.onSurfaceVariant)
                if (book.bookCount > 0) Text("${book.bookCount} 章", style = MaterialTheme.typography.bodySmall,
                    color = colors.onSurfaceVariant)
            }
            if (isFavorite) Icon(Icons.Filled.Bookmark, "已收藏", modifier = Modifier.size(PocketMetrics.md), tint = colors.primary)
            val status = book.catalogReadingStatus
            if (status == CatalogReadingStatus.InProgress || status == CatalogReadingStatus.Read) {
                Icon(if (status == CatalogReadingStatus.Read) Icons.Filled.CheckCircle else Icons.AutoMirrored.Filled.MenuBook,
                    status.label, modifier = Modifier.size(PocketMetrics.md),
                    tint = if (status == CatalogReadingStatus.InProgress) colors.primary else colors.onSurfaceVariant)
            }
            Icon(Icons.Filled.ChevronRight, null, modifier = Modifier.size(PocketMetrics.md), tint = colors.onSurfaceVariant)
        }
        HorizontalDivider(color = colors.outlineVariant)
    }
}

@Composable
internal fun Cover(book: KomgaSeries, modifier: Modifier) {
    val shape = MaterialTheme.shapes.small
    val colors = MaterialTheme.colorScheme
    val online = LocalPocketOnline.current
    val offlineScope = LocalCatalogCoverScope.current
    val context = LocalContext.current
    val cover = if (online == null && offlineScope == null) DemoCatalog.covers[book.id] else null
    Box(modifier.aspectRatio(2f / 3f).clip(shape).background(colors.surfaceVariant)
        .border(PocketMetrics.hairline, colors.outlineVariant, shape), contentAlignment = Alignment.Center) {
        if (cover != null) {
            Image(painterResource(cover), null, Modifier.fillMaxSize(), contentScale = ContentScale.Fit)
        } else {
            key(online, offlineScope, book.id) {
                var attempt by remember { mutableIntStateOf(0) }
                var canRetry by remember { mutableStateOf(false) }
                val bitmap by produceState(online?.images?.cachedCover(book.id), attempt) {
                    try {
                        value = when {
                            online != null -> online.images.cover(book.id) { value = it }
                            offlineScope != null -> PocketImages.cachedDiskCover(context, offlineScope, book.id)
                            else -> null
                        }
                    } catch (cancelled: CancellationException) {
                        throw cancelled
                    } catch (failure: KomgaException) {
                        val transient = failure.isTransientCoverFailure()
                        canRetry = transient && value == null
                        if (!transient) value = null
                    } catch (_: Exception) {
                        value = null
                    }
                }
                if (canRetry && bitmap == null) {
                    IconButton(onClick = {
                        canRetry = false
                        attempt++
                    }) {
                        Icon(Icons.Default.Refresh, "重新加载封面", Modifier.size(PocketMetrics.lg),
                            tint = colors.onSurfaceVariant)
                    }
                } else {
                    Crossfade(bitmap, Modifier.fillMaxSize(), PocketMotion.reveal(), label = "Cover loaded") { loaded ->
                        when {
                            loaded != null -> Image(loaded, null, Modifier.fillMaxSize(), contentScale = ContentScale.Fit)
                            else -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                                Icon(Icons.AutoMirrored.Filled.MenuBook, null, Modifier.size(PocketMetrics.lg),
                                    tint = colors.onSurfaceVariant)
                            }
                        }
                    }
                }
            }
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
    canRefresh: Boolean,
    offline: Boolean,
    onFavorite: (() -> Unit)?,
    favorite: Boolean,
    downloads: PocketDownloads?,
    onDownloads: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val book = detail.series
    val online = LocalPocketOnline.current
    online?.readingRevision
    val chapters = (detail.chapters as? PocketLoad.Ready<List<KomgaBook>>)?.value.orEmpty().map {
        if (it.canReadImages) it.copy(progress = online?.sync?.current(it) ?: it.progress) else it
    }
    val downloaded = downloads?.items.orEmpty().associateBy(PocketDownload::id)
    fun canOpen(chapter: KomgaBook): Boolean = !offline || downloaded[chapter.id]?.let {
        it.complete && !it.outdated && it.matches(chapter)
    } == true
    val readable = chapters.filter { (it.canReadImages || it.isTextEpub) && canOpen(it) }
    val recent = readable.firstOrNull { chapter ->
        chapter.progress?.let { !it.completed && (chapter.isTextEpub || it.page > 0) } == true
    }
    val unread = readable.firstOrNull { it.progress?.completed != true }
    val target = recent ?: unread ?: readable.firstOrNull()
    val cta = when {
        openingReader -> "正在打开"
        recent != null -> "继续阅读"
        unread != null -> "开始阅读"
        else -> "重新阅读"
    }
    val chapterShape = RoundedCornerShape(14.dp)
    PocketRefresh(
        modifier = Modifier.widthIn(max = PocketMetrics.detailMax).fillMaxSize(),
        refreshing = detail.refreshing,
        onRefresh = onRetry.takeIf { canRefresh },
    ) {
        LazyColumn(
            Modifier.fillMaxSize(),
            contentPadding = PaddingValues(horizontal = PocketMetrics.gutter, vertical = PocketMetrics.sm),
        ) {
            item {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    IconButton(
                        onClick = onBack,
                        colors = IconButtonDefaults.iconButtonColors(containerColor = colors.surface),
                    ) {
                        val mirror = if (LocalLayoutDirection.current == LayoutDirection.Rtl) -1f else 1f
                        Icon(Icons.Default.ChevronLeft, "返回", Modifier.scale(scaleX = mirror, scaleY = 1f))
                    }
                    if (onFavorite != null) {
                        IconButton(onClick = onFavorite, colors = IconButtonDefaults.iconButtonColors(containerColor = colors.surface)) {
                            Icon(Icons.Default.Bookmark, if (favorite) "已收藏，管理收藏" else "收藏",
                                tint = if (favorite) colors.primary else colors.onSurfaceVariant)
                        }
                    }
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
                            Cover(book, Modifier.width(coverWidth).pocketSharedCover(book.id).shadow(8.dp, MaterialTheme.shapes.small))
                            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(PocketMetrics.md)) {
                                BookHeading(book)
                                Synopsis(book)
                                MangaTags(book.tags)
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
                                val coverModifier = Modifier.width(coverWidth).pocketSharedCover(book.id)
                                    .shadow(8.dp, MaterialTheme.shapes.small)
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
                            MangaTags(book.tags)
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
                if (offline && chapters.isNotEmpty()) {
                    Text("离线 · 可阅读已下载章节", style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
                    Spacer(Modifier.height(PocketMetrics.xs))
                }
                when (val status = detail.chapters) {
                    PocketLoad.Loading -> PocketLoading("正在加载章节")
                    is PocketLoad.Failed -> PocketRetry(status.message, onRetry)
                    is PocketLoad.Ready -> if (chapters.isEmpty()) {
                        Text("暂无可阅读章节", style = MaterialTheme.typography.bodyLarge, color = colors.onSurfaceVariant)
                    }
                }
                detail.refreshError?.let { PocketRetry(it, onRetry) }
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
                    val entry = downloaded[chapter.id]
                    val transferring = downloads?.transferring == chapter.id
                    val failed = downloads?.failures?.containsKey(chapter.id) == true
                    val stale = entry != null && chapter.revision != null && !entry.matches(chapter)
                    val label = entry?.let { downloadStatus(if (stale) it.copy(outdated = true) else it, transferring, failed) }
                    val canDownload = chapter.canReadImages && chapter.revision != null && (canRefresh || entry != null)
                    val downloadAction: (@Composable () -> Unit)? = if (canDownload && downloads != null) {
                        { ChapterDownloadAction(downloads, book, chapter, entry, transferring, failed, stale, canRefresh, onDownloads) }
                    } else null
                    ChapterRow(chapter, recent?.id == chapter.id, !openingReader && canOpen(chapter), label, failed, downloadAction) {
                        onRead(chapter)
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun PocketRefresh(
    modifier: Modifier,
    refreshing: Boolean,
    onRefresh: (() -> Unit)?,
    content: @Composable BoxScope.() -> Unit,
) {
    if (onRefresh == null) Box(modifier, content = content)
    else PullToRefreshBox(isRefreshing = refreshing, onRefresh = onRefresh, modifier = modifier, content = content)
}

@Composable
private fun MangaTags(tags: List<String>) {
    val labels = remember(tags) { tags.filter(String::isNotBlank).distinct().sorted() }
    if (labels.isEmpty()) return
    val colors = MaterialTheme.colorScheme
    LazyRow(horizontalArrangement = Arrangement.spacedBy(PocketMetrics.xs)) {
        items(labels, key = { it }) { label ->
            Text(label, style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant,
                modifier = Modifier.background(colors.surfaceVariant, MaterialTheme.shapes.small)
                    .padding(horizontal = PocketMetrics.sm, vertical = PocketMetrics.xs))
        }
    }
}

@Composable
private fun BookHeading(book: KomgaSeries) {
    val colors = MaterialTheme.colorScheme
    val online = LocalPocketOnline.current
    val library = when {
        online != null -> online.connection.libraries.firstOrNull { it.id == book.libraryId }?.name
        LocalCatalogCoverScope.current != null -> LocalOfflineLibraryNames.current[book.libraryId]
        else -> "演示漫画库"
    }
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
    val interactions = remember { MutableInteractionSource() }
    Button(onClick = onClick, enabled = enabled,
        modifier = modifier.heightIn(min = PocketMetrics.touch).pocketPress(interactions),
        interactionSource = interactions, shape = RoundedCornerShape(14.dp),
    ) {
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
    val interactions = remember { MutableInteractionSource() }
    Column(verticalArrangement = Arrangement.spacedBy(PocketMetrics.xs)) {
        SectionTitle("简介")
        Text(
            book.summary, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.fillMaxWidth().animateContentSize(animationSpec = PocketMotion.layout()),
            maxLines = if (expanded) Int.MAX_VALUE else 4, overflow = TextOverflow.Ellipsis,
            onTextLayout = { if (!expanded) overflows = it.hasVisualOverflow },
        )
        if (expanded || overflows) {
            TextButton(
                onClick = { expanded = !expanded }, contentPadding = PaddingValues(0.dp),
                modifier = Modifier.heightIn(min = PocketMetrics.touch).pocketPress(interactions),
                interactionSource = interactions,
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
private fun ChapterRow(
    chapter: KomgaBook, current: Boolean, enabled: Boolean,
    downloadState: String?, downloadFailed: Boolean, downloadAction: (@Composable () -> Unit)?, onRead: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val canRead = chapter.canReadImages || chapter.isTextEpub
    val interactions = remember { MutableInteractionSource() }
    val progress = chapter.progress
    val status = when {
        !canRead -> "暂无页图"
        progress?.completed == true -> "已读"
        chapter.isTextEpub && progress != null -> "阅读中"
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
            .pocketPress(interactions)
            .clickable(interactions, LocalIndication.current, enabled = canRead && enabled, role = Role.Button, onClick = onRead)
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
                if (chapter.canReadImages) Text("${chapter.pageCount} 页",
                    style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                    color = colors.onSurfaceVariant)
                if (chapter.isTextEpub) Text("EPUB",
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.onSurfaceVariant)
                Text(status, style = MaterialTheme.typography.bodySmall,
                    color = if (current) colors.primary else colors.onSurfaceVariant)
            }
            if (downloadState != null) {
                Text(downloadState, style = MaterialTheme.typography.bodySmall,
                    color = if (downloadFailed) colors.error else colors.primary)
            }
        }
        if (downloadAction != null) {
            downloadAction()
        } else if (canRead && LocalDensity.current.fontScale < 1.45f) {
            Icon(Icons.Default.ChevronRight, null, Modifier.size(PocketMetrics.md), tint = colors.quietInk)
        }
    }
}

@Composable
private fun ChapterDownloadAction(
    downloads: PocketDownloads,
    series: KomgaSeries,
    chapter: KomgaBook,
    entry: PocketDownload?,
    transferring: Boolean,
    failed: Boolean,
    stale: Boolean,
    canTransfer: Boolean,
    onDownloads: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    if (entry == null) {
        IconButton(onClick = { downloads.request(series, chapter) }) {
            Icon(Icons.Default.Download, "下载本话", tint = colors.onSurfaceVariant)
        }
        return
    }
    var expanded by remember { mutableStateOf(false) }
    Box {
        IconButton(onClick = { expanded = true }) {
            Icon(Icons.Default.MoreHoriz, "章节下载操作", tint = colors.primary)
        }
        PocketActionMenu(expanded, { expanded = false }) {
            val running = transferring || entry.queuedAt != null && !failed
            if (!entry.complete && !entry.outdated && !stale && (running || canTransfer)) {
                val label = when {
                    running -> "暂停下载"
                    entry.damaged -> "修复"
                    else -> "继续下载"
                }
                PocketActionMenuItem(label) {
                    expanded = false
                    if (running) downloads.pause(entry) else downloads.request(series, chapter)
                }
            }
            PocketActionMenuItem("查看下载列表") {
                expanded = false
                onDownloads()
            }
        }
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

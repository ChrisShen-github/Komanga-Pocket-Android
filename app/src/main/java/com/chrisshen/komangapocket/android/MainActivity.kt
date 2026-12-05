package com.chrisshen.komangapocket.android

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.filled.Bookmark
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.MenuBook
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Sort
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent { PocketTheme { PocketApp() } }
    }
}

private data class SampleBook(val title: String, val author: String, val summary: String, val cover: Int)

private val books = listOf(
    SampleBook("雨后电车", "森川遥", "雨停之前，他们搭上了同一班电车。一段路的时间，陌生人各自看着车窗外亮起来的街道。", R.drawable.cover_rain),
    SampleBook("山间邮局", "白石铃", "一间藏在山坡下的小邮局，收留了寄错地址的信。", R.drawable.cover_post),
    SampleBook("夜航", "夏目岚", "最后一班渡轮驶向天亮前的港口。", R.drawable.cover_ferry),
    SampleBook("海边食堂", "野田绫", "临海的小食堂，在每天涨潮时点起门口的灯。", R.drawable.cover_diner),
    SampleBook("纸月亮", "藤井柊", "她把一路见过的月亮剪成纸，放进信封。", R.drawable.cover_paper),
    SampleBook("青空来信", "朝仓悠", "夏天结束前，一封信到了教学楼屋顶。", R.drawable.cover_sky),
)

private val chapterNames = listOf("第 1 话　有雨的站台", "第 2 话　雨后电车")

@Composable
private fun PocketApp() {
    var selectedTab by rememberSaveable { mutableStateOf(PocketTab.Home) }
    var selectedBook by rememberSaveable { mutableStateOf(-1) }
    var readingChapter by rememberSaveable { mutableStateOf(-1) }
    var readerStart by rememberSaveable { mutableStateOf(0) }
    var resumePage by rememberSaveable { mutableStateOf(0) }
    var searchRequest by rememberSaveable { mutableStateOf(false) }
    val stateHolder = rememberSaveableStateHolder()
    val colors = MaterialTheme.colorScheme

    fun openChapter(chapter: Int) {
        readerStart = if (chapter == 1) resumePage else 0
        readingChapter = chapter
    }

    BackHandler(readingChapter >= 0 || selectedBook >= 0 || selectedTab != PocketTab.Home) {
        when {
            readingChapter >= 0 -> readingChapter = -1
            selectedBook >= 0 -> selectedBook = -1
            else -> selectedTab = PocketTab.Home
        }
    }

    if (readingChapter >= 0) {
        val pages = listOf(R.drawable.page_01, R.drawable.page_02)
        key(readingChapter) {
            PocketReader(
                title = books.first().title,
                chapter = chapterNames[readingChapter],
                pages = pages,
                startPage = readerStart,
                onPageChanged = { if (readingChapter == 1) resumePage = it },
                onBack = { readingChapter = -1 },
            )
        }
        return
    }

    fun selectTab(tab: PocketTab) {
        selectedTab = tab
        selectedBook = -1
    }

    BoxWithConstraints(Modifier.fillMaxSize().background(colors.background)) {
        val wide = maxWidth >= PocketMetrics.expandedWindow
        val sidebar = maxWidth >= PocketMetrics.mediumWindow
        val keyboardVisible = WindowInsets.ime.getBottom(LocalDensity.current) > 0
        val floatingNavigation = !sidebar && selectedBook < 0 && !keyboardVisible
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
                    if (selectedBook >= 0) {
                        val book = books[selectedBook]
                        stateHolder.SaveableStateProvider("detail-$selectedBook") {
                            PocketDetail(book, selectedBook == 0, resumePage, { selectedBook = -1 }, ::openChapter)
                        }
                    } else {
                        stateHolder.SaveableStateProvider(selectedTab.name) {
                            when (selectedTab) {
                                PocketTab.Home -> PocketHome(
                                    page = resumePage,
                                    scrollClearance = scrollClearance,
                                    onSearch = { searchRequest = true; selectTab(PocketTab.Library) },
                                    onLibrary = { selectTab(PocketTab.Library) },
                                    onDetails = { selectedBook = books.indexOf(it) },
                                    onResume = { openChapter(1) },
                                )
                                PocketTab.Library -> PocketLibrary(
                                    searchRequest, scrollClearance, { searchRequest = false }, { selectedBook = books.indexOf(it) },
                                )
                                PocketTab.Me -> PocketMe(scrollClearance)
                            }
                        }
                    }
                }
            }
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
private fun Masthead(onSearch: (() -> Unit)? = null, editorial: Boolean = false) {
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
    page: Int,
    scrollClearance: Dp,
    onSearch: () -> Unit,
    onLibrary: () -> Unit,
    onDetails: (SampleBook) -> Unit,
    onResume: () -> Unit,
) {
    val featured = books.first()
    LazyColumn(
        Modifier.widthIn(max = PocketMetrics.homeMax).fillMaxSize(),
        contentPadding = PaddingValues(
            start = PocketMetrics.gutter, end = PocketMetrics.gutter, top = PocketMetrics.lg,
            bottom = PocketMetrics.lg + scrollClearance,
        ),
        verticalArrangement = Arrangement.spacedBy(PocketMetrics.xl),
    ) {
        item { Masthead(onSearch, editorial = true) }
        item {
            Column(verticalArrangement = Arrangement.spacedBy(PocketMetrics.md)) {
                SectionTitle("继续阅读", accent = true)
                BoxWithConstraints {
                    val coverWidth = if (maxWidth >= PocketMetrics.mediumWindow) PocketMetrics.wideCover else PocketMetrics.homeCover
                    if (maxWidth < PocketMetrics.compactGrid || LocalDensity.current.fontScale >= 1.45f) {
                        Column(verticalArrangement = Arrangement.spacedBy(PocketMetrics.md)) {
                            FeaturedCover(featured, Modifier.width(PocketMetrics.homeCover), { onDetails(featured) })
                            FinishHero(featured, page, onResume)
                        }
                    } else {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(PocketMetrics.lg)) {
                            FeaturedCover(featured, Modifier.width(coverWidth), { onDetails(featured) })
                            Column(Modifier.weight(1f).widthIn(max = PocketMetrics.compactGrid)) {
                                FinishHero(featured, page, onResume)
                            }
                        }
                    }
                }
            }
        }
        item { CoverShelf(books.drop(1), onDetails, onLibrary) }
    }
}

@Composable
private fun FeaturedCover(book: SampleBook, modifier: Modifier, onClick: () -> Unit) {
    val shape = MaterialTheme.shapes.small
    Box(modifier) {
        Box(Modifier.matchParentSize().offset(PocketMetrics.xs, PocketMetrics.xs)
            .background(MaterialTheme.colorScheme.primaryContainer, shape))
        Cover(book, Modifier.fillMaxWidth(), onClick)
    }
}

@Composable
private fun FinishHero(book: SampleBook, page: Int, onResume: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    Column(verticalArrangement = Arrangement.spacedBy(PocketMetrics.xs)) {
        Row(horizontalArrangement = Arrangement.spacedBy(PocketMetrics.xxs), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Default.Bookmark, null, Modifier.size(PocketMetrics.md), tint = colors.primary)
            Text("阅读中", style = MaterialTheme.typography.labelMedium, color = colors.primary)
        }
        Text(book.title, style = MaterialTheme.typography.headlineSmall)
        Text(chapterNames[1], color = colors.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium)
        LinearProgressIndicator(
            progress = { (page + 1) / 2f }, modifier = Modifier.fillMaxWidth().height(PocketMetrics.xxs),
            trackColor = colors.outlineVariant, drawStopIndicator = {}, gapSize = 0.dp,
        )
        Text("第 ${page + 1} 页 / 共 2 页", color = colors.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium)
        Button(onClick = onResume, shape = MaterialTheme.shapes.medium, modifier = Modifier.heightIn(min = PocketMetrics.touch)) {
            Icon(Icons.AutoMirrored.Filled.ArrowForward, null, Modifier.size(PocketMetrics.gutter))
            Spacer(Modifier.width(PocketMetrics.xs))
            Text("继续阅读")
        }
    }
}

@Composable
private fun CoverShelf(books: List<SampleBook>, onDetails: (SampleBook) -> Unit, onLibrary: () -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(PocketMetrics.md)) {
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween) {
            SectionTitle("漫画库")
            TextButton(onClick = onLibrary) {
                Icon(Icons.Default.ChevronRight, null, Modifier.size(PocketMetrics.md))
                Spacer(Modifier.width(PocketMetrics.xxs))
                Text("查看全部")
            }
        }
        LazyRow(horizontalArrangement = Arrangement.spacedBy(PocketMetrics.sm)) {
            items(books, key = { it.title }) { book ->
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
private fun PocketLibrary(focusSearch: Boolean, scrollClearance: Dp, onFocused: () -> Unit, onDetails: (SampleBook) -> Unit) {
    var query by rememberSaveable { mutableStateOf("") }
    var sortByTitle by rememberSaveable { mutableStateOf(false) }
    var sortMenu by remember { mutableStateOf(false) }
    val searchFocus = remember { FocusRequester() }
    val keyboard = LocalSoftwareKeyboardController.current
    val colors = MaterialTheme.colorScheme
    val matches = books.filter { it.title.contains(query.trim(), ignoreCase = true) || it.author.contains(query.trim(), ignoreCase = true) }
    val results = if (sortByTitle) matches.sortedBy { it.title } else matches
    BoxWithConstraints(Modifier.widthIn(max = PocketMetrics.libraryMax).fillMaxSize()) {
        val textScale = LocalDensity.current.fontScale
        val columns = when {
            textScale >= 1.8f -> 1
            maxWidth < PocketMetrics.compactGrid || textScale >= 1.35f -> 2
            maxWidth >= PocketMetrics.expandedWindow -> 6
            maxWidth >= PocketMetrics.mediumWindow -> 5
            maxWidth >= PocketMetrics.mediumGrid -> 4
            else -> 3
        }
        LazyVerticalGrid(
            columns = GridCells.Fixed(columns), modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(
                start = PocketMetrics.gutter, end = PocketMetrics.gutter, top = PocketMetrics.gutter,
                bottom = PocketMetrics.gutter + scrollClearance,
            ),
            horizontalArrangement = Arrangement.spacedBy(PocketMetrics.sm),
            verticalArrangement = Arrangement.spacedBy(PocketMetrics.lg),
        ) {
            item(span = { GridItemSpan(maxLineSpan) }) {
                Column(verticalArrangement = Arrangement.spacedBy(PocketMetrics.sm)) {
                    Masthead()
                    OutlinedTextField(
                        value = query, onValueChange = { query = it },
                        modifier = Modifier.fillMaxWidth().focusRequester(searchFocus), singleLine = true,
                        label = { Text("搜索标题或作者") }, shape = MaterialTheme.shapes.medium,
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                        leadingIcon = { Icon(Icons.Default.Search, null) },
                        trailingIcon = if (query.isEmpty()) null else ({
                            IconButton(onClick = { query = "" }) { Icon(Icons.Default.Clear, "清除搜索") }
                        }),
                    )
                    LaunchedEffect(focusSearch) {
                        if (focusSearch) {
                            searchFocus.requestFocus()
                            keyboard?.show()
                            onFocused()
                        }
                    }
                    Box {
                        OutlinedButton(onClick = { sortMenu = true }, shape = MaterialTheme.shapes.medium) {
                            Icon(Icons.Default.Sort, null, Modifier.size(PocketMetrics.md))
                            Spacer(Modifier.width(PocketMetrics.xs))
                            Text("排序")
                        }
                        DropdownMenu(expanded = sortMenu, onDismissRequest = { sortMenu = false }) {
                            DropdownMenuItem(text = { Text("入库顺序") }, onClick = { sortByTitle = false; sortMenu = false })
                            DropdownMenuItem(text = { Text("作品标题") }, onClick = { sortByTitle = true; sortMenu = false })
                        }
                    }
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(PocketMetrics.sm)) {
                        Text("${results.size} 部作品", style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant)
                        HorizontalDivider(Modifier.weight(1f), color = colors.outlineVariant)
                    }
                }
            }
            if (results.isEmpty()) {
                item(span = { GridItemSpan(maxLineSpan) }) {
                    Text("没有找到匹配的作品", style = MaterialTheme.typography.bodyLarge, color = colors.onSurfaceVariant)
                }
            }
            items(results, key = { it.title }) { book ->
                CoverTile(book, Modifier.fillMaxWidth(), inProgress = book == books.first()) { onDetails(book) }
            }
        }
    }
}

@Composable
private fun CoverTile(
    book: SampleBook,
    modifier: Modifier,
    inProgress: Boolean = false,
    showAuthor: Boolean = true,
    onClick: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    Column(modifier.clickable(role = Role.Button, onClick = onClick), verticalArrangement = Arrangement.spacedBy(PocketMetrics.xxs)) {
        Box {
            Cover(book, Modifier.fillMaxWidth())
            if (inProgress) {
                Surface(Modifier.align(Alignment.BottomEnd).padding(PocketMetrics.xxs), shape = CircleShape, color = colors.surface) {
                    Icon(Icons.Default.Bookmark, "阅读中", Modifier.padding(PocketMetrics.xxs).size(PocketMetrics.md), tint = colors.primary)
                }
            }
        }
        Text(book.title, style = MaterialTheme.typography.titleMedium, maxLines = 2,
            overflow = TextOverflow.Ellipsis)
        if (showAuthor) {
            Text(book.author, style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant,
                maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

@Composable
private fun Cover(book: SampleBook, modifier: Modifier, onClick: (() -> Unit)? = null) {
    val shape = MaterialTheme.shapes.small
    val colors = MaterialTheme.colorScheme
    Box(modifier.aspectRatio(2f / 3f).clip(shape).background(colors.surfaceVariant)
        .border(PocketMetrics.hairline, colors.outlineVariant, shape)
        .then(if (onClick != null) Modifier.clickable(role = Role.Button, onClick = onClick) else Modifier),
        contentAlignment = Alignment.Center,
    ) {
        Image(painterResource(book.cover), contentDescription = if (onClick == null) null else book.title,
            modifier = Modifier.fillMaxSize(), contentScale = ContentScale.Fit)
    }
}

@Composable
private fun PocketDetail(book: SampleBook, hasDemoChapter: Boolean, page: Int, onBack: () -> Unit, onRead: (Int) -> Unit) {
    val colors = MaterialTheme.colorScheme
    LazyColumn(
        Modifier.widthIn(max = PocketMetrics.detailMax).fillMaxSize(),
        contentPadding = PaddingValues(horizontal = PocketMetrics.gutter, vertical = PocketMetrics.sm),
        verticalArrangement = Arrangement.spacedBy(PocketMetrics.lg),
    ) {
        item { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "返回") } }
        item {
            BoxWithConstraints {
                val expanded = maxWidth >= PocketMetrics.mediumWindow
                if (expanded) {
                    Row(horizontalArrangement = Arrangement.spacedBy(PocketMetrics.xl)) {
                        Cover(book, Modifier.width(PocketMetrics.wideCover))
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(PocketMetrics.md)) {
                            BookHeading(book)
                            Synopsis(book)
                            if (hasDemoChapter) ResumeButton(Modifier.widthIn(max = PocketMetrics.compactGrid)) { onRead(1) }
                        }
                    }
                } else {
                    Column(verticalArrangement = Arrangement.spacedBy(PocketMetrics.lg)) {
                        Surface(color = colors.surface, shape = MaterialTheme.shapes.extraLarge,
                            border = androidx.compose.foundation.BorderStroke(PocketMetrics.hairline, colors.outlineVariant)) {
                            val largeText = LocalDensity.current.fontScale >= 1.45f
                            if (largeText) {
                                Column(Modifier.fillMaxWidth().padding(PocketMetrics.md), verticalArrangement = Arrangement.spacedBy(PocketMetrics.md)) {
                                    Cover(book, Modifier.width(PocketMetrics.detailCover))
                                    BookHeading(book)
                                }
                            } else {
                                Row(Modifier.fillMaxWidth().padding(PocketMetrics.md), verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(PocketMetrics.md)) {
                                    Cover(book, Modifier.width(PocketMetrics.detailCover))
                                    Column(Modifier.weight(1f)) { BookHeading(book) }
                                }
                            }
                        }
                        if (hasDemoChapter) ResumeButton(Modifier.fillMaxWidth()) { onRead(1) }
                        Synopsis(book)
                    }
                }
            }
        }
        item {
            HorizontalDivider(color = colors.outlineVariant)
            Spacer(Modifier.height(PocketMetrics.md))
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween,
                modifier = Modifier.fillMaxWidth()) {
                SectionTitle("章节")
                if (hasDemoChapter) Text("已读 1 / 2 章", color = colors.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium)
            }
            Spacer(Modifier.height(PocketMetrics.md))
            if (hasDemoChapter) {
                Surface(shape = MaterialTheme.shapes.large, color = colors.surface,
                    border = androidx.compose.foundation.BorderStroke(PocketMetrics.hairline, colors.outlineVariant)) {
                    Column {
                        ChapterRow(chapterNames[0], "2 页 · 已读", current = false) { onRead(0) }
                        HorizontalDivider(color = colors.outlineVariant)
                        ChapterRow(chapterNames[1], "2 页 · 已读至第 ${page + 1} 页", current = true) { onRead(1) }
                    }
                }
            } else {
                Text("暂无可阅读章节", style = MaterialTheme.typography.bodyLarge, color = colors.onSurfaceVariant)
            }
        }
    }
}

@Composable
private fun BookHeading(book: SampleBook) {
    val colors = MaterialTheme.colorScheme
    Column(verticalArrangement = Arrangement.spacedBy(PocketMetrics.xs)) {
        Text("演示漫画库", style = MaterialTheme.typography.labelMedium,
            color = colors.onPrimaryContainer,
            modifier = Modifier.background(colors.primaryContainer, MaterialTheme.shapes.medium)
                .padding(horizontal = PocketMetrics.xs, vertical = PocketMetrics.xxs))
        Text(book.title, style = MaterialTheme.typography.headlineSmall, modifier = Modifier.semantics { heading() })
        Text(book.author, style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant)
    }
}

@Composable
private fun ResumeButton(modifier: Modifier, onClick: () -> Unit) {
    Button(onClick = onClick, modifier = modifier.heightIn(min = PocketMetrics.touch), shape = MaterialTheme.shapes.medium) {
        Icon(Icons.Default.MenuBook, null, Modifier.size(PocketMetrics.gutter))
        Spacer(Modifier.width(PocketMetrics.xs))
        Text("继续阅读")
    }
}

@Composable
private fun Synopsis(book: SampleBook) {
    Column(verticalArrangement = Arrangement.spacedBy(PocketMetrics.xs)) {
        SectionTitle("简介")
        Text(book.summary, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun ChapterRow(name: String, status: String, current: Boolean, onRead: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    Row(
        Modifier.fillMaxWidth().background(if (current) colors.primaryContainer else colors.surface)
            .clickable(role = Role.Button, onClick = onRead).heightIn(min = PocketMetrics.touch).padding(PocketMetrics.sm),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(PocketMetrics.sm),
    ) {
        Icon(if (current) Icons.Default.Bookmark else Icons.Default.CheckCircle, null, tint = colors.primary)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(PocketMetrics.xxs)) {
            Text(name, style = MaterialTheme.typography.titleMedium)
            Text(status, style = MaterialTheme.typography.bodySmall, color = if (current) colors.primary else colors.onSurfaceVariant)
        }
        Icon(Icons.Default.ChevronRight, null, tint = colors.onSurfaceVariant)
    }
}

@Composable
private fun PocketMe(scrollClearance: Dp) {
    Column(Modifier.widthIn(max = PocketMetrics.homeMax).fillMaxWidth().verticalScroll(rememberScrollState())
        .padding(start = PocketMetrics.gutter, end = PocketMetrics.gutter, top = PocketMetrics.gutter,
            bottom = PocketMetrics.gutter + scrollClearance),
        verticalArrangement = Arrangement.spacedBy(PocketMetrics.md)) {
        SectionTitle("服务器")
        Surface(shape = MaterialTheme.shapes.large, color = MaterialTheme.colorScheme.surface) {
            ListItem(headlineContent = { Text("演示漫画库") }, supportingContent = { Text("本地演示内容") },
                leadingContent = { Icon(painterResource(PocketTab.Library.icon), null) },
                colors = ListItemDefaults.colors(containerColor = MaterialTheme.colorScheme.surface))
        }
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
        SectionTitle("关于")
        Text("Komanga Pocket", style = MaterialTheme.typography.titleMedium)
    }
}

@Preview(showBackground = true, widthDp = 402, heightDp = 874, locale = "zh-rCN")
@Preview(showBackground = true, widthDp = 1024, heightDp = 768, locale = "zh-rCN")
@Composable
private fun PocketPreview() {
    PocketTheme { PocketApp() }
}

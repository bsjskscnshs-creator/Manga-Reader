package com.example.ui.screens

import android.app.Activity
import android.view.WindowManager
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.automirrored.rounded.FormatListBulleted
import androidx.compose.material.icons.rounded.Brightness6
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Flag
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.SwapVert
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material3.OutlinedButton
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil.compose.SubcomposeAsyncImage
import coil.imageLoader
import coil.request.CachePolicy
import coil.request.ImageRequest
import com.example.R
import com.example.core.ChapterOrdering
import com.example.core.LocalAppStrings
import com.example.core.ReaderMode
import com.example.data.local.ChapterEntity
import com.example.data.local.ChapterPageEntity
import com.example.ui.MainViewModel
import com.example.ui.theme.AuroraCyan
import com.example.ui.theme.ElectricViolet
import com.example.ui.theme.ElevatedObsidian
import com.example.ui.theme.HairlineSlate
import com.example.ui.theme.ObsidianBlack
import com.example.ui.theme.StatusAmber
import com.example.ui.theme.StatusEmerald
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private data class ReaderChapterSegment(
    val chapter: ChapterEntity,
    val pages: List<ChapterPageEntity> = emptyList(),
    val isLoading: Boolean = false,
    val error: String? = null
)

private sealed interface ReaderFeedItem {
    val key: String
    val chapterId: String

    data class PageItem(
        override val key: String,
        override val chapterId: String,
        val chapter: ChapterEntity,
        val page: ChapterPageEntity,
        val pageNumber: Int,
        val totalPages: Int
    ) : ReaderFeedItem

    data class NovelTextItem(
        override val key: String,
        override val chapterId: String,
        val chapter: ChapterEntity
    ) : ReaderFeedItem

    data class LoadingItem(
        override val key: String,
        override val chapterId: String,
        val chapter: ChapterEntity
    ) : ReaderFeedItem

    data class ErrorItem(
        override val key: String,
        override val chapterId: String,
        val chapter: ChapterEntity,
        val message: String
    ) : ReaderFeedItem

    data class ChapterDividerItem(
        override val key: String,
        override val chapterId: String,
        val finishedChapter: ChapterEntity,
        val nextChapter: ChapterEntity
    ) : ReaderFeedItem

    data class SeriesEndItem(
        override val key: String,
        override val chapterId: String,
        val lastChapter: ChapterEntity
    ) : ReaderFeedItem
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ReaderScreen(
    mangaId: String,
    chapterId: String,
    initialPage: Int,
    viewModel: MainViewModel,
    onSwitchChapter: (String, Int) -> Unit,
    onBack: () -> Unit
) {
    val strings = LocalAppStrings.current
    val context = LocalContext.current
    val activity = context as? Activity
    val scope = rememberCoroutineScope()

    val manga by viewModel.observeManga(mangaId).collectAsStateWithLifecycle(initialValue = null)
    val rawChapters by viewModel.observeChapters(mangaId).collectAsStateWithLifecycle(initialValue = emptyList())
    val settings by viewModel.readerSettings.collectAsStateWithLifecycle()
    val readChapterIds by viewModel.readChapterIds.collectAsStateWithLifecycle()
    val chapterSortAsc by viewModel.chapterSortAscending.collectAsStateWithLifecycle()

    // Lock reading order to the anchor chapter's language when possible to avoid AR/EN jumps
    val orderedChapters = remember(rawChapters, chapterId) {
        ChapterOrdering.resolveReadingSequence(rawChapters, chapterId)
    }
    val anchorChapter = remember(orderedChapters, rawChapters, chapterId) {
        orderedChapters.firstOrNull { it.id == chapterId }
            ?: rawChapters.firstOrNull { it.id == chapterId }
    }
    val anchorLang = remember(anchorChapter) {
        anchorChapter?.language?.takeIf { it.isNotBlank() } ?: "ar"
    }

    // Continuous vertical segments state (reset cleanly whenever user navigates to a new anchor chapterId)
    var segments by remember(chapterId) { mutableStateOf<List<ReaderChapterSegment>>(emptyList()) }
    var activeChapterId by remember(chapterId) { mutableStateOf(chapterId) }
    var activePage by remember(chapterId, initialPage) { mutableIntStateOf(initialPage.coerceAtLeast(1)) }
    var activeTotalPages by remember(chapterId) { mutableIntStateOf(1) }
    var anchorScrollRestored by remember(chapterId) { mutableStateOf(false) }
    val prefetchedUrls = remember(mangaId) { java.util.Collections.synchronizedSet(mutableSetOf<String>()) }

    // Controls start hidden for immersive fullscreen reading; center tap toggles them
    var showChrome by remember { mutableStateOf(false) }
    var showChapterSheet by remember { mutableStateOf(false) }
    var showReportDialog by remember { mutableStateOf(false) }

    var brightnessOverride by remember(settings.brightness) {
        mutableFloatStateOf(if (settings.brightness in 0.05f..1f) settings.brightness else 0.7f)
    }
    var applyCustomBrightness by remember { mutableStateOf(settings.brightness in 0.05f..1f) }

    val activeChapter = remember(orderedChapters, rawChapters, activeChapterId) {
        orderedChapters.firstOrNull { it.id == activeChapterId }
            ?: rawChapters.firstOrNull { it.id == activeChapterId }
            ?: anchorChapter
    }
    val activeIndex = orderedChapters.indexOfFirst { it.id == activeChapterId }
    val prevChapter = if (activeIndex > 0) orderedChapters[activeIndex - 1] else null
    val nextChapter = if (activeIndex in 0 until orderedChapters.lastIndex) orderedChapters[activeIndex + 1] else null

    val latestChapter by rememberUpdatedState(activeChapter)
    val latestPage by rememberUpdatedState(activePage)
    val latestTotal by rememberUpdatedState(activeTotalPages)
    val latestSegments by rememberUpdatedState(segments)

    // Keep screen brightness override applied only inside ReaderScreen
    DisposableEffect(applyCustomBrightness, brightnessOverride) {
        val window = activity?.window
        val original = window?.attributes?.screenBrightness ?: WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE
        if (window != null && applyCustomBrightness) {
            val lp = window.attributes
            lp.screenBrightness = brightnessOverride.coerceIn(0.05f, 1f)
            window.attributes = lp
        }
        onDispose {
            if (window != null) {
                val lp = window.attributes
                lp.screenBrightness = original
                window.attributes = lp
            }
        }
    }

    // Helper to load one segment's pages cleanly without disturbing other segments
    fun loadSegmentPages(target: ChapterEntity, forceRefresh: Boolean = false) {
        if (target.bodyText.isNotBlank() && target.pagesCount == 0) {
            segments = segments.map {
                if (it.chapter.id == target.id) it.copy(isLoading = false, error = null) else it
            }
            return
        }
        segments = segments.map {
            if (it.chapter.id == target.id) it.copy(isLoading = true, error = null) else it
        }
        scope.launch {
            viewModel.fetchChapterPagesForReader(target.id, forceRefresh = forceRefresh)
                .onSuccess { loaded ->
                    segments = segments.map {
                        if (it.chapter.id == target.id) {
                            it.copy(pages = loaded, isLoading = false, error = null)
                        } else it
                    }
                    // Silently prefetch the next chapter metadata/pages in Room
                    val idx = orderedChapters.indexOfFirst { it.id == target.id }
                    if (idx in 0 until orderedChapters.lastIndex) {
                        viewModel.prefetchChapterPages(orderedChapters[idx + 1].id)
                    }
                }
                .onFailure { err ->
                    segments = segments.map {
                        if (it.chapter.id == target.id) {
                            it.copy(isLoading = false, error = err.message ?: strings.noPagesAvailable)
                        } else it
                    }
                }
        }
    }

    // Helper to append the next sequential chapter seamlessly for continuous vertical reading
    fun appendNextChapterIfAvailable() {
        val lastLoaded = segments.lastOrNull() ?: return
        if (lastLoaded.isLoading) return
        val lastIdx = orderedChapters.indexOfFirst { it.id == lastLoaded.chapter.id }
        if (lastIdx < 0 || lastIdx >= orderedChapters.lastIndex) return
        val next = orderedChapters[lastIdx + 1]
        if (segments.any { it.chapter.id == next.id }) return
        segments = segments + ReaderChapterSegment(chapter = next, isLoading = true)
        loadSegmentPages(next)
    }

    // Initialize anchor segment once chapter metadata arrives
    LaunchedEffect(anchorChapter?.id, chapterId) {
        val anchor = anchorChapter ?: return@LaunchedEffect
        if (segments.none { it.chapter.id == anchor.id }) {
            segments = listOf(ReaderChapterSegment(chapter = anchor, isLoading = true))
            loadSegmentPages(anchor)
        }
    }

    // Sync activeTotalPages from the currently active segment (used in vertical continuous mode)
    LaunchedEffect(activeChapterId, segments) {
        val seg = segments.firstOrNull { it.chapter.id == activeChapterId }
        if (seg != null && seg.pages.isNotEmpty()) {
            activeTotalPages = seg.pages.size
        }
    }

    // Debounced Continue Reading auto-save
    LaunchedEffect(activeChapterId, activePage, activeTotalPages) {
        val ch = activeChapter ?: return@LaunchedEffect
        if (activeTotalPages <= 0) return@LaunchedEffect
        val seg = segments.firstOrNull { it.chapter.id == ch.id }
        val hasContent = (seg?.pages?.isNotEmpty() == true) || ch.bodyText.isNotBlank()
        if (!hasContent) return@LaunchedEffect
        delay(280L)
        viewModel.saveProgress(
            mangaId = mangaId,
            chapterId = ch.id,
            chapterNumber = ch.chapterNumber,
            chapterTitle = ch.title,
            page = activePage.coerceIn(1, activeTotalPages),
            totalPages = activeTotalPages
        )
    }

    // Final flush on exit using the latest read state (never overwrites before pages load)
    DisposableEffect(mangaId) {
        onDispose {
            val ch = latestChapter ?: return@onDispose
            val seg = latestSegments.firstOrNull { it.chapter.id == ch.id }
            val hasLoadedContent = (seg?.pages?.isNotEmpty() == true) || ch.bodyText.isNotBlank()
            if (!hasLoadedContent) return@onDispose
            val total = (seg?.pages?.size?.takeIf { it > 0 } ?: latestTotal).coerceAtLeast(1)
            val page = latestPage.coerceIn(1, total)
            viewModel.saveProgress(
                mangaId = mangaId,
                chapterId = ch.id,
                chapterNumber = ch.chapterNumber,
                chapterTitle = ch.title,
                page = page,
                totalPages = total
            )
        }
    }

    BackHandler { onBack() }

    // Flatten segments into uniquely keyed items for the continuous vertical reader
    val feedItems by remember(segments, orderedChapters) {
        derivedStateOf {
            buildList {
                segments.forEachIndexed { segIdx, seg ->
                    val ch = seg.chapter
                    val isNovel = seg.pages.isEmpty() && ch.bodyText.isNotBlank()
                    when {
                        isNovel -> add(ReaderFeedItem.NovelTextItem("seg_${ch.id}_novel", ch.id, ch))
                        seg.pages.isNotEmpty() -> {
                            seg.pages.forEachIndexed { pIdx, page ->
                                add(
                                    ReaderFeedItem.PageItem(
                                        key = "seg_${ch.id}_p_${page.id}",
                                        chapterId = ch.id,
                                        chapter = ch,
                                        page = page,
                                        pageNumber = pIdx + 1,
                                        totalPages = seg.pages.size
                                    )
                                )
                            }
                        }
                        seg.isLoading -> add(ReaderFeedItem.LoadingItem("seg_${ch.id}_loading", ch.id, ch))
                        else -> add(
                            ReaderFeedItem.ErrorItem(
                                key = "seg_${ch.id}_err",
                                chapterId = ch.id,
                                chapter = ch,
                                message = seg.error ?: strings.noPagesAvailable
                            )
                        )
                    }

                    // Show lightweight transition divider between chapters or end-of-series marker
                    val ordIdx = orderedChapters.indexOfFirst { it.id == ch.id }
                    val hasNext = ordIdx in 0 until orderedChapters.lastIndex
                    if (seg.pages.isNotEmpty() || isNovel) {
                        if (hasNext) {
                            add(
                                ReaderFeedItem.ChapterDividerItem(
                                    key = "seg_${ch.id}_div",
                                    chapterId = ch.id,
                                    finishedChapter = ch,
                                    nextChapter = orderedChapters[ordIdx + 1]
                                )
                            )
                        } else if (segIdx == segments.lastIndex) {
                            add(
                                ReaderFeedItem.SeriesEndItem(
                                    key = "seg_${ch.id}_end",
                                    chapterId = ch.id,
                                    lastChapter = ch
                                )
                            )
                        }
                    }
                }
            }
        }
    }

    val verticalListState = rememberLazyListState()
    var jumpToPageRequest by remember { mutableStateOf<Pair<String, Int>?>(null) }

    // Scroll to exact saved page once for the anchor chapter in vertical mode
    LaunchedEffect(settings.mode, chapterId, feedItems.size, anchorScrollRestored) {
        if (settings.mode != ReaderMode.VERTICAL || anchorScrollRestored) return@LaunchedEffect
        val anchorSeg = segments.firstOrNull { it.chapter.id == chapterId } ?: return@LaunchedEffect
        if (anchorSeg.pages.isNotEmpty()) {
            val targetPage = initialPage.coerceIn(1, anchorSeg.pages.size)
            if (targetPage > 1) {
                val targetKey = "seg_${chapterId}_p_${anchorSeg.pages[targetPage - 1].id}"
                val idx = feedItems.indexOfFirst { it.key == targetKey }
                if (idx >= 0) verticalListState.scrollToItem(idx)
            }
            anchorScrollRestored = true
        }
    }

    // Handle slider jump requests inside vertical mode
    LaunchedEffect(jumpToPageRequest, settings.mode, feedItems) {
        val (targetChId, targetPage) = jumpToPageRequest ?: return@LaunchedEffect
        if (settings.mode == ReaderMode.VERTICAL) {
            val seg = segments.firstOrNull { it.chapter.id == targetChId }
            if (seg != null && seg.pages.isNotEmpty()) {
                val safeP = targetPage.coerceIn(1, seg.pages.size)
                val idx = feedItems.indexOfFirst { it.key == "seg_${targetChId}_p_${seg.pages[safeP - 1].id}" }
                if (idx >= 0) verticalListState.scrollToItem(idx)
            }
            jumpToPageRequest = null
        }
    }

    // Auto-hide controls immediately whenever user scrolls vertically
    LaunchedEffect(verticalListState.isScrollInProgress, settings.mode) {
        if (settings.mode == ReaderMode.VERTICAL && verticalListState.isScrollInProgress && showChrome) {
            showChrome = false
        }
    }

    // Track visible chapter/page, append next chapter near end, and prefetch upcoming images silently
    val visibleTracking by remember(feedItems) {
        derivedStateOf {
            val info = verticalListState.layoutInfo.visibleItemsInfo
            val first = info.firstOrNull()
            val last = info.lastOrNull()
            val currentItem = info.firstOrNull { feedItems.getOrNull(it.index) is ReaderFeedItem.PageItem }
                ?.let { feedItems.getOrNull(it.index) }
                ?: first?.let { feedItems.getOrNull(it.index) }
            Triple(currentItem, last?.index ?: 0, feedItems.size)
        }
    }

    LaunchedEffect(visibleTracking, settings.mode) {
        if (settings.mode != ReaderMode.VERTICAL) return@LaunchedEffect
        val (currentItem, lastVisibleIdx, total) = visibleTracking
        when (currentItem) {
            is ReaderFeedItem.PageItem -> {
                if (activeChapterId != currentItem.chapterId) {
                    activeChapterId = currentItem.chapterId
                    viewModel.markChapterRead(currentItem.chapterId)
                }
                activePage = currentItem.pageNumber
                activeTotalPages = currentItem.totalPages
            }
            is ReaderFeedItem.NovelTextItem -> {
                if (activeChapterId != currentItem.chapterId) {
                    activeChapterId = currentItem.chapterId
                    viewModel.markChapterRead(currentItem.chapterId)
                }
                activePage = 1
                activeTotalPages = 1
            }
            else -> Unit
        }
        // Silently append next chapter only when reaching the last 2 items (prevents eager multi-chapter fetches)
        if (total > 0 && lastVisibleIdx >= total - 2) {
            appendNextChapterIfAvailable()
        }
        // Strictly adjacent prefetch: next 2 pages ONLY, deduplicated so scrolling never re-enqueues
        val prefetchRange = (lastVisibleIdx + 1)..(lastVisibleIdx + 2)
        for (idx in prefetchRange) {
            val item = feedItems.getOrNull(idx)
            if (item is ReaderFeedItem.PageItem && prefetchedUrls.add(item.page.imageUrl)) {
                context.imageLoader.enqueue(
                    ImageRequest.Builder(context)
                        .data(item.page.imageUrl)
                        .memoryCachePolicy(CachePolicy.ENABLED)
                        .diskCachePolicy(CachePolicy.ENABLED)
                        .build()
                )
            }
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black)
    ) {
        val anchorSegment = segments.firstOrNull { it.chapter.id == chapterId }

        if (anchorChapter == null && rawChapters.isEmpty()) {
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                CircularProgressIndicator(color = ElectricViolet, strokeWidth = 2.dp)
            }
        } else {
            when (settings.mode) {
                ReaderMode.VERTICAL -> {
                    LazyColumn(
                        state = verticalListState,
                        modifier = Modifier
                            .fillMaxSize()
                            .testTag("reader_vertical_list")
                    ) {
                        items(feedItems, key = { it.key }) { item ->
                            when (item) {
                                is ReaderFeedItem.PageItem -> {
                                    ZoomableMangaPage(
                                        page = item.page,
                                        pageNumber = item.pageNumber,
                                        onCenterTap = { showChrome = !showChrome },
                                        modifier = Modifier.fillMaxWidth()
                                    )
                                }
                                is ReaderFeedItem.NovelTextItem -> {
                                    Column(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .background(ObsidianBlack)
                                            .pointerInput(item.key) {
                                                detectTapGestures { offset ->
                                                    val inCenter = offset.y in (size.height * 0.25f)..(size.height * 0.75f)
                                                    if (inCenter) showChrome = !showChrome
                                                }
                                            }
                                            .padding(horizontal = 22.dp, vertical = 72.dp),
                                        verticalArrangement = Arrangement.spacedBy(14.dp)
                                    ) {
                                        Text(
                                            text = "${strings.chapters} ${ChapterOrdering.formatNumber(item.chapter.chapterNumber)}${if (item.chapter.title.isNotBlank()) " · ${item.chapter.title}" else ""}",
                                            style = MaterialTheme.typography.headlineSmall,
                                            color = AuroraCyan
                                        )
                                        Text(
                                            text = item.chapter.bodyText,
                                            style = MaterialTheme.typography.bodyLarge,
                                            color = MaterialTheme.colorScheme.onBackground
                                        )
                                    }
                                }
                                is ReaderFeedItem.LoadingItem -> {
                                    // Minimal, non-intrusive inline shimmer block
                                    Box(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .height(if (item.chapterId == chapterId) 420.dp else 120.dp)
                                            .background(ObsidianBlack),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        if (item.chapterId == chapterId) {
                                            CircularProgressIndicator(
                                                color = ElectricViolet,
                                                strokeWidth = 2.dp,
                                                modifier = Modifier.size(28.dp)
                                            )
                                        } else {
                                            Text(
                                                text = "${strings.nextChapterBanner}: ${ChapterOrdering.formatNumber(item.chapter.chapterNumber)}",
                                                style = MaterialTheme.typography.labelMedium,
                                                color = AuroraCyan.copy(alpha = 0.75f)
                                            )
                                        }
                                    }
                                }
                                is ReaderFeedItem.ErrorItem -> {
                                    val uriHandler = LocalUriHandler.current
                                    ReaderDiagnosticErrorCard(
                                        title = strings.diagnosticErrorTitle,
                                        message = item.message,
                                        chapterLabel = "${strings.chapters} ${ChapterOrdering.formatNumber(item.chapter.chapterNumber)}",
                                        retryLabel = strings.retry,
                                        externalUrl = item.chapter.externalUrl,
                                        externalLabel = strings.openExternalChapter,
                                        onRetry = { loadSegmentPages(item.chapter, forceRefresh = true) },
                                        onOpenExternal = { url ->
                                            runCatching { uriHandler.openUri(url) }
                                        }
                                    )
                                }
                                is ReaderFeedItem.ChapterDividerItem -> {
                                    ChapterTransitionDivider(
                                        finishedNumber = ChapterOrdering.formatNumber(item.finishedChapter.chapterNumber),
                                        nextNumber = ChapterOrdering.formatNumber(item.nextChapter.chapterNumber),
                                        endLabel = strings.endOfChapterLabel,
                                        nextLabel = strings.nextChapterBanner
                                    )
                                }
                                is ReaderFeedItem.SeriesEndItem -> {
                                    Column(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .background(ObsidianBlack)
                                            .padding(vertical = 44.dp, horizontal = 24.dp),
                                        horizontalAlignment = Alignment.CenterHorizontally,
                                        verticalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        HorizontalDivider(color = HairlineSlate)
                                        Spacer(modifier = Modifier.height(8.dp))
                                        Text(
                                            text = strings.endOfSeriesLabel,
                                            style = MaterialTheme.typography.titleMedium,
                                            color = AuroraCyan
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                ReaderMode.RTL_PAGED, ReaderMode.LTR_PAGED -> {
                    val pagedPages = anchorSegment?.pages.orEmpty()
                    val isAnchorLoading = anchorSegment?.isLoading ?: true
                    val anchorErr = anchorSegment?.error

                    when {
                        pagedPages.isEmpty() && anchorChapter?.bodyText?.isNotBlank() == true -> {
                            LazyColumn(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .background(ObsidianBlack)
                                    .pointerInput(chapterId) {
                                        detectTapGestures { offset ->
                                            if (offset.y in (size.height * 0.25f)..(size.height * 0.75f)) {
                                                showChrome = !showChrome
                                            }
                                        }
                                    }
                                    .padding(horizontal = 22.dp, vertical = 84.dp),
                                verticalArrangement = Arrangement.spacedBy(14.dp)
                            ) {
                                item {
                                    Text(
                                        text = anchorChapter.title,
                                        style = MaterialTheme.typography.headlineMedium,
                                        color = AuroraCyan
                                    )
                                }
                                item {
                                    Text(
                                        text = anchorChapter.bodyText,
                                        style = MaterialTheme.typography.bodyLarge,
                                        color = MaterialTheme.colorScheme.onBackground
                                    )
                                }
                            }
                        }
                        pagedPages.isEmpty() && isAnchorLoading -> {
                            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                                CircularProgressIndicator(color = ElectricViolet, strokeWidth = 2.dp)
                            }
                        }
                        pagedPages.isEmpty() -> {
                            val uriHandler = LocalUriHandler.current
                            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                                ReaderDiagnosticErrorCard(
                                    title = strings.diagnosticErrorTitle,
                                    message = anchorErr ?: strings.noPagesAvailable,
                                    chapterLabel = anchorChapter?.let { "${strings.chapters} ${ChapterOrdering.formatNumber(it.chapterNumber)}" }.orEmpty(),
                                    retryLabel = strings.retry,
                                    externalUrl = anchorChapter?.externalUrl.orEmpty(),
                                    externalLabel = strings.openExternalChapter,
                                    onRetry = { anchorChapter?.let { loadSegmentPages(it, forceRefresh = true) } },
                                    onOpenExternal = { url ->
                                        runCatching { uriHandler.openUri(url) }
                                    }
                                )
                            }
                        }
                        else -> {
                            key(chapterId, settings.mode) {
                                val direction = if (settings.mode == ReaderMode.RTL_PAGED) LayoutDirection.Rtl else LayoutDirection.Ltr
                                val pagerState = rememberPagerState(
                                    initialPage = (initialPage - 1).coerceIn(0, pagedPages.lastIndex),
                                    pageCount = { pagedPages.size }
                                )
                                LaunchedEffect(pagerState.currentPage, pagedPages.size) {
                                    activeChapterId = chapterId
                                    activePage = pagerState.currentPage + 1
                                    activeTotalPages = pagedPages.size
                                    viewModel.markChapterRead(chapterId)
                                    // Strictly adjacent page prefetch (+/- 1 page only), deduplicated
                                    for (offset in listOf(1, -1)) {
                                        val adj = pagedPages.getOrNull(pagerState.currentPage + offset)
                                        if (adj != null && prefetchedUrls.add(adj.imageUrl)) {
                                            context.imageLoader.enqueue(
                                                ImageRequest.Builder(context)
                                                    .data(adj.imageUrl)
                                                    .memoryCachePolicy(CachePolicy.ENABLED)
                                                    .diskCachePolicy(CachePolicy.ENABLED)
                                                    .build()
                                            )
                                        }
                                    }
                                    // Prefetch next chapter metadata only on the very last page
                                    if (pagerState.currentPage == pagedPages.lastIndex && nextChapter != null) {
                                        viewModel.prefetchChapterPages(nextChapter.id)
                                    }
                                }
                                LaunchedEffect(jumpToPageRequest) {
                                    val (reqChId, reqPage) = jumpToPageRequest ?: return@LaunchedEffect
                                    if (reqChId == chapterId) {
                                        pagerState.scrollToPage((reqPage - 1).coerceIn(0, pagedPages.lastIndex))
                                    }
                                    jumpToPageRequest = null
                                }
                                LaunchedEffect(pagerState.isScrollInProgress) {
                                    if (pagerState.isScrollInProgress && showChrome) showChrome = false
                                }

                                Box(modifier = Modifier.fillMaxSize()) {
                                    CompositionLocalProvider(LocalLayoutDirection provides direction) {
                                        HorizontalPager(
                                            state = pagerState,
                                            modifier = Modifier.fillMaxSize()
                                        ) { index ->
                                            ZoomableMangaPage(
                                                page = pagedPages[index],
                                                pageNumber = index + 1,
                                                onCenterTap = { showChrome = !showChrome },
                                                modifier = Modifier.fillMaxSize()
                                            )
                                        }
                                    }
                                    // Subtle end-of-chapter quick jump pill on the last page
                                    if (pagerState.currentPage == pagedPages.lastIndex && !showChrome) {
                                        Surface(
                                            onClick = { nextChapter?.let { onSwitchChapter(it.id, 1) } },
                                            enabled = nextChapter != null,
                                            shape = RoundedCornerShape(24.dp),
                                            color = if (nextChapter != null) ElectricViolet else ElevatedObsidian.copy(alpha = 0.88f),
                                            modifier = Modifier
                                                .align(Alignment.BottomCenter)
                                                .navigationBarsPadding()
                                                .padding(bottom = 20.dp)
                                                .testTag("reader_paged_next_pill")
                                        ) {
                                            Text(
                                                text = if (nextChapter != null) {
                                                    "${strings.nextChapterBanner}: ${ChapterOrdering.formatNumber(nextChapter.chapterNumber)}"
                                                } else strings.endOfSeriesLabel,
                                                color = Color.White,
                                                style = MaterialTheme.typography.labelLarge,
                                                modifier = Modifier.padding(horizontal = 20.dp, vertical = 12.dp)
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

        // Top HUD (clean, uncrowded)
        AnimatedVisibility(
            visible = showChrome,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier.align(Alignment.TopCenter)
        ) {
            Surface(
                color = ObsidianBlack.copy(alpha = 0.90f),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .statusBarsPadding()
                        .padding(horizontal = 6.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    IconButton(onClick = onBack, modifier = Modifier.testTag("reader_back_button")) {
                        Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = stringResource(R.string.cd_back), tint = Color.White)
                    }
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .padding(horizontal = 8.dp)
                    ) {
                        Text(
                            text = manga?.title.orEmpty(),
                            style = MaterialTheme.typography.titleMedium,
                            color = Color.White,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        if (activeChapter != null) {
                            Text(
                                text = "${strings.chapters} ${ChapterOrdering.formatNumber(activeChapter.chapterNumber)} · $activePage/$activeTotalPages",
                                style = MaterialTheme.typography.labelSmall,
                                color = AuroraCyan,
                                maxLines = 1
                            )
                        }
                    }
                    IconButton(onClick = { showChapterSheet = true }, modifier = Modifier.testTag("reader_chapters_button")) {
                        Icon(Icons.AutoMirrored.Rounded.FormatListBulleted, contentDescription = stringResource(R.string.cd_chapters), tint = Color.White)
                    }
                    IconButton(onClick = { showReportDialog = true }, modifier = Modifier.testTag("reader_report_button")) {
                        Icon(Icons.Rounded.Flag, contentDescription = stringResource(R.string.cd_report), tint = StatusAmber)
                    }
                }
            }
        }

        // Bottom Controls HUD
        AnimatedVisibility(
            visible = showChrome,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier.align(Alignment.BottomCenter)
        ) {
            Surface(
                color = ObsidianBlack.copy(alpha = 0.92f),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .navigationBarsPadding()
                        .padding(horizontal = 16.dp, vertical = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    if (activeTotalPages > 1) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Text(
                                text = "$activePage / $activeTotalPages",
                                style = MaterialTheme.typography.labelMedium,
                                color = AuroraCyan
                            )
                            Slider(
                                value = activePage.coerceIn(1, activeTotalPages).toFloat(),
                                onValueChange = { next ->
                                    val target = next.toInt().coerceIn(1, activeTotalPages)
                                    activePage = target
                                    jumpToPageRequest = activeChapterId to target
                                },
                                valueRange = 1f..activeTotalPages.coerceAtLeast(1).toFloat(),
                                colors = SliderDefaults.colors(
                                    thumbColor = ElectricViolet,
                                    activeTrackColor = ElectricViolet
                                ),
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("reader_page_slider")
                            )
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        listOf(
                            ReaderMode.VERTICAL to strings.readerVertical,
                            ReaderMode.RTL_PAGED to strings.readerRtl,
                            ReaderMode.LTR_PAGED to strings.readerLtr
                        ).forEach { (mode, label) ->
                            FilterChip(
                                selected = settings.mode == mode,
                                onClick = { viewModel.setReaderMode(mode) },
                                label = { Text(label, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                                modifier = Modifier
                                    .weight(1f)
                                    .heightIn(min = 48.dp)
                                    .testTag("reader_mode_${mode.key}")
                            )
                        }
                    }

                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            Icons.Rounded.Brightness6,
                            contentDescription = stringResource(R.string.cd_brightness),
                            tint = StatusAmber,
                            modifier = Modifier.size(18.dp)
                        )
                        Slider(
                            value = brightnessOverride,
                            onValueChange = {
                                applyCustomBrightness = true
                                brightnessOverride = it
                                viewModel.setBrightness(it)
                            },
                            valueRange = 0.08f..1f,
                            modifier = Modifier.weight(1f)
                        )
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Surface(
                            onClick = { prevChapter?.let { onSwitchChapter(it.id, 1) } },
                            enabled = prevChapter != null,
                            shape = RoundedCornerShape(10.dp),
                            color = ElevatedObsidian,
                            border = BorderStroke(1.dp, HairlineSlate),
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = 48.dp)
                                .testTag("reader_prev_chapter")
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.Center
                            ) {
                                Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(modifier = Modifier.size(4.dp))
                                Text(strings.prevChapter, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                        }
                        Surface(
                            onClick = { nextChapter?.let { onSwitchChapter(it.id, 1) } },
                            enabled = nextChapter != null,
                            shape = RoundedCornerShape(10.dp),
                            color = if (nextChapter != null) ElectricViolet else ElevatedObsidian,
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = 48.dp)
                                .testTag("reader_next_chapter")
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.Center
                            ) {
                                Text(strings.nextChapter, color = Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Spacer(modifier = Modifier.size(4.dp))
                                Icon(Icons.AutoMirrored.Rounded.ArrowForward, contentDescription = null, tint = Color.White, modifier = Modifier.size(18.dp))
                            }
                        }
                    }
                }
            }
        }
    }

    if (showChapterSheet) {
        val sheetChapters = remember(rawChapters, chapterSortAsc, anchorLang) {
            ChapterOrdering.normalizeAndSort(
                chapters = rawChapters,
                preferredLanguage = anchorLang,
                ascending = chapterSortAsc
            )
        }
        ModalBottomSheet(
            onDismissRequest = { showChapterSheet = false },
            containerColor = ElevatedObsidian
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "${strings.chapters} (${sheetChapters.size})",
                        style = MaterialTheme.typography.titleLarge
                    )
                    Surface(
                        onClick = { viewModel.setChapterSortAscending(!chapterSortAsc) },
                        shape = RoundedCornerShape(10.dp),
                        color = ObsidianBlack,
                        border = BorderStroke(1.dp, HairlineSlate),
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .testTag("reader_sheet_sort_toggle")
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Icon(Icons.Rounded.SwapVert, contentDescription = null, tint = AuroraCyan, modifier = Modifier.size(18.dp))
                            Text(
                                text = if (chapterSortAsc) strings.sortOldestFirst else strings.sortNewestFirst,
                                style = MaterialTheme.typography.labelMedium,
                                color = AuroraCyan
                            )
                        }
                    }
                }
                LazyColumn(
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(360.dp)
                ) {
                    items(sheetChapters, key = { it.id }) { ch ->
                        val isCurrent = ch.id == activeChapterId
                        val isRead = ch.id in readChapterIds
                        Surface(
                            onClick = {
                                showChapterSheet = false
                                onSwitchChapter(ch.id, 1)
                            },
                            shape = RoundedCornerShape(12.dp),
                            color = when {
                                isCurrent -> ElectricViolet.copy(alpha = 0.25f)
                                isRead -> ObsidianBlack.copy(alpha = 0.65f)
                                else -> ObsidianBlack
                            },
                            border = BorderStroke(1.dp, if (isCurrent) ElectricViolet else HairlineSlate),
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 48.dp)
                                .testTag("reader_sheet_ch_${ch.id}")
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 14.dp, vertical = 12.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Row(
                                    modifier = Modifier.weight(1f),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    if (isRead) {
                                        Icon(
                                            Icons.Rounded.CheckCircle,
                                            contentDescription = strings.chapterReadBadge,
                                            tint = StatusEmerald,
                                            modifier = Modifier.size(16.dp)
                                        )
                                    }
                                    Text(
                                        text = "${strings.chapters} ${ChapterOrdering.formatNumber(ch.chapterNumber)}${if (ch.title.isNotBlank()) " · ${ch.title}" else ""}",
                                        color = if (isRead && !isCurrent) Color.White.copy(alpha = 0.72f) else Color.White,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                                Text(
                                    text = "${ch.pagesCount}p",
                                    color = AuroraCyan,
                                    style = MaterialTheme.typography.labelSmall
                                )
                            }
                        }
                    }
                }
                Spacer(modifier = Modifier.height(12.dp))
            }
        }
    }

    if (showReportDialog) {
        ReportIssueDialog(
            onDismiss = { showReportDialog = false },
            onSubmit = { type, details ->
                viewModel.submitReport(
                    mangaId = mangaId,
                    mangaTitle = manga?.title.orEmpty(),
                    chapterId = activeChapterId,
                    chapterNumber = activeChapter?.chapterNumber,
                    reportType = type,
                    description = details,
                    successMsg = strings.reportSubmitted
                )
                showReportDialog = false
            }
        )
    }
}

@Composable
private fun ChapterTransitionDivider(
    finishedNumber: String,
    nextNumber: String,
    endLabel: String,
    nextLabel: String
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(ObsidianBlack)
            .padding(horizontal = 20.dp, vertical = 28.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        HorizontalDivider(color = ElectricViolet.copy(alpha = 0.45f))
        Surface(
            shape = RoundedCornerShape(20.dp),
            color = ElevatedObsidian,
            border = BorderStroke(1.dp, ElectricViolet.copy(alpha = 0.55f))
        ) {
            Text(
                text = "$endLabel $finishedNumber · $nextLabel: $nextNumber",
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.SemiBold,
                color = AuroraCyan,
                modifier = Modifier.padding(horizontal = 18.dp, vertical = 10.dp)
            )
        }
        HorizontalDivider(color = HairlineSlate)
    }
}

@Composable
private fun ReaderDiagnosticErrorCard(
    title: String,
    message: String,
    chapterLabel: String,
    retryLabel: String,
    externalUrl: String,
    externalLabel: String,
    onRetry: () -> Unit,
    onOpenExternal: (String) -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(ObsidianBlack)
            .padding(horizontal = 20.dp, vertical = 36.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Surface(
            shape = RoundedCornerShape(18.dp),
            color = ElevatedObsidian,
            border = BorderStroke(1.dp, StatusAmber.copy(alpha = 0.45f)),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(
                modifier = Modifier.padding(20.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Icon(
                    imageVector = Icons.Rounded.ErrorOutline,
                    contentDescription = title,
                    tint = StatusAmber,
                    modifier = Modifier.size(34.dp)
                )
                if (chapterLabel.isNotBlank()) {
                    Text(
                        text = chapterLabel,
                        style = MaterialTheme.typography.labelLarge,
                        color = AuroraCyan,
                        fontWeight = FontWeight.SemiBold
                    )
                }
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleMedium,
                    color = Color.White,
                    fontWeight = FontWeight.Bold,
                    textAlign = TextAlign.Center
                )
                Text(
                    text = message,
                    color = StatusAmber,
                    style = MaterialTheme.typography.bodyMedium,
                    textAlign = TextAlign.Center
                )
                Spacer(modifier = Modifier.height(4.dp))
                Row(
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Button(
                        onClick = onRetry,
                        colors = ButtonDefaults.buttonColors(containerColor = ElectricViolet),
                        modifier = Modifier.testTag("reader_retry_pages_btn")
                    ) {
                        Icon(Icons.Rounded.Refresh, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(retryLabel)
                    }
                    if (externalUrl.startsWith("https://")) {
                        OutlinedButton(
                            onClick = { onOpenExternal(externalUrl) },
                            border = BorderStroke(1.dp, AuroraCyan.copy(alpha = 0.6f)),
                            modifier = Modifier.testTag("reader_open_external_btn")
                        ) {
                            Icon(Icons.AutoMirrored.Rounded.OpenInNew, contentDescription = null, tint = AuroraCyan, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(externalLabel, color = AuroraCyan)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ZoomableMangaPage(
    page: ChapterPageEntity,
    pageNumber: Int,
    onCenterTap: () -> Unit,
    modifier: Modifier = Modifier
) {
    var scale by remember(page.id) { mutableFloatStateOf(1f) }
    var offset by remember(page.id) { mutableStateOf(Offset.Zero) }
    var retryToken by remember(page.id) { mutableIntStateOf(0) }

    Box(
        modifier = modifier
            .pointerInput(page.id) {
                detectTapGestures(
                    onTap = { tapOffset ->
                        // Only center vertical band toggles reader controls
                        val h = size.height.coerceAtLeast(1)
                        val relY = tapOffset.y / h.toFloat()
                        if (relY in 0.25f..0.75f) {
                            onCenterTap()
                        }
                    },
                    onDoubleTap = {
                        if (scale > 1.2f) {
                            scale = 1f
                            offset = Offset.Zero
                        } else {
                            scale = 2.2f
                        }
                    }
                )
            }
            .pointerInput(page.id) {
                detectTransformGestures { _, pan, zoom, _ ->
                    val next = (scale * zoom).coerceIn(1f, 4f)
                    scale = next
                    offset = if (next > 1f) {
                        Offset(
                            (offset.x + pan.x).coerceIn(-600f, 600f),
                            (offset.y + pan.y).coerceIn(-800f, 800f)
                        )
                    } else Offset.Zero
                }
            }
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
                translationX = offset.x
                translationY = offset.y
            },
        contentAlignment = Alignment.Center
    ) {
        SubcomposeAsyncImage(
            model = "${page.imageUrl}${if (retryToken > 0) "?r=$retryToken" else ""}",
            contentDescription = "${stringResource(R.string.cd_manga_page)} $pageNumber",
            contentScale = ContentScale.FillWidth,
            loading = {
                // Subtle dark placeholder instead of loud spinner wall mid-scroll
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(380.dp)
                        .background(ElevatedObsidian.copy(alpha = 0.45f))
                )
            },
            error = { errorState ->
                val rawErr = errorState.result.throwable.message.orEmpty()
                val label = when {
                    rawErr.contains("404") || rawErr.contains("410") -> "#$pageNumber · 404 (غير متوفرة)"
                    rawErr.contains("429") -> "#$pageNumber · 429 (ضغط مؤقت)"
                    rawErr.contains("403") -> "#$pageNumber · 403 (مرفوض)"
                    else -> "#$pageNumber"
                }
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(220.dp)
                        .background(ElevatedObsidian)
                        .clickable { retryToken++ },
                    contentAlignment = Alignment.Center
                ) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Icon(Icons.Rounded.Refresh, contentDescription = null, tint = StatusAmber)
                        Text(label, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            },
            modifier = Modifier.fillMaxWidth()
        )
    }
}

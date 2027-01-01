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
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.interaction.DragInteraction
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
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
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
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
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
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
    val downloadedChapterIds by viewModel.downloadedChapterIds.collectAsStateWithLifecycle()
    val chapterSortAsc by viewModel.chapterSortAscending.collectAsStateWithLifecycle()

    // Lock reading order to the anchor chapter's language to prevent AR/EN jumps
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

    var segments by remember(chapterId) { mutableStateOf<List<ReaderChapterSegment>>(emptyList()) }
    var activeChapterId by remember(chapterId) { mutableStateOf(chapterId) }
    var activePage by remember(chapterId, initialPage) { mutableIntStateOf(initialPage.coerceAtLeast(1)) }
    var activeTotalPages by remember(chapterId) { mutableIntStateOf(1) }
    var anchorScrollRestored by remember(chapterId) { mutableStateOf(false) }
    val prefetchedUrls = remember(mangaId) { java.util.Collections.synchronizedSet(mutableSetOf<String>()) }

    // Track per-page image loading completion for accurate % loading ring
    val resolvedPageIds = remember(chapterId) { mutableStateMapOf<String, Boolean>() }
    var metadataLoadPercent by remember(chapterId) { mutableIntStateOf(14) }

    // Overlay controls & modal sheets (hidden by default for immersive reading)
    var showChrome by remember { mutableStateOf(false) }
    var showChapterSheet by remember { mutableStateOf(false) }
    var showSettingsSheet by remember { mutableStateOf(false) }
    var showQualitySheet by remember { mutableStateOf(false) }
    var showReportDialog by remember { mutableStateOf(false) }
    var isAutoScrolling by remember(chapterId) { mutableStateOf(false) }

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

    // Smooth metadata fetch percentage pulse while awaiting page list
    val anchorSegment = segments.firstOrNull { it.chapter.id == chapterId }
    val isAnchorMetadataLoading = anchorSegment == null || (anchorSegment.isLoading && anchorSegment.pages.isEmpty())
    LaunchedEffect(chapterId, isAnchorMetadataLoading) {
        if (!isAnchorMetadataLoading) return@LaunchedEffect
        metadataLoadPercent = 14
        while (isActive && metadataLoadPercent < 42) {
            delay(180L)
            metadataLoadPercent = (metadataLoadPercent + 4).coerceAtMost(42)
        }
    }

    // Safety timeout so center % loader never stalls permanently if image callbacks are skipped
    var loaderTimedOut by remember(chapterId) { mutableStateOf(false) }
    LaunchedEffect(chapterId, isAnchorMetadataLoading) {
        if (isAnchorMetadataLoading) {
            loaderTimedOut = false
            return@LaunchedEffect
        }
        delay(2200L)
        loaderTimedOut = true
    }

    // Compute exact percentage for the center loader until the first page renders
    val anchorPages = anchorSegment?.pages.orEmpty()
    val anchorResolvedCount = anchorPages.count { resolvedPageIds[it.id] == true }
    val isAnchorNovel = anchorChapter?.bodyText?.isNotBlank() == true && anchorPages.isEmpty()
    val showCenterPercentLoader = !isAnchorNovel && !loaderTimedOut && anchorSegment?.error == null && (
        isAnchorMetadataLoading || (anchorPages.isNotEmpty() && anchorResolvedCount == 0)
        )
    val loaderPercent = remember(isAnchorMetadataLoading, metadataLoadPercent, anchorPages.size, anchorResolvedCount) {
        if (isAnchorMetadataLoading) {
            metadataLoadPercent
        } else {
            val imgRatio = anchorResolvedCount.toFloat() / anchorPages.size.coerceAtLeast(1).toFloat()
            (44 + (imgRatio * 56f).toInt()).coerceIn(44, 100)
        }
    }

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
                    // Pre-warm the first 3 pages immediately for smooth start & advancing %
                    loaded.take(3).forEach { page ->
                        if (prefetchedUrls.add(page.imageUrl)) {
                            context.imageLoader.enqueue(
                                ImageRequest.Builder(context)
                                    .data(page.imageUrl)
                                    .memoryCachePolicy(CachePolicy.ENABLED)
                                    .diskCachePolicy(CachePolicy.ENABLED)
                                    .allowRgb565(!settings.originalImageQuality)
                                    .build()
                            )
                        }
                    }
                    // Silently prefetch next chapter metadata/pages into Room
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

    LaunchedEffect(anchorChapter?.id, chapterId) {
        val anchor = anchorChapter ?: return@LaunchedEffect
        if (segments.none { it.chapter.id == anchor.id }) {
            segments = listOf(ReaderChapterSegment(chapter = anchor, isLoading = true))
            loadSegmentPages(anchor)
        }
    }

    LaunchedEffect(activeChapterId, segments) {
        val seg = segments.firstOrNull { it.chapter.id == activeChapterId }
        if (seg != null && seg.pages.isNotEmpty()) {
            val safeTotal = seg.pages.size.coerceAtLeast(1)
            activeTotalPages = safeTotal
            if (activePage > safeTotal) activePage = safeTotal
            if (activePage < 1) activePage = 1
        }
    }

    // Helper: immediately mark chapter finished & save progress (Room + Supabase)
    fun saveChapterCompletionNow(finished: ChapterEntity, totalPagesHint: Int) {
        val total = totalPagesHint.coerceAtLeast(1)
        viewModel.markChapterRead(finished.id)
        viewModel.saveProgress(
            mangaId = mangaId,
            chapterId = finished.id,
            chapterNumber = finished.chapterNumber,
            chapterTitle = finished.title,
            page = total,
            totalPages = total
        )
    }

    // Debounced Continue Reading auto-save
    LaunchedEffect(activeChapterId, activePage, activeTotalPages) {
        val ch = activeChapter ?: return@LaunchedEffect
        val safeTotal = activeTotalPages.coerceAtLeast(1)
        val seg = segments.firstOrNull { it.chapter.id == ch.id }
        val hasContent = (seg?.pages?.isNotEmpty() == true) || ch.bodyText.isNotBlank()
        if (!hasContent) return@LaunchedEffect
        delay(280L)
        viewModel.saveProgress(
            mangaId = mangaId,
            chapterId = ch.id,
            chapterNumber = ch.chapterNumber,
            chapterTitle = ch.title,
            page = activePage.coerceIn(1, safeTotal),
            totalPages = safeTotal
        )
    }

    // Final progress flush on exit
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

    BackHandler {
        when {
            showSettingsSheet -> showSettingsSheet = false
            showQualitySheet -> showQualitySheet = false
            showChapterSheet -> showChapterSheet = false
            showChrome -> showChrome = false
            else -> onBack()
        }
    }

    // Flatten segments into uniquely keyed items for flush continuous vertical Webtoon scrolling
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

    // Smooth auto-scroll engine for vertical Webtoon mode
    LaunchedEffect(isAutoScrolling, settings.mode, settings.autoScrollSpeed) {
        if (!isAutoScrolling || settings.mode != ReaderMode.VERTICAL) return@LaunchedEffect
        while (isActive && isAutoScrolling) {
            var lastTime = 0L
            withFrameNanos { frameTime ->
                lastTime = frameTime
            }
            while (isActive && isAutoScrolling) {
                val scrolled = withFrameNanos { frameTime ->
                    val dt = ((frameTime - lastTime) / 1_000_000f).coerceIn(0f, 48f)
                    lastTime = frameTime
                    // ~2.2x speed ≈ ~220 px/sec on typical displays
                    dt * 0.1f * settings.autoScrollSpeed
                }
                val consumed = verticalListState.scrollBy(scrolled)
                if (consumed == 0f && !verticalListState.canScrollForward) {
                    isAutoScrolling = false
                    break
                }
            }
        }
    }

    // Restore exact saved page once in vertical mode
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

    // Pause auto-scroll immediately whenever the user starts dragging manually
    LaunchedEffect(verticalListState.interactionSource) {
        verticalListState.interactionSource.interactions.collect { interaction ->
            if (interaction is DragInteraction.Start && isAutoScrolling) {
                isAutoScrolling = false
            }
        }
    }

    // Auto-hide overlay controls when user drags/scrolls vertically
    LaunchedEffect(verticalListState.isScrollInProgress, settings.mode) {
        if (settings.mode == ReaderMode.VERTICAL && verticalListState.isScrollInProgress && showChrome) {
            showChrome = false
        }
    }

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
                val safeTotal = currentItem.totalPages.coerceAtLeast(1)
                val safePage = currentItem.pageNumber.coerceIn(1, safeTotal)
                if (activeChapterId != currentItem.chapterId) {
                    activeChapterId = currentItem.chapterId
                    viewModel.markChapterRead(currentItem.chapterId)
                }
                // Update total BEFORE page so pill never momentarily displays e.g. 18 / 1
                activeTotalPages = safeTotal
                activePage = safePage
            }
            is ReaderFeedItem.NovelTextItem -> {
                if (activeChapterId != currentItem.chapterId) {
                    activeChapterId = currentItem.chapterId
                    viewModel.markChapterRead(currentItem.chapterId)
                }
                activeTotalPages = 1
                activePage = 1
            }
            else -> Unit
        }
        // Append next chapter smoothly near the bottom
        if (total > 0 && lastVisibleIdx >= total - 2) {
            appendNextChapterIfAvailable()
        }
        // Prefetch the next 3 upcoming pages so scrolling never stalls
        val prefetchRange = (lastVisibleIdx + 1)..(lastVisibleIdx + 3)
        for (idx in prefetchRange) {
            val item = feedItems.getOrNull(idx)
            if (item is ReaderFeedItem.PageItem && prefetchedUrls.add(item.page.imageUrl)) {
                context.imageLoader.enqueue(
                    ImageRequest.Builder(context)
                        .data(item.page.imageUrl)
                        .memoryCachePolicy(CachePolicy.ENABLED)
                        .diskCachePolicy(CachePolicy.ENABLED)
                        .allowRgb565(!settings.originalImageQuality)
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
        if (anchorChapter == null && rawChapters.isEmpty()) {
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                ReaderPercentageLoader(
                    progressPercent = metadataLoadPercent,
                    label = strings.loadingPages
                )
            }
        } else {
            when (settings.mode) {
                ReaderMode.VERTICAL -> {
                    LazyColumn(
                        state = verticalListState,
                        contentPadding = PaddingValues(0.dp),
                        verticalArrangement = Arrangement.spacedBy(0.dp),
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
                                        originalQuality = settings.originalImageQuality,
                                        onCenterTap = {
                                            isAutoScrolling = false
                                            showChrome = !showChrome
                                        },
                                        onImageSettled = { pageId ->
                                            resolvedPageIds[pageId] = true
                                        },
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
                                                    if (offset.y in (size.height * 0.25f)..(size.height * 0.75f)) {
                                                        isAutoScrolling = false
                                                        showChrome = !showChrome
                                                    }
                                                }
                                            }
                                            .padding(horizontal = 22.dp, vertical = 72.dp),
                                        verticalArrangement = Arrangement.spacedBy(14.dp)
                                    ) {
                                        Text(
                                            text = "${strings.chapterDropdownLabel} ${ChapterOrdering.formatNumber(item.chapter.chapterNumber)}${if (item.chapter.title.isNotBlank()) " · ${item.chapter.title}" else ""}",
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
                                    Box(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .height(if (item.chapterId == chapterId) 420.dp else 110.dp)
                                            .background(Color.Black),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        if (item.chapterId != chapterId) {
                                            Text(
                                                text = "${strings.nextChapterBanner}: ${ChapterOrdering.formatNumber(item.chapter.chapterNumber)}",
                                                style = MaterialTheme.typography.labelMedium,
                                                color = AuroraCyan.copy(alpha = 0.78f)
                                            )
                                        }
                                    }
                                }
                                is ReaderFeedItem.ErrorItem -> {
                                    val uriHandler = LocalUriHandler.current
                                    ReaderDiagnosticErrorCard(
                                        title = strings.diagnosticErrorTitle,
                                        message = item.message,
                                        chapterLabel = "${strings.chapterDropdownLabel} ${ChapterOrdering.formatNumber(item.chapter.chapterNumber)}",
                                        retryLabel = strings.retry,
                                        externalUrl = item.chapter.externalUrl,
                                        externalLabel = strings.openExternalChapter,
                                        onRetry = { loadSegmentPages(item.chapter, forceRefresh = true) },
                                        onOpenExternal = { url -> runCatching { uriHandler.openUri(url) } }
                                    )
                                }
                                is ReaderFeedItem.ChapterDividerItem -> {
                                    val finishedSeg = segments.firstOrNull { it.chapter.id == item.finishedChapter.id }
                                    EndOfChapterCard(
                                        finishedNumber = ChapterOrdering.formatNumber(item.finishedChapter.chapterNumber),
                                        nextNumber = ChapterOrdering.formatNumber(item.nextChapter.chapterNumber),
                                        nextTitle = item.nextChapter.title,
                                        endLabel = strings.endOfChapterLabel,
                                        nextLabel = strings.nextChapterBanner,
                                        onNextChapter = {
                                            saveChapterCompletionNow(
                                                item.finishedChapter,
                                                finishedSeg?.pages?.size ?: 1
                                            )
                                            onSwitchChapter(item.nextChapter.id, 1)
                                        }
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
                            Box(modifier = Modifier.fillMaxSize())
                        }
                        pagedPages.isEmpty() -> {
                            val uriHandler = LocalUriHandler.current
                            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                                ReaderDiagnosticErrorCard(
                                    title = strings.diagnosticErrorTitle,
                                    message = anchorErr ?: strings.noPagesAvailable,
                                    chapterLabel = anchorChapter?.let { "${strings.chapterDropdownLabel} ${ChapterOrdering.formatNumber(it.chapterNumber)}" }.orEmpty(),
                                    retryLabel = strings.retry,
                                    externalUrl = anchorChapter?.externalUrl.orEmpty(),
                                    externalLabel = strings.openExternalChapter,
                                    onRetry = { anchorChapter?.let { loadSegmentPages(it, forceRefresh = true) } },
                                    onOpenExternal = { url -> runCatching { uriHandler.openUri(url) } }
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
                                    val safeTotal = pagedPages.size.coerceAtLeast(1)
                                    val safePage = (pagerState.currentPage + 1).coerceIn(1, safeTotal)
                                    activeChapterId = chapterId
                                    activeTotalPages = safeTotal
                                    activePage = safePage
                                    viewModel.markChapterRead(chapterId)
                                    for (offset in listOf(1, 2, -1)) {
                                        val adj = pagedPages.getOrNull(pagerState.currentPage + offset)
                                        if (adj != null && prefetchedUrls.add(adj.imageUrl)) {
                                            context.imageLoader.enqueue(
                                                ImageRequest.Builder(context)
                                                    .data(adj.imageUrl)
                                                    .memoryCachePolicy(CachePolicy.ENABLED)
                                                    .diskCachePolicy(CachePolicy.ENABLED)
                                                    .allowRgb565(!settings.originalImageQuality)
                                                    .build()
                                            )
                                        }
                                    }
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
                                                originalQuality = settings.originalImageQuality,
                                                onCenterTap = { showChrome = !showChrome },
                                                onImageSettled = { pageId -> resolvedPageIds[pageId] = true },
                                                modifier = Modifier.fillMaxSize()
                                            )
                                        }
                                    }
                                    if (pagerState.currentPage == pagedPages.lastIndex && !showChrome) {
                                        Surface(
                                            onClick = { nextChapter?.let { onSwitchChapter(it.id, 1) } },
                                            enabled = nextChapter != null,
                                            shape = RoundedCornerShape(24.dp),
                                            color = if (nextChapter != null) ElectricViolet else ElevatedObsidian.copy(alpha = 0.88f),
                                            modifier = Modifier
                                                .align(Alignment.BottomCenter)
                                                .navigationBarsPadding()
                                                .padding(bottom = 44.dp)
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

        // Center % Circular Loader (shown while fetching chapter metadata / first image)
        AnimatedVisibility(
            visible = showCenterPercentLoader,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier.align(Alignment.Center)
        ) {
            ReaderPercentageLoader(
                progressPercent = loaderPercent,
                label = strings.loadingPages
            )
        }

        // Tiny very transparent bottom-center page pill during normal reading
        AnimatedVisibility(
            visible = !showChrome && activeTotalPages > 0 && !showCenterPercentLoader,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier.align(Alignment.BottomCenter)
        ) {
            ReaderBottomPagePill(
                currentPage = activePage.coerceIn(1, activeTotalPages.coerceAtLeast(1)),
                totalPages = activeTotalPages.coerceAtLeast(1)
            )
        }

        // Semi-transparent Dark Overlay Top Bar (RTL right→left)
        AnimatedVisibility(
            visible = showChrome,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier.align(Alignment.TopCenter)
        ) {
            ReaderTopOverlayBar(
                mangaTitle = manga?.title.orEmpty(),
                chapterNumberText = activeChapter?.let { ChapterOrdering.formatNumber(it.chapterNumber) }.orEmpty(),
                chapterDropdownLabel = strings.chapterDropdownLabel,
                isAutoScrolling = isAutoScrolling,
                isVerticalMode = settings.mode == ReaderMode.VERTICAL,
                originalQuality = settings.originalImageQuality,
                onBack = onBack,
                onOpenChapters = { showChapterSheet = true },
                onOpenSettings = { showSettingsSheet = true },
                onToggleAutoScroll = {
                    if (settings.mode == ReaderMode.VERTICAL) {
                        val nextState = !isAutoScrolling
                        isAutoScrolling = nextState
                        if (nextState) showChrome = false
                    }
                },
                onOpenQuality = { showQualitySheet = true }
            )
        }

        // Semi-transparent Dark Overlay Bottom Bar (Slider + 2 circular nav buttons)
        AnimatedVisibility(
            visible = showChrome,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier.align(Alignment.BottomCenter)
        ) {
            ReaderBottomOverlayBar(
                currentPage = activePage,
                totalPages = activeTotalPages,
                hasPrevChapter = prevChapter != null,
                hasNextChapter = nextChapter != null,
                prevContentDesc = strings.prevChapter,
                nextContentDesc = strings.nextChapter,
                onPrevChapter = { prevChapter?.let { onSwitchChapter(it.id, 1) } },
                onNextChapter = {
                    val currentCh = activeChapter
                    if (currentCh != null) {
                        saveChapterCompletionNow(currentCh, activeTotalPages)
                    }
                    nextChapter?.let { onSwitchChapter(it.id, 1) }
                },
                onJumpToPage = { target ->
                    activePage = target
                    jumpToPageRequest = activeChapterId to target
                }
            )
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
        ReaderChapterBottomSheet(
            strings = strings,
            chapters = sheetChapters,
            activeChapterId = activeChapterId,
            readChapterIds = readChapterIds,
            downloadedChapterIds = downloadedChapterIds,
            chapterSortAsc = chapterSortAsc,
            onToggleSort = { viewModel.setChapterSortAscending(!chapterSortAsc) },
            onSelectChapter = { selectedId ->
                showChapterSheet = false
                onSwitchChapter(selectedId, 1)
            },
            onDismiss = { showChapterSheet = false }
        )
    }

    if (showSettingsSheet) {
        ReaderSettingsSheet(
            strings = strings,
            currentMode = settings.mode,
            brightness = brightnessOverride,
            autoScrollSpeed = settings.autoScrollSpeed,
            onSelectMode = { viewModel.setReaderMode(it) },
            onChangeBrightness = {
                applyCustomBrightness = true
                brightnessOverride = it
                viewModel.setBrightness(it)
            },
            onChangeAutoScrollSpeed = { viewModel.setAutoScrollSpeed(it) },
            onOpenReport = { showReportDialog = true },
            onDismiss = { showSettingsSheet = false }
        )
    }

    if (showQualitySheet) {
        ReaderImageQualitySheet(
            strings = strings,
            originalQuality = settings.originalImageQuality,
            onSelectQuality = { viewModel.setOriginalImageQuality(it) },
            onDismiss = { showQualitySheet = false }
        )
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
private fun EndOfChapterCard(
    finishedNumber: String,
    nextNumber: String,
    nextTitle: String,
    endLabel: String,
    nextLabel: String,
    onNextChapter: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(ObsidianBlack)
            .padding(horizontal = 20.dp, vertical = 28.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        HorizontalDivider(color = ElectricViolet.copy(alpha = 0.4f))
        Surface(
            shape = RoundedCornerShape(18.dp),
            color = ElevatedObsidian,
            border = BorderStroke(1.dp, ElectricViolet.copy(alpha = 0.55f)),
            modifier = Modifier
                .fillMaxWidth()
                .testTag("reader_end_of_chapter_card")
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 18.dp, vertical = 18.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.CheckCircle,
                        contentDescription = null,
                        tint = AuroraCyan,
                        modifier = Modifier.size(18.dp)
                    )
                    Text(
                        text = "$endLabel $finishedNumber",
                        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                        color = AuroraCyan
                    )
                }
                Text(
                    text = if (nextTitle.isNotBlank()) {
                        "$nextLabel: $nextNumber · $nextTitle"
                    } else {
                        "$nextLabel: $nextNumber"
                    },
                    style = MaterialTheme.typography.bodyMedium,
                    color = Color.White.copy(alpha = 0.88f),
                    textAlign = TextAlign.Center
                )
                Button(
                    onClick = onNextChapter,
                    colors = ButtonDefaults.buttonColors(containerColor = ElectricViolet),
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp)
                        .testTag("reader_end_next_chapter_btn")
                ) {
                    Text(
                        text = "$nextLabel $nextNumber",
                        fontWeight = FontWeight.Bold,
                        color = Color.White
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.ArrowForward,
                        contentDescription = null,
                        tint = Color.White,
                        modifier = Modifier.size(18.dp)
                    )
                }
            }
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
    originalQuality: Boolean,
    onCenterTap: () -> Unit,
    onImageSettled: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    var scale by remember(page.id) { mutableFloatStateOf(1f) }
    var offset by remember(page.id) { mutableStateOf(Offset.Zero) }
    var retryToken by remember(page.id) { mutableIntStateOf(0) }

    val imageRequest = remember(page.imageUrl, retryToken, originalQuality) {
        ImageRequest.Builder(context)
            .data("${page.imageUrl}${if (retryToken > 0) "?r=$retryToken" else ""}")
            .memoryCachePolicy(CachePolicy.ENABLED)
            .diskCachePolicy(CachePolicy.ENABLED)
            .allowRgb565(!originalQuality)
            .crossfade(false)
            .build()
    }

    Box(
        modifier = modifier
            .pointerInput(page.id) {
                detectTapGestures(
                    onTap = { tapOffset ->
                        val h = size.height.coerceAtLeast(1)
                        val relY = tapOffset.y / h.toFloat()
                        if (relY in 0.22f..0.78f) {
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
            // Non-conflicting multi-touch zoom & zoomed-only pan:
            // Single-finger vertical drag at scale == 1f is NEVER consumed so LazyColumn scrolls smoothly!
            .pointerInput(page.id) {
                awaitEachGesture {
                    awaitFirstDown(requireUnconsumed = false)
                    do {
                        val event = awaitPointerEvent()
                        val pressedCount = event.changes.count { it.pressed }
                        val shouldHandle = pressedCount >= 2 || scale > 1.02f
                        if (shouldHandle) {
                            val zoomChange = event.calculateZoom()
                            val panChange = event.calculatePan()
                            val nextScale = (scale * zoomChange).coerceIn(1f, 4f)
                            val maxX = ((size.width * (nextScale - 1f)) / 2f).coerceAtLeast(0f)
                            val maxY = ((size.height * (nextScale - 1f)) / 2f).coerceAtLeast(0f)
                            scale = nextScale
                            offset = if (nextScale > 1.02f) {
                                Offset(
                                    (offset.x + panChange.x).coerceIn(-maxX, maxX),
                                    (offset.y + panChange.y).coerceIn(-maxY, maxY)
                                )
                            } else {
                                Offset.Zero
                            }
                            event.changes.forEach { change ->
                                if (change.pressed) change.consume()
                            }
                        }
                    } while (event.changes.any { it.pressed })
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
            model = imageRequest,
            contentDescription = "${stringResource(R.string.cd_manga_page)} $pageNumber",
            contentScale = ContentScale.FillWidth,
            onSuccess = { onImageSettled(page.id) },
            onError = { onImageSettled(page.id) },
            loading = {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(340.dp)
                        .background(Color.Black)
                )
            },
            error = { errorState ->
                val rawErr = errorState.result.throwable.message.orEmpty()
                val label = when {
                    rawErr.contains("404") || rawErr.contains("410") -> "صفحة #$pageNumber · غير متوفرة (404)"
                    rawErr.contains("429") -> "صفحة #$pageNumber · ضغط مؤقت (429)"
                    rawErr.contains("403") -> "صفحة #$pageNumber · مرفوض (403)"
                    rawErr.contains("timeout", ignoreCase = true) -> "صفحة #$pageNumber · انتهت المهلة"
                    else -> "تعذر تحميل صفحة #$pageNumber"
                }
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(220.dp)
                        .background(ElevatedObsidian),
                    contentAlignment = Alignment.Center
                ) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                        modifier = Modifier.padding(16.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.ErrorOutline,
                            contentDescription = null,
                            tint = StatusAmber,
                            modifier = Modifier.size(28.dp)
                        )
                        Text(
                            text = label,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            style = MaterialTheme.typography.bodyMedium,
                            textAlign = TextAlign.Center
                        )
                        OutlinedButton(
                            onClick = { retryToken++ },
                            border = BorderStroke(1.dp, AuroraCyan.copy(alpha = 0.65f)),
                            modifier = Modifier
                                .height(48.dp)
                                .testTag("reader_page_retry_$pageNumber")
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Refresh,
                                contentDescription = null,
                                tint = AuroraCyan,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("إعادة المحاولة", color = AuroraCyan)
                        }
                    }
                }
            },
            modifier = Modifier.fillMaxWidth()
        )
    }
}

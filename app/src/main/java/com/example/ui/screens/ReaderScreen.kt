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
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.automirrored.rounded.FormatListBulleted
import androidx.compose.material.icons.rounded.Brightness6
import androidx.compose.material.icons.rounded.Flag
import androidx.compose.material.icons.rounded.Fullscreen
import androidx.compose.material.icons.rounded.FullscreenExit
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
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
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil.compose.SubcomposeAsyncImage
import com.example.R
import com.example.core.LocalAppStrings
import com.example.core.ReaderMode
import com.example.data.local.ChapterPageEntity
import com.example.data.repository.MangaRepository
import com.example.ui.MainViewModel
import com.example.ui.theme.AuroraCyan
import com.example.ui.theme.ElectricViolet
import com.example.ui.theme.ElevatedObsidian
import com.example.ui.theme.HairlineSlate
import com.example.ui.theme.ObsidianBlack
import com.example.ui.theme.StatusAmber
import kotlinx.coroutines.launch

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
    val chapters by viewModel.observeChapters(mangaId).collectAsStateWithLifecycle(initialValue = emptyList())
    val pages by viewModel.observePages(chapterId).collectAsStateWithLifecycle(initialValue = emptyList())
    val settings by viewModel.readerSettings.collectAsStateWithLifecycle()
    val isLoadingPages by viewModel.isLoadingPages.collectAsStateWithLifecycle()
    val pagesError by viewModel.pagesError.collectAsStateWithLifecycle()

    LaunchedEffect(chapterId) {
        viewModel.loadChapterPagesIfNeeded(chapterId)
    }

    val currentChapter = remember(chapters, chapterId) { chapters.firstOrNull { it.id == chapterId } }
    val ascendingChapters = remember(chapters) { chapters.sortedBy { it.chapterNumber } }
    val currentIndex = ascendingChapters.indexOfFirst { it.id == chapterId }
    val prevChapter = if (currentIndex > 0) ascendingChapters[currentIndex - 1] else null
    val nextChapter = if (currentIndex in 0 until ascendingChapters.lastIndex) ascendingChapters[currentIndex + 1] else null

    var showChrome by remember { mutableStateOf(true) }
    var showChapterSheet by remember { mutableStateOf(false) }
    var showReportDialog by remember { mutableStateOf(false) }
    var currentPage by remember(chapterId, initialPage) { mutableIntStateOf(initialPage.coerceAtLeast(1)) }
    var brightnessOverride by remember(settings.brightness) { mutableFloatStateOf(if (settings.brightness in 0.05f..1f) settings.brightness else 0.7f) }
    var applyCustomBrightness by remember { mutableStateOf(settings.brightness in 0.05f..1f) }

    // Apply in-app screen brightness and restore when leaving reader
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

    // Save reading progress cleanly when leaving reader
    DisposableEffect(mangaId, chapterId, pages.size, currentPage) {
        onDispose {
            if (currentChapter != null && pages.isNotEmpty()) {
                viewModel.saveProgress(
                    mangaId = mangaId,
                    chapterId = chapterId,
                    chapterNumber = currentChapter.chapterNumber,
                    chapterTitle = currentChapter.title,
                    page = currentPage,
                    totalPages = pages.size
                )
            }
        }
    }

    BackHandler { onBack() }

    // Auto-save whenever currentPage updates
    LaunchedEffect(currentPage, pages.size, currentChapter?.id) {
        if (currentChapter != null && pages.isNotEmpty()) {
            viewModel.saveProgress(
                mangaId = mangaId,
                chapterId = chapterId,
                chapterNumber = currentChapter.chapterNumber,
                chapterTitle = currentChapter.title,
                page = currentPage,
                totalPages = pages.size
            )
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black)
    ) {
        if (pages.isEmpty() && !currentChapter?.bodyText.isNullOrBlank()) {
            LazyColumn(
                modifier = Modifier
                    .fillMaxSize()
                    .background(ObsidianBlack)
                    .clickable { showChrome = !showChrome }
                    .padding(horizontal = 22.dp, vertical = 92.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                item {
                    Text(
                        text = currentChapter?.title.orEmpty(),
                        style = MaterialTheme.typography.headlineMedium,
                        color = AuroraCyan
                    )
                }
                item {
                    Text(
                        text = currentChapter?.bodyText.orEmpty(),
                        style = MaterialTheme.typography.bodyLarge,
                        color = MaterialTheme.colorScheme.onBackground
                    )
                }
            }
        } else if (pages.isEmpty() && isLoadingPages) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .clickable { showChrome = !showChrome },
                contentAlignment = Alignment.Center
            ) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    CircularProgressIndicator(color = ElectricViolet)
                    Text(strings.loadingPages, color = AuroraCyan)
                }
            }
        } else if (pages.isEmpty()) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .clickable { showChrome = !showChrome },
                contentAlignment = Alignment.Center
            ) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                    modifier = Modifier.padding(horizontal = 24.dp)
                ) {
                    Text(
                        text = pagesError ?: strings.noPagesAvailable,
                        color = if (pagesError != null) StatusAmber else MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Button(
                        onClick = { viewModel.loadChapterPagesIfNeeded(chapterId, forceRefresh = true) },
                        colors = ButtonDefaults.buttonColors(containerColor = ElectricViolet),
                        modifier = Modifier.testTag("reader_retry_pages_btn")
                    ) {
                        Text(strings.retry)
                    }
                }
            }
        } else {
            when (settings.mode) {
                ReaderMode.VERTICAL -> {
                    val listState = rememberLazyListState()
                    LaunchedEffect(chapterId, pages.size) {
                        val targetIdx = (initialPage - 1).coerceIn(0, (pages.size - 1).coerceAtLeast(0))
                        if (targetIdx > 0) listState.scrollToItem(targetIdx)
                    }
                    val visiblePage by remember {
                        derivedStateOf { (listState.firstVisibleItemIndex + 1).coerceIn(1, pages.size) }
                    }
                    LaunchedEffect(visiblePage) { currentPage = visiblePage }

                    LazyColumn(
                        state = listState,
                        modifier = Modifier
                            .fillMaxSize()
                            .pointerInput(Unit) {
                                detectTapGestures(onTap = { showChrome = !showChrome })
                            }
                    ) {
                        itemsIndexed(pages, key = { _, p -> p.id }) { idx, page ->
                            ZoomableMangaPage(
                                page = page,
                                pageNumber = idx + 1,
                                onSingleTap = { showChrome = !showChrome },
                                modifier = Modifier.fillMaxWidth()
                            )
                        }
                    }
                }

                ReaderMode.RTL_PAGED, ReaderMode.LTR_PAGED -> {
                    val direction = if (settings.mode == ReaderMode.RTL_PAGED) LayoutDirection.Rtl else LayoutDirection.Ltr
                    val pagerState = rememberPagerState(
                        initialPage = (initialPage - 1).coerceIn(0, (pages.size - 1).coerceAtLeast(0)),
                        pageCount = { pages.size }
                    )
                    LaunchedEffect(pagerState.currentPage) {
                        currentPage = pagerState.currentPage + 1
                    }
                    CompositionLocalProvider(LocalLayoutDirection provides direction) {
                        HorizontalPager(
                            state = pagerState,
                            modifier = Modifier.fillMaxSize()
                        ) { index ->
                            ZoomableMangaPage(
                                page = pages[index],
                                pageNumber = index + 1,
                                onSingleTap = { showChrome = !showChrome },
                                modifier = Modifier.fillMaxSize()
                            )
                        }
                    }
                }
            }
        }

        // Top HUD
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
                        .padding(horizontal = 8.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    IconButton(onClick = onBack, modifier = Modifier.testTag("reader_back_button")) {
                        Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = stringResource(R.string.cd_back), tint = Color.White)
                    }
                    Column(modifier = Modifier.weight(1f).padding(horizontal = 8.dp)) {
                        Text(
                            text = manga?.title.orEmpty(),
                            style = MaterialTheme.typography.titleMedium,
                            color = Color.White,
                            maxLines = 1
                        )
                        if (currentChapter != null) {
                            Text(
                                text = "${strings.chapters} ${MangaRepository.formatChapterNumber(currentChapter.chapterNumber)} · ${currentPage}/${pages.size}",
                                style = MaterialTheme.typography.labelSmall,
                                color = AuroraCyan
                            )
                        }
                    }
                    IconButton(onClick = { showReportDialog = true }, modifier = Modifier.testTag("reader_report_button")) {
                        Icon(Icons.Rounded.Flag, contentDescription = stringResource(R.string.cd_report), tint = StatusAmber)
                    }
                    IconButton(onClick = { showChapterSheet = true }, modifier = Modifier.testTag("reader_chapters_button")) {
                        Icon(Icons.AutoMirrored.Rounded.FormatListBulleted, contentDescription = stringResource(R.string.cd_chapters), tint = Color.White)
                    }
                    IconButton(onClick = { showChrome = false }, modifier = Modifier.testTag("reader_fullscreen_button")) {
                        Icon(
                            if (showChrome) Icons.Rounded.Fullscreen else Icons.Rounded.FullscreenExit,
                            contentDescription = stringResource(R.string.cd_fullscreen),
                            tint = Color.White
                        )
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
                    // Page progress indicator & slider
                    if (pages.isNotEmpty()) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            Text("$currentPage / ${pages.size}", style = MaterialTheme.typography.labelMedium, color = AuroraCyan)
                            Slider(
                                value = currentPage.toFloat(),
                                onValueChange = { currentPage = it.toInt().coerceIn(1, pages.size) },
                                valueRange = 1f..pages.size.coerceAtLeast(1).toFloat(),
                                colors = SliderDefaults.colors(thumbColor = ElectricViolet, activeTrackColor = ElectricViolet),
                                modifier = Modifier.weight(1f)
                            )
                        }
                    }

                    // Mode toggle chips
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
                                label = { Text(label, maxLines = 1) },
                                modifier = Modifier.weight(1f).testTag("reader_mode_${mode.key}")
                            )
                        }
                    }

                    // In-app brightness control
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Icon(Icons.Rounded.Brightness6, contentDescription = stringResource(R.string.cd_brightness), tint = StatusAmber, modifier = Modifier.size(18.dp))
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

                    // Prev / Next Chapter buttons
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Surface(
                            onClick = { prevChapter?.let { onSwitchChapter(it.id, 1) } },
                            enabled = prevChapter != null,
                            shape = RoundedCornerShape(10.dp),
                            color = ElevatedObsidian,
                            border = BorderStroke(1.dp, HairlineSlate),
                            modifier = Modifier.testTag("reader_prev_chapter")
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = null, modifier = Modifier.size(18.dp))
                                Text(strings.prevChapter)
                            }
                        }
                        Surface(
                            onClick = { nextChapter?.let { onSwitchChapter(it.id, 1) } },
                            enabled = nextChapter != null,
                            shape = RoundedCornerShape(10.dp),
                            color = if (nextChapter != null) ElectricViolet else ElevatedObsidian,
                            modifier = Modifier.testTag("reader_next_chapter")
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Text(strings.nextChapter, color = Color.White)
                                Icon(Icons.AutoMirrored.Rounded.ArrowForward, contentDescription = null, tint = Color.White, modifier = Modifier.size(18.dp))
                            }
                        }
                    }
                }
            }
        }
    }

    if (showChapterSheet) {
        ModalBottomSheet(
            onDismissRequest = { showChapterSheet = false },
            containerColor = ElevatedObsidian
        ) {
            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(strings.chapters, style = MaterialTheme.typography.titleLarge)
                Spacer(modifier = Modifier.height(4.dp))
                LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.height(340.dp)) {
                    itemsIndexed(chapters, key = { _, c -> c.id }) { _, ch ->
                        Surface(
                            onClick = {
                                showChapterSheet = false
                                onSwitchChapter(ch.id, 1)
                            },
                            shape = RoundedCornerShape(12.dp),
                            color = if (ch.id == chapterId) ElectricViolet.copy(alpha = 0.25f) else ObsidianBlack,
                            border = BorderStroke(1.dp, if (ch.id == chapterId) ElectricViolet else HairlineSlate),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(modifier = Modifier.padding(14.dp), horizontalArrangement = Arrangement.SpaceBetween) {
                                Text("${strings.chapters} ${MangaRepository.formatChapterNumber(ch.chapterNumber)} · ${ch.title}")
                                Text("${ch.pagesCount}p", color = AuroraCyan)
                            }
                        }
                    }
                }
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
                    chapterId = chapterId,
                    chapterNumber = currentChapter?.chapterNumber,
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
private fun ZoomableMangaPage(
    page: ChapterPageEntity,
    pageNumber: Int,
    onSingleTap: () -> Unit,
    modifier: Modifier = Modifier
) {
    var scale by remember(page.id) { mutableFloatStateOf(1f) }
    var offset by remember(page.id) { mutableStateOf(Offset.Zero) }
    var retryToken by remember(page.id) { mutableIntStateOf(0) }

    Box(
        modifier = modifier
            .pointerInput(page.id) {
                detectTapGestures(
                    onTap = { onSingleTap() },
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
                Box(modifier = Modifier.fillMaxWidth().height(340.dp), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(color = ElectricViolet)
                }
            },
            error = {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(220.dp)
                        .background(ElevatedObsidian)
                        .clickable { retryToken++ },
                    contentAlignment = Alignment.Center
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Icon(Icons.Rounded.Refresh, contentDescription = null, tint = StatusAmber)
                        Text("#$pageNumber", color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            },
            modifier = Modifier.fillMaxWidth()
        )
    }
}

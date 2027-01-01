package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.rounded.Bookmark
import androidx.compose.material.icons.rounded.BookmarkBorder
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material.icons.rounded.Flag
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.PlaylistAddCheck
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.StarOutline
import androidx.compose.material.icons.rounded.SwapVert
import androidx.compose.material.icons.rounded.Sync
import androidx.compose.foundation.layout.heightIn
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil.compose.AsyncImage
import com.example.R
import com.example.core.ChapterOrdering
import com.example.core.LocalAppStrings
import com.example.data.local.MangaEntity
import com.example.ui.MainViewModel
import com.example.ui.components.MangaCoverCard
import com.example.ui.components.SectionHeader
import com.example.ui.components.StatusBadge
import com.example.ui.theme.AuroraCyan
import com.example.ui.theme.ElectricViolet
import com.example.ui.theme.ElevatedObsidian
import com.example.ui.theme.HairlineSlate
import com.example.ui.theme.ObsidianBlack
import com.example.ui.theme.SapphireBlue
import com.example.ui.theme.StatusAmber
import com.example.ui.theme.StatusCrimson
import com.example.ui.theme.StatusEmerald

@Composable
fun MangaDetailScreen(
    mangaId: String,
    viewModel: MainViewModel,
    allManga: List<MangaEntity>,
    onBack: () -> Unit,
    onOpenReader: (String, String, Int) -> Unit,
    onOpenManga: (String) -> Unit
) {
    val strings = LocalAppStrings.current
    val manga by viewModel.observeManga(mangaId).collectAsStateWithLifecycle(initialValue = null)
    val chapters by viewModel.observeChapters(mangaId).collectAsStateWithLifecycle(initialValue = emptyList())
    val fav by viewModel.observeFavorite(mangaId).collectAsStateWithLifecycle(initialValue = null)
    val history by viewModel.observeHistoryForManga(mangaId).collectAsStateWithLifecycle(initialValue = null)
    val userRating by viewModel.observeUserRating(mangaId).collectAsStateWithLifecycle(initialValue = null)
    val comments by viewModel.observeComments(mangaId).collectAsStateWithLifecycle(initialValue = emptyList())
    val session by viewModel.session.collectAsStateWithLifecycle()
    val isSyncingChapters by viewModel.isSyncingChapters.collectAsStateWithLifecycle()
    val globalArabicOnly by viewModel.arabicOnlyPreference.collectAsStateWithLifecycle()
    val chapterCounts by viewModel.chapterCountsByManga.collectAsStateWithLifecycle()
    val readChapterIds by viewModel.readChapterIds.collectAsStateWithLifecycle()
    val chapterSortAsc by viewModel.chapterSortAscending.collectAsStateWithLifecycle()

    var commentText by remember { mutableStateOf("") }
    var showReportDialog by remember { mutableStateOf(false) }
    var chapterArabicOnly by remember(mangaId, globalArabicOnly) { mutableStateOf(globalArabicOnly) }

    val allNormalizedAsc = remember(chapters) {
        ChapterOrdering.normalizeAndSort(
            chapters = chapters,
            preferredLanguage = "ar",
            ascending = true
        )
    }

    val displayedChaptersAsc = remember(chapters, chapterArabicOnly) {
        ChapterOrdering.normalizeAndSort(
            chapters = chapters,
            preferredLanguage = "ar",
            ascending = true,
            strictLanguage = if (chapterArabicOnly) "ar" else null
        )
    }

    val displayedChapters = remember(displayedChaptersAsc, chapterSortAsc) {
        if (chapterSortAsc) displayedChaptersAsc else displayedChaptersAsc.reversed()
    }
    val gapSummary = remember(chapters) { ChapterOrdering.analyzeGaps(chapters) }

    LaunchedEffect(mangaId) {
        viewModel.recordView(mangaId)
        viewModel.refreshChaptersFromSupabase(mangaId)
    }

    val currentManga = manga ?: return
    val isMangaDexWork = currentManga.sourceId == "src-mangadex-global" || currentManga.licenseNote.contains("MangaDex", ignoreCase = true)
    val chapterDateFmt = remember { java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.US) }
    val chaptersHasMoreMap by viewModel.chaptersHasMoreMap.collectAsStateWithLifecycle()
    val isLoadingMoreChapters by viewModel.isLoadingMoreChapters.collectAsStateWithLifecycle()
    val chaptersHasMore = chaptersHasMoreMap[mangaId] == true
    val similar = remember(allManga, currentManga) {
        val cats = currentManga.categoriesCsv.lowercase().split(",").map { it.trim() }.filter { it.isNotBlank() }
        allManga.filter { it.id != currentManga.id }.sortedByDescending { other ->
            cats.count { c -> other.categoriesCsv.lowercase().contains(c) }
        }.take(6)
    }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .background(ObsidianBlack),
        contentPadding = PaddingValues(bottom = 80.dp)
    ) {
        // Hero Backdrop
        item {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(290.dp)
            ) {
                AsyncImage(
                    model = com.example.core.SafeJson.safeImageUrl(currentManga.bannerUrl)
                        .ifBlank { com.example.core.SafeJson.safeImageUrl(currentManga.coverUrl) }
                        .ifBlank { null },
                    contentDescription = currentManga.title,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize()
                )
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(
                            Brush.verticalGradient(
                                listOf(
                                    ObsidianBlack.copy(alpha = 0.45f),
                                    ObsidianBlack.copy(alpha = 0.85f),
                                    ObsidianBlack
                                )
                            )
                        )
                )
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 8.dp, vertical = 12.dp),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Surface(shape = CircleShape, color = ObsidianBlack.copy(alpha = 0.6f)) {
                        IconButton(onClick = onBack, modifier = Modifier.testTag("detail_back_button")) {
                            Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = stringResource(R.string.cd_back), tint = Color.White)
                        }
                    }
                    Surface(shape = CircleShape, color = ObsidianBlack.copy(alpha = 0.6f)) {
                        IconButton(onClick = { showReportDialog = true }, modifier = Modifier.testTag("detail_report_button")) {
                            Icon(Icons.Rounded.Flag, contentDescription = stringResource(R.string.cd_report), tint = StatusAmber)
                        }
                    }
                }

                Row(
                    modifier = Modifier
                        .align(Alignment.BottomStart)
                        .padding(horizontal = 16.dp, vertical = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(14.dp),
                    verticalAlignment = Alignment.Bottom
                ) {
                    AsyncImage(
                        model = com.example.core.SafeJson.safeImageUrl(currentManga.coverUrl).ifBlank { null },
                        contentDescription = stringResource(R.string.cd_manga_cover),
                        contentScale = ContentScale.Crop,
                        modifier = Modifier
                            .size(width = 112.dp, height = 162.dp)
                            .clip(RoundedCornerShape(14.dp))
                            .background(ElevatedObsidian)
                    )
                    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                            StatusBadge(
                                label = when (currentManga.status) {
                                    "completed" -> strings.filterCompleted
                                    "hiatus" -> strings.filterHiatus
                                    else -> strings.filterOngoing
                                },
                                color = if (currentManga.status == "completed") StatusEmerald else SapphireBlue
                            )
                            val originLabel = when (currentManga.originCountry.uppercase()) {
                                "JP" -> strings.originMangaJp
                                "KR" -> strings.originManhwaKr
                                "CN" -> strings.originManhuaCn
                                else -> ""
                            }
                            if (originLabel.isNotEmpty()) {
                                StatusBadge(label = originLabel, color = AuroraCyan)
                            }
                        }
                        Text(
                            text = currentManga.title,
                            style = MaterialTheme.typography.headlineMedium,
                            color = Color.White,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                        if (currentManga.titleAlt.isNotBlank()) {
                            Text(
                                text = currentManga.titleAlt.substringBefore(" | "),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        if (currentManga.author.isNotBlank()) {
                            Text(
                                text = "${strings.author}: ${currentManga.author}",
                                style = MaterialTheme.typography.labelMedium,
                                color = AuroraCyan
                            )
                        }
                        if (currentManga.artist.isNotBlank() && currentManga.artist != currentManga.author) {
                            Text(
                                text = "${strings.artist}: ${currentManga.artist}",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }
        }

        // Stats + Actions
        item {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                val seriesChapterCount = if (allNormalizedAsc.isNotEmpty()) {
                    allNormalizedAsc.size
                } else {
                    ChapterOrdering.effectiveCount(currentManga.chaptersCount, chapterCounts, currentManga.id)
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    val safeRating = if (currentManga.ratingAvg.isFinite()) currentManga.ratingAvg.coerceIn(0f, 5f) else 0f
                    StatMiniPill(strings.rating, "%.1f (%d)".format(safeRating, currentManga.ratingCount.coerceAtLeast(0)), StatusAmber, Modifier.weight(1f))
                    StatMiniPill(strings.chapters, seriesChapterCount.toString(), AuroraCyan, Modifier.weight(1f))
                    StatMiniPill(strings.views, currentManga.viewsCount.toString(), ElectricViolet, Modifier.weight(1f))
                }

                // Primary Read Button — resumes exact (chapter, page) or starts at lowest chapter
                val matchedHistoryChapter = history?.let { h ->
                    displayedChaptersAsc.firstOrNull { it.id == h.chapterId }
                        ?: allNormalizedAsc.firstOrNull { it.id == h.chapterId }
                }
                val targetChapter = matchedHistoryChapter ?: displayedChaptersAsc.firstOrNull() ?: allNormalizedAsc.firstOrNull()
                if (targetChapter != null) {
                    val isResuming = matchedHistoryChapter != null && history != null
                    Button(
                        onClick = {
                            val page = if (isResuming) history!!.lastPage.coerceAtLeast(1) else 1
                            onOpenReader(currentManga.id, targetChapter.id, page)
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = ElectricViolet),
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(52.dp)
                            .testTag("detail_read_button")
                    ) {
                        Icon(Icons.Rounded.PlayArrow, contentDescription = null)
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = if (isResuming) {
                                "${strings.resumeReading} · ${strings.chapters} ${ChapterOrdering.formatNumber(targetChapter.chapterNumber)} · ${strings.pageLabel} ${history!!.lastPage}"
                            } else {
                                "${strings.startFromFirstChapter} ${ChapterOrdering.formatNumber(targetChapter.chapterNumber)}"
                            },
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }

                // Favorite / Follow buttons
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    OutlinedButton(
                        onClick = { viewModel.toggleFavorite(currentManga.id) },
                        border = BorderStroke(1.dp, if (fav?.isFavorite == true) StatusCrimson else HairlineSlate),
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp)
                            .testTag("detail_favorite_button")
                    ) {
                        Icon(
                            if (fav?.isFavorite == true) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder,
                            contentDescription = null,
                            tint = if (fav?.isFavorite == true) StatusCrimson else Color.White
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(if (fav?.isFavorite == true) strings.favorited else strings.favorite, color = Color.White)
                    }
                    OutlinedButton(
                        onClick = { viewModel.toggleFollow(currentManga.id) },
                        border = BorderStroke(1.dp, if (fav?.isFollowing == true) AuroraCyan else HairlineSlate),
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp)
                            .testTag("detail_follow_button")
                    ) {
                        Icon(
                            if (fav?.isFollowing == true) Icons.Rounded.Bookmark else Icons.Rounded.BookmarkBorder,
                            contentDescription = null,
                            tint = if (fav?.isFollowing == true) AuroraCyan else Color.White
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(if (fav?.isFollowing == true) strings.following else strings.follow, color = Color.White)
                    }
                }

                // Categories chips
                val tags = currentManga.categoriesCsv.split(",").map { it.trim() }.filter { it.isNotBlank() }
                if (tags.isNotEmpty()) {
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        items(tags) { tag ->
                            StatusBadge(tag, ElectricViolet)
                        }
                    }
                }

                // Description
                if (currentManga.description.isNotBlank()) {
                    Text(
                        text = currentManga.description,
                        style = MaterialTheme.typography.bodyLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                // Source / License Attribution
                if (currentManga.licenseNote.isNotBlank()) {
                    Text(
                        text = currentManga.licenseNote,
                        style = MaterialTheme.typography.labelSmall,
                        color = AuroraCyan.copy(alpha = 0.8f)
                    )
                }

                // Interactive Rating Row
                Card(
                    shape = RoundedCornerShape(16.dp),
                    colors = CardDefaults.cardColors(containerColor = ElevatedObsidian),
                    border = BorderStroke(1.dp, HairlineSlate)
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp, vertical = 10.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(strings.rating, style = MaterialTheme.typography.titleMedium)
                        Row {
                            val currentScore = userRating?.score ?: 0
                            (1..5).forEach { star ->
                                IconButton(
                                    onClick = { viewModel.rateManga(currentManga.id, star) },
                                    modifier = Modifier.testTag("rate_star_$star")
                                ) {
                                    Icon(
                                        if (star <= currentScore) Icons.Rounded.Star else Icons.Rounded.StarOutline,
                                        contentDescription = "$star",
                                        tint = StatusAmber
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }

        // Chapters List
        item {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    SectionHeader(
                        title = "${strings.chapters} (${displayedChapters.size})",
                        modifier = Modifier.weight(1f)
                    )
                    if (session.isDeveloperAuthorized && isMangaDexWork && !currentManga.externalId.isNullOrBlank()) {
                        OutlinedButton(
                            onClick = { viewModel.syncChaptersForManga(currentManga, arabicOnly = chapterArabicOnly) },
                            enabled = !isSyncingChapters,
                            border = BorderStroke(1.dp, AuroraCyan.copy(alpha = 0.5f)),
                            modifier = Modifier.testTag("detail_sync_chapters_btn")
                        ) {
                            if (isSyncingChapters) {
                                CircularProgressIndicator(
                                    color = AuroraCyan,
                                    strokeWidth = 2.dp,
                                    modifier = Modifier.size(16.dp)
                                )
                            } else {
                                Icon(Icons.Rounded.Sync, contentDescription = null, tint = AuroraCyan, modifier = Modifier.size(16.dp))
                            }
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                if (isSyncingChapters) strings.syncingChapters else strings.syncChapters,
                                color = AuroraCyan
                            )
                        }
                    }
                }
                if (session.isDeveloperAuthorized && isMangaDexWork && !currentManga.externalId.isNullOrBlank()) {
                    OutlinedButton(
                        onClick = { viewModel.backfillChaptersForManga(currentManga) },
                        enabled = !isSyncingChapters,
                        border = BorderStroke(1.dp, ElectricViolet.copy(alpha = 0.65f)),
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .testTag("detail_backfill_chapters_btn")
                    ) {
                        Icon(
                            Icons.Rounded.PlaylistAddCheck,
                            contentDescription = null,
                            tint = ElectricViolet,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = strings.backfillChapters,
                            color = ElectricViolet,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    FilterChip(
                        selected = !chapterArabicOnly,
                        onClick = { chapterArabicOnly = false },
                        label = { Text(strings.filterAll) },
                        modifier = Modifier.heightIn(min = 48.dp).testTag("detail_ch_lang_all")
                    )
                    FilterChip(
                        selected = chapterArabicOnly,
                        onClick = { chapterArabicOnly = true },
                        label = { Text(strings.filterArabicOnly) },
                        modifier = Modifier.heightIn(min = 48.dp).testTag("detail_ch_lang_ar")
                    )
                    Spacer(modifier = Modifier.weight(1f))
                    Surface(
                        onClick = { viewModel.setChapterSortAscending(!chapterSortAsc) },
                        shape = RoundedCornerShape(10.dp),
                        color = ElevatedObsidian,
                        border = BorderStroke(1.dp, HairlineSlate),
                        modifier = Modifier.heightIn(min = 48.dp).testTag("detail_ch_sort_toggle")
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Icon(Icons.Rounded.SwapVert, contentDescription = null, tint = AuroraCyan, modifier = Modifier.size(16.dp))
                            Text(
                                text = if (chapterSortAsc) strings.sortOldestFirst else strings.sortNewestFirst,
                                style = MaterialTheme.typography.labelSmall,
                                color = AuroraCyan,
                                maxLines = 1
                            )
                        }
                    }
                }
            }
        }
        if (displayedChapters.isEmpty()) {
            item {
                if (chapterArabicOnly && !isSyncingChapters) {
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = StatusAmber.copy(alpha = 0.12f),
                        border = BorderStroke(1.dp, StatusAmber.copy(alpha = 0.4f)),
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 8.dp)
                            .testTag("no_arabic_chapters_notice")
                    ) {
                        Column(
                            modifier = Modifier.padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Text(
                                text = strings.noArabicChaptersNotice,
                                style = MaterialTheme.typography.bodyMedium,
                                color = StatusAmber
                            )
                            Row(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                if (chapters.isNotEmpty()) {
                                    OutlinedButton(
                                        onClick = { chapterArabicOnly = false },
                                        border = BorderStroke(1.dp, StatusAmber.copy(alpha = 0.6f)),
                                        modifier = Modifier.testTag("show_all_languages_btn")
                                    ) {
                                        Text(strings.showAvailableVersion, color = StatusAmber)
                                    }
                                }
                                if (session.isDeveloperAuthorized && isMangaDexWork && !currentManga.externalId.isNullOrBlank()) {
                                    OutlinedButton(
                                        onClick = {
                                            chapterArabicOnly = false
                                            viewModel.syncChaptersForManga(
                                                currentManga,
                                                arabicOnly = true,
                                                allowEnglishFallback = true
                                            )
                                        },
                                        border = BorderStroke(1.dp, AuroraCyan.copy(alpha = 0.6f)),
                                        modifier = Modifier.testTag("fetch_english_fallback_btn")
                                    ) {
                                        Text(strings.fetchEnglishFallback, color = AuroraCyan)
                                    }
                                }
                            }
                        }
                    }
                } else if (isSyncingChapters) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 18.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        CircularProgressIndicator(
                            color = AuroraCyan,
                            strokeWidth = 2.dp,
                            modifier = Modifier.size(22.dp)
                        )
                    }
                } else {
                    Text(
                        text = strings.noChaptersYet,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp)
                    )
                }
            }
        } else {
            if (chapterArabicOnly && gapSummary.missingArabicCount > 0) {
                item {
                    val startArNote = gapSummary.firstArabicChapter?.let { firstAr ->
                        if (firstAr > 1.0 && gapSummary.minChapter < firstAr) {
                            " (${ChapterOrdering.formatNumber(gapSummary.minChapter)} → ${ChapterOrdering.formatNumber(firstAr)})"
                        } else ""
                    }.orEmpty()
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = StatusAmber.copy(alpha = 0.11f),
                        border = BorderStroke(1.dp, StatusAmber.copy(alpha = 0.38f)),
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 6.dp)
                            .testTag("partial_arabic_gap_notice")
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Text(
                                text = "${strings.missingArabicGapNotice}$startArNote · +${gapSummary.missingArabicCount}",
                                style = MaterialTheme.typography.bodySmall,
                                color = StatusAmber,
                                modifier = Modifier.weight(1f)
                            )
                            TextButton(
                                onClick = { chapterArabicOnly = false },
                                modifier = Modifier
                                    .heightIn(min = 48.dp)
                                    .testTag("show_available_version_btn")
                            ) {
                                Text(
                                    text = strings.showAvailableVersion,
                                    color = AuroraCyan,
                                    style = MaterialTheme.typography.labelMedium,
                                    maxLines = 1
                                )
                            }
                        }
                    }
                }
            }
            items(displayedChapters, key = { it.id }) { ch ->
                val isLastRead = history?.chapterId == ch.id
                val isRead = ch.id in readChapterIds
                val pubDate = remember(ch.publishedAt) {
                    if (ch.publishedAt > 0L) chapterDateFmt.format(java.util.Date(ch.publishedAt)) else ""
                }
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = when {
                        isLastRead -> ElectricViolet.copy(alpha = 0.16f)
                        isRead -> ElevatedObsidian.copy(alpha = 0.65f)
                        else -> ElevatedObsidian
                    },
                    border = BorderStroke(
                        1.dp,
                        when {
                            isLastRead -> ElectricViolet
                            isRead -> StatusEmerald.copy(alpha = 0.35f)
                            else -> HairlineSlate
                        }
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 4.dp)
                        .clickable { onOpenReader(currentManga.id, ch.id, if (isLastRead) history!!.lastPage.coerceAtLeast(1) else 1) }
                        .testTag("chapter_item_${ch.id}")
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 14.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Text(
                                    text = "${strings.chapters} ${ChapterOrdering.formatNumber(ch.chapterNumber)}${if (ch.title.isNotBlank()) " · ${ch.title}" else ""}",
                                    style = MaterialTheme.typography.titleMedium,
                                    color = when {
                                        isLastRead -> AuroraCyan
                                        isRead -> Color.White.copy(alpha = 0.68f)
                                        else -> Color.White
                                    },
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f, fill = false)
                                )
                                if (isRead) {
                                    StatusBadge(label = strings.chapterReadBadge, color = StatusEmerald)
                                }
                            }
                            Text(
                                text = buildList {
                                    if (ch.pagesCount > 0) add("${ch.pagesCount} ${strings.pageLabel}")
                                    if (ch.language.isNotBlank()) add(ch.language.uppercase())
                                    if (pubDate.isNotBlank()) add(pubDate)
                                    if (isLastRead && history != null) add("${strings.pageLabel} ${history!!.lastPage}/${history!!.totalPages}")
                                }.joinToString(" · "),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Icon(
                            if (isRead && !isLastRead) Icons.Rounded.CheckCircle else Icons.Rounded.PlayArrow,
                            contentDescription = if (isRead) strings.chapterReadBadge else null,
                            tint = if (isRead && !isLastRead) StatusEmerald else ElectricViolet
                        )
                    }
                }
            }
            if (chaptersHasMore) {
                item(key = "load_more_chapters_btn") {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 10.dp),
                        horizontalArrangement = Arrangement.Center
                    ) {
                        OutlinedButton(
                            onClick = { viewModel.loadMoreChaptersFromSupabase(currentManga.id, chapters.size) },
                            enabled = !isLoadingMoreChapters,
                            border = BorderStroke(1.dp, AuroraCyan.copy(alpha = 0.6f)),
                            modifier = Modifier.testTag("detail_load_more_chapters")
                        ) {
                            if (isLoadingMoreChapters) {
                                CircularProgressIndicator(
                                    color = AuroraCyan,
                                    strokeWidth = 2.dp,
                                    modifier = Modifier.size(16.dp)
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                            }
                            Text(strings.loadMore, color = AuroraCyan)
                        }
                    }
                }
            }
        }

        // Similar Manga
        if (similar.isNotEmpty()) {
            item {
                Spacer(modifier = Modifier.height(16.dp))
                SectionHeader(
                    title = strings.similarManga,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)
                )
                LazyRow(
                    contentPadding = PaddingValues(horizontal = 16.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    items(similar, key = { it.id }) { m ->
                        MangaCoverCard(
                            manga = m,
                            chapterCountOverride = ChapterOrdering.effectiveCount(m.chaptersCount, chapterCounts, m.id),
                            onClick = { onOpenManga(m.id) },
                            modifier = Modifier.width(136.dp)
                        )
                    }
                }
            }
        }

        // Comments Section
        item {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                SectionHeader(title = "${strings.comments} (${comments.size})")
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    OutlinedTextField(
                        value = commentText,
                        onValueChange = { commentText = it },
                        placeholder = { Text(strings.writeComment) },
                        singleLine = true,
                        modifier = Modifier
                            .weight(1f)
                            .testTag("comment_input")
                    )
                    Button(
                        onClick = {
                            if (commentText.isNotBlank()) {
                                viewModel.postComment(currentManga.id, commentText)
                                commentText = ""
                            }
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = ElectricViolet),
                        modifier = Modifier
                            .height(52.dp)
                            .testTag("comment_send_button")
                    ) {
                        Icon(Icons.AutoMirrored.Rounded.Send, contentDescription = strings.send)
                    }
                }
            }
        }

        items(comments, key = { it.id }) { c ->
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = ElevatedObsidian,
                border = BorderStroke(1.dp, HairlineSlate),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 4.dp)
            ) {
                Row(
                    modifier = Modifier.padding(12.dp),
                    verticalAlignment = Alignment.Top,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(c.authorName, style = MaterialTheme.typography.labelLarge, color = AuroraCyan)
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(c.body, style = MaterialTheme.typography.bodyMedium)
                    }
                    if (c.userId == viewModel.currentUserId() || session.isAdminVerified) {
                        IconButton(onClick = { viewModel.deleteComment(c.id) }) {
                            Icon(Icons.Rounded.Delete, contentDescription = strings.delete, tint = StatusCrimson)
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
                    mangaId = currentManga.id,
                    mangaTitle = currentManga.title,
                    chapterId = null,
                    chapterNumber = null,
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
private fun StatMiniPill(label: String, value: String, color: Color, modifier: Modifier = Modifier) {
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = ElevatedObsidian,
        border = BorderStroke(1.dp, HairlineSlate),
        modifier = modifier
    ) {
        Column(
            modifier = Modifier.padding(vertical = 10.dp, horizontal = 8.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text(value, style = MaterialTheme.typography.titleMedium, color = color, fontWeight = FontWeight.Bold)
            Text(label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
fun ReportIssueDialog(
    onDismiss: () -> Unit,
    onSubmit: (String, String) -> Unit
) {
    val strings = LocalAppStrings.current
    var selectedType by remember { mutableStateOf("broken_chapter") }
    var details by remember { mutableStateOf("") }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = ElevatedObsidian,
        title = { Text(strings.reportIssue) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                val options = listOf(
                    "broken_chapter" to strings.reportBrokenChapter,
                    "missing_images" to strings.reportMissingImages,
                    "wrong_info" to strings.reportWrongInfo,
                    "other" to strings.reportOther
                )
                options.forEach { (code, label) ->
                    FilterChip(
                        selected = selectedType == code,
                        onClick = { selectedType = code },
                        label = { Text(label) },
                        modifier = Modifier.fillMaxWidth()
                    )
                }
                OutlinedTextField(
                    value = details,
                    onValueChange = { details = it },
                    label = { Text(strings.reportDetails) },
                    modifier = Modifier.fillMaxWidth()
                )
            }
        },
        confirmButton = {
            Button(onClick = { onSubmit(selectedType, details) }) {
                Text(strings.send)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(strings.cancel)
            }
        }
    )
}

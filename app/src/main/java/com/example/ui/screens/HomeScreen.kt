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
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoStories
import androidx.compose.material.icons.rounded.CloudSync
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.example.R
import com.example.core.AppLanguage
import com.example.core.ChapterOrdering
import com.example.core.LocalAppLanguage
import com.example.core.LocalAppStrings
import com.example.core.SafeJson
import com.example.data.local.CategoryEntity
import com.example.data.local.ChapterEntity
import com.example.data.local.MangaEntity
import com.example.data.local.ReadingHistoryEntity
import com.example.data.repository.MangaRepository
import com.example.data.repository.SyncState
import com.example.ui.components.ConnectionStatusPill
import com.example.ui.components.EmptyArtworkState
import com.example.ui.components.MangaCoverCard
import com.example.ui.components.SectionHeader
import com.example.ui.components.SkeletonBox
import com.example.ui.theme.AuroraCyan
import com.example.ui.theme.ElectricViolet
import com.example.ui.theme.ElevatedObsidian
import com.example.ui.theme.HairlineSlate
import com.example.ui.theme.ObsidianBlack
import com.example.ui.theme.SapphireBlue
import com.example.ui.theme.StatusAmber
import com.example.ui.theme.VoidCharcoal

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HomeScreen(
    mangaList: List<MangaEntity>,
    latestChapters: List<ChapterEntity>,
    categories: List<CategoryEntity>,
    history: List<ReadingHistoryEntity>,
    syncState: SyncState,
    isBusy: Boolean,
    isRefreshing: Boolean,
    isDeveloperAuthorized: Boolean,
    isSessionLoaded: Boolean = true,
    onRetrySync: () -> Unit,
    onPullToRefresh: () -> Unit,
    onOpenManga: (String) -> Unit,
    onOpenReader: (String, String, Int) -> Unit,
    onOpenLibraryWithCategory: (String?) -> Unit,
    onOpenLibraryWithOrigin: (String?) -> Unit = {},
    onOpenAdminSources: () -> Unit,
    chapterCounts: Map<String, Int> = emptyMap()
) {
    val strings = LocalAppStrings.current
    val language = LocalAppLanguage.current
    val previewBanner = if (LocalInspectionMode.current) painterResource(R.drawable.img_hero_banner) else null

    val latest = remember(mangaList) { mangaList.sortedByDescending { it.updatedAt }.take(10) }
    val mostRead = remember(mangaList) { mangaList.sortedByDescending { it.viewsCount }.take(10) }
    val topRated = remember(mangaList) { mangaList.sortedByDescending { it.ratingAvg }.take(10) }
    val ongoing = remember(mangaList) { mangaList.filter { it.status == "ongoing" }.take(10) }
    val completed = remember(mangaList) { mangaList.filter { it.status == "completed" }.take(10) }
    val featured = remember(mangaList) { mangaList.firstOrNull { it.isFeatured } ?: mangaList.firstOrNull() }
    val mangaById = remember(mangaList) { mangaList.associateBy { it.id } }

    PullToRefreshBox(
        isRefreshing = isRefreshing,
        onRefresh = onPullToRefresh,
        modifier = Modifier
            .fillMaxSize()
            .background(ObsidianBlack)
    ) {
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .background(ObsidianBlack),
            contentPadding = PaddingValues(bottom = 100.dp),
            verticalArrangement = Arrangement.spacedBy(20.dp)
        ) {
        // Brand Header + Status
        item {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 12.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column {
                    Text(
                        text = strings.appName,
                        style = MaterialTheme.typography.headlineLarge,
                        color = MaterialTheme.colorScheme.onBackground,
                        fontWeight = FontWeight.ExtraBold
                    )
                    Text(
                        text = strings.tagline,
                        style = MaterialTheme.typography.labelMedium,
                        color = AuroraCyan
                    )
                }
                if (isSessionLoaded && isDeveloperAuthorized) {
                    ConnectionStatusPill(syncState = syncState, onRetry = onRetrySync)
                }
            }
        }

        // Luxury Hero Banner
        item {
            Card(
                shape = RoundedCornerShape(24.dp),
                border = BorderStroke(1.dp, ElectricViolet.copy(alpha = 0.35f)),
                colors = CardDefaults.cardColors(containerColor = VoidCharcoal),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp)
                    .testTag("home_hero_banner")
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .aspectRatio(16f / 10f)
                ) {
                    val heroImageModel: Any = SafeJson.safeImageUrl(featured?.bannerUrl)
                        .ifBlank { SafeJson.safeImageUrl(featured?.coverUrl) }
                        .ifBlank { R.drawable.img_hero_banner }
                    AsyncImage(
                        model = heroImageModel,
                        contentDescription = stringResource(R.string.cd_hero_banner),
                        placeholder = previewBanner,
                        error = previewBanner,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize()
                    )
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(
                                Brush.verticalGradient(
                                    colors = listOf(
                                        ObsidianBlack.copy(alpha = 0.15f),
                                        ObsidianBlack.copy(alpha = 0.72f),
                                        ObsidianBlack.copy(alpha = 0.96f)
                                    )
                                )
                            )
                    )
                    Column(
                        modifier = Modifier
                            .align(Alignment.BottomStart)
                            .padding(18.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            text = featured?.title ?: strings.heroTitle,
                            style = MaterialTheme.typography.headlineMedium,
                            color = Color.White,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = featured?.description?.ifBlank { strings.heroSubtitle } ?: strings.heroSubtitle,
                            style = MaterialTheme.typography.bodyMedium,
                            color = Color.White.copy(alpha = 0.85f),
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            Button(
                                onClick = {
                                    if (featured != null) onOpenManga(featured.id)
                                    else onOpenLibraryWithCategory(null)
                                },
                                colors = ButtonDefaults.buttonColors(containerColor = ElectricViolet),
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier.testTag("hero_primary_button")
                            ) {
                                Icon(Icons.Rounded.PlayArrow, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(modifier = Modifier.width(4.dp))
                                Text(if (featured != null) strings.startReading else strings.heroActionExplore)
                            }
                            if (isDeveloperAuthorized) {
                                OutlinedButton(
                                    onClick = onOpenAdminSources,
                                    border = BorderStroke(1.dp, AuroraCyan.copy(alpha = 0.55f)),
                                    shape = RoundedCornerShape(12.dp),
                                    modifier = Modifier.testTag("hero_sources_button")
                                ) {
                                    Icon(
                                        Icons.Rounded.CloudSync,
                                        contentDescription = null,
                                        tint = AuroraCyan,
                                        modifier = Modifier.size(18.dp)
                                    )
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text(strings.heroActionSources, color = Color.White)
                                }
                            }
                        }
                    }
                }
            }
        }

        // Honest Supabase Config / Connection Notice
        if (syncState is SyncState.Disconnected) {
            item {
                Card(
                    shape = RoundedCornerShape(18.dp),
                    colors = CardDefaults.cardColors(containerColor = StatusAmber.copy(alpha = 0.08f)),
                    border = BorderStroke(1.dp, StatusAmber.copy(alpha = 0.35f)),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp)
                ) {
                    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(
                            text = if (syncState.isMissingKey) strings.supabaseNotConfigured else "تنبيه الاتصال بـ Supabase",
                            style = MaterialTheme.typography.titleMedium,
                            color = StatusAmber
                        )
                        Text(
                            text = if (syncState.isMissingKey) strings.supabaseSetupHint else syncState.reason,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }

        // Origin Quick Filters (Manga JP / Manhwa KR / Manhua CN)
        item {
            LazyRow(
                contentPadding = PaddingValues(horizontal = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                val origins = listOf(
                    null to strings.filterAll,
                    "JP" to strings.originMangaJp,
                    "KR" to strings.originManhwaKr,
                    "CN" to strings.originManhuaCn
                )
                items(origins) { (code, label) ->
                    FilterChip(
                        selected = false,
                        onClick = { onOpenLibraryWithOrigin(code) },
                        label = { Text(label) },
                        colors = FilterChipDefaults.filterChipColors(
                            containerColor = ElevatedObsidian,
                            labelColor = MaterialTheme.colorScheme.onSurface
                        ),
                        border = FilterChipDefaults.filterChipBorder(
                            enabled = true,
                            selected = false,
                            borderColor = SapphireBlue.copy(alpha = 0.45f)
                        ),
                        modifier = Modifier.testTag("home_origin_${code ?: "all"}")
                    )
                }
            }
        }

        // Categories Row
        if (categories.isNotEmpty()) {
            item {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    SectionHeader(
                        title = strings.sectionCategories,
                        actionLabel = strings.seeAll,
                        onAction = { onOpenLibraryWithCategory(null) },
                        modifier = Modifier.padding(horizontal = 16.dp)
                    )
                    val safeCategories = remember(categories) { categories.distinctBy { it.id } }
                    LazyRow(
                        contentPadding = PaddingValues(horizontal = 16.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        items(safeCategories, key = { it.id }) { cat ->
                            val label = when (language) {
                                AppLanguage.AR -> cat.nameAr
                                AppLanguage.EN -> cat.nameEn
                                AppLanguage.FR -> cat.nameFr
                            }
                            FilterChip(
                                selected = false,
                                onClick = { onOpenLibraryWithCategory(cat.slug) },
                                label = { Text(label) },
                                colors = FilterChipDefaults.filterChipColors(
                                    containerColor = ElevatedObsidian,
                                    labelColor = MaterialTheme.colorScheme.onSurface
                                ),
                                border = FilterChipDefaults.filterChipBorder(
                                    enabled = true,
                                    selected = false,
                                    borderColor = HairlineSlate
                                ),
                                modifier = Modifier.testTag("home_category_${cat.slug}")
                            )
                        }
                    }
                }
            }
        }

        // Continue Reading Carousel
        val activeHistory = history.filter { mangaById.containsKey(it.mangaId) }
        if (activeHistory.isNotEmpty()) {
            item {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    SectionHeader(
                        title = strings.sectionContinueReading,
                        modifier = Modifier.padding(horizontal = 16.dp)
                    )
                    val safeActiveHistory = remember(activeHistory) { activeHistory.distinctBy { it.mangaId } }
                    LazyRow(
                        contentPadding = PaddingValues(horizontal = 16.dp),
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        items(safeActiveHistory, key = { it.mangaId }) { hist ->
                            val manga = mangaById[hist.mangaId] ?: return@items
                            val safeProgress = if (hist.progressPercent.isFinite()) hist.progressPercent.coerceIn(0f, 1f) else 0f
                            Card(
                                shape = RoundedCornerShape(16.dp),
                                colors = CardDefaults.cardColors(containerColor = ElevatedObsidian),
                                border = BorderStroke(1.dp, HairlineSlate),
                                modifier = Modifier
                                    .width(240.dp)
                                    .clickable {
                                        onOpenReader(hist.mangaId, hist.chapterId, hist.lastPage.coerceAtLeast(1))
                                    }
                                    .testTag("continue_card_${hist.mangaId}")
                            ) {
                                Row(
                                    modifier = Modifier.padding(10.dp),
                                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    AsyncImage(
                                        model = SafeJson.safeImageUrl(manga.coverUrl).ifBlank { null },
                                        contentDescription = manga.title,
                                        contentScale = ContentScale.Crop,
                                        modifier = Modifier
                                            .size(width = 54.dp, height = 74.dp)
                                            .clip(RoundedCornerShape(10.dp))
                                            .background(VoidCharcoal)
                                    )
                                    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                        Text(
                                            text = manga.title,
                                            style = MaterialTheme.typography.titleMedium,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        Text(
                                            text = "${strings.chapters} ${MangaRepository.formatChapterNumber(hist.chapterNumber)} · ${strings.pageLabel} ${hist.lastPage}/${hist.totalPages.coerceAtLeast(1)}",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = AuroraCyan
                                        )
                                        LinearProgressIndicator(
                                            progress = { safeProgress },
                                            color = ElectricViolet,
                                            trackColor = HairlineSlate,
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .height(5.dp)
                                                .clip(RoundedCornerShape(4.dp))
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        // Loading Skeleton when syncing empty library
        if (isBusy && mangaList.isEmpty()) {
            item {
                LazyRow(
                    contentPadding = PaddingValues(horizontal = 16.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    items(4) {
                        SkeletonBox(modifier = Modifier.size(width = 148.dp, height = 220.dp))
                    }
                }
            }
        }

        // Honest empty state when no published manga exist yet
        if (!isBusy && mangaList.isEmpty()) {
            item {
                EmptyArtworkState(
                    drawableRes = R.drawable.img_empty_library,
                    title = strings.emptyLibraryTitle,
                    body = strings.emptyLibraryBody,
                    primaryActionLabel = if (isDeveloperAuthorized) strings.heroActionSources else strings.syncNow,
                    onPrimaryAction = if (isDeveloperAuthorized) onOpenAdminSources else onPullToRefresh,
                    secondaryActionLabel = strings.retryConnection,
                    onSecondaryAction = onRetrySync,
                    modifier = Modifier.padding(horizontal = 16.dp)
                )
            }
        }

        // Carousels when published titles exist
        if (latest.isNotEmpty()) {
            item {
                MangaCarouselSection(
                    title = strings.sectionLatest,
                    items = latest,
                    chapterCounts = chapterCounts,
                    onSeeAll = { onOpenLibraryWithCategory(null) },
                    onOpenManga = onOpenManga
                )
            }
        }

        if (mostRead.isNotEmpty()) {
            item {
                MangaCarouselSection(
                    title = strings.sectionMostRead,
                    items = mostRead,
                    chapterCounts = chapterCounts,
                    onSeeAll = { onOpenLibraryWithCategory(null) },
                    onOpenManga = onOpenManga
                )
            }
        }

        if (topRated.isNotEmpty()) {
            item {
                MangaCarouselSection(
                    title = strings.sectionTopRated,
                    items = topRated,
                    chapterCounts = chapterCounts,
                    onSeeAll = { onOpenLibraryWithCategory(null) },
                    onOpenManga = onOpenManga
                )
            }
        }

        if (ongoing.isNotEmpty()) {
            item {
                MangaCarouselSection(
                    title = strings.sectionOngoing,
                    items = ongoing,
                    chapterCounts = chapterCounts,
                    onSeeAll = { onOpenLibraryWithCategory(null) },
                    onOpenManga = onOpenManga
                )
            }
        }

        if (completed.isNotEmpty()) {
            item {
                MangaCarouselSection(
                    title = strings.sectionCompleted,
                    items = completed,
                    chapterCounts = chapterCounts,
                    onSeeAll = { onOpenLibraryWithCategory(null) },
                    onOpenManga = onOpenManga
                )
            }
        }

        if (latestChapters.isNotEmpty()) {
            item {
                Column(
                    modifier = Modifier.padding(horizontal = 16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    SectionHeader(title = strings.sectionLatestChapters)
                    latestChapters.take(8).forEach { ch ->
                        val parent = mangaById[ch.mangaId]
                        Surface(
                            shape = RoundedCornerShape(14.dp),
                            color = ElevatedObsidian,
                            border = BorderStroke(1.dp, HairlineSlate),
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { onOpenReader(ch.mangaId, ch.id, 1) }
                                .testTag("latest_chapter_${ch.id}")
                        ) {
                            Row(
                                modifier = Modifier.padding(12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                Surface(
                                    shape = RoundedCornerShape(10.dp),
                                    color = ElectricViolet.copy(alpha = 0.16f),
                                    modifier = Modifier.size(44.dp)
                                ) {
                                    Box(contentAlignment = Alignment.Center) {
                                        Icon(Icons.Rounded.AutoStories, contentDescription = null, tint = ElectricViolet)
                                    }
                                }
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = parent?.title ?: ch.mangaId.take(8),
                                        style = MaterialTheme.typography.titleMedium,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        text = "${strings.chapters} ${MangaRepository.formatChapterNumber(ch.chapterNumber)} · ${ch.title}",
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = AuroraCyan,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                                Text(
                                    text = "${ch.pagesCount}p",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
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

@Composable
private fun MangaCarouselSection(
    title: String,
    items: List<MangaEntity>,
    chapterCounts: Map<String, Int> = emptyMap(),
    onSeeAll: () -> Unit,
    onOpenManga: (String) -> Unit
) {
    val strings = LocalAppStrings.current
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        SectionHeader(
            title = title,
            actionLabel = strings.seeAll,
            onAction = onSeeAll,
            modifier = Modifier.padding(horizontal = 16.dp)
        )
        val safeItems = remember(items) { items.distinctBy { it.id } }
        LazyRow(
            contentPadding = PaddingValues(horizontal = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            items(safeItems, key = { "${title}_${it.id}" }) { manga ->
                MangaCoverCard(
                    manga = manga,
                    chapterCountOverride = ChapterOrdering.effectiveCount(manga.chaptersCount, chapterCounts, manga.id),
                    onClick = { onOpenManga(manga.id) },
                    modifier = Modifier.width(148.dp)
                )
            }
        }
    }
}

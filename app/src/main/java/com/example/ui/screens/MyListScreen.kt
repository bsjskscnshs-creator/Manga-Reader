package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.DoneAll
import androidx.compose.material.icons.rounded.Notifications
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SecondaryTabRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.example.R
import com.example.core.LocalAppStrings
import com.example.data.local.FavoriteEntity
import com.example.data.local.MangaEntity
import com.example.data.local.NotificationEntity
import com.example.data.local.ReadingHistoryEntity
import com.example.data.repository.MangaRepository
import com.example.ui.components.EmptyArtworkState
import com.example.ui.components.MangaCoverCard
import com.example.ui.theme.AuroraCyan
import com.example.ui.theme.ElectricViolet
import com.example.ui.theme.ElevatedObsidian
import com.example.ui.theme.HairlineSlate
import com.example.ui.theme.ObsidianBlack
import com.example.ui.theme.VoidCharcoal

@Composable
fun MyListScreen(
    mangaList: List<MangaEntity>,
    favorites: List<FavoriteEntity>,
    history: List<ReadingHistoryEntity>,
    notifications: List<NotificationEntity>,
    onOpenManga: (String) -> Unit,
    onOpenReader: (String, String, Int) -> Unit,
    onClearHistory: () -> Unit,
    onMarkNotificationRead: (String) -> Unit,
    onMarkAllRead: () -> Unit,
    chapterCounts: Map<String, Int> = emptyMap()
) {
    val strings = LocalAppStrings.current
    var selectedTab by remember { mutableIntStateOf(0) }
    val mangaById = remember(mangaList) { mangaList.associateBy { it.id } }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(ObsidianBlack)
    ) {
        Text(
            text = strings.navMyList,
            style = MaterialTheme.typography.headlineLarge,
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp)
        )

        SecondaryTabRow(
            selectedTabIndex = selectedTab,
            containerColor = VoidCharcoal,
            contentColor = ElectricViolet
        ) {
            listOf(
                strings.tabFavorites,
                strings.tabFollowing,
                strings.tabHistory,
                strings.tabNotifications
            ).forEachIndexed { idx, label ->
                Tab(
                    selected = selectedTab == idx,
                    onClick = { selectedTab = idx },
                    text = { Text(label, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                    modifier = Modifier.testTag("mylist_tab_$idx")
                )
            }
        }

        Spacer(modifier = Modifier.height(10.dp))

        when (selectedTab) {
            0 -> {
                val favManga = favorites.filter { it.isFavorite }.mapNotNull { mangaById[it.mangaId] }
                if (favManga.isEmpty()) {
                    EmptyArtworkState(
                        drawableRes = R.drawable.img_empty_library,
                        title = strings.emptyFavorites,
                        body = strings.emptyLibraryBody,
                        modifier = Modifier.padding(16.dp)
                    )
                } else {
                    LazyVerticalGrid(
                        columns = GridCells.Adaptive(152.dp),
                        contentPadding = PaddingValues(16.dp),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        items(favManga, key = { it.id }) { m ->
                            MangaCoverCard(
                                manga = m,
                                chapterCountOverride = com.example.core.ChapterOrdering.effectiveCount(m.chaptersCount, chapterCounts, m.id),
                                onClick = { onOpenManga(m.id) }
                            )
                        }
                    }
                }
            }

            1 -> {
                val followedManga = favorites.filter { it.isFollowing }.mapNotNull { mangaById[it.mangaId] }
                if (followedManga.isEmpty()) {
                    EmptyArtworkState(
                        drawableRes = R.drawable.img_empty_library,
                        title = strings.tabFollowing,
                        body = strings.emptyFavorites,
                        modifier = Modifier.padding(16.dp)
                    )
                } else {
                    LazyVerticalGrid(
                        columns = GridCells.Adaptive(152.dp),
                        contentPadding = PaddingValues(16.dp),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        items(followedManga, key = { it.id }) { m ->
                            MangaCoverCard(
                                manga = m,
                                chapterCountOverride = com.example.core.ChapterOrdering.effectiveCount(m.chaptersCount, chapterCounts, m.id),
                                onClick = { onOpenManga(m.id) }
                            )
                        }
                    }
                }
            }

            2 -> {
                if (history.isEmpty()) {
                    EmptyArtworkState(
                        drawableRes = R.drawable.img_empty_library,
                        title = strings.emptyHistory,
                        body = strings.emptyLibraryBody,
                        modifier = Modifier.padding(16.dp)
                    )
                } else {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp),
                        horizontalArrangement = Arrangement.End
                    ) {
                        TextButton(onClick = onClearHistory, modifier = Modifier.testTag("clear_history_btn")) {
                            Text(strings.clearHistory, color = MaterialTheme.colorScheme.error)
                        }
                    }
                    LazyColumn(
                        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 100.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        items(history, key = { it.mangaId }) { h ->
                            val manga = mangaById[h.mangaId]
                            Card(
                                shape = RoundedCornerShape(16.dp),
                                colors = CardDefaults.cardColors(containerColor = ElevatedObsidian),
                                border = BorderStroke(1.dp, HairlineSlate),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable { onOpenReader(h.mangaId, h.chapterId, h.lastPage) }
                            ) {
                                Row(
                                    modifier = Modifier.padding(12.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                                ) {
                                    AsyncImage(
                                        model = manga?.coverUrl?.ifBlank { null },
                                        contentDescription = manga?.title,
                                        contentScale = ContentScale.Crop,
                                        modifier = Modifier
                                            .size(width = 56.dp, height = 78.dp)
                                            .clip(RoundedCornerShape(10.dp))
                                            .background(VoidCharcoal)
                                    )
                                    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                        Text(
                                            text = manga?.title ?: h.mangaId.take(8),
                                            style = MaterialTheme.typography.titleMedium,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        Text(
                                            text = "${strings.chapters} ${MangaRepository.formatChapterNumber(h.chapterNumber)} · ${strings.pageLabel} ${h.lastPage}/${h.totalPages}",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = AuroraCyan
                                        )
                                        LinearProgressIndicator(
                                            progress = { h.progressPercent.coerceIn(0f, 1f) },
                                            color = ElectricViolet,
                                            trackColor = HairlineSlate,
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .height(5.dp)
                                                .clip(RoundedCornerShape(4.dp))
                                        )
                                    }
                                    Icon(Icons.Rounded.PlayArrow, contentDescription = null, tint = ElectricViolet)
                                }
                            }
                        }
                    }
                }
            }

            else -> {
                if (notifications.isEmpty()) {
                    EmptyArtworkState(
                        drawableRes = R.drawable.img_empty_source,
                        title = strings.emptyNotifications,
                        body = strings.signedOutHint,
                        modifier = Modifier.padding(16.dp)
                    )
                } else {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp),
                        horizontalArrangement = Arrangement.End
                    ) {
                        TextButton(onClick = onMarkAllRead, modifier = Modifier.testTag("mark_all_read_btn")) {
                            Icon(Icons.Rounded.DoneAll, contentDescription = null, modifier = Modifier.size(18.dp))
                            Text(" ${strings.markAllRead}")
                        }
                    }
                    LazyColumn(
                        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 100.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        items(notifications, key = { it.id }) { n ->
                            Surface(
                                shape = RoundedCornerShape(14.dp),
                                color = if (n.isRead) ElevatedObsidian else ElectricViolet.copy(alpha = 0.14f),
                                border = BorderStroke(1.dp, if (n.isRead) HairlineSlate else ElectricViolet.copy(alpha = 0.45f)),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable {
                                        onMarkNotificationRead(n.id)
                                        if (n.mangaId != null) onOpenManga(n.mangaId)
                                    }
                            ) {
                                Row(
                                    modifier = Modifier.padding(14.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                                ) {
                                    Icon(Icons.Rounded.Notifications, contentDescription = null, tint = AuroraCyan)
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(n.title, style = MaterialTheme.typography.titleMedium)
                                        Text(n.body, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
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

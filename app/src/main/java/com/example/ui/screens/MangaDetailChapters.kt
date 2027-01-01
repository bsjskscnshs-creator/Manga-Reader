package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.DownloadDone
import androidx.compose.material.icons.rounded.DownloadForOffline
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material.icons.rounded.NotificationsNone
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.SwapVert
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.example.core.AppStrings
import com.example.core.ChapterOrdering
import com.example.core.SafeJson
import com.example.data.local.ChapterEntity
import com.example.ui.components.StatusBadge
import com.example.ui.theme.AuroraCyan
import com.example.ui.theme.ElectricViolet
import com.example.ui.theme.ElevatedObsidian
import com.example.ui.theme.HairlineSlate
import com.example.ui.theme.StatusAmber
import com.example.ui.theme.StatusEmerald

/**
 * Toolbar inside the "الفصول" tab:
 * (1) Search chapters input, (2) Sort asc/desc toggle, (3) Multi-download button.
 */
@Composable
internal fun ChaptersTabToolbar(
    strings: AppStrings,
    searchQuery: String,
    chapterSortAsc: Boolean,
    chapterArabicOnly: Boolean,
    isMultiSelectMode: Boolean,
    selectedCount: Int,
    isBatchDownloading: Boolean,
    onSearchChange: (String) -> Unit,
    onToggleSort: () -> Unit,
    onToggleArabicOnly: (Boolean) -> Unit,
    onToggleMultiSelect: () -> Unit,
    onDownloadSelected: () -> Unit,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 6.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        // Top row: Search field + Sort + Multi-download icons
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            OutlinedTextField(
                value = searchQuery,
                onValueChange = onSearchChange,
                placeholder = {
                    Text(
                        text = strings.searchChaptersHint,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        style = MaterialTheme.typography.bodyMedium
                    )
                },
                leadingIcon = {
                    Icon(
                        imageVector = Icons.Rounded.Search,
                        contentDescription = null,
                        tint = AuroraCyan,
                        modifier = Modifier.size(20.dp)
                    )
                },
                trailingIcon = {
                    if (searchQuery.isNotEmpty()) {
                        IconButton(onClick = { onSearchChange("") }) {
                            Icon(
                                imageVector = Icons.Rounded.Close,
                                contentDescription = strings.cancel,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }
                },
                singleLine = true,
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier
                    .weight(1f)
                    .testTag("detail_chapters_search")
            )

            Surface(
                shape = RoundedCornerShape(12.dp),
                color = ElevatedObsidian,
                border = BorderStroke(1.dp, HairlineSlate)
            ) {
                IconButton(
                    onClick = onToggleSort,
                    modifier = Modifier.testTag("detail_ch_sort_toggle")
                ) {
                    Icon(
                        imageVector = Icons.Rounded.SwapVert,
                        contentDescription = if (chapterSortAsc) strings.sortOldestFirst else strings.sortNewestFirst,
                        tint = AuroraCyan
                    )
                }
            }

            Surface(
                shape = RoundedCornerShape(12.dp),
                color = if (isMultiSelectMode) ElectricViolet.copy(alpha = 0.22f) else ElevatedObsidian,
                border = BorderStroke(1.dp, if (isMultiSelectMode) ElectricViolet else HairlineSlate)
            ) {
                IconButton(
                    onClick = onToggleMultiSelect,
                    modifier = Modifier.testTag("detail_multi_download_toggle")
                ) {
                    Icon(
                        imageVector = if (isMultiSelectMode) Icons.Rounded.Close else Icons.Rounded.DownloadForOffline,
                        contentDescription = strings.multiDownload,
                        tint = if (isMultiSelectMode) ElectricViolet else AuroraCyan
                    )
                }
            }
        }

        // Language chips + sort indicator
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            FilterChip(
                selected = chapterArabicOnly,
                onClick = { onToggleArabicOnly(true) },
                label = { Text(strings.filterArabicOnly, maxLines = 1) },
                modifier = Modifier
                    .heightIn(min = 48.dp)
                    .testTag("detail_ch_lang_ar")
            )
            FilterChip(
                selected = !chapterArabicOnly,
                onClick = { onToggleArabicOnly(false) },
                label = { Text(strings.filterAll, maxLines = 1) },
                modifier = Modifier
                    .heightIn(min = 48.dp)
                    .testTag("detail_ch_lang_all")
            )
            Spacer(modifier = Modifier.weight(1f))
            Text(
                text = if (chapterSortAsc) strings.sortOldestFirst else strings.sortNewestFirst,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1
            )
        }

        // Active multi-download action bar
        if (isMultiSelectMode) {
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = ElectricViolet.copy(alpha = 0.14f),
                border = BorderStroke(1.dp, ElectricViolet.copy(alpha = 0.45f)),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = "${strings.multiDownload} ($selectedCount)",
                        style = MaterialTheme.typography.labelLarge,
                        color = Color.White,
                        fontWeight = FontWeight.SemiBold
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(
                            onClick = onToggleMultiSelect,
                            border = BorderStroke(1.dp, HairlineSlate),
                            modifier = Modifier.heightIn(min = 48.dp)
                        ) {
                            Text(strings.cancelMultiDownload, color = Color.White, maxLines = 1)
                        }
                        Button(
                            onClick = onDownloadSelected,
                            enabled = selectedCount > 0 && !isBatchDownloading,
                            colors = ButtonDefaults.buttonColors(containerColor = ElectricViolet),
                            modifier = Modifier
                                .heightIn(min = 48.dp)
                                .testTag("detail_download_selected_btn")
                        ) {
                            if (isBatchDownloading) {
                                CircularProgressIndicator(
                                    color = Color.White,
                                    strokeWidth = 2.dp,
                                    modifier = Modifier.size(16.dp)
                                )
                            } else {
                                Icon(Icons.Rounded.Download, contentDescription = null, modifier = Modifier.size(18.dp))
                            }
                            Spacer(modifier = Modifier.width(4.dp))
                            Text(strings.downloadSelectedChapters, maxLines = 1)
                        }
                    }
                }
            }
        }
    }
}

/**
 * Redesigned chapter row:
 * - Small manga cover thumbnail
 * - Chapter number (+ title) & publish date
 * - 3 quick action icons on the left (48dp touch targets):
 *   (1) Eye icon: mark read / unread
 *   (2) Bell icon: toggle chapter notifications / follow
 *   (3) Download icon: cache chapter pages with progress/done state
 */
@Composable
internal fun DetailChapterRow(
    chapter: ChapterEntity,
    coverUrl: String,
    publishDate: String,
    strings: AppStrings,
    isLastRead: Boolean,
    isRead: Boolean,
    isFollowingAlerts: Boolean,
    isDownloaded: Boolean,
    downloadProgress: Float?,
    isMultiSelectMode: Boolean,
    isSelected: Boolean,
    onClick: () -> Unit,
    onToggleRead: () -> Unit,
    onToggleAlerts: () -> Unit,
    onDownload: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = when {
            isSelected -> ElectricViolet.copy(alpha = 0.22f)
            isLastRead -> ElectricViolet.copy(alpha = 0.14f)
            isRead -> ElevatedObsidian.copy(alpha = 0.62f)
            else -> ElevatedObsidian
        },
        border = BorderStroke(
            1.dp,
            when {
                isSelected -> ElectricViolet
                isLastRead -> ElectricViolet.copy(alpha = 0.8f)
                isRead -> StatusEmerald.copy(alpha = 0.35f)
                else -> HairlineSlate
            }
        ),
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 4.dp)
            .clickable { onClick() }
            .testTag("chapter_item_${chapter.id}")
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 10.dp, end = 4.dp, top = 8.dp, bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            if (isMultiSelectMode) {
                Checkbox(
                    checked = isSelected,
                    onCheckedChange = { onClick() }
                )
            }

            // Small manga cover thumbnail
            AsyncImage(
                model = SafeJson.safeImageUrl(coverUrl).ifBlank { null },
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .size(width = 44.dp, height = 62.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .background(HairlineSlate.copy(alpha = 0.35f))
            )

            // Chapter number + publish date
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(3.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text(
                        text = "${strings.chapterDropdownLabel} ${ChapterOrdering.formatNumber(chapter.chapterNumber)}",
                        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                        color = when {
                            isLastRead -> AuroraCyan
                            isRead -> Color.White.copy(alpha = 0.68f)
                            else -> Color.White
                        },
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    if (isRead) {
                        StatusBadge(label = strings.chapterReadBadge, color = StatusEmerald)
                    }
                }
                if (chapter.title.isNotBlank()) {
                    Text(
                        text = chapter.title,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Text(
                    text = buildList {
                        if (publishDate.isNotBlank()) add(publishDate)
                        if (chapter.pagesCount > 0) add("${chapter.pagesCount} ${strings.pageLabel}")
                        if (chapter.language.isNotBlank()) add(chapter.language.uppercase())
                    }.joinToString(" · "),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.85f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            // 3 Quick action icons on the left (full 48dp touch targets)
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(0.dp)
            ) {
                // 1) Eye icon — mark read / unread
                IconButton(
                    onClick = onToggleRead,
                    modifier = Modifier.testTag("chapter_eye_${chapter.id}")
                ) {
                    Icon(
                        imageVector = if (isRead) Icons.Rounded.VisibilityOff else Icons.Rounded.Visibility,
                        contentDescription = if (isRead) strings.markAsUnread else strings.markAsRead,
                        tint = if (isRead) StatusEmerald else Color.White.copy(alpha = 0.72f),
                        modifier = Modifier.size(20.dp)
                    )
                }

                // 2) Bell icon — toggle chapter alert notifications
                IconButton(
                    onClick = onToggleAlerts,
                    modifier = Modifier.testTag("chapter_bell_${chapter.id}")
                ) {
                    Icon(
                        imageVector = if (isFollowingAlerts) Icons.Rounded.NotificationsActive else Icons.Rounded.NotificationsNone,
                        contentDescription = if (isFollowingAlerts) strings.chapterAlertsOn else strings.chapterAlertsOff,
                        tint = if (isFollowingAlerts) StatusAmber else Color.White.copy(alpha = 0.72f),
                        modifier = Modifier.size(20.dp)
                    )
                }

                // 3) Download icon — cache chapter pages with visual progress / done state
                IconButton(
                    onClick = onDownload,
                    enabled = downloadProgress == null,
                    modifier = Modifier.testTag("chapter_download_${chapter.id}")
                ) {
                    when {
                        downloadProgress != null -> {
                            CircularProgressIndicator(
                                progress = { downloadProgress.coerceIn(0.05f, 1f) },
                                color = AuroraCyan,
                                strokeWidth = 2.5.dp,
                                strokeCap = StrokeCap.Round,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                        isDownloaded -> {
                            Icon(
                                imageVector = Icons.Rounded.DownloadDone,
                                contentDescription = strings.downloadedBadge,
                                tint = StatusEmerald,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                        else -> {
                            Icon(
                                imageVector = Icons.Rounded.Download,
                                contentDescription = strings.downloadChapter,
                                tint = AuroraCyan,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                    }
                }
            }
        }
    }
}

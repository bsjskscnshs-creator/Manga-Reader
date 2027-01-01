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
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.rounded.Brightness6
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.DownloadDone
import androidx.compose.material.icons.rounded.Flag
import androidx.compose.material.icons.rounded.HighQuality
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material.icons.rounded.SwapVert
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.core.AppStrings
import com.example.core.ChapterOrdering
import com.example.core.ReaderMode
import com.example.data.local.ChapterEntity
import com.example.ui.theme.AuroraCyan
import com.example.ui.theme.ElectricViolet
import com.example.ui.theme.ElevatedObsidian
import com.example.ui.theme.HairlineSlate
import com.example.ui.theme.ObsidianBlack
import com.example.ui.theme.StatusAmber
import com.example.ui.theme.StatusEmerald

/**
 * Tiny, very transparent bottom-center page indicator visible during normal fullscreen reading.
 */
@Composable
internal fun ReaderBottomPagePill(
    currentPage: Int,
    totalPages: Int,
    modifier: Modifier = Modifier
) {
    val safeTotal = totalPages.coerceAtLeast(1)
    val safePage = currentPage.coerceIn(1, safeTotal)
    Surface(
        shape = RoundedCornerShape(50),
        color = Color.Black.copy(alpha = 0.48f),
        border = BorderStroke(0.5.dp, Color.White.copy(alpha = 0.16f)),
        modifier = modifier
            .navigationBarsPadding()
            .padding(bottom = 12.dp)
            .testTag("reader_page_pill")
    ) {
        CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
            Text(
                text = "$safePage / $safeTotal",
                style = MaterialTheme.typography.labelSmall.copy(
                    fontSize = 11.sp,
                    fontWeight = FontWeight.SemiBold,
                    fontFeatureSettings = "tnum"
                ),
                color = Color.White.copy(alpha = 0.88f),
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp)
            )
        }
    }
}

/**
 * Centered circular progress indicator displaying exact loading percentage (e.g., 54%).
 */
@Composable
internal fun ReaderPercentageLoader(
    progressPercent: Int,
    label: String,
    modifier: Modifier = Modifier
) {
    val safePct = progressPercent.coerceIn(0, 100)
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(20.dp))
            .background(ObsidianBlack.copy(alpha = 0.88f))
            .padding(horizontal = 28.dp, vertical = 24.dp)
            .testTag("reader_percentage_loader"),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Box(contentAlignment = Alignment.Center, modifier = Modifier.size(84.dp)) {
            CircularProgressIndicator(
                progress = { 1f },
                color = HairlineSlate,
                strokeWidth = 5.dp,
                modifier = Modifier.size(84.dp)
            )
            CircularProgressIndicator(
                progress = { safePct / 100f },
                color = ElectricViolet,
                strokeWidth = 5.dp,
                strokeCap = StrokeCap.Round,
                modifier = Modifier.size(84.dp)
            )
            Text(
                text = "$safePct%",
                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                color = Color.White
            )
        }
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            color = AuroraCyan.copy(alpha = 0.9f),
            maxLines = 1
        )
    }
}

/**
 * Semi-transparent dark overlay top bar (RTL right→left):
 * Back arrow | Title + clickable "الفصل - X ▾" dropdown | 3 action icons on left:
 * (1) Reader/Brightness settings, (2) Auto-scroll Play/Pause, (3) Image display/quality settings.
 */
@Composable
internal fun ReaderTopOverlayBar(
    mangaTitle: String,
    chapterNumberText: String,
    chapterDropdownLabel: String,
    isAutoScrolling: Boolean,
    isVerticalMode: Boolean,
    originalQuality: Boolean,
    onBack: () -> Unit,
    onOpenChapters: () -> Unit,
    onOpenSettings: () -> Unit,
    onToggleAutoScroll: () -> Unit,
    onOpenQuality: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        color = Color.Black.copy(alpha = 0.78f),
        modifier = modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .statusBarsPadding()
                    .padding(horizontal = 4.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(
                    onClick = onBack,
                    modifier = Modifier.testTag("reader_back_button")
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                        contentDescription = stringResource(R.string.cd_back),
                        tint = Color.White
                    )
                }

                Column(
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(10.dp))
                        .clickable { onOpenChapters() }
                        .padding(horizontal = 6.dp, vertical = 4.dp)
                        .testTag("reader_chapter_dropdown_trigger")
                ) {
                    Text(
                        text = mangaTitle.ifBlank { "MY MANGA" },
                        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                        color = Color.White,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(2.dp)
                    ) {
                        Text(
                            text = if (chapterNumberText.isNotBlank()) {
                                "$chapterDropdownLabel - $chapterNumberText"
                            } else {
                                chapterDropdownLabel
                            },
                            style = MaterialTheme.typography.labelMedium,
                            color = AuroraCyan,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Icon(
                            imageVector = Icons.Rounded.KeyboardArrowDown,
                            contentDescription = stringResource(R.string.cd_chapters),
                            tint = AuroraCyan,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }

                // 1) Reader & brightness settings
                IconButton(
                    onClick = onOpenSettings,
                    modifier = Modifier.testTag("reader_settings_button")
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Tune,
                        contentDescription = stringResource(R.string.cd_brightness),
                        tint = Color.White
                    )
                }

                // 2) Auto-scroll Play/Pause
                IconButton(
                    onClick = onToggleAutoScroll,
                    enabled = isVerticalMode,
                    modifier = Modifier.testTag("reader_autoscroll_button")
                ) {
                    Icon(
                        imageVector = if (isAutoScrolling) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                        contentDescription = "Auto-scroll",
                        tint = when {
                            !isVerticalMode -> Color.White.copy(alpha = 0.35f)
                            isAutoScrolling -> AuroraCyan
                            else -> Color.White
                        }
                    )
                }

                // 3) Image display & quality settings
                IconButton(
                    onClick = onOpenQuality,
                    modifier = Modifier.testTag("reader_quality_button")
                ) {
                    Icon(
                        imageVector = Icons.Rounded.HighQuality,
                        contentDescription = "Image quality",
                        tint = if (originalQuality) ElectricViolet else Color.White
                    )
                }
            }
            HorizontalDivider(color = Color.White.copy(alpha = 0.08f))
        }
    }
}

/**
 * Semi-transparent dark overlay bottom bar:
 * Flanked by two circular chapter navigation buttons (Prev / Next) with a clean
 * page slider showing current page on the right (in RTL) and total pages on the left.
 */
@Composable
internal fun ReaderBottomOverlayBar(
    currentPage: Int,
    totalPages: Int,
    hasPrevChapter: Boolean,
    hasNextChapter: Boolean,
    prevContentDesc: String,
    nextContentDesc: String,
    onPrevChapter: () -> Unit,
    onNextChapter: () -> Unit,
    onJumpToPage: (Int) -> Unit,
    modifier: Modifier = Modifier
) {
    val safeTotal = totalPages.coerceAtLeast(1)
    val safePage = currentPage.coerceIn(1, safeTotal)

    Surface(
        color = Color.Black.copy(alpha = 0.78f),
        modifier = modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            HorizontalDivider(color = Color.White.copy(alpha = 0.08f))
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .padding(horizontal = 12.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                // First circular button (Right in RTL): Previous chapter
                Surface(
                    shape = CircleShape,
                    color = if (hasPrevChapter) ElevatedObsidian.copy(alpha = 0.92f) else Color.White.copy(alpha = 0.08f),
                    border = BorderStroke(1.dp, if (hasPrevChapter) HairlineSlate else Color.Transparent)
                ) {
                    IconButton(
                        onClick = onPrevChapter,
                        enabled = hasPrevChapter,
                        modifier = Modifier.testTag("reader_prev_chapter")
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                            contentDescription = prevContentDesc,
                            tint = if (hasPrevChapter) Color.White else Color.White.copy(alpha = 0.3f)
                        )
                    }
                }

                // Current page number (Right side of slider in RTL)
                Text(
                    text = safePage.toString(),
                    style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
                    color = AuroraCyan,
                    modifier = Modifier.padding(horizontal = 2.dp)
                )

                // Slider — guard valueRange cleanly & snap integer steps
                Slider(
                    value = safePage.toFloat(),
                    onValueChange = { next ->
                        val target = next.toInt().coerceIn(1, safeTotal)
                        onJumpToPage(target)
                    },
                    enabled = safeTotal > 1,
                    valueRange = 1f..safeTotal.coerceAtLeast(2).toFloat(),
                    steps = if (safeTotal > 2) (safeTotal - 2).coerceAtMost(200) else 0,
                    colors = SliderDefaults.colors(
                        thumbColor = ElectricViolet,
                        activeTrackColor = ElectricViolet,
                        inactiveTrackColor = Color.White.copy(alpha = 0.22f)
                    ),
                    modifier = Modifier
                        .weight(1f)
                        .testTag("reader_page_slider")
                )

                // Total pages number (Left side of slider in RTL)
                Text(
                    text = safeTotal.toString(),
                    style = MaterialTheme.typography.labelLarge,
                    color = Color.White.copy(alpha = 0.85f),
                    modifier = Modifier.padding(horizontal = 2.dp)
                )

                // Second circular button (Left in RTL): Next chapter
                Surface(
                    shape = CircleShape,
                    color = if (hasNextChapter) ElectricViolet else Color.White.copy(alpha = 0.08f),
                    border = BorderStroke(1.dp, if (hasNextChapter) ElectricViolet.copy(alpha = 0.6f) else Color.Transparent)
                ) {
                    IconButton(
                        onClick = onNextChapter,
                        enabled = hasNextChapter,
                        modifier = Modifier.testTag("reader_next_chapter")
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.ArrowForward,
                            contentDescription = nextContentDesc,
                            tint = if (hasNextChapter) Color.White else Color.White.copy(alpha = 0.3f)
                        )
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ReaderSettingsSheet(
    strings: AppStrings,
    currentMode: ReaderMode,
    brightness: Float,
    autoScrollSpeed: Float,
    onSelectMode: (ReaderMode) -> Unit,
    onChangeBrightness: (Float) -> Unit,
    onChangeAutoScrollSpeed: (Float) -> Unit,
    onOpenReport: () -> Unit,
    onDismiss: () -> Unit
) {
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = ElevatedObsidian
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 18.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Text(
                text = strings.readerSettingsTitle,
                style = MaterialTheme.typography.titleLarge,
                color = Color.White
            )

            // Reading Mode Selector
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
                        selected = currentMode == mode,
                        onClick = { onSelectMode(mode) },
                        label = { Text(label, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 48.dp)
                            .testTag("reader_mode_${mode.key}")
                    )
                }
            }

            // Brightness Slider
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(Icons.Rounded.Brightness6, contentDescription = null, tint = StatusAmber, modifier = Modifier.size(18.dp))
                    Text(
                        text = "${strings.brightness}: ${(brightness * 100).toInt()}%",
                        style = MaterialTheme.typography.labelLarge,
                        color = Color.White
                    )
                }
                Slider(
                    value = brightness.coerceIn(0.08f, 1f),
                    onValueChange = onChangeBrightness,
                    valueRange = 0.08f..1f,
                    colors = SliderDefaults.colors(thumbColor = StatusAmber, activeTrackColor = StatusAmber)
                )
            }

            // Auto-scroll speed Slider
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(Icons.Rounded.Speed, contentDescription = null, tint = AuroraCyan, modifier = Modifier.size(18.dp))
                    Text(
                        text = "${strings.autoScrollSpeed}: ${"%.1f".format(autoScrollSpeed)}x",
                        style = MaterialTheme.typography.labelLarge,
                        color = Color.White
                    )
                }
                Slider(
                    value = autoScrollSpeed.coerceIn(0.8f, 5f),
                    onValueChange = onChangeAutoScrollSpeed,
                    valueRange = 0.8f..5f,
                    colors = SliderDefaults.colors(thumbColor = AuroraCyan, activeTrackColor = AuroraCyan)
                )
            }

            OutlinedButton(
                onClick = {
                    onDismiss()
                    onOpenReport()
                },
                border = BorderStroke(1.dp, StatusAmber.copy(alpha = 0.5f)),
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp)
                    .testTag("reader_report_button")
            ) {
                Icon(Icons.Rounded.Flag, contentDescription = null, tint = StatusAmber, modifier = Modifier.size(18.dp))
                Spacer(modifier = Modifier.width(8.dp))
                Text(strings.reportIssue, color = StatusAmber)
            }

            Spacer(modifier = Modifier.height(6.dp))
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ReaderImageQualitySheet(
    strings: AppStrings,
    originalQuality: Boolean,
    onSelectQuality: (Boolean) -> Unit,
    onDismiss: () -> Unit
) {
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = ElevatedObsidian
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 18.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text(
                text = strings.imageDisplayTitle,
                style = MaterialTheme.typography.titleLarge,
                color = Color.White
            )
            Text(
                text = strings.imageQuality,
                style = MaterialTheme.typography.labelLarge,
                color = AuroraCyan
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                FilterChip(
                    selected = !originalQuality,
                    onClick = { onSelectQuality(false) },
                    label = { Text(strings.qualityDataSaver, maxLines = 1) },
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 48.dp)
                        .testTag("reader_quality_saver")
                )
                FilterChip(
                    selected = originalQuality,
                    onClick = { onSelectQuality(true) },
                    label = { Text(strings.qualityOriginal, maxLines = 1) },
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 48.dp)
                        .testTag("reader_quality_original")
                )
            }
            Spacer(modifier = Modifier.height(8.dp))
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ReaderChapterBottomSheet(
    strings: AppStrings,
    chapters: List<ChapterEntity>,
    activeChapterId: String,
    readChapterIds: Set<String>,
    downloadedChapterIds: Set<String>,
    chapterSortAsc: Boolean,
    onToggleSort: () -> Unit,
    onSelectChapter: (String) -> Unit,
    onDismiss: () -> Unit
) {
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = ElevatedObsidian
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 16.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "${strings.chapters} (${chapters.size})",
                    style = MaterialTheme.typography.titleLarge,
                    color = Color.White
                )
                Surface(
                    onClick = onToggleSort,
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
                items(chapters, key = { it.id }) { ch ->
                    val isCurrent = ch.id == activeChapterId
                    val isRead = ch.id in readChapterIds
                    val isDownloaded = ch.id in downloadedChapterIds
                    Surface(
                        onClick = { onSelectChapter(ch.id) },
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
                                    text = "${strings.chapterDropdownLabel} ${ChapterOrdering.formatNumber(ch.chapterNumber)}${if (ch.title.isNotBlank()) " · ${ch.title}" else ""}",
                                    color = if (isRead && !isCurrent) Color.White.copy(alpha = 0.72f) else Color.White,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                if (isDownloaded) {
                                    Icon(
                                        Icons.Rounded.DownloadDone,
                                        contentDescription = strings.downloadedBadge,
                                        tint = StatusEmerald,
                                        modifier = Modifier.size(16.dp)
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
            }
            Spacer(modifier = Modifier.height(10.dp))
        }
    }
}

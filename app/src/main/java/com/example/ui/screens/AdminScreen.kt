package com.example.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.CloudDownload
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.NetworkCheck
import androidx.compose.material.icons.rounded.PlaylistAddCheck
import androidx.compose.material.icons.rounded.PostAdd
import androidx.compose.material.icons.rounded.Sync
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil.compose.AsyncImage
import com.example.R
import com.example.core.LocalAppLanguage
import com.example.core.LocalAppStrings
import com.example.core.StoredSession
import com.example.core.SupabaseConfig
import com.example.core.bulkImportTitle
import com.example.data.importer.SourceRegistry
import com.example.data.local.CategoryEntity
import com.example.data.local.ImportJobEntity
import com.example.data.local.MangaEntity
import com.example.data.local.PendingContentEntity
import com.example.data.local.ReportEntity
import com.example.data.local.SourceEntity
import com.example.ui.MainViewModel
import com.example.ui.components.EmptyArtworkState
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
import com.example.ui.theme.VoidCharcoal

@Composable
fun AdminScreen(
    initialTab: Int = 0,
    viewModel: MainViewModel,
    session: StoredSession,
    allManga: List<MangaEntity>,
    categories: List<CategoryEntity>,
    sources: List<SourceEntity>,
    pendingItems: List<PendingContentEntity>,
    importJobs: List<ImportJobEntity>,
    reports: List<ReportEntity>,
    totalChapters: Int,
    profilesCount: Int,
    pendingCount: Int,
    openReportsCount: Int,
    isBusy: Boolean,
    onGoToProfile: () -> Unit
) {
    val strings = LocalAppStrings.current

    // Strict Developer RBAC gate: ONLY jzhsbbsbskz@gmail.com with verified server-side admin_roles
    if (!session.isDeveloperAuthorized) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .background(ObsidianBlack)
                .padding(20.dp),
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Icon(Icons.Rounded.Lock, contentDescription = null, tint = StatusAmber, modifier = Modifier.size(56.dp))
            Spacer(modifier = Modifier.height(12.dp))
            Text(strings.adminLockedTitle, style = MaterialTheme.typography.headlineMedium)
            Spacer(modifier = Modifier.height(8.dp))
            Text(strings.adminLockedBody, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(modifier = Modifier.height(20.dp))
            Button(
                onClick = onGoToProfile,
                colors = ButtonDefaults.buttonColors(containerColor = ElectricViolet),
                modifier = Modifier.testTag("admin_gate_signin")
            ) {
                Text(strings.signIn)
            }
        }
        return
    }

    var selectedTab by remember(initialTab) { mutableIntStateOf(initialTab) }
    var pendingStatusFilter by remember { mutableStateOf("pending") }
    var editingManga by remember { mutableStateOf<MangaEntity?>(null) }
    var showAddManga by remember { mutableStateOf(false) }
    var addingChapterForMangaId by remember { mutableStateOf<String?>(null) }
    var showAddSource by remember { mutableStateOf(false) }
    var editingPending by remember { mutableStateOf<PendingContentEntity?>(null) }
    var previewingPending by remember { mutableStateOf<PendingContentEntity?>(null) }
    var rejectingPending by remember { mutableStateOf<PendingContentEntity?>(null) }
    var showAddCategory by remember { mutableStateOf(false) }
    var showBulkMangaDex by remember { mutableStateOf(false) }
    val mangaDexTags by viewModel.mangaDexTags.collectAsStateWithLifecycle(initialValue = emptyList())
    val chapterCounts by viewModel.chapterCountsByManga.collectAsStateWithLifecycle(initialValue = emptyMap())
    val isBulkSyncing by viewModel.isBulkSyncingChapters.collectAsStateWithLifecycle(initialValue = false)
    val bulkSyncProgress by viewModel.bulkSyncProgress.collectAsStateWithLifecycle(initialValue = null)
    var bulkSyncArabicOnly by remember { mutableStateOf(false) }
    var selectedMangaIds by remember { mutableStateOf<Set<String>>(emptySet()) }
    var confirmDeleteManga by remember { mutableStateOf<MangaEntity?>(null) }
    var confirmBulkDelete by remember { mutableStateOf(false) }
    val isSelectionMode = selectedMangaIds.isNotEmpty()

    BackHandler(enabled = selectedTab == 1 && isSelectionMode) {
        selectedMangaIds = emptySet()
    }

    val tabs = listOf(
        strings.adminOverview,
        strings.adminManga,
        "${strings.adminPending} ($pendingCount)",
        strings.adminSources,
        "${strings.adminReports} ($openReportsCount)",
        strings.adminCategories,
        strings.adminLogs
    )

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(ObsidianBlack)
    ) {
        Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp)) {
            Text(strings.adminDashboard, style = MaterialTheme.typography.headlineLarge)
            if (!SupabaseConfig.isConfigured) {
                Spacer(modifier = Modifier.height(6.dp))
                StatusBadge(strings.adminLocalPreviewBanner, StatusAmber)
            }
        }

        if (isBusy) {
            LinearProgressIndicator(color = ElectricViolet, modifier = Modifier.fillMaxWidth())
        }

        LazyRow(
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            items(tabs.indices.toList()) { idx ->
                FilterChip(
                    selected = selectedTab == idx,
                    onClick = {
                        selectedTab = idx
                        if (idx != 1) selectedMangaIds = emptySet()
                    },
                    label = { Text(tabs[idx]) },
                    modifier = Modifier.testTag("admin_tab_$idx")
                )
            }
        }

        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 100.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            when (selectedTab) {
                // Overview
                0 -> {
                    val totalViews = allManga.sumOf { it.viewsCount }
                    item {
                        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                AdminKpiCard(strings.statUsers, profilesCount.toString(), SapphireBlue, Modifier.weight(1f))
                                AdminKpiCard(strings.statManga, allManga.size.toString(), ElectricViolet, Modifier.weight(1f))
                            }
                            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                AdminKpiCard(strings.statChapters, totalChapters.toString(), AuroraCyan, Modifier.weight(1f))
                                AdminKpiCard(strings.statViews, totalViews.toString(), StatusEmerald, Modifier.weight(1f))
                            }
                            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                AdminKpiCard(strings.statPending, pendingCount.toString(), StatusAmber, Modifier.weight(1f))
                                AdminKpiCard(strings.statReports, openReportsCount.toString(), StatusCrimson, Modifier.weight(1f))
                            }
                        }
                    }
                    item {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Button(
                                onClick = {
                                    viewModel.loadMangaDexTags()
                                    showBulkMangaDex = true
                                },
                                colors = ButtonDefaults.buttonColors(containerColor = AuroraCyan),
                                modifier = Modifier.fillMaxWidth().testTag("admin_quick_mangadex_bulk")
                            ) {
                                Icon(Icons.Rounded.CloudDownload, contentDescription = null, tint = ObsidianBlack)
                                Spacer(modifier = Modifier.width(6.dp))
                                val appLang = LocalAppLanguage.current
                                val bulkSourceCount = remember(sources) { buildBulkSourceTabs(sources).size }
                                Text(strings.bulkImportTitle(bulkSourceCount, appLang), color = ObsidianBlack, fontWeight = FontWeight.Bold)
                            }
                            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                Button(
                                    onClick = { showAddManga = true },
                                    colors = ButtonDefaults.buttonColors(containerColor = ElectricViolet),
                                    modifier = Modifier.weight(1f).testTag("admin_quick_add_manga")
                                ) {
                                    Icon(Icons.Rounded.Add, contentDescription = null)
                                    Spacer(modifier = Modifier.width(4.dp))
                                    Text(strings.addManga)
                                }
                                OutlinedButton(
                                    onClick = { selectedTab = 3 },
                                    modifier = Modifier.weight(1f).testTag("admin_quick_sources")
                                ) {
                                    Text(strings.adminSources)
                                }
                            }
                        }
                    }
                }

                // Manga & Chapters CRUD
                1 -> {
                    if (isSelectionMode) {
                        item {
                            val allSelected = allManga.isNotEmpty() && selectedMangaIds.size >= allManga.size
                            Surface(
                                shape = RoundedCornerShape(14.dp),
                                color = ElectricViolet.copy(alpha = 0.16f),
                                border = BorderStroke(1.dp, ElectricViolet.copy(alpha = 0.65f)),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("admin_selection_action_bar")
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 8.dp, vertical = 6.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    IconButton(
                                        onClick = { selectedMangaIds = emptySet() },
                                        modifier = Modifier.testTag("admin_exit_selection_btn")
                                    ) {
                                        Icon(Icons.Rounded.Close, contentDescription = strings.clearSelection)
                                    }
                                    Text(
                                        text = "${selectedMangaIds.size} / ${allManga.size}",
                                        style = MaterialTheme.typography.titleMedium,
                                        fontWeight = FontWeight.Bold,
                                        color = ElectricViolet,
                                        modifier = Modifier.weight(1f).testTag("admin_selected_count")
                                    )
                                    TextButton(
                                        onClick = {
                                            selectedMangaIds = if (allSelected) emptySet() else allManga.map { it.id }.toSet()
                                        },
                                        modifier = Modifier.testTag("admin_select_all_btn")
                                    ) {
                                        Text(if (allSelected) strings.clearSelection else strings.selectAll, maxLines = 1)
                                    }
                                    Button(
                                        onClick = { confirmBulkDelete = true },
                                        colors = ButtonDefaults.buttonColors(containerColor = StatusCrimson),
                                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                                        modifier = Modifier.testTag("admin_delete_selected_btn")
                                    ) {
                                        Icon(Icons.Rounded.Delete, contentDescription = null, modifier = Modifier.size(16.dp))
                                        Spacer(modifier = Modifier.width(4.dp))
                                        Text(strings.deleteSelected, maxLines = 1)
                                    }
                                }
                            }
                        }
                    }
                    item {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Button(
                                onClick = { showAddManga = true },
                                colors = ButtonDefaults.buttonColors(containerColor = ElectricViolet),
                                modifier = Modifier.fillMaxWidth().testTag("admin_add_manga_btn")
                            ) {
                                Icon(Icons.Rounded.Add, contentDescription = null)
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(strings.addManga)
                            }
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                OutlinedButton(
                                    onClick = {
                                        viewModel.syncNewChaptersForAllManga(
                                            arabicOnly = bulkSyncArabicOnly,
                                            allowEnglishFallback = !bulkSyncArabicOnly
                                        )
                                    },
                                    enabled = !isBulkSyncing && !isBusy,
                                    border = BorderStroke(1.dp, AuroraCyan.copy(alpha = 0.65f)),
                                    modifier = Modifier.weight(1f).testTag("admin_bulk_sync_chapters_btn")
                                ) {
                                    if (isBulkSyncing) {
                                        CircularProgressIndicator(
                                            color = AuroraCyan,
                                            strokeWidth = 2.dp,
                                            modifier = Modifier.size(16.dp)
                                        )
                                    } else {
                                        Icon(Icons.Rounded.Sync, contentDescription = null, tint = AuroraCyan, modifier = Modifier.size(18.dp))
                                    }
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text(
                                        text = if (isBulkSyncing) strings.bulkSyncingChapters else strings.syncAllNewChapters,
                                        color = AuroraCyan,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                                FilterChip(
                                    selected = bulkSyncArabicOnly,
                                    onClick = { bulkSyncArabicOnly = !bulkSyncArabicOnly },
                                    label = { Text(if (bulkSyncArabicOnly) "AR" else "AR+EN") },
                                    modifier = Modifier.testTag("admin_bulk_sync_lang_chip")
                                )
                            }
                            OutlinedButton(
                                onClick = { viewModel.backfillAllApprovedManga() },
                                enabled = !isBulkSyncing && !isBusy,
                                border = BorderStroke(1.dp, ElectricViolet.copy(alpha = 0.65f)),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("admin_bulk_backfill_btn")
                            ) {
                                Icon(
                                    Icons.Rounded.PlaylistAddCheck,
                                    contentDescription = null,
                                    tint = ElectricViolet,
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(
                                    text = if (isBulkSyncing) strings.bulkSyncingChapters else strings.backfillAllChapters,
                                    color = ElectricViolet,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            if (!bulkSyncProgress.isNullOrBlank()) {
                                Text(
                                    text = bulkSyncProgress.orEmpty(),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = AuroraCyan,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }
                    items(allManga, key = { it.id }) { m ->
                        val statusLabel = when (m.status.lowercase()) {
                            "completed" -> strings.filterCompleted
                            "hiatus" -> strings.filterHiatus
                            "cancelled" -> strings.statusRejected
                            else -> strings.filterOngoing
                        }
                        val statusColor = when (m.status.lowercase()) {
                            "completed" -> StatusEmerald
                            "hiatus" -> StatusAmber
                            else -> SapphireBlue
                        }
                        val flag = when (m.originCountry.uppercase()) {
                            "JP" -> " 🇯🇵"
                            "KR" -> " 🇰🇷"
                            "CN" -> " 🇨🇳"
                            else -> ""
                        }
                        val isSelected = m.id in selectedMangaIds
                        @OptIn(ExperimentalFoundationApi::class)
                        Card(
                            shape = RoundedCornerShape(16.dp),
                            colors = CardDefaults.cardColors(
                                containerColor = if (isSelected) ElectricViolet.copy(alpha = 0.14f) else ElevatedObsidian
                            ),
                            border = BorderStroke(if (isSelected) 2.dp else 1.dp, if (isSelected) ElectricViolet else HairlineSlate),
                            modifier = Modifier
                                .fillMaxWidth()
                                .combinedClickable(
                                    onClick = {
                                        if (isSelectionMode) {
                                            selectedMangaIds = if (isSelected) selectedMangaIds - m.id else selectedMangaIds + m.id
                                        }
                                    },
                                    onLongClick = {
                                        selectedMangaIds = if (isSelected) selectedMangaIds - m.id else selectedMangaIds + m.id
                                    }
                                )
                                .testTag("admin_manga_card_${m.id}")
                        ) {
                            Column(modifier = Modifier.fillMaxWidth()) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(12.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                                ) {
                                    if (isSelectionMode) {
                                        Checkbox(
                                            checked = isSelected,
                                            onCheckedChange = { checked ->
                                                selectedMangaIds = if (checked) selectedMangaIds + m.id else selectedMangaIds - m.id
                                            },
                                            modifier = Modifier.testTag("admin_manga_checkbox_${m.id}")
                                        )
                                    }
                                    AsyncImage(
                                        model = m.coverUrl.ifBlank { null },
                                        contentDescription = m.title,
                                        contentScale = ContentScale.Crop,
                                        modifier = Modifier
                                            .size(width = 56.dp, height = 80.dp)
                                            .clip(RoundedCornerShape(10.dp))
                                            .background(VoidCharcoal)
                                    )
                                    Column(
                                        modifier = Modifier.weight(1f),
                                        verticalArrangement = Arrangement.spacedBy(6.dp)
                                    ) {
                                        Text(
                                            text = m.title,
                                            style = MaterialTheme.typography.titleMedium,
                                            fontWeight = FontWeight.SemiBold,
                                            maxLines = 2,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        if (m.titleAlt.isNotBlank()) {
                                            Text(
                                                text = m.titleAlt.substringBefore(" | "),
                                                style = MaterialTheme.typography.labelSmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                        }
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                                        ) {
                                            StatusBadge(label = statusLabel, color = statusColor)
                                            Text(
                                                text = "${com.example.core.ChapterOrdering.effectiveCount(m.chaptersCount, chapterCounts, m.id)} ${strings.chapters}$flag",
                                                style = MaterialTheme.typography.labelSmall,
                                                color = AuroraCyan,
                                                maxLines = 1,
                                                softWrap = false,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                        }
                                    }
                                }
                                HorizontalDivider(color = HairlineSlate)
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 4.dp, vertical = 2.dp),
                                    horizontalArrangement = Arrangement.SpaceEvenly,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    if (m.sourceId == "src-mangadex-global" || m.licenseNote.contains("MangaDex", ignoreCase = true)) {
                                        IconButton(
                                            onClick = { viewModel.syncChaptersForManga(m) },
                                            modifier = Modifier.testTag("admin_sync_manga_${m.id}")
                                        ) {
                                            Icon(Icons.Rounded.Sync, contentDescription = strings.syncChapters, tint = AuroraCyan)
                                        }
                                        IconButton(
                                            onClick = { viewModel.backfillChaptersForManga(m) },
                                            modifier = Modifier.testTag("admin_backfill_manga_${m.id}")
                                        ) {
                                            Icon(Icons.Rounded.PlaylistAddCheck, contentDescription = strings.backfillChapters, tint = ElectricViolet)
                                        }
                                    }
                                    IconButton(
                                        onClick = { addingChapterForMangaId = m.id },
                                        modifier = Modifier.testTag("admin_add_ch_${m.id}")
                                    ) {
                                        Icon(Icons.Rounded.PostAdd, contentDescription = strings.addChapter, tint = StatusEmerald)
                                    }
                                    IconButton(
                                        onClick = { editingManga = m },
                                        modifier = Modifier.testTag("admin_edit_manga_${m.id}")
                                    ) {
                                        Icon(Icons.Rounded.Edit, contentDescription = strings.editManga, tint = SapphireBlue)
                                    }
                                    IconButton(
                                        onClick = { confirmDeleteManga = m },
                                        modifier = Modifier.testTag("admin_delete_manga_${m.id}")
                                    ) {
                                        Icon(Icons.Rounded.Delete, contentDescription = strings.delete, tint = StatusCrimson)
                                    }
                                }
                            }
                        }
                    }
                }

                // Pending Approval Queue
                2 -> {
                    item {
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            val filters = listOf(
                                "pending" to strings.statusPending,
                                "approved" to strings.statusApproved,
                                "rejected" to strings.statusRejected,
                                "failed" to strings.statusFailed
                            )
                            items(filters) { (code, label) ->
                                FilterChip(
                                    selected = pendingStatusFilter == code,
                                    onClick = { pendingStatusFilter = code },
                                    label = { Text(label) }
                                )
                            }
                        }
                    }
                    val filteredPending = pendingItems.filter { it.status == pendingStatusFilter }
                    if (filteredPending.isEmpty()) {
                        item {
                            EmptyArtworkState(
                                drawableRes = R.drawable.img_empty_source,
                                title = strings.pendingEmptyTitle,
                                body = strings.pendingEmptyBody,
                                primaryActionLabel = strings.adminSources,
                                onPrimaryAction = { selectedTab = 3 }
                            )
                        }
                    } else {
                        items(filteredPending, key = { it.id }) { item ->
                            Card(
                                shape = RoundedCornerShape(16.dp),
                                colors = CardDefaults.cardColors(containerColor = ElevatedObsidian),
                                border = BorderStroke(1.dp, HairlineSlate)
                            ) {
                                Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.Top) {
                                        AsyncImage(
                                            model = item.coverUrl.ifBlank { null },
                                            contentDescription = item.title,
                                            contentScale = ContentScale.Crop,
                                            modifier = Modifier.size(width = 60.dp, height = 84.dp).clip(RoundedCornerShape(8.dp)).background(VoidCharcoal)
                                        )
                                        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                            Text(item.title, style = MaterialTheme.typography.titleMedium, maxLines = 2)
                                            Text(item.author, style = MaterialTheme.typography.labelSmall, color = AuroraCyan)
                                            Text(item.description, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis)
                                            StatusBadge(item.status.uppercase(), when (item.status) {
                                                "approved" -> StatusEmerald
                                                "rejected", "failed" -> StatusCrimson
                                                else -> StatusAmber
                                            })
                                        }
                                    }
                                    if (item.status == "pending") {
                                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                            Button(
                                                onClick = { viewModel.approvePending(item) },
                                                colors = ButtonDefaults.buttonColors(containerColor = StatusEmerald),
                                                modifier = Modifier.weight(1f).testTag("approve_pending_${item.id}")
                                            ) {
                                                Icon(Icons.Rounded.CheckCircle, contentDescription = null, modifier = Modifier.size(16.dp))
                                                Spacer(modifier = Modifier.width(4.dp))
                                                Text(strings.approve, maxLines = 1)
                                            }
                                            OutlinedButton(
                                                onClick = { previewingPending = item },
                                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp)
                                            ) {
                                                Icon(Icons.Rounded.Visibility, contentDescription = strings.previewItem, tint = AuroraCyan, modifier = Modifier.size(18.dp))
                                            }
                                            OutlinedButton(
                                                onClick = { editingPending = item },
                                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp)
                                            ) {
                                                Icon(Icons.Rounded.Edit, contentDescription = strings.editManga, modifier = Modifier.size(18.dp))
                                            }
                                            OutlinedButton(
                                                onClick = { rejectingPending = item },
                                                border = BorderStroke(1.dp, StatusCrimson),
                                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp)
                                            ) {
                                                Icon(Icons.Rounded.Close, contentDescription = strings.reject, tint = StatusCrimson, modifier = Modifier.size(18.dp))
                                            }
                                        }
                                    } else {
                                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                            Text(item.rejectionReason.orEmpty(), style = MaterialTheme.typography.labelSmall, color = StatusCrimson)
                                            IconButton(onClick = { viewModel.deletePending(item.id) }) {
                                                Icon(Icons.Rounded.Delete, contentDescription = strings.delete, tint = StatusCrimson)
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                // Sources Manager
                3 -> {
                    item {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text(
                                text = "Sources registry: ${SourceRegistry.enabledByDefault().size} enabled / ${SourceRegistry.all.size} total",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.testTag("admin_source_registry_summary")
                            )
                            Button(
                                onClick = {
                                    viewModel.loadMangaDexTags()
                                    showBulkMangaDex = true
                                },
                                colors = ButtonDefaults.buttonColors(containerColor = AuroraCyan),
                                modifier = Modifier.fillMaxWidth().testTag("open_mangadex_bulk_btn")
                            ) {
                                Icon(Icons.Rounded.CloudDownload, contentDescription = null, tint = ObsidianBlack)
                                Spacer(modifier = Modifier.width(6.dp))
                                val appLang = LocalAppLanguage.current
                                val bulkSourceCount = remember(sources) { buildBulkSourceTabs(sources).size }
                                Text(strings.bulkImportTitle(bulkSourceCount, appLang), color = ObsidianBlack, fontWeight = FontWeight.Bold)
                            }
                            OutlinedButton(
                                onClick = { viewModel.addMangaDexPreset() },
                                border = BorderStroke(1.dp, AuroraCyan),
                                modifier = Modifier.fillMaxWidth().testTag("add_mangadex_preset_btn")
                            ) {
                                Icon(Icons.Rounded.Add, contentDescription = null, tint = AuroraCyan)
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(strings.addMangaDexPreset, color = AuroraCyan)
                            }
                            OutlinedButton(
                                onClick = { viewModel.addJikanPreset() },
                                border = BorderStroke(1.dp, StatusAmber.copy(alpha = 0.7f)),
                                modifier = Modifier.fillMaxWidth().testTag("add_jikan_preset_btn")
                            ) {
                                Icon(Icons.Rounded.Add, contentDescription = null, tint = StatusAmber)
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(strings.addJikanPreset, color = StatusAmber)
                            }
                            OutlinedButton(
                                onClick = { viewModel.addAniListPreset() },
                                border = BorderStroke(1.dp, SapphireBlue.copy(alpha = 0.8f)),
                                modifier = Modifier.fillMaxWidth().testTag("add_anilist_preset_btn")
                            ) {
                                Icon(Icons.Rounded.Add, contentDescription = null, tint = SapphireBlue)
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(strings.addAniListPreset, color = SapphireBlue)
                            }
                            Button(
                                onClick = { viewModel.addInternetArchivePreset() },
                                colors = ButtonDefaults.buttonColors(containerColor = SapphireBlue),
                                modifier = Modifier.fillMaxWidth().testTag("add_archive_preset_btn")
                            ) {
                                Icon(Icons.Rounded.CloudDownload, contentDescription = null)
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(strings.addArchivePreset)
                            }
                            Button(
                                onClick = { viewModel.addGutendexNovelsPreset() },
                                colors = ButtonDefaults.buttonColors(containerColor = ElectricViolet),
                                modifier = Modifier.fillMaxWidth().testTag("add_gutendex_preset_btn")
                            ) {
                                Icon(Icons.Rounded.CloudDownload, contentDescription = null)
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(strings.addGutendexPreset)
                            }
                            OutlinedButton(
                                onClick = { showAddSource = true },
                                border = BorderStroke(1.dp, ElectricViolet),
                                modifier = Modifier.fillMaxWidth().testTag("add_custom_source_btn")
                            ) {
                                Icon(Icons.Rounded.Add, contentDescription = null)
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(strings.addSource)
                            }
                        }
                    }
                    if (sources.isEmpty()) {
                        item {
                            EmptyArtworkState(
                                drawableRes = R.drawable.img_empty_source,
                                title = strings.adminSources,
                                body = strings.pendingEmptyBody
                            )
                        }
                    } else {
                        items(sources, key = { it.id }) { src ->
                            Card(
                                shape = RoundedCornerShape(16.dp),
                                colors = CardDefaults.cardColors(containerColor = ElevatedObsidian),
                                border = BorderStroke(1.dp, HairlineSlate)
                            ) {
                                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(src.name, style = MaterialTheme.typography.titleMedium)
                                            Text(src.baseUrl, style = MaterialTheme.typography.labelSmall, color = AuroraCyan, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                            val isMetaOnly = src.adapterType in setOf("jikan", "anilist", "gutendex")
                                            Spacer(modifier = Modifier.height(4.dp))
                                            StatusBadge(
                                                label = if (isMetaOnly) strings.sourceCapabilityMetadata else strings.sourceCapabilityChapters,
                                                color = if (isMetaOnly) StatusAmber else StatusEmerald
                                            )
                                        }
                                        StatusBadge(
                                            label = src.lastStatus.uppercase() + (src.lastLatencyMs?.let { " · ${it}ms" } ?: ""),
                                            color = when (src.lastStatus) {
                                                "ok" -> StatusEmerald
                                                "error" -> StatusCrimson
                                                else -> StatusAmber
                                            }
                                        )
                                    }
                                    if (!src.lastError.isNullOrBlank()) {
                                        Text(src.lastError, style = MaterialTheme.typography.labelSmall, color = StatusCrimson)
                                    }
                                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        OutlinedButton(
                                            onClick = { viewModel.testSource(src) },
                                            modifier = Modifier.weight(1f).testTag("test_source_${src.id}")
                                        ) {
                                            Icon(Icons.Rounded.NetworkCheck, contentDescription = null, modifier = Modifier.size(16.dp))
                                            Spacer(modifier = Modifier.width(4.dp))
                                            Text(strings.testConnection, maxLines = 1)
                                        }
                                        Button(
                                            onClick = { viewModel.runImport(src) },
                                            colors = ButtonDefaults.buttonColors(containerColor = ElectricViolet),
                                            modifier = Modifier.weight(1f).testTag("import_source_${src.id}")
                                        ) {
                                            Icon(Icons.Rounded.CloudDownload, contentDescription = null, modifier = Modifier.size(16.dp))
                                            Spacer(modifier = Modifier.width(4.dp))
                                            Text(strings.importNow, maxLines = 1)
                                        }
                                        IconButton(
                                            onClick = { viewModel.deleteSource(src.id) },
                                            modifier = Modifier.testTag("delete_source_${src.id}")
                                        ) {
                                            Icon(Icons.Rounded.Delete, contentDescription = strings.delete, tint = StatusCrimson)
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                // Reports
                4 -> {
                    items(reports, key = { it.id }) { rep ->
                        Card(
                            shape = RoundedCornerShape(14.dp),
                            colors = CardDefaults.cardColors(containerColor = ElevatedObsidian),
                            border = BorderStroke(1.dp, HairlineSlate)
                        ) {
                            Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                    Text("${rep.mangaTitle} · ${rep.reportType}", style = MaterialTheme.typography.titleMedium)
                                    StatusBadge(rep.status.uppercase(), if (rep.status == "open") StatusAmber else StatusEmerald)
                                }
                                if (rep.description.isNotBlank()) {
                                    Text(rep.description, style = MaterialTheme.typography.bodyMedium)
                                }
                                if (rep.status == "open") {
                                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        Button(onClick = { viewModel.resolveReport(rep, "resolved") }, modifier = Modifier.weight(1f)) {
                                            Text(strings.resolve)
                                        }
                                        OutlinedButton(onClick = { viewModel.resolveReport(rep, "dismissed") }, modifier = Modifier.weight(1f)) {
                                            Text(strings.dismiss)
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                // Categories CRUD
                5 -> {
                    item {
                        Button(
                            onClick = { showAddCategory = true },
                            colors = ButtonDefaults.buttonColors(containerColor = ElectricViolet),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Icon(Icons.Rounded.Add, contentDescription = null)
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(strings.addCategory)
                        }
                    }
                    items(categories, key = { it.id }) { cat ->
                        Card(
                            shape = RoundedCornerShape(14.dp),
                            colors = CardDefaults.cardColors(containerColor = ElevatedObsidian),
                            border = BorderStroke(1.dp, HairlineSlate)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth().padding(12.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column {
                                    Text("${cat.nameAr} / ${cat.nameEn}", style = MaterialTheme.typography.titleMedium)
                                    Text(cat.slug, style = MaterialTheme.typography.labelSmall, color = AuroraCyan)
                                }
                                IconButton(onClick = { viewModel.deleteCategory(cat.id) }) {
                                    Icon(Icons.Rounded.Delete, contentDescription = strings.delete, tint = StatusCrimson)
                                }
                            }
                        }
                    }
                }

                // Import & Error Logs
                else -> {
                    items(importJobs, key = { it.id }) { job ->
                        Card(
                            shape = RoundedCornerShape(14.dp),
                            colors = CardDefaults.cardColors(containerColor = ElevatedObsidian),
                            border = BorderStroke(1.dp, HairlineSlate)
                        ) {
                            Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                    Text(job.sourceName.ifBlank { "Source" }, style = MaterialTheme.typography.titleMedium)
                                    StatusBadge(
                                        job.status.uppercase(),
                                        when (job.status) {
                                            "completed" -> StatusEmerald
                                            "failed" -> StatusCrimson
                                            else -> StatusAmber
                                        }
                                    )
                                }
                                Text(
                                    "Fetched: ${job.itemsFetched} · Queued: ${job.itemsQueued} · Duplicates skipped: ${job.duplicatesSkipped}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                if (!job.errorMessage.isNullOrBlank()) {
                                    Text(job.errorMessage, style = MaterialTheme.typography.bodyMedium, color = StatusCrimson)
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    if (showAddManga || editingManga != null) {
        MangaEditorDialog(
            existing = editingManga,
            onDismiss = { showAddManga = false; editingManga = null },
            onSave = { entity, uri ->
                viewModel.saveManga(entity, uri)
                showAddManga = false
                editingManga = null
            }
        )
    }

    addingChapterForMangaId?.let { mangaId ->
        ChapterEditorDialog(
            mangaId = mangaId,
            onDismiss = { addingChapterForMangaId = null },
            onSave = { chapter, urls, uris ->
                viewModel.saveChapter(chapter, urls, uris)
                addingChapterForMangaId = null
            }
        )
    }

    if (showAddSource) {
        AddSourceDialog(
            onDismiss = { showAddSource = false },
            onSave = {
                viewModel.addSource(it)
                showAddSource = false
            }
        )
    }

    editingPending?.let { item ->
        EditPendingDialog(
            item = item,
            onDismiss = { editingPending = null },
            onSave = {
                viewModel.updatePending(it)
                editingPending = null
            }
        )
    }

    rejectingPending?.let { item ->
        RejectPendingDialog(
            onDismiss = { rejectingPending = null },
            onConfirm = { reason ->
                viewModel.rejectPending(item, reason)
                rejectingPending = null
            }
        )
    }

    if (showAddCategory) {
        AddCategoryDialog(
            onDismiss = { showAddCategory = false },
            onSave = {
                viewModel.saveCategory(it)
                showAddCategory = false
            }
        )
    }

    if (showBulkMangaDex) {
        MangaDexBulkImportDialog(
            availableTags = mangaDexTags,
            sources = sources,
            onDismiss = { showBulkMangaDex = false },
            onTestCustomSource = { src -> viewModel.testSource(src) },
            onImportCustomSource = { src ->
                viewModel.runImport(src)
                showBulkMangaDex = false
                selectedTab = 2
            },
            onImport = { adapterType, query, langs, tagIds, sts, sort, limit, offset, publishNow, arabicOnly ->
                viewModel.bulkImportFromSource(adapterType, query, langs, tagIds, sts, sort, limit, offset, publishNow, arabicOnly)
                showBulkMangaDex = false
                selectedTab = if (publishNow) 1 else 2
            }
        )
    }

    confirmDeleteManga?.let { target ->
        AlertDialog(
            onDismissRequest = { confirmDeleteManga = null },
            containerColor = ElevatedObsidian,
            title = { Text(strings.deleteMangaConfirmTitle) },
            text = {
                Text("${target.title}\n\n${strings.deleteMangaConfirmBody}")
            },
            confirmButton = {
                Button(
                    colors = ButtonDefaults.buttonColors(containerColor = StatusCrimson),
                    onClick = {
                        confirmDeleteManga = null
                        selectedMangaIds = selectedMangaIds - target.id
                        viewModel.deleteManga(target.id)
                    },
                    modifier = Modifier.testTag("confirm_delete_single_btn")
                ) { Text(strings.delete) }
            },
            dismissButton = {
                TextButton(onClick = { confirmDeleteManga = null }) { Text(strings.cancel) }
            }
        )
    }

    if (confirmBulkDelete && selectedMangaIds.isNotEmpty()) {
        AlertDialog(
            onDismissRequest = { confirmBulkDelete = false },
            containerColor = ElevatedObsidian,
            title = { Text("${strings.deleteMangaConfirmTitle} (${selectedMangaIds.size})") },
            text = { Text(strings.deleteBulkConfirmBody) },
            confirmButton = {
                Button(
                    colors = ButtonDefaults.buttonColors(containerColor = StatusCrimson),
                    onClick = {
                        val idsToDelete = selectedMangaIds.toList()
                        confirmBulkDelete = false
                        viewModel.deleteMangaCascade(idsToDelete) {
                            selectedMangaIds = emptySet()
                        }
                    },
                    modifier = Modifier.testTag("confirm_delete_bulk_btn")
                ) { Text(strings.deleteSelected) }
            },
            dismissButton = {
                TextButton(onClick = { confirmBulkDelete = false }) { Text(strings.cancel) }
            }
        )
    }

    previewingPending?.let { item ->
        PreviewPendingDialog(
            item = item,
            onDismiss = { previewingPending = null },
            onApprove = {
                viewModel.approvePending(item)
                previewingPending = null
            },
            onReject = {
                previewingPending = null
                rejectingPending = item
            }
        )
    }
}

@Composable
private fun AdminKpiCard(label: String, value: String, color: Color, modifier: Modifier = Modifier) {
    Card(
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(containerColor = ElevatedObsidian),
        border = BorderStroke(1.dp, color.copy(alpha = 0.35f)),
        modifier = modifier
    ) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(value, style = MaterialTheme.typography.headlineMedium, color = color, fontWeight = FontWeight.ExtraBold)
            Text(label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

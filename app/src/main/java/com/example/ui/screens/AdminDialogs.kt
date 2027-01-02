package com.example.ui.screens

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilterChip
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import coil.compose.AsyncImage
import com.example.core.LocalAppStrings
import com.example.core.UrlSecurityValidator
import com.example.data.importer.MangaDexTag
import com.example.data.local.CategoryEntity
import com.example.data.local.ChapterEntity
import com.example.data.local.MangaEntity
import com.example.data.local.PendingContentEntity
import com.example.data.local.SourceEntity
import com.example.ui.components.StatusBadge
import com.example.ui.theme.AuroraCyan
import com.example.ui.theme.ElectricViolet
import com.example.ui.theme.ElevatedObsidian
import com.example.ui.theme.StatusCrimson
import com.example.ui.theme.StatusEmerald
import java.util.UUID

@Composable
fun MangaEditorDialog(
    existing: MangaEntity?,
    onDismiss: () -> Unit,
    onSave: (MangaEntity, Uri?) -> Unit
) {
    val strings = LocalAppStrings.current
    var title by remember { mutableStateOf(existing?.title.orEmpty()) }
    var titleAlt by remember { mutableStateOf(existing?.titleAlt.orEmpty()) }
    var description by remember { mutableStateOf(existing?.description.orEmpty()) }
    var author by remember { mutableStateOf(existing?.author.orEmpty()) }
    var artist by remember { mutableStateOf(existing?.artist.orEmpty()) }
    var categoriesCsv by remember { mutableStateOf(existing?.categoriesCsv.orEmpty()) }
    var coverUrl by remember { mutableStateOf(existing?.coverUrl.orEmpty()) }
    var status by remember { mutableStateOf(existing?.status ?: "ongoing") }
    var contentType by remember { mutableStateOf(existing?.contentType ?: "manga") }
    var originCountry by remember { mutableStateOf(existing?.originCountry.orEmpty()) }
    var isFeatured by remember { mutableStateOf(existing?.isFeatured ?: false) }
    var pickedUri by remember { mutableStateOf<Uri?>(null) }

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) pickedUri = uri
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = ElevatedObsidian,
        title = { Text(if (existing == null) strings.addManga else strings.editManga) },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedTextField(value = title, onValueChange = { title = it }, label = { Text("Title *") }, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(value = titleAlt, onValueChange = { titleAlt = it }, label = { Text(strings.originalTitleLabel) }, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(value = description, onValueChange = { description = it }, label = { Text("Description") }, modifier = Modifier.fillMaxWidth(), minLines = 2)
                OutlinedTextField(value = author, onValueChange = { author = it }, label = { Text(strings.author) }, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(value = artist, onValueChange = { artist = it }, label = { Text(strings.artist) }, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(value = categoriesCsv, onValueChange = { categoriesCsv = it }, label = { Text("Categories (csv)") }, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(value = coverUrl, onValueChange = { coverUrl = it }, label = { Text("Cover HTTPS URL") }, modifier = Modifier.fillMaxWidth())
                OutlinedButton(
                    onClick = { picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(if (pickedUri != null) "✓ ${strings.pickCover}" else strings.pickCover)
                }
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf("manga" to strings.typeManga, "novel" to strings.typeNovel).forEach { (k, l) ->
                        FilterChip(selected = contentType == k, onClick = { contentType = k }, label = { Text(l) })
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf("ongoing" to strings.filterOngoing, "completed" to strings.filterCompleted, "hiatus" to strings.filterHiatus).forEach { (k, l) ->
                        FilterChip(selected = status == k, onClick = { status = k }, label = { Text(l) })
                    }
                }
                LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    val origins = listOf(
                        "" to strings.filterAll,
                        "JP" to strings.originMangaJp,
                        "KR" to strings.originManhwaKr,
                        "CN" to strings.originManhuaCn
                    )
                    items(origins) { (k, l) ->
                        FilterChip(selected = originCountry == k, onClick = { originCountry = k }, label = { Text(l) })
                    }
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(checked = isFeatured, onCheckedChange = { isFeatured = it })
                    Text("Featured Banner")
                }
            }
        },
        confirmButton = {
            Button(
                enabled = title.isNotBlank(),
                onClick = {
                    val entity = (existing ?: MangaEntity(id = UUID.randomUUID().toString(), title = title.trim())).copy(
                        title = title.trim(),
                        titleAlt = titleAlt.trim(),
                        description = description.trim(),
                        author = author.trim(),
                        artist = artist.trim(),
                        categoriesCsv = categoriesCsv.trim(),
                        coverUrl = coverUrl.trim(),
                        status = status,
                        contentType = contentType,
                        originCountry = originCountry,
                        originalLanguage = when (originCountry) {
                            "JP" -> "ja"
                            "KR" -> "ko"
                            "CN" -> "zh"
                            else -> existing?.originalLanguage.orEmpty()
                        },
                        approvalStatus = "approved",
                        isFeatured = isFeatured
                    )
                    onSave(entity, pickedUri)
                }
            ) { Text(strings.save) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(strings.cancel) } }
    )
}

@Composable
fun ChapterEditorDialog(
    mangaId: String,
    onDismiss: () -> Unit,
    onSave: (ChapterEntity, String, List<Uri>) -> Unit
) {
    val strings = LocalAppStrings.current
    var numberStr by remember { mutableStateOf("1") }
    var title by remember { mutableStateOf("") }
    var urlsText by remember { mutableStateOf("") }
    var bodyText by remember { mutableStateOf("") }
    var pickedUris by remember { mutableStateOf<List<Uri>>(emptyList()) }

    val multiPicker = rememberLauncherForActivityResult(ActivityResultContracts.PickMultipleVisualMedia(30)) { uris ->
        pickedUris = uris
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = ElevatedObsidian,
        title = { Text(strings.addChapter) },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedTextField(value = numberStr, onValueChange = { numberStr = it }, label = { Text(strings.chapterNumber) }, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(value = title, onValueChange = { title = it }, label = { Text(strings.chapterTitle) }, modifier = Modifier.fillMaxWidth())
                OutlinedButton(
                    onClick = { multiPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text("${strings.pickPages} (${pickedUris.size})")
                }
                OutlinedTextField(
                    value = urlsText,
                    onValueChange = { urlsText = it },
                    label = { Text(strings.pageUrlsLabel) },
                    minLines = 3,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = bodyText,
                    onValueChange = { bodyText = it },
                    label = { Text(strings.novelBodyLabel) },
                    minLines = 3,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        },
        confirmButton = {
            Button(
                enabled = numberStr.toDoubleOrNull() != null,
                onClick = {
                    val ch = ChapterEntity(
                        id = UUID.randomUUID().toString(),
                        mangaId = mangaId,
                        chapterNumber = numberStr.toDoubleOrNull() ?: 1.0,
                        title = title.trim(),
                        bodyText = bodyText.trim(),
                        approvalStatus = "approved"
                    )
                    onSave(ch, urlsText, pickedUris)
                }
            ) { Text(strings.save) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(strings.cancel) } }
    )
}

@Composable
fun AddSourceDialog(
    onDismiss: () -> Unit,
    onSave: (SourceEntity) -> Unit
) {
    val strings = LocalAppStrings.current
    var name by remember { mutableStateOf("") }
    var endpoint by remember { mutableStateOf("") }
    var scheduleStr by remember { mutableStateOf("24") }
    var termsConfirmed by remember { mutableStateOf(false) }

    val urlValid = UrlSecurityValidator.isSafeHttpsUrl(endpoint)

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = ElevatedObsidian,
        title = { Text(strings.addSource) },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedTextField(value = name, onValueChange = { name = it }, label = { Text("Source Name *") }, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(
                    value = endpoint,
                    onValueChange = { endpoint = it },
                    label = { Text("HTTPS JSON API URL *") },
                    isError = endpoint.isNotBlank() && !urlValid,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = scheduleStr,
                    onValueChange = { scheduleStr = it },
                    label = { Text("Schedule Interval (hours)") },
                    modifier = Modifier.fillMaxWidth()
                )
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(checked = termsConfirmed, onCheckedChange = { termsConfirmed = it })
                    Text(strings.confirmTerms)
                }
            }
        },
        confirmButton = {
            Button(
                enabled = name.isNotBlank() && urlValid && termsConfirmed,
                onClick = {
                    val cleanEndpoint = endpoint.trim()
                    val parsedUri = runCatching { android.net.Uri.parse(cleanEndpoint) }.getOrNull()
                    val originBase = if (parsedUri?.scheme != null && !parsedUri.host.isNullOrBlank()) {
                        "${parsedUri.scheme}://${parsedUri.host}"
                    } else {
                        cleanEndpoint
                    }
                    onSave(
                        SourceEntity(
                            id = UUID.randomUUID().toString(),
                            name = name.trim(),
                            baseUrl = originBase,
                            adapterType = "custom_json",
                            apiEndpoint = cleanEndpoint,
                            scheduleHours = scheduleStr.toIntOrNull()?.coerceIn(1, 720) ?: 24,
                            termsConfirmed = termsConfirmed,
                            enabled = true
                        )
                    )
                }
            ) { Text(strings.save) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(strings.cancel) } }
    )
}

@Composable
fun EditPendingDialog(
    item: PendingContentEntity,
    onDismiss: () -> Unit,
    onSave: (PendingContentEntity) -> Unit
) {
    val strings = LocalAppStrings.current
    var title by remember { mutableStateOf(item.title) }
    var titleAlt by remember { mutableStateOf(item.titleAlt) }
    var description by remember { mutableStateOf(item.description) }
    var author by remember { mutableStateOf(item.author) }
    var categories by remember { mutableStateOf(item.categoriesText) }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = ElevatedObsidian,
        title = { Text(strings.editManga) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(value = title, onValueChange = { title = it }, label = { Text("Title") }, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(value = titleAlt, onValueChange = { titleAlt = it }, label = { Text(strings.originalTitleLabel) }, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(value = description, onValueChange = { description = it }, label = { Text("Description") }, minLines = 2, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(value = author, onValueChange = { author = it }, label = { Text(strings.author) }, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(value = categories, onValueChange = { categories = it }, label = { Text("Categories") }, modifier = Modifier.fillMaxWidth())
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    onSave(item.copy(title = title.trim(), titleAlt = titleAlt.trim(), description = description.trim(), author = author.trim(), categoriesText = categories.trim()))
                }
            ) { Text(strings.save) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(strings.cancel) } }
    )
}

@Composable
fun RejectPendingDialog(
    onDismiss: () -> Unit,
    onConfirm: (String) -> Unit
) {
    val strings = LocalAppStrings.current
    var reason by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = ElevatedObsidian,
        title = { Text(strings.reject) },
        text = {
            OutlinedTextField(value = reason, onValueChange = { reason = it }, label = { Text(strings.rejectReason) }, modifier = Modifier.fillMaxWidth())
        },
        confirmButton = { Button(onClick = { onConfirm(reason) }) { Text(strings.reject) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(strings.cancel) } }
    )
}

@Composable
fun AddCategoryDialog(
    onDismiss: () -> Unit,
    onSave: (CategoryEntity) -> Unit
) {
    val strings = LocalAppStrings.current
    var slug by remember { mutableStateOf("") }
    var nameAr by remember { mutableStateOf("") }
    var nameEn by remember { mutableStateOf("") }
    var nameFr by remember { mutableStateOf("") }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = ElevatedObsidian,
        title = { Text(strings.addCategory) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(value = slug, onValueChange = { slug = it }, label = { Text("Slug *") }, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(value = nameAr, onValueChange = { nameAr = it }, label = { Text("Arabic Name *") }, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(value = nameEn, onValueChange = { nameEn = it }, label = { Text("English Name") }, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(value = nameFr, onValueChange = { nameFr = it }, label = { Text("French Name") }, modifier = Modifier.fillMaxWidth())
            }
        },
        confirmButton = {
            Button(
                enabled = slug.isNotBlank() && nameAr.isNotBlank(),
                onClick = {
                    val cleanSlug = slug.trim().lowercase().replace(" ", "-")
                    onSave(
                        CategoryEntity(
                            id = "cat-$cleanSlug-${System.currentTimeMillis() % 1000}",
                            slug = cleanSlug,
                            nameAr = nameAr.trim(),
                            nameEn = nameEn.trim().ifBlank { cleanSlug },
                            nameFr = nameFr.trim().ifBlank { cleanSlug }
                        )
                    )
                }
            ) { Text(strings.save) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(strings.cancel) } }
    )
}

data class BulkSourceTab(
    val key: String,
    val label: String,
    val adapterType: String,
    val hasDedicatedParser: Boolean,
    val sourceEntity: SourceEntity? = null
)

fun buildBulkSourceTabs(sources: List<SourceEntity>): List<BulkSourceTab> {
    val builtIns = listOf(
        BulkSourceTab(key = "mangadex", label = "MangaDex", adapterType = "mangadex", hasDedicatedParser = true),
        BulkSourceTab(key = "jikan", label = "Jikan (MAL)", adapterType = "jikan", hasDedicatedParser = true),
        BulkSourceTab(key = "anilist", label = "AniList", adapterType = "anilist", hasDedicatedParser = true)
    )
    val builtInIds = setOf(
        com.example.data.importer.SourceImporterEngine.MANGADEX_SOURCE_ID,
        com.example.data.importer.JikanSourceClient.SOURCE_ID,
        com.example.data.importer.AniListSourceClient.SOURCE_ID
    )
    val builtInAdapters = setOf("mangadex", "jikan", "anilist")
    val customTabs = sources
        .filter { it.enabled }
        .filterNot { it.id in builtInIds || it.adapterType.trim().lowercase() in builtInAdapters }
        .distinctBy { it.id }
        .map { src ->
            BulkSourceTab(
                key = "src_${src.id}",
                label = src.name.ifBlank { src.adapterType.uppercase() },
                adapterType = src.adapterType.trim().lowercase().ifBlank { "custom_json" },
                hasDedicatedParser = false,
                sourceEntity = src
            )
        }
    return builtIns + customTabs
}

@Composable
fun MangaDexBulkImportDialog(
    availableTags: List<MangaDexTag>,
    sources: List<SourceEntity> = emptyList(),
    initialSourceAdapter: String = "mangadex",
    onDismiss: () -> Unit,
    onTestCustomSource: (SourceEntity) -> Unit = {},
    onImportCustomSource: (SourceEntity) -> Unit = {},
    onImport: (
        adapterType: String,
        query: String,
        originalLanguages: List<String>,
        tagIds: List<String>,
        statuses: List<String>,
        sort: String,
        limit: Int,
        offset: Int,
        publishImmediately: Boolean,
        arabicOnly: Boolean
    ) -> Unit
) {
    val strings = LocalAppStrings.current
    val language = com.example.core.LocalAppLanguage.current
    val sourceTabs = remember(sources) { buildBulkSourceTabs(sources) }
    var selectedTabKey by remember(initialSourceAdapter, sourceTabs) {
        mutableStateOf(
            sourceTabs.firstOrNull { it.key == initialSourceAdapter || it.adapterType == initialSourceAdapter }?.key
                ?: sourceTabs.first().key
        )
    }
    val activeTab = remember(sourceTabs, selectedTabKey) {
        sourceTabs.firstOrNull { it.key == selectedTabKey } ?: sourceTabs.first()
    }
    val selectedAdapter = activeTab.adapterType

    var query by remember { mutableStateOf("") }
    var selectedOrigin by remember { mutableStateOf<String?>(null) } // null | ja | ko | zh
    var selectedStatus by remember { mutableStateOf<String?>(null) }
    var selectedSort by remember { mutableStateOf("followedCount") }
    var selectedTagIds by remember { mutableStateOf<Set<String>>(emptySet()) }
    var batchSizeStr by remember { mutableStateOf("20") }
    var offsetStr by remember { mutableStateOf("0") }
    var publishImmediately by remember { mutableStateOf(true) }
    var arabicOnly by remember { mutableStateOf(true) }

    val isMetadataOnly = selectedAdapter == "jikan" || selectedAdapter == "anilist" || selectedAdapter == "gutendex"
    val genreTags = remember(availableTags) {
        availableTags.filter { it.group == "genre" }.take(24)
    }

    val dialogTitle = remember(sourceTabs.size, language, strings) {
        com.example.core.stringsFor(language).let { s ->
            when (language) {
                com.example.core.AppLanguage.AR -> when (sourceTabs.size) {
                    1 -> "الاستيراد الجماعي (مصدر واحد)"
                    2 -> "الاستيراد الجماعي (مصدران)"
                    in 3..10 -> "الاستيراد الجماعي (${sourceTabs.size} مصادر)"
                    else -> "الاستيراد الجماعي (${sourceTabs.size} مصدراً)"
                }
                com.example.core.AppLanguage.FR -> "Import groupé (${sourceTabs.size} sources)"
                com.example.core.AppLanguage.EN -> "Bulk Import (${sourceTabs.size} Sources)"
            }
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = ElevatedObsidian,
        title = {
            Text(
                text = dialogTitle,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                // Dynamic RTL-aware Horizontal Source Strip
                LazyRow(
                    modifier = Modifier.fillMaxWidth().testTag("bulk_source_tabs_row"),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    items(sourceTabs, key = { it.key }) { tab ->
                        FilterChip(
                            selected = activeTab.key == tab.key,
                            onClick = { selectedTabKey = tab.key },
                            label = {
                                Text(
                                    text = tab.label,
                                    maxLines = 1,
                                    softWrap = false,
                                    overflow = TextOverflow.Ellipsis
                                )
                            },
                            modifier = Modifier.testTag("bulk_source_${tab.key}")
                        )
                    }
                }

                if (!activeTab.hasDedicatedParser) {
                    // Safe fallback panel for user-added/custom sources lacking a dedicated search parser
                    val customSrc = activeTab.sourceEntity
                    androidx.compose.material3.Card(
                        shape = RoundedCornerShape(14.dp),
                        colors = androidx.compose.material3.CardDefaults.cardColors(
                            containerColor = com.example.ui.theme.CardSlate
                        ),
                        border = BorderStroke(1.dp, com.example.ui.theme.HairlineSlate),
                        modifier = Modifier.fillMaxWidth().testTag("bulk_custom_source_fallback")
                    ) {
                        Column(
                            modifier = Modifier.padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Text(
                                text = customSrc?.name ?: activeTab.label,
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold
                            )
                            if (customSrc != null) {
                                Text(
                                    text = customSrc.baseUrl.ifBlank { customSrc.apiEndpoint },
                                    style = MaterialTheme.typography.labelSmall,
                                    color = AuroraCyan,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis
                                )
                                StatusBadge(
                                    label = customSrc.lastStatus.uppercase() + (customSrc.lastLatencyMs?.let { " · ${it}ms" } ?: ""),
                                    color = when (customSrc.lastStatus) {
                                        "ok" -> StatusEmerald
                                        "error" -> StatusCrimson
                                        else -> com.example.ui.theme.StatusAmber
                                    }
                                )
                            }
                            Text(
                                text = when (language) {
                                    com.example.core.AppLanguage.AR ->
                                        "هذا المصدر لا يمتلك محرك بحث جماعي مخصص بعد. يمكنك فحص الاتصال أو تشغيل جلب الخلاصة المباشر بأمان."
                                    com.example.core.AppLanguage.FR ->
                                        "Cette source n'a pas encore de parseur de recherche groupée dédié. Vous pouvez tester la connexion ou lancer l'import direct."
                                    com.example.core.AppLanguage.EN ->
                                        "This source doesn't have a dedicated bulk search parser yet. You can safely test the connection or run its direct feed import."
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            if (customSrc != null) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    OutlinedButton(
                                        onClick = { onTestCustomSource(customSrc) },
                                        modifier = Modifier.weight(1f).testTag("bulk_custom_test_btn")
                                    ) {
                                        Text(strings.testConnection, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    }
                                    Button(
                                        onClick = { onImportCustomSource(customSrc) },
                                        colors = ButtonDefaults.buttonColors(containerColor = ElectricViolet),
                                        modifier = Modifier.weight(1f).testTag("bulk_custom_import_btn")
                                    ) {
                                        Text(strings.importNow, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    }
                                }
                            }
                        }
                    }
                } else {
                    Text(
                        text = if (isMetadataOnly) {
                            "${strings.sourceCapabilityMetadata} — ${strings.sourceMetadataWarning}"
                        } else {
                            "${strings.sourceCapabilityChapters} — ${strings.mangadexAttribution}"
                        },
                        style = MaterialTheme.typography.labelSmall,
                        color = if (isMetadataOnly) com.example.ui.theme.StatusAmber else AuroraCyan
                    )
                    OutlinedTextField(
                        value = query,
                        onValueChange = { query = it },
                        label = { Text(strings.importQueryHint) },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth().testTag("mdx_import_query")
                    )
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        val origins = listOf(
                            null to strings.filterAll,
                            "ja" to strings.originMangaJp,
                            "ko" to strings.originManhwaKr,
                            "zh" to strings.originManhuaCn
                        )
                        items(origins) { (code, label) ->
                            FilterChip(
                                selected = selectedOrigin == code,
                                onClick = { selectedOrigin = code },
                                label = { Text(label, maxLines = 1, softWrap = false) }
                            )
                        }
                    }
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        val statuses = listOf(
                            null to strings.filterAll,
                            "ongoing" to strings.filterOngoing,
                            "completed" to strings.filterCompleted,
                            "hiatus" to strings.filterHiatus
                        )
                        items(statuses) { (code, label) ->
                            FilterChip(
                                selected = selectedStatus == code,
                                onClick = { selectedStatus = code },
                                label = { Text(label, maxLines = 1, softWrap = false) }
                            )
                        }
                    }
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        val sorts = listOf(
                            "followedCount" to strings.sortMostRead,
                            "latestUploadedChapter" to strings.sortLatest,
                            "rating" to strings.sortTopRated
                        )
                        items(sorts) { (code, label) ->
                            FilterChip(
                                selected = selectedSort == code,
                                onClick = { selectedSort = code },
                                label = { Text(label, maxLines = 1, softWrap = false) }
                            )
                        }
                    }
                    if (selectedAdapter == "mangadex" && genreTags.isNotEmpty()) {
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            items(genreTags, key = { it.id }) { tag ->
                                val isSel = tag.id in selectedTagIds
                                FilterChip(
                                    selected = isSel,
                                    onClick = {
                                        selectedTagIds = if (isSel) selectedTagIds - tag.id else selectedTagIds + tag.id
                                    },
                                    label = { Text(tag.nameEn, maxLines = 1, softWrap = false) }
                                )
                            }
                        }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(
                            value = batchSizeStr,
                            onValueChange = { batchSizeStr = it.filter(Char::isDigit).take(2) },
                            label = { Text(strings.batchSize) },
                            singleLine = true,
                            modifier = Modifier.weight(1f)
                        )
                        OutlinedTextField(
                            value = offsetStr,
                            onValueChange = { offsetStr = it.filter(Char::isDigit).take(5) },
                            label = { Text(strings.offsetLabel) },
                            singleLine = true,
                            modifier = Modifier.weight(1f)
                        )
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(
                            checked = arabicOnly,
                            onCheckedChange = { arabicOnly = it },
                            modifier = Modifier.testTag("mdx_arabic_only_checkbox")
                        )
                        Text(strings.arabicOnlyImportLabel, style = MaterialTheme.typography.bodyMedium)
                    }
                    if (isMetadataOnly) {
                        Text(
                            text = strings.arabicOnlySourceHint,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(checked = publishImmediately, onCheckedChange = { publishImmediately = it })
                        Text(strings.publishImmediately, style = MaterialTheme.typography.bodyMedium)
                    }
                }
            }
        },
        confirmButton = {
            if (activeTab.hasDedicatedParser) {
                Button(
                    colors = ButtonDefaults.buttonColors(containerColor = ElectricViolet),
                    onClick = {
                        val langs = when (selectedOrigin) {
                            "zh" -> listOf("zh", "zh-hk")
                            null -> emptyList()
                            else -> listOf(selectedOrigin!!)
                        }
                        val sts = if (selectedStatus != null) listOf(selectedStatus!!) else emptyList()
                        val maxBatch = if (selectedAdapter == "jikan") 25 else 50
                        val limit = (batchSizeStr.toIntOrNull() ?: 20).coerceIn(1, maxBatch)
                        val offset = (offsetStr.toIntOrNull() ?: 0).coerceAtLeast(0)
                        onImport(
                            selectedAdapter,
                            query.trim(),
                            langs,
                            if (selectedAdapter == "mangadex") selectedTagIds.toList() else emptyList(),
                            sts,
                            selectedSort,
                            limit,
                            offset,
                            publishImmediately,
                            arabicOnly
                        )
                    },
                    modifier = Modifier.testTag("mdx_confirm_import_btn")
                ) { Text(strings.importNow) }
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(strings.cancel) } }
    )
}

@Composable
fun PreviewPendingDialog(
    item: PendingContentEntity,
    onDismiss: () -> Unit,
    onApprove: () -> Unit,
    onReject: () -> Unit
) {
    val strings = LocalAppStrings.current
    val originLabel = when (item.originCountry.uppercase()) {
        "JP" -> strings.originMangaJp
        "KR" -> strings.originManhwaKr
        "CN" -> strings.originManhuaCn
        else -> ""
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = ElevatedObsidian,
        title = { Text(item.title, maxLines = 2) },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                if (item.coverUrl.isNotBlank()) {
                    AsyncImage(
                        model = item.coverUrl,
                        contentDescription = item.title,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(220.dp)
                            .clip(RoundedCornerShape(12.dp))
                    )
                }
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    if (originLabel.isNotEmpty()) StatusBadge(originLabel, AuroraCyan)
                    StatusBadge(item.workStatus.uppercase(), ElectricViolet)
                }
                if (item.titleAlt.isNotBlank()) {
                    Text(item.titleAlt, style = MaterialTheme.typography.labelSmall, color = AuroraCyan)
                }
                if (item.author.isNotBlank()) {
                    Text("${strings.author}: ${item.author}", style = MaterialTheme.typography.bodyMedium)
                }
                if (item.artist.isNotBlank() && item.artist != item.author) {
                    Text("${strings.artist}: ${item.artist}", style = MaterialTheme.typography.bodyMedium)
                }
                if (item.categoriesText.isNotBlank()) {
                    Text(item.categoriesText, style = MaterialTheme.typography.labelSmall, color = StatusEmerald)
                }
                if (item.description.isNotBlank()) {
                    Text(item.description, style = MaterialTheme.typography.bodyMedium)
                }
                if (item.licenseNote.isNotBlank()) {
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(item.licenseNote, style = MaterialTheme.typography.labelSmall, color = AuroraCyan.copy(alpha = 0.8f))
                }
            }
        },
        confirmButton = {
            if (item.status == "pending") {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = onReject) {
                        Text(strings.reject, color = StatusCrimson)
                    }
                    Button(
                        onClick = onApprove,
                        colors = ButtonDefaults.buttonColors(containerColor = StatusEmerald)
                    ) {
                        Text(strings.approve)
                    }
                }
            } else {
                TextButton(onClick = onDismiss) { Text(strings.cancel) }
            }
        },
        dismissButton = {
            if (item.status == "pending") {
                TextButton(onClick = onDismiss) { Text(strings.cancel) }
            }
        }
    )
}

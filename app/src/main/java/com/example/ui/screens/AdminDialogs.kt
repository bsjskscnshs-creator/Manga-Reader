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
import com.example.core.LocalAppStrings
import com.example.core.UrlSecurityValidator
import com.example.data.local.CategoryEntity
import com.example.data.local.ChapterEntity
import com.example.data.local.MangaEntity
import com.example.data.local.PendingContentEntity
import com.example.data.local.SourceEntity
import com.example.ui.theme.ElevatedObsidian
import java.util.UUID

@Composable
fun MangaEditorDialog(
    existing: MangaEntity?,
    onDismiss: () -> Unit,
    onSave: (MangaEntity, Uri?) -> Unit
) {
    val strings = LocalAppStrings.current
    var title by remember { mutableStateOf(existing?.title.orEmpty()) }
    var description by remember { mutableStateOf(existing?.description.orEmpty()) }
    var author by remember { mutableStateOf(existing?.author.orEmpty()) }
    var artist by remember { mutableStateOf(existing?.artist.orEmpty()) }
    var categoriesCsv by remember { mutableStateOf(existing?.categoriesCsv.orEmpty()) }
    var coverUrl by remember { mutableStateOf(existing?.coverUrl.orEmpty()) }
    var status by remember { mutableStateOf(existing?.status ?: "ongoing") }
    var contentType by remember { mutableStateOf(existing?.contentType ?: "manga") }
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
                        description = description.trim(),
                        author = author.trim(),
                        artist = artist.trim(),
                        categoriesCsv = categoriesCsv.trim(),
                        coverUrl = coverUrl.trim(),
                        status = status,
                        contentType = contentType,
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
                    val base = endpoint.trim().substringBefore("/", endpoint.trim())
                    onSave(
                        SourceEntity(
                            id = UUID.randomUUID().toString(),
                            name = name.trim(),
                            baseUrl = if (base.startsWith("https://")) base else endpoint.trim(),
                            adapterType = "custom_json",
                            apiEndpoint = endpoint.trim(),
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
                OutlinedTextField(value = description, onValueChange = { description = it }, label = { Text("Description") }, minLines = 2, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(value = author, onValueChange = { author = it }, label = { Text(strings.author) }, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(value = categories, onValueChange = { categories = it }, label = { Text("Categories") }, modifier = Modifier.fillMaxWidth())
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    onSave(item.copy(title = title.trim(), description = description.trim(), author = author.trim(), categoriesText = categories.trim()))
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

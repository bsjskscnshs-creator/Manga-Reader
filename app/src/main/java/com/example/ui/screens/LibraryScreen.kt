package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.core.AppLanguage
import com.example.core.LocalAppLanguage
import com.example.core.LocalAppStrings
import com.example.data.local.CategoryEntity
import com.example.data.local.MangaEntity
import com.example.ui.LibraryFilter
import com.example.ui.LibrarySort
import com.example.ui.components.EmptyArtworkState
import com.example.ui.components.MangaCoverCard
import com.example.ui.theme.ElectricViolet
import com.example.ui.theme.ElevatedObsidian
import com.example.ui.theme.HairlineSlate
import com.example.ui.theme.ObsidianBlack
import com.example.ui.theme.SapphireBlue

private fun containsArabicScript(text: String): Boolean =
    text.any { ch ->
        val code = ch.code
        code in 0x0600..0x06FF || code in 0x0750..0x077F || code in 0x08A0..0x08FF || code in 0xFB50..0xFDFF || code in 0xFE70..0xFEFF
    }

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LibraryScreen(
    mangaList: List<MangaEntity>,
    mangaIdsWithArabicChapters: Set<String>,
    categories: List<CategoryEntity>,
    filter: LibraryFilter,
    isRefreshing: Boolean,
    isDeveloperAuthorized: Boolean,
    onPullToRefresh: () -> Unit,
    onQueryChange: (String) -> Unit,
    onCategorySelect: (String?) -> Unit,
    onStatusSelect: (String?) -> Unit,
    onContentTypeSelect: (String?) -> Unit,
    onOriginSelect: (String?) -> Unit,
    onArabicOnlySelect: (Boolean) -> Unit,
    onSortSelect: (LibrarySort) -> Unit,
    onLoadMore: () -> Unit,
    onOpenManga: (String) -> Unit,
    onOpenAdminSources: () -> Unit,
    chapterCounts: Map<String, Int> = emptyMap(),
    catalogHasMore: Boolean = false,
    isLoadingCatalogPage: Boolean = false
) {
    val strings = LocalAppStrings.current
    val language = LocalAppLanguage.current

    val filtered = remember(mangaList, mangaIdsWithArabicChapters, filter) {
        val q = filter.query.trim().lowercase()
        val matched = mangaList.filter { m ->
            val queryOk = q.isEmpty() ||
                m.title.lowercase().contains(q) ||
                m.titleAlt.lowercase().contains(q) ||
                m.author.lowercase().contains(q) ||
                m.artist.lowercase().contains(q) ||
                m.categoriesCsv.lowercase().contains(q)
            val catOk = filter.categorySlug.isNullOrBlank() ||
                m.categoriesCsv.lowercase().contains(filter.categorySlug.lowercase())
            val statusOk = filter.status.isNullOrBlank() || m.status == filter.status
            val typeOk = filter.contentType.isNullOrBlank() || m.contentType == filter.contentType
            val originOk = filter.originCountry.isNullOrBlank() ||
                m.originCountry.equals(filter.originCountry, ignoreCase = true)
            val langOk = !filter.arabicOnly ||
                m.id in mangaIdsWithArabicChapters ||
                containsArabicScript(m.title) ||
                containsArabicScript(m.description)
            queryOk && catOk && statusOk && typeOk && originOk && langOk
        }
        when (filter.sort) {
            LibrarySort.LATEST -> matched.sortedByDescending { it.updatedAt }
            LibrarySort.MOST_READ -> matched.sortedByDescending { it.viewsCount }
            LibrarySort.TOP_RATED -> matched.sortedByDescending { it.ratingAvg }
        }
    }
    val paged = filtered.take(filter.pageLimit)

    PullToRefreshBox(
        isRefreshing = isRefreshing,
        onRefresh = onPullToRefresh,
        modifier = Modifier
            .fillMaxSize()
            .background(ObsidianBlack)
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .background(ObsidianBlack)
        ) {
            // Header + Search Bar
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text(
                    text = strings.navLibrary,
                    style = MaterialTheme.typography.headlineLarge,
                    color = MaterialTheme.colorScheme.onBackground
                )

                OutlinedTextField(
                    value = filter.query,
                    onValueChange = onQueryChange,
                    placeholder = { Text(strings.searchPlaceholder) },
                    leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null) },
                    trailingIcon = {
                        if (filter.query.isNotEmpty()) {
                            IconButton(onClick = { onQueryChange("") }) {
                                Icon(Icons.Rounded.Close, contentDescription = strings.cancel)
                            }
                        }
                    },
                    singleLine = true,
                    shape = RoundedCornerShape(16.dp),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedContainerColor = ElevatedObsidian,
                        unfocusedContainerColor = ElevatedObsidian,
                        focusedBorderColor = ElectricViolet,
                        unfocusedBorderColor = HairlineSlate
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("library_search_input")
                )

                // Content type & language filter chips
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    val langOptions = listOf(
                        false to strings.filterAll,
                        true to strings.filterArabicOnly
                    )
                    items(langOptions) { (arabicOnlyOption, label) ->
                        FilterChip(
                            selected = filter.arabicOnly == arabicOnlyOption,
                            onClick = { onArabicOnlySelect(arabicOnlyOption) },
                            label = { Text(label) },
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = com.example.ui.theme.AuroraCyan,
                                selectedLabelColor = ObsidianBlack,
                                containerColor = ElevatedObsidian
                            ),
                            modifier = Modifier.testTag(if (arabicOnlyOption) "library_lang_ar" else "library_lang_all")
                        )
                    }
                    val types = listOf(
                        null to strings.typeAll,
                        "manga" to strings.typeManga,
                        "novel" to strings.typeNovel
                    )
                    items(types) { (code, label) ->
                        FilterChip(
                            selected = filter.contentType == code,
                            onClick = { onContentTypeSelect(code) },
                            label = { Text(label) },
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = ElectricViolet,
                                selectedLabelColor = MaterialTheme.colorScheme.onPrimary,
                                containerColor = ElevatedObsidian
                            ),
                            modifier = Modifier.testTag("library_type_${code ?: "all"}")
                        )
                    }
                }

                // Origin / Country filter chips (All / Manga JP / Manhwa KR / Manhua CN)
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    val origins = listOf(
                        null to strings.filterAll,
                        "JP" to strings.originMangaJp,
                        "KR" to strings.originManhwaKr,
                        "CN" to strings.originManhuaCn
                    )
                    items(origins) { (code, label) ->
                        FilterChip(
                            selected = filter.originCountry == code,
                            onClick = { onOriginSelect(code) },
                            label = { Text(label) },
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = SapphireBlue,
                                selectedLabelColor = MaterialTheme.colorScheme.onPrimary,
                                containerColor = ElevatedObsidian
                            ),
                            modifier = Modifier.testTag("library_origin_${code ?: "all"}")
                        )
                    }
                }

                // Status filter chips
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    val statuses = listOf(
                        null to strings.filterAll,
                        "ongoing" to strings.filterOngoing,
                        "completed" to strings.filterCompleted,
                        "hiatus" to strings.filterHiatus
                    )
                    items(statuses) { (code, label) ->
                        FilterChip(
                            selected = filter.status == code,
                            onClick = { onStatusSelect(code) },
                            label = { Text(label) },
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = ElectricViolet,
                                selectedLabelColor = MaterialTheme.colorScheme.onPrimary,
                                containerColor = ElevatedObsidian
                            ),
                            modifier = Modifier.testTag("library_status_${code ?: "all"}")
                        )
                    }
                }

                // Sort chips
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    val sorts = listOf(
                        LibrarySort.LATEST to strings.sortLatest,
                        LibrarySort.MOST_READ to strings.sortMostRead,
                        LibrarySort.TOP_RATED to strings.sortTopRated
                    )
                    items(sorts) { (sort, label) ->
                        FilterChip(
                            selected = filter.sort == sort,
                            onClick = { onSortSelect(sort) },
                            label = { Text(label) },
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = SapphireBlue,
                                selectedLabelColor = MaterialTheme.colorScheme.onPrimary,
                                containerColor = ElevatedObsidian
                            ),
                            modifier = Modifier.testTag("library_sort_${sort.name.lowercase()}")
                        )
                    }
                }

                // Categories
                if (categories.isNotEmpty()) {
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        item {
                            FilterChip(
                                selected = filter.categorySlug == null,
                                onClick = { onCategorySelect(null) },
                                label = { Text(strings.filterAll) }
                            )
                        }
                        items(categories, key = { it.id }) { cat ->
                            val label = when (language) {
                                AppLanguage.AR -> cat.nameAr
                                AppLanguage.EN -> cat.nameEn
                                AppLanguage.FR -> cat.nameFr
                            }
                            FilterChip(
                                selected = filter.categorySlug == cat.slug,
                                onClick = { onCategorySelect(if (filter.categorySlug == cat.slug) null else cat.slug) },
                                label = { Text(label) }
                            )
                        }
                    }
                }
            }

            if (paged.isEmpty()) {
                Column(modifier = Modifier.padding(16.dp)) {
                    EmptyArtworkState(
                        drawableRes = R.drawable.img_empty_library,
                        title = strings.emptyLibraryTitle,
                        body = if (mangaList.isEmpty()) strings.emptyLibraryBody else strings.emptySearchBody,
                        primaryActionLabel = if (isDeveloperAuthorized && mangaList.isEmpty()) strings.heroActionSources else strings.syncNow,
                        onPrimaryAction = if (isDeveloperAuthorized && mangaList.isEmpty()) onOpenAdminSources else onPullToRefresh
                    )
                }
            } else {
                LazyVerticalGrid(
                    columns = GridCells.Adaptive(minSize = 152.dp),
                    contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 100.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                    modifier = Modifier.fillMaxSize()
                ) {
                    items(paged, key = { it.id }) { manga ->
                        MangaCoverCard(
                            manga = manga,
                            chapterCountOverride = com.example.core.ChapterOrdering.effectiveCount(manga.chaptersCount, chapterCounts, manga.id),
                            onClick = { onOpenManga(manga.id) }
                        )
                    }
                    if (filtered.size > paged.size || catalogHasMore) {
                        item(span = { GridItemSpan(maxLineSpan) }) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 8.dp),
                                horizontalArrangement = Arrangement.Center
                            ) {
                                OutlinedButton(
                                    onClick = onLoadMore,
                                    enabled = !isLoadingCatalogPage,
                                    border = BorderStroke(1.dp, ElectricViolet),
                                    modifier = Modifier.testTag("library_load_more")
                                ) {
                                    Text(if (isLoadingCatalogPage) strings.loadingMore else strings.loadMore)
                                }
                            }
                        }
                    }
                    item(span = { GridItemSpan(maxLineSpan) }) { Spacer(modifier = Modifier.height(8.dp)) }
                }
            }
        }
    }
}

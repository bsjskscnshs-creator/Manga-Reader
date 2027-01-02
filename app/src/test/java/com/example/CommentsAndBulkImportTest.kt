package com.example

import com.example.core.AppLanguage
import com.example.core.bulkImportTitle
import com.example.core.stringsFor
import com.example.data.importer.AniListSourceClient
import com.example.data.importer.JikanSourceClient
import com.example.data.importer.SourceImporterEngine
import com.example.data.local.CommentReactionEntity
import com.example.data.local.SourceEntity
import com.example.ui.components.buildReactionStatsMap
import com.example.ui.screens.buildBulkSourceTabs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CommentsAndBulkImportTest {

    @Test
    fun buildBulkSourceTabs_mergesBuiltInsWithEnabledCustomSourcesWithoutDuplicates() {
        val sources = listOf(
            // Built-in presets should NOT be double-counted
            SourceEntity(
                id = SourceImporterEngine.MANGADEX_SOURCE_ID,
                name = "MangaDex",
                baseUrl = "https://api.mangadex.org",
                adapterType = "mangadex",
                apiEndpoint = "https://api.mangadex.org/manga"
            ),
            SourceEntity(
                id = JikanSourceClient.SOURCE_ID,
                name = "Jikan",
                baseUrl = "https://api.jikan.moe",
                adapterType = "jikan",
                apiEndpoint = "https://api.jikan.moe/v4/manga"
            ),
            SourceEntity(
                id = AniListSourceClient.SOURCE_ID,
                name = "AniList",
                baseUrl = "https://graphql.anilist.co",
                adapterType = "anilist",
                apiEndpoint = "https://graphql.anilist.co"
            ),
            // Disabled custom source should be excluded
            SourceEntity(
                id = "custom-disabled",
                name = "Disabled Feed",
                baseUrl = "https://disabled.example",
                adapterType = "custom_json",
                apiEndpoint = "https://disabled.example/feed",
                enabled = false
            )
        ) + (1..6).map { idx ->
            SourceEntity(
                id = "custom-$idx",
                name = "Custom $idx",
                baseUrl = "https://custom$idx.example",
                adapterType = "custom_json",
                apiEndpoint = "https://custom$idx.example/feed",
                enabled = true
            )
        }

        val tabs = buildBulkSourceTabs(sources)
        assertEquals(9, tabs.size)
        assertTrue(tabs.take(3).all { it.hasDedicatedParser })
        assertTrue(tabs.drop(3).all { !it.hasDedicatedParser })
        assertEquals("MangaDex", tabs[0].label)
        assertEquals("Custom 1", tabs[3].label)
        assertFalse(tabs.any { it.key == "src_custom-disabled" })
    }

    @Test
    fun bulkImportTitle_formatsArabicAndEnglishCounts() {
        val ar = stringsFor(AppLanguage.AR)
        val en = stringsFor(AppLanguage.EN)
        assertEquals("الاستيراد الجماعي (3 مصادر)", ar.bulkImportTitle(3, AppLanguage.AR))
        assertEquals("الاستيراد الجماعي (9 مصادر)", ar.bulkImportTitle(9, AppLanguage.AR))
        assertEquals("Bulk Import (9 Sources)", en.bulkImportTitle(9, AppLanguage.EN))
    }

    @Test
    fun buildReactionStatsMap_countsHeartAndAngryAndTracksCurrentUser() {
        val reactions = listOf(
            CommentReactionEntity(commentId = "c1", userId = "u1", reaction = "heart"),
            CommentReactionEntity(commentId = "c1", userId = "u2", reaction = "heart"),
            CommentReactionEntity(commentId = "c1", userId = "u3", reaction = "angry"),
            CommentReactionEntity(commentId = "c2", userId = "u2", reaction = "angry")
        )

        val stats = buildReactionStatsMap(reactions, currentUserId = "u1")
        assertEquals(2, stats["c1"]?.heartCount)
        assertEquals(1, stats["c1"]?.angryCount)
        assertEquals("heart", stats["c1"]?.myReaction)

        assertEquals(0, stats["c2"]?.heartCount)
        assertEquals(1, stats["c2"]?.angryCount)
        assertNull(stats["c2"]?.myReaction)
    }
}

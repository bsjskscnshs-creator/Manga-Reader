package com.example

import android.app.Application
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.core.PreferencesManager
import com.example.data.importer.AniListSourceClient
import com.example.data.importer.JikanSourceClient
import com.example.data.importer.SourceCapability
import com.example.data.importer.SourceImporterEngine
import com.example.data.local.ChapterEntity
import com.example.data.local.ChapterPageEntity
import com.example.data.local.MangaEntity
import com.example.data.local.MyMangaDatabase
import com.example.data.local.SourceEntity
import com.example.data.remote.SupabaseClient
import com.example.data.repository.MangaRepository
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class AdminMultiSourceAndDeleteTest {

    @Test
    fun deleteMangaCascade_removesPagesChaptersAndParentMangaAtomically() = runBlocking {
        val ctx = ApplicationProvider.getApplicationContext<Application>()
        val db = Room.inMemoryDatabaseBuilder(ctx, MyMangaDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        try {
            val repo = MangaRepository(
                context = ctx,
                db = db,
                preferences = PreferencesManager(ctx),
                supabase = SupabaseClient(apiKeyProvider = { "" }),
                importer = SourceImporterEngine()
            )
            db.mangaDao().upsertAll(
                listOf(
                    MangaEntity(id = "m1", title = "Work 1", approvalStatus = "approved"),
                    MangaEntity(id = "m2", title = "Work 2", approvalStatus = "approved"),
                    MangaEntity(id = "m3", title = "Keep Me", approvalStatus = "approved")
                )
            )
            db.chapterDao().upsertAll(
                listOf(
                    ChapterEntity(id = "c1", mangaId = "m1", chapterNumber = 1.0),
                    ChapterEntity(id = "c2", mangaId = "m2", chapterNumber = 1.0),
                    ChapterEntity(id = "c3", mangaId = "m3", chapterNumber = 1.0)
                )
            )
            db.chapterDao().upsertPages(
                listOf(
                    ChapterPageEntity(id = "p1", chapterId = "c1", pageNumber = 1, imageUrl = "https://example.com/1.jpg"),
                    ChapterPageEntity(id = "p2", chapterId = "c2", pageNumber = 1, imageUrl = "https://example.com/2.jpg"),
                    ChapterPageEntity(id = "p3", chapterId = "c3", pageNumber = 1, imageUrl = "https://example.com/3.jpg")
                )
            )

            val report = repo.deleteMangaCascade(listOf("m1", "m2"))
            assertEquals(2, report.deletedCount)
            assertEquals(0, report.failedCount)

            assertEquals(listOf("m3"), db.mangaDao().getAllIds())
            assertTrue(db.chapterDao().getAllForManga("m1").isEmpty())
            assertTrue(db.chapterDao().getAllForManga("m2").isEmpty())
            assertTrue(db.chapterDao().getPages("c1").isEmpty())
            assertTrue(db.chapterDao().getPages("c2").isEmpty())
            assertEquals(1, db.chapterDao().getAllForManga("m3").size)
            assertEquals(1, db.chapterDao().getPages("c3").size)
        } finally {
            db.close()
        }
    }

    @Test
    fun jikanParser_mapsOriginStatusAndMetadataOnlyFlag() {
        val raw = """
            {
              "pagination": {"items": {"total": 42}},
              "data": [
                {
                  "mal_id": 121496,
                  "title": "Solo Leveling",
                  "title_english": "Solo Leveling",
                  "type": "Manhwa",
                  "status": "Finished",
                  "synopsis": "Hunter levels up.",
                  "images": {"jpg": {"large_image_url": "https://cdn.myanimelist.net/images/manga/3/222295l.jpg"}},
                  "authors": [{"name": "Chugong"}],
                  "genres": [{"name": "Action"}, {"name": "Fantasy"}]
                }
              ]
            }
        """.trimIndent()
        val src = SourceEntity(
            id = JikanSourceClient.SOURCE_ID,
            name = "Jikan",
            baseUrl = JikanSourceClient.API_BASE_URL,
            adapterType = "jikan",
            apiEndpoint = JikanSourceClient.SEARCH_ENDPOINT
        )
        val (items, total) = JikanSourceClient.parseResponse(raw, src, "job-1")
        assertEquals(42, total)
        assertEquals(1, items.size)
        val item = items.first()
        assertEquals("mal-121496", item.externalId)
        assertEquals("KR", item.originCountry)
        assertEquals("ko", item.originalLanguage)
        assertEquals("completed", item.workStatus)
        assertEquals("", item.pageUrlsCsv)
        assertTrue(item.licenseNote.contains("metadata only"))
    }

    @Test
    fun anilistParser_stripsHtmlAndMapsOriginAndCapability() {
        val raw = """
            {
              "data": {
                "Page": {
                  "pageInfo": {"total": 10},
                  "media": [
                    {
                      "id": 30013,
                      "title": {"english": "One Piece", "romaji": "ONE PIECE", "native": "ワンピース"},
                      "description": "<b>Pirate</b> story<br>with adventure.",
                      "status": "RELEASING",
                      "countryOfOrigin": "JP",
                      "genres": ["Action", "Adventure"],
                      "coverImage": {"extraLarge": "https://s4.anilist.co/file/anilistcdn/media/manga/cover/large/bx30013.png"},
                      "staff": {"edges": [{"role": "Story & Art", "node": {"name": {"full": "Eiichiro Oda"}}}]}
                    }
                  ]
                }
              }
            }
        """.trimIndent()
        val src = SourceEntity(
            id = AniListSourceClient.SOURCE_ID,
            name = "AniList",
            baseUrl = AniListSourceClient.BASE_URL,
            adapterType = "anilist",
            apiEndpoint = AniListSourceClient.GRAPHQL_ENDPOINT
        )
        val (items, total) = AniListSourceClient.parseResponse(raw, src, "job-2")
        assertEquals(10, total)
        assertEquals(1, items.size)
        val item = items.first()
        assertEquals("anilist-30013", item.externalId)
        assertEquals("JP", item.originCountry)
        assertEquals("ongoing", item.workStatus)
        assertEquals("Pirate story with adventure.", item.description)
        assertEquals("Eiichiro Oda", item.author)
        assertEquals("", item.pageUrlsCsv)

        val engine = SourceImporterEngine()
        assertEquals(SourceCapability.CHAPTERS_AND_PAGES, engine.capabilityOf("mangadex"))
        assertEquals(SourceCapability.METADATA_ONLY, engine.capabilityOf("jikan"))
        assertEquals(SourceCapability.METADATA_ONLY, engine.capabilityOf("anilist"))
    }
}

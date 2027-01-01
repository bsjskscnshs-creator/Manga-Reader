package com.example

import android.app.Application
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.core.PreferencesManager
import com.example.data.importer.MangaDexClient
import com.example.data.importer.SourceImporterEngine
import com.example.data.local.MyMangaDatabase
import com.example.data.remote.SupabaseClient
import com.example.data.repository.MangaRepository
import kotlinx.coroutines.runBlocking
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.util.concurrent.atomic.AtomicInteger

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [34])
class MangaDexImporterTest {

    private val sampleSearchJson = """
        {
          "result": "ok",
          "total": 3,
          "limit": 20,
          "offset": 0,
          "data": [
            {
              "id": "jp-manga-001",
              "type": "manga",
              "attributes": {
                "title": { "en": "Blue Blade" },
                "altTitles": [
                  { "ja": "青い刃" },
                  { "ar": "النصل الأزرق" }
                ],
                "description": { "en": "Epic [adventure](https://example.com) story." },
                "originalLanguage": "ja",
                "status": "ongoing",
                "year": 2022,
                "tags": [
                  { "id": "t1", "attributes": { "name": { "en": "Action" } } },
                  { "id": "t2", "attributes": { "name": { "en": "Fantasy" } } }
                ]
              },
              "relationships": [
                { "type": "cover_art", "attributes": { "fileName": "cover1.jpg" } },
                { "type": "author", "attributes": { "name": "Kenji Sato" } },
                { "type": "artist", "attributes": { "name": "Hana Mori" } }
              ]
            },
            {
              "id": "kr-manhwa-002",
              "type": "manga",
              "attributes": {
                "title": { "en": "Shadow Hunter" },
                "altTitles": [
                  { "ko": "그림자 사냥꾼" }
                ],
                "description": { "en": "Korean dungeon crawler." },
                "originalLanguage": "ko",
                "status": "completed",
                "tags": [
                  { "id": "t3", "attributes": { "name": { "en": "Martial Arts" } } }
                ]
              },
              "relationships": [
                { "type": "cover_art", "attributes": { "fileName": "cover2.png" } },
                { "type": "author", "attributes": { "name": "Min-Jun Park" } }
              ]
            },
            {
              "id": "cn-manhua-003",
              "type": "manga",
              "attributes": {
                "title": { "en": "Heavenly Pill" },
                "altTitles": [
                  { "zh": "天丹" }
                ],
                "description": { "en": "Cultivation epic." },
                "originalLanguage": "zh-hk",
                "status": "ongoing",
                "tags": []
              },
              "relationships": [
                { "type": "cover_art", "attributes": { "fileName": "cover3.jpg" } }
              ]
            }
          ]
        }
    """.trimIndent()

    private val sampleFeedJson = """
        {
          "result": "ok",
          "data": [
            {
              "id": "ch-valid-en-1",
              "attributes": {
                "chapter": "1",
                "title": "Awakening",
                "translatedLanguage": "en",
                "pages": 18,
                "externalUrl": null,
                "publishAt": "2026-01-10T12:00:00+00:00"
              },
              "relationships": [
                { "type": "scanlation_group", "attributes": { "name": "SkyScans" } }
              ]
            },
            {
              "id": "ch-valid-en-1-dup",
              "attributes": {
                "chapter": "1",
                "title": "Awakening HQ",
                "translatedLanguage": "en",
                "pages": 24,
                "externalUrl": null,
                "publishAt": "2026-01-11T12:00:00+00:00"
              },
              "relationships": []
            },
            {
              "id": "ch-valid-ar-1",
              "attributes": {
                "chapter": "1",
                "title": "اليقظة",
                "translatedLanguage": "ar",
                "pages": 20,
                "externalUrl": null,
                "publishAt": "2026-01-12T12:00:00+00:00"
              },
              "relationships": []
            },
            {
              "id": "ch-external-skip",
              "attributes": {
                "chapter": "2",
                "title": "Licensed Only",
                "translatedLanguage": "en",
                "pages": 0,
                "externalUrl": "https://mangaplus.shueisha.co.jp/viewer/123",
                "publishAt": "2026-01-13T12:00:00+00:00"
              },
              "relationships": []
            },
            {
              "id": "ch-empty-skip",
              "attributes": {
                "chapter": "3",
                "title": "Empty Pages",
                "translatedLanguage": "en",
                "pages": 0,
                "externalUrl": null,
                "publishAt": "2026-01-14T12:00:00+00:00"
              },
              "relationships": []
            }
          ]
        }
    """.trimIndent()

    private val sampleAtHomeJson = """
        {
          "result": "ok",
          "baseUrl": "https://uploads.mangadex.network",
          "chapter": {
            "hash": "abc123hash",
            "data": ["1-full.png", "2-full.png"],
            "dataSaver": ["1-saver.jpg", "2-saver.jpg", "3-saver.jpg"]
          }
        }
    """.trimIndent()

    @Test
    fun parseMangaSearch_mapsCountriesAltTitlesCoversAndMarkdown() {
        val result = MangaDexClient.parseMangaSearchResponse(sampleSearchJson)
        assertEquals(3, result.items.size)

        val jp = result.items[0]
        assertEquals("JP", jp.originCountry)
        assertEquals("ja", jp.originalLanguage)
        // Arabic title inside altTitles is promoted as primary title while English stays in altTitles
        assertEquals("النصل الأزرق", jp.title)
        assertTrue(jp.hasArabicTitle)
        assertTrue(jp.altTitles.contains("Blue Blade"))
        assertTrue(jp.altTitles.contains("青い刃"))
        assertEquals("https://uploads.mangadex.org/covers/jp-manga-001/cover1.jpg.512.jpg", jp.coverUrl)
        assertEquals("Kenji Sato", jp.author)
        assertEquals("Hana Mori", jp.artist)
        assertEquals("Epic adventure story.", jp.description)
        assertEquals(listOf("Action", "Fantasy"), jp.tags)

        assertEquals("KR", result.items[1].originCountry)
        assertEquals("Shadow Hunter", result.items[1].title)
        assertFalse(result.items[1].hasArabicTitle)
        assertEquals("CN", result.items[2].originCountry)
    }

    @Test
    fun parseChaptersFeed_skipsExternalAndEmptyAndPrioritizesArabicAndMostPages() {
        val chapters = MangaDexClient.parseChaptersFeedResponse(sampleFeedJson)
        assertEquals(2, chapters.size)
        // Arabic Ch.1 comes before English Ch.1
        assertEquals("ch-valid-ar-1", chapters[0].externalId)
        assertEquals("ar", chapters[0].language)
        assertEquals(20, chapters[0].pagesCount)
        // English Ch.1 deduplicated keeping 24-page release
        assertEquals("ch-valid-en-1-dup", chapters[1].externalId)
        assertEquals(24, chapters[1].pagesCount)
        assertTrue(chapters.none { it.externalId == "ch-external-skip" || it.externalId == "ch-empty-skip" })
    }

    @Test
    fun parseAtHome_constructsOrderedDataSaverAndFullUrls() {
        val res = MangaDexClient.parseAtHomeResponse(sampleAtHomeJson)
        assertEquals(
            listOf(
                "https://uploads.mangadex.network/data-saver/abc123hash/1-saver.jpg",
                "https://uploads.mangadex.network/data-saver/abc123hash/2-saver.jpg",
                "https://uploads.mangadex.network/data-saver/abc123hash/3-saver.jpg"
            ),
            res.dataSaverUrls
        )
        assertEquals(
            listOf(
                "https://uploads.mangadex.network/data/abc123hash/1-full.png",
                "https://uploads.mangadex.network/data/abc123hash/2-full.png"
            ),
            res.dataUrls
        )
    }

    @Test
    fun parseAtHome_rejectsNonHttpsBaseUrl() {
        val bad = """{"baseUrl":"http://evil.example.com","chapter":{"hash":"x","data":["1.png"]}}"""
        val thrown = runCatching { MangaDexClient.parseAtHomeResponse(bad) }.exceptionOrNull()
        assertTrue(thrown is SecurityException)
    }

    @Test
    fun bulkImportAndDynamicPageRefresh_endToEndWithRoomAndRetryOn429() = runBlocking {
        val searchCalls = AtomicInteger(0)
        val atHomeCalls = AtomicInteger(0)
        var capturedUserAgent = ""

        val fakeClient = OkHttpClient.Builder()
            .addInterceptor(Interceptor { chain ->
                val req = chain.request()
                capturedUserAgent = req.header("User-Agent").orEmpty()
                val path = req.url.encodedPath
                val (code, body) = when {
                    path == "/manga" -> {
                        if (searchCalls.incrementAndGet() == 1) {
                            429 to "{}" // trigger retry once
                        } else {
                            200 to sampleSearchJson
                        }
                    }
                    path.endsWith("/feed") -> 200 to sampleFeedJson
                    path.startsWith("/at-home/server/") -> {
                        val n = atHomeCalls.incrementAndGet()
                        val host = if (n == 1) "https://uploads.mangadex.network" else "https://refreshed.mangadex.network"
                        200 to """{"baseUrl":"$host","chapter":{"hash":"h$n","data":["p1.png"],"dataSaver":["p1.jpg","p2.jpg"]}}"""
                    }
                    else -> 404 to "{}"
                }
                Response.Builder()
                    .request(req)
                    .protocol(Protocol.HTTP_1_1)
                    .code(code)
                    .message(if (code == 200) "OK" else "Rate Limited")
                    .body(body.toResponseBody("application/json".toMediaType()))
                    .build()
            })
            .build()

        val mdxClient = MangaDexClient(
            httpClient = fakeClient,
            resolveHostCheck = false,
            minRequestIntervalMs = 0L
        )
        val ctx = ApplicationProvider.getApplicationContext<Application>()
        val db = Room.inMemoryDatabaseBuilder(ctx, MyMangaDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        try {
            val repo = MangaRepository(
                context = ctx,
                db = db,
                preferences = PreferencesManager(ctx),
                supabase = SupabaseClient(),
                importer = SourceImporterEngine(mdxClient)
            )

            // 1. Bulk import with direct publish
            val job1 = repo.bulkImportFromMangaDex(limit = 3, publishImmediately = true)
            assertEquals("completed", job1.status)
            assertEquals(3, job1.itemsFetched)
            assertEquals(3, job1.itemsQueued)
            assertEquals(0, job1.duplicatesSkipped)
            assertEquals(2, searchCalls.get()) // retried once after HTTP 429
            assertEquals(MangaDexClient.USER_AGENT, capturedUserAgent)

            // 2. Duplicate protection on second run
            val job2 = repo.bulkImportFromMangaDex(limit = 3, publishImmediately = false)
            assertEquals(0, job2.itemsQueued)
            assertEquals(3, job2.duplicatesSkipped)

            // 3. Verify chapters were synced for JP manga & Arabic title promoted
            val jpManga = db.mangaDao().findBySourceExternal(SourceImporterEngine.MANGADEX_SOURCE_ID, "jp-manga-001")!!
            assertEquals("JP", jpManga.originCountry)
            assertEquals("النصل الأزرق", jpManga.title)
            // AR Ch.1 and EN Ch.1 share chapterNumber 1.0, so distinct count is 1
            assertEquals(1, jpManga.chaptersCount)
            assertTrue(jpManga.titleAlt.contains("Blue Blade"))

            // 4. First chapter open fetches @Home pages dynamically and caches them
            val ch = db.chapterDao().findBySourceExternal(SourceImporterEngine.MANGADEX_SOURCE_ID, "ch-valid-ar-1")!!
            val pages1 = repo.ensureChapterPagesLoaded(ch.id).getOrThrow()
            assertEquals(2, pages1.size)
            assertEquals("https://uploads.mangadex.network/data-saver/h1/p1.jpg", pages1[0].imageUrl)
            assertEquals(1, atHomeCalls.get())

            // 5. Immediate re-open uses cached fresh pages (no extra @Home request)
            val pagesCached = repo.ensureChapterPagesLoaded(ch.id).getOrThrow()
            assertEquals(pages1[0].imageUrl, pagesCached[0].imageUrl)
            assertEquals(1, atHomeCalls.get())

            // 6. Expired/forced refresh re-fetches fresh @Home URLs
            val pagesRefreshed = repo.ensureChapterPagesLoaded(ch.id, forceRefresh = true).getOrThrow()
            assertEquals("https://refreshed.mangadex.network/data-saver/h2/p1.jpg", pagesRefreshed[0].imageUrl)
            assertEquals(2, atHomeCalls.get())
            assertFalse(pagesRefreshed.isEmpty())
        } finally {
            db.close()
        }
    }

    @Test
    fun arabicOnlySearchAndFeed_sendStrictlyArabicLanguageQueryParams() = runBlocking {
        val capturedUrls = mutableListOf<String>()
        val fakeClient = OkHttpClient.Builder()
            .addInterceptor(Interceptor { chain ->
                val req = chain.request()
                capturedUrls.add(req.url.toString())
                val body = if (req.url.encodedPath.endsWith("/feed")) {
                    """{"result":"ok","data":[]}"""
                } else {
                    sampleSearchJson
                }
                Response.Builder()
                    .request(req)
                    .protocol(Protocol.HTTP_1_1)
                    .code(200)
                    .message("OK")
                    .body(body.toResponseBody("application/json".toMediaType()))
                    .build()
            })
            .build()

        val mdx = MangaDexClient(
            httpClient = fakeClient,
            resolveHostCheck = false,
            minRequestIntervalMs = 0L
        )
        mdx.searchManga(availableTranslatedLanguages = listOf("ar"), limit = 5).getOrThrow()
        val chapters = mdx.fetchChapters(mangaExternalId = "jp-manga-001", arabicOnly = true).getOrThrow()

        assertTrue(chapters.isEmpty())
        assertTrue(capturedUrls[0].contains("availableTranslatedLanguage%5B%5D=ar") || capturedUrls[0].contains("availableTranslatedLanguage[]=ar"))
        assertTrue(capturedUrls[1].contains("translatedLanguage%5B%5D=ar") || capturedUrls[1].contains("translatedLanguage[]=ar"))
        assertFalse(capturedUrls[1].contains("=en"))
        assertTrue(MangaDexClient.containsArabicScript("النصل الأزرق"))
        assertFalse(MangaDexClient.containsArabicScript("Blue Blade"))
    }
}

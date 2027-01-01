package com.example

import android.app.Application
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.core.PreferencesManager
import com.example.data.importer.MangaDexClient
import com.example.data.importer.MangaDexHttpException
import com.example.data.importer.SourceImporterEngine
import com.example.data.local.ChapterEntity
import com.example.data.local.MangaEntity
import com.example.data.local.MyMangaDatabase
import com.example.data.remote.SupabaseClient
import com.example.data.repository.ChapterPagesLoadException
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
import java.util.UUID
import java.util.concurrent.atomic.AtomicInteger

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class ChapterSyncPipelineTest {

    private fun jsonResponse(request: okhttp3.Request, code: Int, body: String): Response =
        Response.Builder()
            .request(request)
            .protocol(Protocol.HTTP_1_1)
            .code(code)
            .message(if (code == 200) "OK" else "Error")
            .body(body.toResponseBody("application/json".toMediaType()))
            .build()

    private fun makeFeedJson(total: Int, startNum: Int, count: Int, lang: String = "en"): String {
        val items = (0 until count).joinToString(",") { idx ->
            val ch = startNum + idx
            val uuid = UUID.nameUUIDFromBytes("ch-$lang-$ch".toByteArray()).toString()
            """
            {
              "id": "$uuid",
              "type": "chapter",
              "attributes": {
                "chapter": "$ch",
                "title": "Episode $ch",
                "translatedLanguage": "$lang",
                "pages": 18,
                "externalUrl": null,
                "publishAt": "2025-01-01T00:00:00+00:00"
              },
              "relationships": []
            }
            """.trimIndent()
        }
        return """{"result":"ok","total":$total,"data":[$items]}"""
    }

    @Test
    fun fetchAllChaptersDetailed_paginatesEntireSeriesFromOneToLatest() = runBlocking {
        val requestedOffsets = mutableListOf<Int>()
        val fakeClient = OkHttpClient.Builder()
            .addInterceptor(Interceptor { chain ->
                val req = chain.request()
                val offset = req.url.queryParameter("offset")?.toIntOrNull() ?: 0
                requestedOffsets.add(offset)
                val body = when (offset) {
                    0 -> makeFeedJson(total = 250, startNum = 1, count = 100)
                    100 -> makeFeedJson(total = 250, startNum = 101, count = 100)
                    200 -> makeFeedJson(total = 250, startNum = 201, count = 50)
                    else -> """{"result":"ok","total":250,"data":[]}"""
                }
                jsonResponse(req, 200, body)
            })
            .build()

        val mdx = MangaDexClient(httpClient = fakeClient, resolveHostCheck = false, minRequestIntervalMs = 0L)
        val result = mdx.fetchAllChaptersDetailed("11111111-1111-1111-1111-111111111111").getOrThrow()

        assertEquals(listOf(0, 100, 200), requestedOffsets)
        assertEquals(3, result.pagesWalked)
        assertEquals(250, result.chapters.size)
        assertEquals(1.0, result.chapters.first().chapterNumber, 0.001)
        assertEquals(250.0, result.chapters.last().chapterNumber, 0.001)
    }

    @Test
    fun fetchAllChaptersDetailed_respectsExplicitEnglishFallback() = runBlocking {
        val fakeClient = OkHttpClient.Builder()
            .addInterceptor(Interceptor { chain ->
                val req = chain.request()
                val langs = req.url.queryParameterValues("translatedLanguage[]")
                val body = if (langs == listOf("ar")) {
                    """{"result":"ok","total":0,"data":[]}"""
                } else {
                    makeFeedJson(total = 3, startNum = 1, count = 3, lang = "en")
                }
                jsonResponse(req, 200, body)
            })
            .build()

        val mdx = MangaDexClient(httpClient = fakeClient, resolveHostCheck = false, minRequestIntervalMs = 0L)
        val strictAr = mdx.fetchAllChaptersDetailed(
            "11111111-1111-1111-1111-111111111111",
            arabicOnly = true,
            allowEnglishFallback = false
        ).getOrThrow()
        assertTrue(strictAr.chapters.isEmpty())
        assertFalse(strictAr.usedLanguageFallback)

        val fallback = mdx.fetchAllChaptersDetailed(
            "11111111-1111-1111-1111-111111111111",
            arabicOnly = true,
            allowEnglishFallback = true
        ).getOrThrow()
        assertEquals(3, fallback.chapters.size)
        assertTrue(fallback.usedLanguageFallback)
        assertEquals("en", fallback.chapters.first().language)
    }

    @Test
    fun fetchChapterPages_providesClearDiagnosticsAndFallsBackToFullData() = runBlocking {
        val mode = AtomicInteger(0)
        val fakeClient = OkHttpClient.Builder()
            .addInterceptor(Interceptor { chain ->
                val req = chain.request()
                when (mode.get()) {
                    0 -> jsonResponse(req, 404, """{"errors":[{"detail":"Not found"}]}""")
                    1 -> jsonResponse(
                        req,
                        200,
                        """{"baseUrl":"https://uploads.mangadex.network","chapter":{"hash":"h99","data":[],"dataSaver":[]}}"""
                    )
                    else -> jsonResponse(
                        req,
                        200,
                        """{"baseUrl":"https://uploads.mangadex.network","chapter":{"hash":"h99","data":["full1.png"],"dataSaver":[]}}"""
                    )
                }
            })
            .build()

        val mdx = MangaDexClient(httpClient = fakeClient, resolveHostCheck = false, minRequestIntervalMs = 0L)

        // HTTP 404 diagnostic
        mode.set(0)
        val err404 = mdx.fetchChapterPages("ch-404").exceptionOrNull()
        assertTrue(err404 is MangaDexHttpException)
        assertTrue(err404!!.message!!.contains("404"))

        // Empty pages diagnostic
        mode.set(1)
        val errEmpty = mdx.fetchChapterPages("ch-empty").exceptionOrNull()
        assertTrue(errEmpty!!.message!!.contains("empty pages") || errEmpty.message!!.contains("بدون صور"))

        // Fallback from empty dataSaver -> full data array
        mode.set(2)
        val fallbackPages = mdx.fetchChapterPages("ch-full", preferDataSaver = true).getOrThrow()
        assertEquals(listOf("https://uploads.mangadex.network/data/h99/full1.png"), fallbackPages)
    }

    @Test
    fun ensureChapterPagesLoaded_infersMangaDexFromLegacyNullSourceId_andReportsRealReasonWhenMissing() = runBlocking {
        val atHomeUuid = "22222222-2222-2222-2222-222222222222"
        val atHomeCalls = AtomicInteger(0)
        val fakeClient = OkHttpClient.Builder()
            .addInterceptor(Interceptor { chain ->
                val req = chain.request()
                if (req.url.encodedPath.contains("/at-home/server/$atHomeUuid")) {
                    atHomeCalls.incrementAndGet()
                    jsonResponse(
                        req,
                        200,
                        """{"baseUrl":"https://uploads.mangadex.network","chapter":{"hash":"abc","data":[],"dataSaver":["01.jpg","02.jpg"]}}"""
                    )
                } else {
                    jsonResponse(req, 404, """{}""")
                }
            })
            .build()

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
                importer = SourceImporterEngine(
                    MangaDexClient(httpClient = fakeClient, resolveHostCheck = false, minRequestIntervalMs = 0L)
                )
            )
            db.mangaDao().upsert(
                MangaEntity(
                    id = "manga-kaiju",
                    title = "Kaiju No. 8",
                    licenseNote = "MangaDex API v5",
                    approvalStatus = "approved"
                )
            )
            // Legacy chapter synced from Supabase where source_id was NULL, but external_id is a MangaDex UUID
            db.chapterDao().upsert(
                ChapterEntity(
                    id = "ch-legacy-mdx",
                    mangaId = "manga-kaiju",
                    chapterNumber = 1.0,
                    language = "en",
                    pagesCount = 2,
                    sourceId = null,
                    externalId = atHomeUuid
                )
            )
            val inferredPages = repo.ensureChapterPagesLoaded("ch-legacy-mdx").getOrThrow()
            assertEquals(2, inferredPages.size)
            assertEquals(1, atHomeCalls.get())

            // Chapter with NO source_id, NO external_id, NO chapter_pages -> must return diagnostic failure
            db.chapterDao().upsert(
                ChapterEntity(
                    id = "ch-broken",
                    mangaId = "manga-kaiju",
                    chapterNumber = 2.0,
                    language = "ar",
                    pagesCount = 15,
                    sourceId = null,
                    externalId = null
                )
            )
            val brokenErr = repo.ensureChapterPagesLoaded("ch-broken").exceptionOrNull()
            assertTrue(brokenErr is ChapterPagesLoadException)
            assertTrue(brokenErr!!.message!!.contains("chapter_pages"))

            // External-only chapter -> must explain external link clearly
            db.chapterDao().upsert(
                ChapterEntity(
                    id = "ch-external",
                    mangaId = "manga-kaiju",
                    chapterNumber = 3.0,
                    language = "en",
                    pagesCount = 0,
                    sourceId = null,
                    externalId = null,
                    externalUrl = "https://mangaplus.shueisha.co.jp/viewer/123"
                )
            )
            val extErr = repo.ensureChapterPagesLoaded("ch-external").exceptionOrNull()
            assertTrue(extErr is ChapterPagesLoadException)
            assertTrue(extErr!!.message!!.contains("رابط خارجي"))
        } finally {
            db.close()
        }
    }

    @Test
    fun syncChaptersForMangaDetailed_skipsDuplicatesOnRepeatSync() = runBlocking {
        val fakeClient = OkHttpClient.Builder()
            .addInterceptor(Interceptor { chain ->
                jsonResponse(chain.request(), 200, makeFeedJson(total = 5, startNum = 1, count = 5, lang = "ar"))
            })
            .build()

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
                importer = SourceImporterEngine(
                    MangaDexClient(httpClient = fakeClient, resolveHostCheck = false, minRequestIntervalMs = 0L)
                )
            )
            val manga = MangaEntity(
                id = "manga-dedup",
                title = "Chainsaw Man",
                sourceId = SourceImporterEngine.MANGADEX_SOURCE_ID,
                externalId = "33333333-3333-3333-3333-333333333333",
                approvalStatus = "approved"
            )
            db.mangaDao().upsert(manga)

            val run1 = repo.syncChaptersForMangaDetailed(manga, arabicOnly = true).getOrThrow()
            assertEquals(5, run1.addedCount)
            assertEquals(0, run1.skippedDuplicates)

            val run2 = repo.syncChaptersForMangaDetailed(manga, arabicOnly = true).getOrThrow()
            assertEquals(0, run2.addedCount)
            assertEquals(5, run2.skippedDuplicates)
            assertEquals(5, db.chapterDao().getAllForManga(manga.id).size)
        } finally {
            db.close()
        }
    }

    @Test
    fun backfillChaptersDetailed_fillsMissingArabicRangeFromOneToLatest_withoutDuplicates() = runBlocking {
        // Simulates Kimetsu no Yaiba: Arabic starts at Ch. 118 (91 chapters with gaps),
        // while English has full 1..205 range across 3 paginated feed pages.
        val arNumbers = (118..208).toList() // 91 chapters starting from 118
        val fakeClient = OkHttpClient.Builder()
            .addInterceptor(Interceptor { chain ->
                val req = chain.request()
                val langs = req.url.queryParameterValues("translatedLanguage[]")
                val offset = req.url.queryParameter("offset")?.toIntOrNull() ?: 0
                val body = if (langs == listOf("ar")) {
                    val slice = arNumbers.drop(offset).take(100)
                    val items = slice.joinToString(",") { ch ->
                        val uuid = UUID.nameUUIDFromBytes("kny-ar-$ch".toByteArray()).toString()
                        """{"id":"$uuid","type":"chapter","attributes":{"chapter":"$ch","title":"AR $ch","translatedLanguage":"ar","pages":19,"externalUrl":null,"publishAt":"2024-01-01T00:00:00+00:00"},"relationships":[]}"""
                    }
                    """{"result":"ok","total":${arNumbers.size},"data":[$items]}"""
                } else {
                    when (offset) {
                        0 -> makeFeedJson(total = 205, startNum = 1, count = 100, lang = "en")
                        100 -> makeFeedJson(total = 205, startNum = 101, count = 100, lang = "en")
                        200 -> makeFeedJson(total = 205, startNum = 201, count = 5, lang = "en")
                        else -> """{"result":"ok","total":205,"data":[]}"""
                    }
                }
                jsonResponse(req, 200, body)
            })
            .build()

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
                importer = SourceImporterEngine(
                    MangaDexClient(httpClient = fakeClient, resolveHostCheck = false, minRequestIntervalMs = 0L)
                )
            )
            val kny = MangaEntity(
                id = "manga-kny",
                title = "قاتل الشياطين",
                sourceId = SourceImporterEngine.MANGADEX_SOURCE_ID,
                externalId = "44444444-4444-4444-4444-444444444444",
                approvalStatus = "approved"
            )
            db.mangaDao().upsert(kny)

            // Step 1: initial partial Arabic-only import (starts at 118, 91 chapters)
            val initial = repo.syncChaptersForMangaDetailed(kny, arabicOnly = true).getOrThrow()
            assertEquals(91, initial.addedCount)
            assertEquals(118.0, initial.firstChapterNumber ?: 0.0, 0.001)

            // Step 2: Backfill 1 -> Latest fills missing chapters 1..117+ from English without duplicating AR 118..208
            val backfill = repo.syncChaptersForMangaDetailed(kny, arabicOnly = false, backfillMissing = true).getOrThrow()
            assertEquals(205, backfill.fallbackAddedCount)
            assertEquals(0, backfill.arabicAddedCount)
            assertEquals(91, backfill.skippedDuplicates)
            assertEquals(1.0, backfill.firstChapterNumber ?: 0.0, 0.001)
            assertEquals(208.0, backfill.lastChapterNumber ?: 0.0, 0.001)

            // Verify gap summary detects missing Arabic range (1..117) while preferring Arabic for 118..205
            val allChapters = db.chapterDao().getAllForManga(kny.id)
            val gaps = com.example.core.ChapterOrdering.analyzeGaps(allChapters)
            assertEquals(91, gaps.arabicCount)
            assertEquals(118.0, gaps.firstArabicChapter ?: 0.0, 0.001)
            assertEquals(117, gaps.missingArabicCount)
            assertEquals(0, gaps.missingIntegerCount)

            val sortedMixed = com.example.core.ChapterOrdering.normalizeAndSort(allChapters, preferredLanguage = "ar", ascending = true)
            assertEquals(1.0, sortedMixed.first().chapterNumber, 0.001)
            assertEquals("en", sortedMixed.first().language)
            assertEquals("ar", sortedMixed.first { it.chapterNumber == 118.0 }.language)
            assertEquals(208.0, sortedMixed.last().chapterNumber, 0.001)
        } finally {
            db.close()
        }
    }

    @Test
    fun paginateFeed_doesNotStopEarlyWhenShortPagePrecedesRemoteTotal() = runBlocking {
        val requestedOffsets = mutableListOf<Int>()
        val fakeClient = OkHttpClient.Builder()
            .addInterceptor(Interceptor { chain ->
                val req = chain.request()
                val offset = req.url.queryParameter("offset")?.toIntOrNull() ?: 0
                requestedOffsets.add(offset)
                val body = when (offset) {
                    // Simulate MangaDex returning 90 valid rows while total=150
                    0 -> makeFeedJson(total = 150, startNum = 1, count = 90, lang = "en")
                    100 -> makeFeedJson(total = 150, startNum = 101, count = 50, lang = "en")
                    else -> """{"result":"ok","total":150,"data":[]}"""
                }
                jsonResponse(req, 200, body)
            })
            .build()

        val mdx = MangaDexClient(httpClient = fakeClient, resolveHostCheck = false, minRequestIntervalMs = 0L)
        val result = mdx.fetchAllChaptersDetailed(
            mangaExternalId = "55555555-5555-5555-5555-555555555555",
            arabicOnly = false
        ).getOrThrow()

        assertEquals(listOf(0, 100), requestedOffsets)
        assertEquals(140, result.chapters.size)
        assertEquals(1.0, result.chapters.first().chapterNumber, 0.001)
        assertEquals(150.0, result.chapters.last().chapterNumber, 0.001)
    }

    @Test
    fun analyzeGaps_detectsExactMissingRanges() {
        val sample = listOf(126.0, 127.0, 128.0, 129.0, 146.0).mapIndexed { idx, num ->
            com.example.data.local.ChapterEntity(
                id = "ch-$idx",
                mangaId = "m1",
                chapterNumber = num,
                title = "",
                language = "ar",
                pagesCount = 18,
                approvalStatus = "approved"
            )
        }
        val gaps = com.example.core.ChapterOrdering.analyzeGaps(sample)
        assertEquals(listOf("1-125", "130-145"), gaps.missingRanges)
        assertEquals(listOf("1-125", "130-145"), gaps.missingArabicRanges)
        assertEquals(141, gaps.missingIntegerCount)
    }
}

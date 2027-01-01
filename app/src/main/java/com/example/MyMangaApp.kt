package com.example

import android.app.Application
import android.content.Intent
import android.os.Looper
import android.util.Log
import coil.ImageLoader
import coil.ImageLoaderFactory
import coil.disk.DiskCache
import coil.memory.MemoryCache
import com.example.core.CrashReporter
import com.example.core.PreferencesManager
import com.example.data.importer.SourceImporterEngine
import com.example.data.local.MyMangaDatabase
import com.example.data.remote.SupabaseClient
import com.example.data.repository.MangaRepository
import kotlin.system.exitProcess

class AppContainer(app: Application) {
    val database: MyMangaDatabase = MyMangaDatabase.getInstance(app)
    val preferences: PreferencesManager = PreferencesManager(app)
    val supabaseClient: SupabaseClient = SupabaseClient()
    val importerEngine: SourceImporterEngine = SourceImporterEngine()
    val repository: MangaRepository = MangaRepository(
        context = app,
        db = database,
        preferences = preferences,
        supabase = supabaseClient,
        importer = importerEngine
    )
}

class MyMangaApp : Application(), ImageLoaderFactory {
    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        CrashReporter.init(this)
        installGlobalCrashHandler()
        container = AppContainer(this)
    }

    override fun newImageLoader(): ImageLoader {
        val imageHttpClient = okhttp3.OkHttpClient.Builder()
            .connectTimeout(10, java.util.concurrent.TimeUnit.SECONDS)
            .readTimeout(18, java.util.concurrent.TimeUnit.SECONDS)
            .connectionPool(okhttp3.ConnectionPool(12, 5, java.util.concurrent.TimeUnit.MINUTES))
            .dispatcher(
                okhttp3.Dispatcher().apply {
                    maxRequests = 32
                    maxRequestsPerHost = 6
                }
            )
            .addInterceptor { chain ->
                val request = chain.request()
                val response = chain.proceed(request)
                // Never retry 404/410/403 (prevents retry storms on missing/blocked pages)
                if (response.code == 429 || response.code in 502..504) {
                    val retryAfterSec = response.header("Retry-After")?.toLongOrNull() ?: 1L
                    val waitMs = (retryAfterSec * 1000L).coerceIn(300L, 2000L)
                    response.close()
                    try {
                        Thread.sleep(waitMs)
                    } catch (_: InterruptedException) {
                        Thread.currentThread().interrupt()
                    }
                    chain.proceed(request)
                } else {
                    response
                }
            }
            .build()

        return ImageLoader.Builder(this)
            .okHttpClient(imageHttpClient)
            .allowHardware(false) // avoids hardware bitmap canvas crashes on certain GPUs/emulators
            .crossfade(180)
            .respectCacheHeaders(false) // aggressive disk caching for manga pages & covers
            .memoryCache {
                MemoryCache.Builder(this)
                    .maxSizePercent(0.20)
                    .build()
            }
            .diskCache {
                DiskCache.Builder()
                    .directory(cacheDir.resolve("coil_image_cache"))
                    .maxSizeBytes(256L * 1024L * 1024L)
                    .build()
            }
            .build()
    }

    private fun installGlobalCrashHandler() {
        val defaultHandler = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, throwable ->
            val isMainThread = thread == Looper.getMainLooper().thread
            try {
                CrashReporter.record(
                    throwable = throwable,
                    source = if (isMainThread) "main_thread" else "background_thread",
                    threadName = thread.name,
                    isFatal = isMainThread,
                    persist = isMainThread
                )
                if (!isMainThread) {
                    // Non-UI background failure: keep app running and surface ErrorFallbackScreen safely
                    return@setDefaultUncaughtExceptionHandler
                }
                if (CrashReporter.shouldAutoRelaunch()) {
                    val intent = Intent(this, MainActivity::class.java).apply {
                        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
                    }
                    startActivity(intent)
                    android.os.Process.killProcess(android.os.Process.myPid())
                    exitProcess(10)
                }
            } catch (handlerError: Throwable) {
                Log.e("MyMangaApp", "Global crash handler error: ${handlerError.message}", handlerError)
            }
            defaultHandler?.uncaughtException(thread, throwable)
        }
    }
}

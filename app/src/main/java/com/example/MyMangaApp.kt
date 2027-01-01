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
        return ImageLoader.Builder(this)
            .allowHardware(false) // avoids hardware bitmap canvas crashes on certain GPUs/emulators
            .crossfade(true)
            .respectCacheHeaders(false)
            .memoryCache {
                MemoryCache.Builder(this)
                    .maxSizePercent(0.15)
                    .build()
            }
            .diskCache {
                DiskCache.Builder()
                    .directory(cacheDir.resolve("coil_image_cache"))
                    .maxSizeBytes(64L * 1024L * 1024L)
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

package com.example

import android.app.Application
import com.example.core.PreferencesManager
import com.example.data.importer.SourceImporterEngine
import com.example.data.local.MyMangaDatabase
import com.example.data.remote.SupabaseClient
import com.example.data.repository.MangaRepository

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

class MyMangaApp : Application() {
    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)
    }
}

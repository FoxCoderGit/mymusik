package com.foxcode.mymusik

import android.app.Application

class AiMusicApp : Application() {
    val container: AppContainer by lazy { AppContainer(this) }
}

class AppContainer(application: Application) {
    private val appContext = application.applicationContext

    val database: AppDatabase by lazy { AppDatabase.create(appContext) }
    val settingsRepository: SettingsRepository by lazy { SettingsRepository(appContext) }
    val scanner: MediaStoreScanner by lazy { MediaStoreScanner(appContext) }
    val recommender: MusicRecommender by lazy { MusicRecommender() }
    val analyzer: MusicEmbeddingEngine by lazy { MusicEmbeddingEngine(appContext) }
    val legacyImporter: LegacyMetadataImporter by lazy { LegacyMetadataImporter(appContext) }
    val aiMusicAnalysisImporter: AiMusicAnalysisImporter by lazy { AiMusicAnalysisImporter(appContext) }
    val libraryRepository: MusicLibraryRepository by lazy {
        MusicLibraryRepository(
            context = appContext,
            trackDao = database.trackDao(),
            settingsRepository = settingsRepository,
            scanner = scanner,
            analyzer = analyzer,
            recommender = recommender,
            legacyImporter = legacyImporter,
            aiMusicAnalysisImporter = aiMusicAnalysisImporter
        )
    }
}

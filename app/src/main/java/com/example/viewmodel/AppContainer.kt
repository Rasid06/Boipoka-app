package com.example.viewmodel

import android.content.Context
import com.example.R
import com.example.data.ai.BoiPokaAiRepository
import com.example.data.audio.BanglaTtsManager
import com.example.data.cloud.CloudSyncRepository
import com.example.data.language.OnDeviceMlKitTranslator
import com.example.data.local.BoiPokaDatabase
import com.example.data.local.UserPreferencesRepository
import com.example.data.pdf.PdfManager
import com.google.firebase.firestore.FirebaseFirestore

class AppContainer(context: Context) {
    private val appContext = context.applicationContext

    val database: BoiPokaDatabase by lazy { BoiPokaDatabase.getInstance(appContext) }
    val bookDao get() = database.bookDao()
    val wordDao get() = database.wordDao()
    val pageAiCacheDao get() = database.pageAiCacheDao()
    val glossaryDao get() = database.glossaryDao()
    val translationCacheDao get() = database.translationCacheDao()
    val readingSessionDao get() = database.readingSessionDao()
    val storyRecapDao get() = database.storyRecapDao()
    val bookChatDao get() = database.bookChatDao()

    val preferencesRepository: UserPreferencesRepository by lazy {
        UserPreferencesRepository(appContext)
    }

    val pdfManager: PdfManager by lazy {
        PdfManager(appContext)
    }

    val byokProviderStore: com.example.data.ai.ByokProviderStore by lazy {
        com.example.data.ai.ByokProviderStore(appContext)
    }

    val aiRepository: BoiPokaAiRepository by lazy {
        BoiPokaAiRepository(
            cacheDir = appContext.filesDir,
            translationCacheDao = translationCacheDao,
            byokStore = byokProviderStore
        ).also { repo ->
            repo.attachOfflineTranslator(onDeviceTranslator)
        }
    }

    private val ttsManagerLazy = lazy { BanglaTtsManager(appContext, aiRepository) }
    val ttsManager: BanglaTtsManager get() = ttsManagerLazy.value

    private val onDeviceTranslatorLazy = lazy { OnDeviceMlKitTranslator() }
    val onDeviceTranslator: OnDeviceMlKitTranslator get() = onDeviceTranslatorLazy.value

    private val banglaPdfConverterLazy = lazy {
        com.example.data.pdf.BanglaPdfConversionEngine(
            context = appContext,
            bookDao = bookDao,
            pageAiCacheDao = pageAiCacheDao,
            pdfManager = pdfManager,
            aiRepository = aiRepository,
            onDeviceTranslator = onDeviceTranslator,
            glossaryDao = glossaryDao
        )
    }
    val banglaPdfConverter: com.example.data.pdf.BanglaPdfConversionEngine get() = banglaPdfConverterLazy.value

    val summaryStorage: com.example.data.summary.SummaryStorage by lazy {
        com.example.data.summary.SummaryStorage(appContext)
    }

    val summaryEnginePrefs: com.example.data.summary.SummaryEnginePrefs by lazy {
        com.example.data.summary.SummaryEnginePrefs(appContext)
    }

    private val fullBookSummaryEngineLazy = lazy {
        com.example.data.summary.FullBookSummaryEngine(
            context = appContext,
            bookDao = bookDao,
            pdfManager = pdfManager,
            aiRepository = aiRepository,
            storage = summaryStorage,
            summaryPrefs = summaryEnginePrefs
        )
    }
    val fullBookSummaryEngine: com.example.data.summary.FullBookSummaryEngine get() = fullBookSummaryEngineLazy.value

    val cloudSyncRepository: CloudSyncRepository by lazy {
        val firestore = try {
            val dbId = appContext.getString(R.string.firestore_database_id)
            FirebaseFirestore.getInstance(dbId)
        } catch (_: Throwable) {
            null
        }
        CloudSyncRepository(
            db = firestore,
            auth = com.example.data.cloud.safeFirebaseAuthOrNull()
        )
    }

    /**
     * Releases volatile memory caches and idle native ML Kit resources under memory pressure
     * without interrupting active conversions/summaries or touching persistent user data.
     */
    fun trimMemoryCaches(aggressive: Boolean = false) {
        com.example.ui.screens.trimCoverBitmapCache()
        com.example.ui.screens.trimEpubInlineImageCache()
        if (ttsManagerLazy.isInitialized()) {
            ttsManagerLazy.value.trimMemoryCache()
        }
        val converterRunning = banglaPdfConverterLazy.isInitialized() &&
            banglaPdfConverterLazy.value.state.value.isActive
        val summaryRunning = fullBookSummaryEngineLazy.isInitialized() &&
            fullBookSummaryEngineLazy.value.state.value.isRunning

        if (!converterRunning && !summaryRunning) {
            com.example.data.pdf.ScannedPdfOcrHelper.release()
        }
        if (fullBookSummaryEngineLazy.isInitialized() && !summaryRunning) {
            fullBookSummaryEngineLazy.value.clearInMemoryTextCache()
        }
        if (onDeviceTranslatorLazy.isInitialized() && !converterRunning) {
            onDeviceTranslatorLazy.value.trimIdleTranslators(keepMostRecent = if (aggressive) 0 else 1)
        }
    }

    companion object {
        @Volatile
        private var instance: AppContainer? = null

        fun getInstance(context: Context): AppContainer {
            return instance ?: synchronized(this) {
                instance ?: AppContainer(context.applicationContext).also { instance = it }
            }
        }

        fun trimMemoryIfCreated(aggressive: Boolean = false) {
            instance?.trimMemoryCaches(aggressive = aggressive)
        }
    }
}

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
        )
    }

    val ttsManager: BanglaTtsManager by lazy {
        BanglaTtsManager(appContext, aiRepository)
    }

    val onDeviceTranslator: OnDeviceMlKitTranslator by lazy {
        OnDeviceMlKitTranslator()
    }

    val banglaPdfConverter: com.example.data.pdf.BanglaPdfConversionEngine by lazy {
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

    val summaryStorage: com.example.data.summary.SummaryStorage by lazy {
        com.example.data.summary.SummaryStorage(appContext)
    }

    val fullBookSummaryEngine: com.example.data.summary.FullBookSummaryEngine by lazy {
        com.example.data.summary.FullBookSummaryEngine(
            context = appContext,
            bookDao = bookDao,
            pdfManager = pdfManager,
            aiRepository = aiRepository,
            storage = summaryStorage
        )
    }

    val cloudSyncRepository: CloudSyncRepository by lazy {
        val dbId = appContext.getString(R.string.firestore_database_id)
        val firestore = FirebaseFirestore.getInstance(dbId)
        CloudSyncRepository(firestore)
    }

    companion object {
        @Volatile
        private var instance: AppContainer? = null

        fun getInstance(context: Context): AppContainer {
            return instance ?: synchronized(this) {
                instance ?: AppContainer(context.applicationContext).also { instance = it }
            }
        }
    }
}

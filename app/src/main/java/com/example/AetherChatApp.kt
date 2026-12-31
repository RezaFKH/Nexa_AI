package com.example

import android.app.Activity
import android.app.Application
import android.os.Bundle
import androidx.room.Room
import com.example.background.GenerationCoordinator
import com.example.background.GenerationNotifier
import com.example.data.local.AetherDatabase
import com.example.data.local.PreferencesStore
import com.example.data.remote.AcademicResearchClient
import com.example.data.remote.BackendApiClient
import com.example.data.remote.LlmGateway
import com.example.data.remote.WebSearchClient
import com.example.data.repository.ChatRepository
import com.example.update.AppUpdateManager
import com.squareup.moshi.Moshi
import com.squareup.moshi.kotlin.reflect.KotlinJsonAdapterFactory
import okhttp3.OkHttpClient
import java.util.concurrent.TimeUnit

class AppContainer(application: Application) {
    private val moshi: Moshi = Moshi.Builder()
        .addLast(KotlinJsonAdapterFactory())
        .build()

    private val okHttpClient: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(30, TimeUnit.SECONDS)
        .readTimeout(300, TimeUnit.SECONDS)
        .writeTimeout(180, TimeUnit.SECONDS)
        .build()

    private val database: AetherDatabase = Room.databaseBuilder(
        application,
        AetherDatabase::class.java,
        "aetherchat.db"
    )
        .addMigrations(AetherDatabase.MIGRATION_1_2, AetherDatabase.MIGRATION_2_3)
        .build()

    val preferencesStore = PreferencesStore(application)
    val llmGateway = LlmGateway(okHttpClient)
    val academicResearchClient = AcademicResearchClient(okHttpClient)
    val webSearchClient = WebSearchClient(okHttpClient)
    val backendApiClient = BackendApiClient(okHttpClient)

    val chatRepository = ChatRepository(
        providerDao = database.providerDao(),
        conversationDao = database.conversationDao(),
        messageDao = database.messageDao(),
        skillDao = database.skillDao(),
        preferencesStore = preferencesStore,
        llmGateway = llmGateway,
        academicResearchClient = academicResearchClient,
        webSearchClient = webSearchClient,
        backendApiClient = backendApiClient,
        moshi = moshi
    )

    val generationCoordinator = GenerationCoordinator(
        appContext = application,
        repository = chatRepository
    )

    val appUpdateManager = AppUpdateManager(
        okHttpClient = okHttpClient,
        moshi = moshi
    )
}

class AetherChatApp : Application() {
    lateinit var container: AppContainer
        private set

    private var startedActivities = 0

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)
        GenerationNotifier.ensureChannels(this)

        registerActivityLifecycleCallbacks(object : ActivityLifecycleCallbacks {
            override fun onActivityStarted(activity: Activity) {
                startedActivities++
                if (startedActivities == 1) {
                    container.generationCoordinator.onAppForegroundChanged(true)
                }
            }

            override fun onActivityStopped(activity: Activity) {
                startedActivities = (startedActivities - 1).coerceAtLeast(0)
                if (startedActivities == 0 && !activity.isChangingConfigurations) {
                    container.generationCoordinator.onAppForegroundChanged(false)
                }
            }

            override fun onActivityCreated(activity: Activity, savedInstanceState: Bundle?) = Unit
            override fun onActivityResumed(activity: Activity) = Unit
            override fun onActivityPaused(activity: Activity) = Unit
            override fun onActivitySaveInstanceState(activity: Activity, outState: Bundle) = Unit
            override fun onActivityDestroyed(activity: Activity) = Unit
        })
    }
}

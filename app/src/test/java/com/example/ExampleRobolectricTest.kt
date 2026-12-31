package com.example

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.data.local.AetherDatabase
import com.example.data.local.ConversationEntity
import com.example.data.local.MessageEntity
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class ExampleRobolectricTest {

  @Test
  fun `read string from context`() {
    val context = ApplicationProvider.getApplicationContext<Context>()
    val appName = context.getString(R.string.app_name)
    assertEquals("NexaAI", appName)
  }

  @Test
  fun `saving messages and updating conversation preview preserves messages`() = runBlocking {
    val context = ApplicationProvider.getApplicationContext<Context>()
    val db = Room.inMemoryDatabaseBuilder(context, AetherDatabase::class.java)
      .allowMainThreadQueries()
      .build()
    try {
      val convDao = db.conversationDao()
      val msgDao = db.messageDao()

      val convId = "conv-1"
      convDao.upsertConversation(
        ConversationEntity(
          id = convId,
          title = "Hello",
          providerId = "p1",
          modelId = "gemini-4-hydrogen",
          thinkModeEnabled = false,
          isPinned = false,
          createdAt = 100L,
          updatedAt = 100L
        )
      )

      msgDao.upsertMessage(
        MessageEntity(
          id = "msg-user",
          conversationId = convId,
          role = "USER",
          content = "Hi!",
          createdAt = 101L
        )
      )
      convDao.updatePreview(convId, 102L, "Hi!")

      msgDao.upsertMessage(
        MessageEntity(
          id = "msg-assistant",
          conversationId = convId,
          role = "ASSISTANT",
          content = "Hello there!",
          createdAt = 103L
        )
      )
      convDao.updatePreview(convId, 104L, "Hello there!")

      val savedMessages = msgDao.getMessagesOnce(convId)
      assertEquals(2, savedMessages.size)
      assertEquals("msg-user", savedMessages[0].id)
      assertEquals("msg-assistant", savedMessages[1].id)

      // Also verify @Upsert on existing conversation does not trigger CASCADE delete
      convDao.upsertConversation(
        ConversationEntity(
          id = convId,
          title = "Hello Updated",
          providerId = "p1",
          modelId = "gemini-4-hydrogen",
          thinkModeEnabled = true,
          isPinned = true,
          createdAt = 100L,
          updatedAt = 105L,
          previewText = "Hello there!"
        )
      )
      assertEquals(2, msgDao.getMessagesOnce(convId).size)
    } finally {
      db.close()
    }
  }

  @Test
  fun `updating saved provider key preserves id and updates models`() = runBlocking {
    val context = ApplicationProvider.getApplicationContext<Context>()
    val db = Room.inMemoryDatabaseBuilder(context, AetherDatabase::class.java)
      .allowMainThreadQueries()
      .build()
    try {
      val providerDao = db.providerDao()
      val original = com.example.data.local.ProviderEntity(
        id = "prov-1",
        name = "Gemini",
        providerType = "GEMINI",
        baseUrl = "https://generativelanguage.googleapis.com",
        apiKey = "AIzaOldKey1234",
        apiKeyHint = "AIza••••1234",
        isActive = true,
        createdAt = 500L
      )
      providerDao.upsertProvider(original)
      providerDao.replaceProviderModels(
        "prov-1",
        listOf(
          com.example.data.local.ModelEntity(
            id = "prov-1:gemini-2.5-flash",
            providerId = "prov-1",
            modelId = "gemini-2.5-flash",
            displayName = "Gemini 2.5 Flash",
            supportsThinking = true,
            supportsVision = true,
            supportsFiles = true,
            supportsSearchGrounding = true,
            contextWindow = 1048576
          )
        )
      )

      val edited = original.copy(
        name = "Work Gemini",
        apiKey = "AIzaNewKey9876",
        apiKeyHint = "AIza••••9876"
      )
      providerDao.upsertProvider(edited)

      val loaded = providerDao.getProvidersWithModelsOnce()
      assertEquals(1, loaded.size)
      assertEquals("prov-1", loaded[0].provider.id)
      assertEquals("Work Gemini", loaded[0].provider.name)
      assertEquals("AIzaNewKey9876", loaded[0].provider.apiKey)
      assertEquals(1, loaded[0].models.size)
    } finally {
      db.close()
    }
  }

  @Test
  fun `gateway parses model context window fields and provider defaults`() {
    val gateway = com.example.data.remote.LlmGateway(okhttp3.OkHttpClient())

    val objMaxInput = org.json.JSONObject().put("max_input_tokens", 272_000)
    assertEquals(
      272_000,
      gateway.parseModelContextWindow(
        objMaxInput,
        com.example.data.model.ProviderType.CUSTOM,
        "GPT6-Luna"
      )
    )

    val objNested = org.json.JSONObject().put(
      "top_provider",
      org.json.JSONObject().put("context_length", 512_000)
    )
    assertEquals(
      512_000,
      gateway.parseModelContextWindow(
        objNested,
        com.example.data.model.ProviderType.OPENROUTER,
        "custom-model"
      )
    )

    val objOmitted = org.json.JSONObject()
    assertEquals(
      400_000,
      gateway.parseModelContextWindow(
        objOmitted,
        com.example.data.model.ProviderType.OPENAI,
        "GPT6-Luna"
      )
    )
  }

  @Test
  fun `openAi sse parser handles errors, finish_reason, reasoning_details, split think tags, and json nulls`() {
    val gateway = com.example.data.remote.LlmGateway(okhttp3.OkHttpClient())
    val events = mutableListOf<com.example.data.remote.StreamEvent>()
    var state = com.example.data.remote.OpenAiSseState()

    // JSON null content/reasoning must not become literal "null"
    state = gateway.parseOpenAiSse(
      """{"choices":[{"delta":{"content":null,"reasoning_content":null},"finish_reason":null}]}""",
      state
    ) { events += it }
    assertEquals(0, events.size)
    assertEquals(null, state.finishReason)

    // OpenRouter structured reasoning_details
    state = gateway.parseOpenAiSse(
      """{"choices":[{"delta":{"reasoning_details":[{"text":"Step 1: parse paper"},{"summary":"Checking formulas"}]}}]}""",
      state
    ) { events += it }
    assertEquals(
      listOf(
        com.example.data.remote.StreamEvent.ThinkingDelta("Step 1: parse paper"),
        com.example.data.remote.StreamEvent.ThinkingDelta("Checking formulas")
      ),
      events
    )
    events.clear()

    // Split <think> and </think> tags across SSE chunks
    state = gateway.parseOpenAiSse(
      """{"choices":[{"delta":{"content":"Hi <thi"}}]}""",
      state
    ) { events += it }
    state = gateway.parseOpenAiSse(
      """{"choices":[{"delta":{"content":"nk>inner</th"}}]}""",
      state
    ) { events += it }
    state = gateway.parseOpenAiSse(
      """{"choices":[{"delta":{"content":"ink>answer"},"finish_reason":"length"}]}""",
      state
    ) { events += it }

    val combinedThinking = events.filterIsInstance<com.example.data.remote.StreamEvent.ThinkingDelta>()
      .joinToString("") { it.text }
    val combinedContent = events.filterIsInstance<com.example.data.remote.StreamEvent.ContentDelta>()
      .joinToString("") { it.text }
    assertEquals("inner", combinedThinking)
    assertEquals("Hi answer", combinedContent)
    assertEquals("length", state.finishReason)
    events.clear()

    // Mid-stream provider error object
    state = gateway.parseOpenAiSse(
      """{"error":{"message":"Provider timeout","code":"524"}}""",
      state
    ) { events += it }
    val err = events.single() as com.example.data.remote.StreamEvent.Error
    assertEquals("Provider timeout (code: 524)", err.message)
    assertEquals("error", state.finishReason)
  }

  @Test
  fun `gemini and anthropic sse parsers surface errors, block reasons, and max token stops`() {
    val gateway = com.example.data.remote.LlmGateway(okhttp3.OkHttpClient())
    val events = mutableListOf<com.example.data.remote.StreamEvent>()

    val geminiBlocked = gateway.parseGeminiSse(
      """{"promptFeedback":{"blockReason":"SAFETY"}}"""
    ) { events += it }
    assertEquals("SAFETY", geminiBlocked)
    assertEquals(1, events.filterIsInstance<com.example.data.remote.StreamEvent.Error>().size)
    events.clear()

    val geminiMax = gateway.parseGeminiSse(
      """{"candidates":[{"content":{"parts":[{"text":"partial"}]},"finishReason":"MAX_TOKENS"}]}"""
    ) { events += it }
    assertEquals("MAX_TOKENS", geminiMax)
    assertEquals(com.example.data.remote.StreamEvent.ContentDelta("partial"), events.single())
    events.clear()

    val anthropicStop = gateway.parseAnthropicSse(
      """{"type":"message_delta","delta":{"stop_reason":"max_tokens"}}"""
    ) { events += it }
    assertEquals("max_tokens", anthropicStop)

    val anthropicErr = gateway.parseAnthropicSse(
      """{"type":"error","error":{"message":"Overloaded"}}"""
    ) { events += it }
    assertEquals("error", anthropicErr)
    assertEquals(
      com.example.data.remote.StreamEvent.Error("Overloaded"),
      events.single()
    )
  }

  @Test
  fun `generation notifier creates silent progress and high-priority completion channels with stop action`() {
    val context = ApplicationProvider.getApplicationContext<Context>()
    com.example.background.GenerationNotifier.ensureChannels(context)

    val nm = context.getSystemService(android.app.NotificationManager::class.java)
    val progressChannel = nm.getNotificationChannel(
      com.example.background.GenerationNotifier.CHANNEL_PROGRESS_ID
    )
    val completeChannel = nm.getNotificationChannel(
      com.example.background.GenerationNotifier.CHANNEL_COMPLETE_ID
    )
    assertEquals(android.app.NotificationManager.IMPORTANCE_LOW, progressChannel.importance)
    assertEquals(android.app.NotificationManager.IMPORTANCE_HIGH, completeChannel.importance)

    val progressNotif = com.example.background.GenerationNotifier.buildProgressNotification(
      context = context,
      conversationId = "conv-123",
      modelName = "Qwen4-35B",
      phase = com.example.background.GenerationPhase.THINKING
    )
    assertEquals(1, progressNotif.actions?.size)
    assertEquals(
      context.getString(R.string.stop_generation),
      progressNotif.actions?.get(0)?.title?.toString()
    )
  }

  @Test
  fun `generation coordinator resolves phases cleanly`() {
    val context = ApplicationProvider.getApplicationContext<Context>()
    val db = Room.inMemoryDatabaseBuilder(context, AetherDatabase::class.java)
      .allowMainThreadQueries()
      .build()
    try {
      val repo = com.example.data.repository.ChatRepository(
        providerDao = db.providerDao(),
        conversationDao = db.conversationDao(),
        messageDao = db.messageDao(),
        skillDao = db.skillDao(),
        preferencesStore = com.example.data.local.PreferencesStore(context),
        llmGateway = com.example.data.remote.LlmGateway(okhttp3.OkHttpClient()),
        academicResearchClient = com.example.data.remote.AcademicResearchClient(okhttp3.OkHttpClient()),
        backendApiClient = com.example.data.remote.BackendApiClient(okhttp3.OkHttpClient()),
        moshi = com.squareup.moshi.Moshi.Builder()
          .addLast(com.squareup.moshi.kotlin.reflect.KotlinJsonAdapterFactory())
          .build(),
        webSearchClient = com.example.data.remote.WebSearchClient(okhttp3.OkHttpClient())
      )
      val coordinator = com.example.background.GenerationCoordinator(context, repo)
      assertEquals(
        com.example.background.GenerationPhase.SEARCHING,
        coordinator.resolvePhase(searching = true, thinking = true)
      )
      assertEquals(
        com.example.background.GenerationPhase.THINKING,
        coordinator.resolvePhase(searching = false, thinking = true)
      )
      assertEquals(
        com.example.background.GenerationPhase.ANSWERING,
        coordinator.resolvePhase(searching = false, thinking = false)
      )
    } finally {
      db.close()
    }
  }

  @Test
  fun `termux result parser normalizes RESULT_OK err code, ignores blank errmsg, and reports missing bundles`() {
    val okBundle = android.os.Bundle().apply {
      putString("stdout", "NexaAI connected!\naarch64")
      putString("stderr", "")
      putInt("exitCode", 0)
      putInt("err", android.app.Activity.RESULT_OK)
      putString("errmsg", "")
    }
    val okIntent = android.content.Intent(com.example.termux.TermuxBridge.ACTION_TERMUX_RESULT).apply {
      putExtra(com.example.termux.TermuxBridge.EXTRA_REQUEST_ID, "req-1")
      putExtra(com.example.termux.TermuxBridge.EXTRA_RESULT_BUNDLE, okBundle)
    }
    val parsedOk = com.example.termux.TermuxResultService.parseResultIntent(okIntent)!!
    assertEquals("req-1", parsedOk.requestId)
    assertEquals("NexaAI connected!\naarch64", parsedOk.stdout)
    assertEquals(0, parsedOk.exitCode)
    assertEquals(0, parsedOk.errCode)
    assertEquals(null, parsedOk.errMessage)

    val missingBundleIntent = android.content.Intent(com.example.termux.TermuxBridge.ACTION_TERMUX_RESULT).apply {
      putExtra(com.example.termux.TermuxBridge.EXTRA_REQUEST_ID, "req-2")
      putExtra("unexpected_key", "val")
    }
    val parsedMissing = com.example.termux.TermuxResultService.parseResultIntent(missingBundleIntent)!!
    assertEquals(-1, parsedMissing.exitCode)
    assertEquals(1, parsedMissing.errCode)
    assertEquals(
      true,
      parsedMissing.errMessage?.contains("unexpected_key")
    )

    val errBundle = android.os.Bundle().apply {
      putInt("err", 2)
      putString("errmsg", "allow-external-apps is false")
      putInt("exitCode", -1)
    }
    val errIntent = android.content.Intent(com.example.termux.TermuxBridge.ACTION_TERMUX_RESULT).apply {
      putExtra(com.example.termux.TermuxBridge.EXTRA_REQUEST_ID, "req-3")
      putExtra(com.example.termux.TermuxBridge.EXTRA_RESULT_BUNDLE, errBundle)
    }
    val parsedErr = com.example.termux.TermuxResultService.parseResultIntent(errIntent)!!
    assertEquals(2, parsedErr.errCode)
    assertEquals("allow-external-apps is false", parsedErr.errMessage)
  }
}


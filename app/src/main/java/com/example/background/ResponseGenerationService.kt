package com.example.background

import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import com.example.AetherChatApp

/**
 * Event-driven dataSync foreground service started only when an AI response takes longer
 * than usual or the user leaves the app while a response is actively streaming.
 * Uses no wake locks, polling loops, or idle timers, and stops immediately on completion.
 */
class ResponseGenerationService : Service() {

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val coordinator = (application as? AetherChatApp)?.container?.generationCoordinator

        if (intent?.action == GenerationNotifier.ACTION_STOP_GENERATION) {
            coordinator?.stopGeneration()
            stopSelfCleanly()
            return START_NOT_STICKY
        }

        val conversationId = intent?.getStringExtra(GenerationNotifier.EXTRA_CONVERSATION_ID).orEmpty()
        val modelName = intent?.getStringExtra(GenerationNotifier.EXTRA_MODEL_NAME).orEmpty()
        val phaseName = intent?.getStringExtra(GenerationNotifier.EXTRA_PHASE)
        val phase = phaseName?.let { runCatching { GenerationPhase.valueOf(it) }.getOrNull() }
            ?: GenerationPhase.THINKING

        val notification = GenerationNotifier.buildProgressNotification(
            context = this,
            conversationId = conversationId,
            modelName = modelName,
            phase = phase
        )

        val fgsType = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
        } else {
            0
        }

        runCatching {
            ServiceCompat.startForeground(
                this,
                GenerationNotifier.NOTIFICATION_PROGRESS_ID,
                notification,
                fgsType
            )
            isRunning = true
        }.onFailure {
            stopSelfCleanly()
            return START_NOT_STICKY
        }

        // If generation already finished right as the service was spinning up, tear down immediately.
        if (coordinator == null || !coordinator.isActivelyGenerating) {
            stopSelfCleanly()
        }

        return START_NOT_STICKY
    }

    override fun onTimeout(startId: Int, fgsType: Int) {
        (application as? AetherChatApp)?.container?.generationCoordinator?.stopGeneration()
        stopSelfCleanly()
    }

    override fun onDestroy() {
        isRunning = false
        GenerationNotifier.cancelProgressNotification(this)
        super.onDestroy()
    }

    private fun stopSelfCleanly() {
        isRunning = false
        runCatching { ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE) }
        GenerationNotifier.cancelProgressNotification(this)
        stopSelf()
    }

    companion object {
        @Volatile
        var isRunning: Boolean = false
            private set

        fun start(
            context: Context,
            conversationId: String,
            modelName: String,
            phase: GenerationPhase
        ): Boolean {
            val intent = Intent(context, ResponseGenerationService::class.java).apply {
                action = GenerationNotifier.ACTION_START_FOREGROUND
                putExtra(GenerationNotifier.EXTRA_CONVERSATION_ID, conversationId)
                putExtra(GenerationNotifier.EXTRA_MODEL_NAME, modelName)
                putExtra(GenerationNotifier.EXTRA_PHASE, phase.name)
            }
            return runCatching {
                ContextCompat.startForegroundService(context, intent)
                true
            }.getOrDefault(false)
        }

        fun stop(context: Context) {
            if (!isRunning) {
                GenerationNotifier.cancelProgressNotification(context)
                return
            }
            isRunning = false
            runCatching {
                context.stopService(Intent(context, ResponseGenerationService::class.java))
            }
            GenerationNotifier.cancelProgressNotification(context)
        }
    }
}

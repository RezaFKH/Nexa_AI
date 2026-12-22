package com.example.background

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.example.MainActivity
import com.example.R

enum class GenerationPhase {
    SEARCHING,
    THINKING,
    ANSWERING
}

object GenerationNotifier {
    const val CHANNEL_PROGRESS_ID = "responses_progress"
    const val CHANNEL_COMPLETE_ID = "responses_complete"

    const val NOTIFICATION_PROGRESS_ID = 4101
    const val NOTIFICATION_COMPLETE_BASE_ID = 4200

    const val ACTION_START_FOREGROUND = "com.example.action.START_GENERATION_FGS"
    const val ACTION_STOP_GENERATION = "com.example.action.STOP_GENERATION"

    const val EXTRA_CONVERSATION_ID = "extra_conversation_id"
    const val EXTRA_MODEL_NAME = "extra_model_name"
    const val EXTRA_PHASE = "extra_phase"

    fun ensureChannels(context: Context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val nm = context.getSystemService(NotificationManager::class.java) ?: return

        val progressChannel = NotificationChannel(
            CHANNEL_PROGRESS_ID,
            context.getString(R.string.notif_channel_progress_name),
            NotificationManager.IMPORTANCE_LOW
        ).apply {
            description = context.getString(R.string.notif_channel_progress_desc)
            setShowBadge(false)
            enableLights(false)
            enableVibration(false)
            setSound(null, null)
        }

        val completeChannel = NotificationChannel(
            CHANNEL_COMPLETE_ID,
            context.getString(R.string.notif_channel_complete_name),
            NotificationManager.IMPORTANCE_HIGH
        ).apply {
            description = context.getString(R.string.notif_channel_complete_desc)
            setShowBadge(true)
        }

        nm.createNotificationChannel(progressChannel)
        nm.createNotificationChannel(completeChannel)
    }

    fun canPostNotifications(context: Context): Boolean {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val granted = ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
            if (!granted) return false
        }
        return NotificationManagerCompat.from(context).areNotificationsEnabled()
    }

    fun buildProgressNotification(
        context: Context,
        conversationId: String,
        modelName: String,
        phase: GenerationPhase
    ): Notification {
        ensureChannels(context)
        val safeModel = modelName.ifBlank { context.getString(R.string.assistant_fallback) }
        val textRes = when (phase) {
            GenerationPhase.SEARCHING -> R.string.notif_progress_searching
            GenerationPhase.THINKING -> R.string.notif_progress_thinking
            GenerationPhase.ANSWERING -> R.string.notif_progress_answering
        }

        val openIntent = buildOpenConversationIntent(context, conversationId, requestCode = 1001)
        val stopIntent = PendingIntent.getService(
            context,
            1002,
            Intent(context, ResponseGenerationService::class.java).apply {
                action = ACTION_STOP_GENERATION
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        return NotificationCompat.Builder(context, CHANNEL_PROGRESS_ID)
            .setSmallIcon(R.drawable.ic_stat_response)
            .setContentTitle(context.getString(R.string.app_name))
            .setContentText(context.getString(textRes, safeModel))
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setCategory(NotificationCompat.CATEGORY_PROGRESS)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setProgress(0, 0, true)
            .setContentIntent(openIntent)
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
            .addAction(
                0,
                context.getString(R.string.stop_generation),
                stopIntent
            )
            .build()
    }

    fun updateProgressNotificationIfAllowed(
        context: Context,
        conversationId: String,
        modelName: String,
        phase: GenerationPhase
    ) {
        if (!canPostNotifications(context)) return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS
            ) != PackageManager.PERMISSION_GRANTED
        ) {
            return
        }
        val notification = buildProgressNotification(context, conversationId, modelName, phase)
        try {
            NotificationManagerCompat.from(context).notify(NOTIFICATION_PROGRESS_ID, notification)
        } catch (_: SecurityException) {
            // Permission revoked between check and notify.
        }
    }

    fun showCompletionNotification(
        context: Context,
        conversationId: String,
        modelName: String,
        content: String,
        errorMessage: String?
    ) {
        if (!canPostNotifications(context)) return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS
            ) != PackageManager.PERMISSION_GRANTED
        ) {
            return
        }
        ensureChannels(context)

        val safeModel = modelName.ifBlank { context.getString(R.string.assistant_fallback) }
        val isError = !errorMessage.isNullOrBlank() && content.isBlank()
        val title = context.getString(
            if (isError) R.string.notif_error_title else R.string.notif_complete_title,
            safeModel
        )
        val preview = buildPreviewSnippet(content, errorMessage)
        val body = preview.ifBlank {
            context.getString(
                if (isError) R.string.notif_error_fallback_body else R.string.notif_complete_fallback_body
            )
        }

        val notifId = completionNotificationId(conversationId)
        val openIntent = buildOpenConversationIntent(context, conversationId, requestCode = notifId)

        val notification = NotificationCompat.Builder(context, CHANNEL_COMPLETE_ID)
            .setSmallIcon(R.drawable.ic_stat_response)
            .setContentTitle(title)
            .setContentText(body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setAutoCancel(true)
            .setCategory(NotificationCompat.CATEGORY_MESSAGE)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setContentIntent(openIntent)
            .build()

        try {
            NotificationManagerCompat.from(context).notify(notifId, notification)
        } catch (_: SecurityException) {
            // Permission revoked between check and notify.
        }
    }

    fun cancelProgressNotification(context: Context) {
        runCatching {
            NotificationManagerCompat.from(context).cancel(NOTIFICATION_PROGRESS_ID)
        }
    }

    fun cancelCompletionNotification(context: Context, conversationId: String) {
        runCatching {
            NotificationManagerCompat.from(context).cancel(completionNotificationId(conversationId))
        }
    }

    fun completionNotificationId(conversationId: String): Int {
        return NOTIFICATION_COMPLETE_BASE_ID + (conversationId.hashCode() and 0x7FFF)
    }

    private val MARKDOWN_LINK_REGEX = Regex("""\[([^\]]+)]\([^)]+\)""")
    private val MARKDOWN_DECORATION_REGEX = Regex("""[*_`~#>]+""")
    private val WHITESPACE_RUN_REGEX = Regex("""\s+""")

    internal fun buildPreviewSnippet(
        content: String,
        errorMessage: String?,
        maxChars: Int = 140
    ): String {
        val raw = content.trim().ifBlank { errorMessage?.trim().orEmpty() }
        if (raw.isEmpty()) return ""
        var cleaned = MARKDOWN_LINK_REGEX.replace(raw) { it.groupValues[1] }
        cleaned = cleaned.replace("$$", " ").replace("\\[", " ").replace("\\]", " ")
        cleaned = MARKDOWN_DECORATION_REGEX.replace(cleaned, "")
        cleaned = WHITESPACE_RUN_REGEX.replace(cleaned, " ").trim()
        if (cleaned.length <= maxChars) return cleaned
        val cut = cleaned.take(maxChars)
        val lastSpace = cut.lastIndexOf(' ')
        return (if (lastSpace >= maxChars / 2) cut.substring(0, lastSpace) else cut).trimEnd() + "…"
    }

    private fun buildOpenConversationIntent(
        context: Context,
        conversationId: String,
        requestCode: Int
    ): PendingIntent {
        val intent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra(EXTRA_CONVERSATION_ID, conversationId)
        }
        return PendingIntent.getActivity(
            context,
            requestCode,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }
}

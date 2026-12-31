package com.example.termux

import android.app.Activity
import android.app.Service
import android.content.Intent
import android.os.Bundle
import android.os.IBinder

internal data class ParsedTermuxResult(
    val requestId: String,
    val stdout: String,
    val stderr: String,
    val exitCode: Int,
    val errCode: Int,
    val errMessage: String?
)

/**
 * Internal non-exported service that receives PendingIntent execution results from
 * Termux's com.termux.app.RunCommandService and hands them back to TermuxBridge.
 */
class TermuxResultService : Service() {

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        intent?.extras?.classLoader = classLoader
        val parsed = parseResultIntent(intent)
        if (parsed != null) {
            TermuxBridge.deliverResult(
                requestId = parsed.requestId,
                stdout = parsed.stdout,
                stderr = parsed.stderr,
                exitCode = parsed.exitCode,
                errCode = parsed.errCode,
                errMessage = parsed.errMessage
            )
        }
        stopSelf(startId)
        return START_NOT_STICKY
    }

    internal companion object {
        private val BUNDLE_CANDIDATE_KEYS = arrayOf(
            TermuxBridge.EXTRA_RESULT_BUNDLE,
            "termux.plugin.result.bundle"
        )

        fun parseResultIntent(intent: Intent?): ParsedTermuxResult? {
            if (intent == null || intent.action != TermuxBridge.ACTION_TERMUX_RESULT) return null
            val requestId = intent.getStringExtra(TermuxBridge.EXTRA_REQUEST_ID)
            if (requestId.isNullOrBlank()) return null

            val resultBundle: Bundle? = BUNDLE_CANDIDATE_KEYS
                .firstNotNullOfOrNull { key -> intent.getBundleExtra(key) }

            if (resultBundle == null) {
                val keys = intent.extras?.keySet()?.sorted()?.joinToString(", ").orEmpty()
                return ParsedTermuxResult(
                    requestId = requestId,
                    stdout = "",
                    stderr = "",
                    exitCode = -1,
                    errCode = 1,
                    errMessage = if (keys.isNotEmpty()) {
                        "Termux returned no result bundle (extras: $keys)."
                    } else {
                        "Termux returned an empty callback intent."
                    }
                )
            }

            val stdout = resultBundle.getString("stdout").orEmpty()
            val stderr = resultBundle.getString("stderr").orEmpty()
            val exitCode = resultBundle.getInt("exitCode", -1)
            val rawErrCode = resultBundle.getInt("err", 0)
            // Termux sets EXTRA_PLUGIN_RESULT_BUNDLE_ERR to Activity.RESULT_OK (-1) on success.
            val errCode = if (rawErrCode == Activity.RESULT_OK) 0 else rawErrCode
            val errMsg = resultBundle.getString("errmsg")?.takeIf { it.isNotBlank() }

            return ParsedTermuxResult(
                requestId = requestId,
                stdout = stdout,
                stderr = stderr,
                exitCode = exitCode,
                errCode = errCode,
                errMessage = errMsg
            )
        }
    }
}

package com.example.termux

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.provider.Settings
import androidx.core.content.ContextCompat
import androidx.core.net.toUri
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.withTimeoutOrNull
import java.util.Locale
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger

data class TermuxEnvironmentStatus(
    val isInstalled: Boolean,
    val hasPermission: Boolean,
    val isPermissionDeclared: Boolean = true
) {
    val isReadyForCommands: Boolean
        get() = isInstalled && hasPermission
}

/**
 * Bridge to the official Termux RUN_COMMAND API (com.termux.app.RunCommandService).
 * Requires Termux installed on the device, RUN_COMMAND permission granted, and
 * `allow-external-apps = true` set in `~/.termux/termux.properties`.
 */
object TermuxBridge {
    const val TERMUX_PACKAGE = "com.termux"
    const val TERMUX_RUN_COMMAND_SERVICE = "com.termux.app.RunCommandService"
    const val ACTION_RUN_COMMAND = "com.termux.RUN_COMMAND"
    const val PERMISSION_RUN_COMMAND = "com.termux.permission.RUN_COMMAND"

    const val EXTRA_COMMAND_PATH = "com.termux.RUN_COMMAND_PATH"
    const val EXTRA_ARGUMENTS = "com.termux.RUN_COMMAND_ARGUMENTS"
    const val EXTRA_WORKDIR = "com.termux.RUN_COMMAND_WORKDIR"
    const val EXTRA_BACKGROUND = "com.termux.RUN_COMMAND_BACKGROUND"
    const val EXTRA_SESSION_ACTION = "com.termux.RUN_COMMAND_SESSION_ACTION"
    const val EXTRA_PENDING_INTENT = "com.termux.RUN_COMMAND_PENDING_INTENT"

    const val ACTION_TERMUX_RESULT = "com.example.action.TERMUX_RESULT"
    const val EXTRA_REQUEST_ID = "extra_termux_request_id"
    const val EXTRA_RESULT_BUNDLE = "result"

    const val TERMUX_BASH_PATH = "/data/data/com.termux/files/usr/bin/bash"
    const val DEFAULT_WORKDIR = "/data/data/com.termux/files/home"
    const val TERMUX_DOWNLOAD_URL = "https://github.com/termux/termux-app/releases/latest"
    const val DEFAULT_TIMEOUT_MS = 60_000L

    /** One-line setup command users paste once inside Termux to enable external commands. */
    const val SETUP_COMMAND =
        "mkdir -p ~/.termux && (grep -q '^allow-external-apps' ~/.termux/termux.properties 2>/dev/null && sed -i 's/^allow-external-apps.*/allow-external-apps = true/' ~/.termux/termux.properties || printf '\\nallow-external-apps = true\\n' >> ~/.termux/termux.properties) && termux-reload-settings && echo 'Termux ready for NexaAI!'"

    const val TEST_COMMAND = "echo \"NexaAI connected!\" && uname -m"

    private val requestCounter = AtomicInteger(20_000)
    private val pendingRequests = ConcurrentHashMap<String, PendingTermuxCall>()

    private data class PendingTermuxCall(
        val command: String,
        val deferred: CompletableDeferred<TermuxCommandResult>
    )

    fun checkStatus(context: Context): TermuxEnvironmentStatus {
        val installed = isTermuxInstalled(context)
        val declared = installed && isRunCommandPermissionDeclared(context)
        val granted = installed && hasRunCommandPermission(context)
        return TermuxEnvironmentStatus(
            isInstalled = installed,
            hasPermission = granted,
            isPermissionDeclared = declared
        )
    }

    fun isTermuxInstalled(context: Context): Boolean {
        return try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                context.packageManager.getPackageInfo(
                    TERMUX_PACKAGE,
                    PackageManager.PackageInfoFlags.of(0)
                )
            } else {
                @Suppress("DEPRECATION")
                context.packageManager.getPackageInfo(TERMUX_PACKAGE, 0)
            }
            true
        } catch (_: PackageManager.NameNotFoundException) {
            false
        } catch (_: Exception) {
            false
        }
    }

    fun isRunCommandPermissionDeclared(context: Context): Boolean {
        return try {
            val info = context.packageManager.getPermissionInfo(PERMISSION_RUN_COMMAND, 0)
            info.packageName == TERMUX_PACKAGE
        } catch (_: PackageManager.NameNotFoundException) {
            false
        } catch (_: Exception) {
            false
        }
    }

    fun hasRunCommandPermission(context: Context): Boolean {
        return ContextCompat.checkSelfPermission(
            context,
            PERMISSION_RUN_COMMAND
        ) == PackageManager.PERMISSION_GRANTED
    }

    fun adbGrantCommand(packageName: String): String {
        return "adb shell pm grant $packageName $PERMISSION_RUN_COMMAND"
    }

    fun isXiaomiFamilyDevice(
        manufacturer: String = Build.MANUFACTURER.orEmpty(),
        brand: String = Build.BRAND.orEmpty()
    ): Boolean {
        val combined = "$manufacturer $brand".lowercase(Locale.ROOT)
        return combined.contains("xiaomi") ||
            combined.contains("poco") ||
            combined.contains("redmi")
    }

    fun openAppPermissionSettings(
        context: Context,
        targetPackage: String = context.packageName
    ): Boolean {
        val appDetailsIntent = Intent(
            Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
            "package:$targetPackage".toUri()
        ).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        val launched = runCatching {
            context.startActivity(appDetailsIntent)
            true
        }.getOrDefault(false)
        if (launched) return true

        val fallback = Intent(Settings.ACTION_SETTINGS).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        return runCatching {
            context.startActivity(fallback)
            true
        }.getOrDefault(false)
    }

    fun openTermux(context: Context): Boolean {
        val launchIntent = context.packageManager.getLaunchIntentForPackage(TERMUX_PACKAGE)
            ?: return false
        launchIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        return runCatching {
            context.startActivity(launchIntent)
            true
        }.getOrDefault(false)
    }

    fun openTermuxDownload(context: Context): Boolean {
        val intent = Intent(Intent.ACTION_VIEW, TERMUX_DOWNLOAD_URL.toUri()).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        return runCatching {
            context.startActivity(intent)
            true
        }.getOrDefault(false)
    }

    suspend fun executeCommand(
        context: Context,
        command: String,
        workDir: String = DEFAULT_WORKDIR,
        timeoutMs: Long = DEFAULT_TIMEOUT_MS,
        budget: DeviceResourceBudget? = null
    ): TermuxCommandResult {
        val trimmedCmd = command.trim()
        if (trimmedCmd.isEmpty()) {
            return TermuxCommandResult(
                command = command,
                exitCode = -1,
                errCode = 1,
                errMessage = "Command is empty."
            )
        }
        if (!isTermuxInstalled(context)) {
            return TermuxCommandResult(
                command = trimmedCmd,
                exitCode = -1,
                errCode = 1,
                errMessage = "Termux is not installed on this device."
            )
        }
        if (!hasRunCommandPermission(context)) {
            return TermuxCommandResult(
                command = trimmedCmd,
                exitCode = -1,
                errCode = 1,
                errMessage = "Termux RUN_COMMAND permission is not granted. Tap the Termux shell toggle in the chat bar to grant it."
            )
        }

        val requestId = UUID.randomUUID().toString()
        val deferred = CompletableDeferred<TermuxCommandResult>()
        pendingRequests[requestId] = PendingTermuxCall(trimmedCmd, deferred)

        val resultIntent = Intent(context, TermuxResultService::class.java).apply {
            action = ACTION_TERMUX_RESULT
            setPackage(context.packageName)
            putExtra(EXTRA_REQUEST_ID, requestId)
        }
        val piFlags = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            PendingIntent.FLAG_ONE_SHOT or PendingIntent.FLAG_MUTABLE
        } else {
            PendingIntent.FLAG_ONE_SHOT
        }
        val pendingIntent = PendingIntent.getService(
            context,
            requestCounter.incrementAndGet(),
            resultIntent,
            piFlags
        )

        val resolvedDir = workDir.trim().ifBlank { DEFAULT_WORKDIR }
        val wrappedCmd = wrapWithTermuxEnv(trimmedCmd, budget)
        val commandIntent = Intent().apply {
            setClassName(TERMUX_PACKAGE, TERMUX_RUN_COMMAND_SERVICE)
            action = ACTION_RUN_COMMAND
            putExtra(EXTRA_COMMAND_PATH, TERMUX_BASH_PATH)
            putExtra(EXTRA_ARGUMENTS, arrayOf("-lc", wrappedCmd))
            putExtra(EXTRA_WORKDIR, resolvedDir)
            putExtra(EXTRA_BACKGROUND, true)
            putExtra(EXTRA_SESSION_ACTION, "0")
            putExtra(EXTRA_PENDING_INTENT, pendingIntent)
        }

        try {
            context.startService(commandIntent)
        } catch (e: SecurityException) {
            pendingRequests.remove(requestId)
            return TermuxCommandResult(
                command = trimmedCmd,
                exitCode = -1,
                errCode = 1,
                errMessage = "Termux rejected the request (${e.message ?: "check permission and allow-external-apps = true"})."
            )
        } catch (e: Exception) {
            pendingRequests.remove(requestId)
            return TermuxCommandResult(
                command = trimmedCmd,
                exitCode = -1,
                errCode = 1,
                errMessage = "Could not start Termux command (${e.message ?: "open Termux once and retry"})."
            )
        }

        return try {
            withTimeoutOrNull(timeoutMs) {
                deferred.await()
            } ?: TermuxCommandResult(
                command = trimmedCmd,
                exitCode = -1,
                timedOut = true,
                errMessage = "Timed out after ${timeoutMs / 1000}s waiting for Termux. Check that allow-external-apps = true is set in ~/.termux/termux.properties."
            )
        } finally {
            pendingRequests.remove(requestId)
        }
    }

    internal fun wrapWithTermuxEnv(
        command: String,
        budget: DeviceResourceBudget? = null
    ): String {
        val envPreamble =
            "export PREFIX=\"\${PREFIX:-/data/data/com.termux/files/usr}\"; " +
                "export HOME=\"\${HOME:-$DEFAULT_WORKDIR}\"; " +
                "export TMPDIR=\"\${TMPDIR:-\$PREFIX/tmp}\"; " +
                "case \":\${PATH:-}:\" in *\":\$PREFIX/bin:\"*) ;; *) export PATH=\"\$PREFIX/bin\${PATH:+:\$PATH}\" ;; esac; " +
                "case \":\${LD_LIBRARY_PATH:-}:\" in *\":\$PREFIX/lib:\"*) ;; *) export LD_LIBRARY_PATH=\"\$PREFIX/lib\${LD_LIBRARY_PATH:+:\$LD_LIBRARY_PATH}\" ;; esac"
        val limitsPreamble = budget?.let { b ->
            val j = b.maxParallelJobs.coerceAtLeast(1)
            val heap = b.maxHeapMb.coerceAtLeast(128)
            val nice = b.recommendedNice.coerceIn(0, 19)
            "\n" +
                "export MAKEFLAGS=\"-j$j\"; " +
                "export CMAKE_BUILD_PARALLEL_LEVEL=\"$j\"; " +
                "export CARGO_BUILD_JOBS=\"$j\"; " +
                "export OMP_NUM_THREADS=\"$j\"; " +
                "export OPENBLAS_NUM_THREADS=\"$j\"; " +
                "export MKL_NUM_THREADS=\"$j\"; " +
                "export NUMEXPR_NUM_THREADS=\"$j\"; " +
                "export RAYON_NUM_THREADS=\"$j\"; " +
                "export npm_config_maxsockets=\"$j\"; " +
                "export UV_THREADPOOL_SIZE=\"$j\"; " +
                "case \" \${NODE_OPTIONS:-} \" in *\"--max-old-space-size=\"*) ;; *) export NODE_OPTIONS=\"\${NODE_OPTIONS:+\$NODE_OPTIONS }--max-old-space-size=$heap\" ;; esac; " +
                "renice -n $nice \$\$ >/dev/null 2>&1 || true"
        }.orEmpty()
        return "$envPreamble$limitsPreamble\n$command"
    }

    internal fun deliverResult(
        requestId: String,
        stdout: String,
        stderr: String,
        exitCode: Int,
        errCode: Int,
        errMessage: String?
    ) {
        val pending = pendingRequests.remove(requestId) ?: return
        pending.deferred.complete(
            TermuxCommandResult(
                command = pending.command,
                exitCode = exitCode,
                stdout = stdout,
                stderr = stderr,
                errCode = errCode,
                errMessage = errMessage
            )
        )
    }
}

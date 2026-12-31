package com.example.update

import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.SystemClock
import android.provider.Settings
import androidx.core.content.FileProvider
import androidx.core.net.toUri
import com.squareup.moshi.Json
import com.squareup.moshi.JsonAdapter
import com.squareup.moshi.Moshi
import com.squareup.moshi.kotlin.reflect.KotlinJsonAdapterFactory
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.net.URI
import java.util.Locale
import kotlin.coroutines.cancellation.CancellationException

data class GitHubRelease(
    val tagName: String,
    val displayVersion: String,
    val releaseName: String,
    val releaseNotes: String,
    val htmlUrl: String,
    val apkName: String,
    val apkDownloadUrl: String,
    val apkSizeBytes: Long,
    val remoteVersionCode: Int?
)

enum class AppUpdateErrorKind {
    NO_RELEASE,
    RATE_LIMITED,
    NO_APK_ASSET,
    NETWORK,
    INVALID_URL,
    DOWNLOAD_FAILED,
    INVALID_APK
}

data class AppUpdateError(
    val kind: AppUpdateErrorKind,
    val detail: String? = null
)

sealed class UpdateCheckResult {
    data class UpToDate(val currentVersion: String) : UpdateCheckResult()
    data class UpdateAvailable(val release: GitHubRelease) : UpdateCheckResult()
    data class Failure(val error: AppUpdateError) : UpdateCheckResult()
}

internal data class GitHubReleasePayload(
    @Json(name = "tag_name") val tagName: String? = null,
    val name: String? = null,
    val body: String? = null,
    @Json(name = "html_url") val htmlUrl: String? = null,
    val draft: Boolean? = null,
    val prerelease: Boolean? = null,
    val assets: List<GitHubAssetPayload>? = null
)

internal data class GitHubAssetPayload(
    val name: String? = null,
    val size: Long? = null,
    @Json(name = "browser_download_url") val browserDownloadUrl: String? = null
)

class AppUpdateManager(
    private val okHttpClient: OkHttpClient,
    moshi: Moshi = defaultMoshi()
) {
    private val releaseAdapter: JsonAdapter<GitHubReleasePayload> =
        moshi.adapter(GitHubReleasePayload::class.java)

    suspend fun checkLatestRelease(
        currentVersionName: String,
        currentVersionCode: Int,
        apiUrl: String = LATEST_RELEASE_API_URL
    ): UpdateCheckResult = withContext(Dispatchers.IO) {
        val request = Request.Builder()
            .url(apiUrl)
            .header("Accept", "application/vnd.github+json")
            .header("X-GitHub-Api-Version", "2022-11-28")
            .header("User-Agent", "NexaAI-Android/$currentVersionName")
            .get()
            .build()

        try {
            okHttpClient.newCall(request).execute().use { response ->
                when (response.code) {
                    404 -> return@withContext UpdateCheckResult.UpToDate(
                        normalizeVersion(currentVersionName).ifBlank { currentVersionName }
                    )
                    403, 429 -> return@withContext UpdateCheckResult.Failure(
                        AppUpdateError(AppUpdateErrorKind.RATE_LIMITED)
                    )
                }
                if (!response.isSuccessful) {
                    return@withContext UpdateCheckResult.Failure(
                        AppUpdateError(AppUpdateErrorKind.NETWORK, "HTTP ${response.code}")
                    )
                }

                val json = response.body?.string().orEmpty()
                val payload = parseReleasePayload(json, releaseAdapter)
                    ?: return@withContext UpdateCheckResult.Failure(
                        AppUpdateError(AppUpdateErrorKind.NETWORK, "Invalid response")
                    )

                if (payload.draft == true || payload.prerelease == true) {
                    return@withContext UpdateCheckResult.UpToDate(
                        normalizeVersion(currentVersionName).ifBlank { currentVersionName }
                    )
                }

                val tagOrName = payload.tagName?.trim().orEmpty().ifBlank { payload.name?.trim().orEmpty() }
                if (tagOrName.isBlank()) {
                    return@withContext UpdateCheckResult.Failure(
                        AppUpdateError(AppUpdateErrorKind.NO_RELEASE)
                    )
                }

                val body = formatReleaseNotes(payload.body)
                val isNewer = isNewerRelease(
                    remoteTag = tagOrName,
                    remoteBody = body,
                    currentVersionName = currentVersionName,
                    currentVersionCode = currentVersionCode
                )
                if (!isNewer) {
                    return@withContext UpdateCheckResult.UpToDate(
                        normalizeVersion(currentVersionName).ifBlank { currentVersionName }
                    )
                }

                val parsed = buildReleaseFromPayload(payload, Build.SUPPORTED_ABIS.toList())
                    ?: return@withContext UpdateCheckResult.Failure(
                        AppUpdateError(AppUpdateErrorKind.NO_APK_ASSET)
                    )

                UpdateCheckResult.UpdateAvailable(parsed)
            }
        } catch (ce: CancellationException) {
            throw ce
        } catch (io: IOException) {
            UpdateCheckResult.Failure(AppUpdateError(AppUpdateErrorKind.NETWORK, io.localizedMessage))
        } catch (t: Throwable) {
            UpdateCheckResult.Failure(AppUpdateError(AppUpdateErrorKind.NETWORK, t.localizedMessage))
        }
    }

    suspend fun downloadApk(
        context: Context,
        release: GitHubRelease,
        onProgress: (downloadedBytes: Long, totalBytes: Long) -> Unit
    ): Result<File> = withContext(Dispatchers.IO) {
        if (!isTrustedGitHubHttpsUrl(release.apkDownloadUrl)) {
            return@withContext Result.failure(SecurityException("Blocked untrusted update URL."))
        }

        val updatesDir = File(context.cacheDir, UPDATES_SUBDIR).apply {
            if (!exists()) mkdirs()
            // Clean up any stale APK or partial downloads before starting a fresh one.
            listFiles()?.forEach { old ->
                runCatching { old.delete() }
            }
        }

        val safeFileName = sanitizeFileName(release.apkName, release.displayVersion)
        val finalFile = File(updatesDir, safeFileName)
        val partFile = File(updatesDir, "$safeFileName.part")

        val request = Request.Builder()
            .url(release.apkDownloadUrl)
            .header("Accept", "application/octet-stream")
            .header("User-Agent", "NexaAI-Android")
            .get()
            .build()

        val call = okHttpClient.newCall(request)
        try {
            call.execute().use { response ->
                val finalUrl = response.request.url.toString()
                if (!isTrustedGitHubHttpsUrl(finalUrl)) {
                    return@withContext Result.failure(SecurityException("Redirected to untrusted host."))
                }
                if (!response.isSuccessful) {
                    return@withContext Result.failure(IOException("Download failed (HTTP ${response.code})."))
                }

                val body = response.body ?: return@withContext Result.failure(IOException("Empty response body."))
                val headerLength = body.contentLength()
                val totalBytes = when {
                    headerLength > 0L -> headerLength
                    release.apkSizeBytes > 0L -> release.apkSizeBytes
                    else -> -1L
                }

                var downloaded = 0L
                var lastEmitMs = 0L
                val buffer = ByteArray(COPY_BUFFER_SIZE)
                val headerBytes = ByteArray(4)
                var headerRead = 0

                body.byteStream().use { input ->
                    FileOutputStream(partFile).use { output ->
                        while (true) {
                            currentCoroutineContext().ensureActive()
                            val read = input.read(buffer)
                            if (read == -1) break

                            if (headerRead < 4) {
                                val toCopy = minOf(4 - headerRead, read)
                                System.arraycopy(buffer, 0, headerBytes, headerRead, toCopy)
                                headerRead += toCopy
                            }

                            output.write(buffer, 0, read)
                            downloaded += read

                            val now = SystemClock.elapsedRealtime()
                            if (now - lastEmitMs >= PROGRESS_EMIT_INTERVAL_MS ||
                                (totalBytes > 0L && downloaded >= totalBytes)
                            ) {
                                lastEmitMs = now
                                onProgress(downloaded, totalBytes)
                            }
                        }
                        output.flush()
                        runCatching { output.fd.sync() }
                    }
                }

                currentCoroutineContext().ensureActive()

                if (downloaded <= 0L) {
                    throw IOException("Downloaded file is empty.")
                }
                if (headerLength > 0L && downloaded < headerLength) {
                    throw IOException("Download incomplete ($downloaded / $headerLength bytes).")
                }
                if (headerRead < 4 || !isZipMagic(headerBytes)) {
                    throw InvalidApkException("Downloaded file is not a valid Android APK.")
                }

                onProgress(downloaded, if (totalBytes > 0L) totalBytes else downloaded)

                if (finalFile.exists()) finalFile.delete()
                if (!partFile.renameTo(finalFile)) {
                    partFile.copyTo(finalFile, overwrite = true)
                    partFile.delete()
                }
                Result.success(finalFile)
            }
        } catch (ce: CancellationException) {
            call.cancel()
            runCatching { partFile.delete() }
            runCatching { finalFile.delete() }
            throw ce
        } catch (t: Throwable) {
            call.cancel()
            runCatching { partFile.delete() }
            runCatching { finalFile.delete() }
            Result.failure(t)
        }
    }

    fun canRequestPackageInstalls(context: Context): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            context.packageManager.canRequestPackageInstalls()
        } else {
            true
        }
    }

    fun createUnknownSourcesSettingsIntent(context: Context): Intent {
        return Intent(
            Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
            "package:${context.packageName}".toUri()
        )
    }

    fun createInstallIntent(context: Context, apkFile: File): Intent {
        val apkUri = FileProvider.getUriForFile(
            context,
            "${context.packageName}.fileprovider",
            apkFile
        )
        return Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(apkUri, APK_MIME_TYPE)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
    }

    class InvalidApkException(message: String) : IOException(message)

    companion object {
        const val GITHUB_OWNER = "RezaFKH"
        const val GITHUB_REPO = "Nexa_AI"
        const val LATEST_RELEASE_API_URL =
            "https://api.github.com/repos/$GITHUB_OWNER/$GITHUB_REPO/releases/latest"
        const val RELEASES_PAGE_URL =
            "https://github.com/$GITHUB_OWNER/$GITHUB_REPO/releases/latest"

        private const val UPDATES_SUBDIR = "updates"
        private const val APK_MIME_TYPE = "application/vnd.android.package-archive"
        private const val COPY_BUFFER_SIZE = 16 * 1024
        private const val PROGRESS_EMIT_INTERVAL_MS = 80L

        private val allowedHosts = setOf("api.github.com", "github.com")
        private val knownAbiTokens = listOf("arm64-v8a", "armeabi-v7a", "x86_64", "x86")
        private val VERSION_CODE_REGEX = Regex("""\*\*Version Code:\*\*\s*`?(\d+)`?""", RegexOption.IGNORE_CASE)
        private val LEADING_APP_PREFIX_REGEX = Regex("""^nexaai[-_]?""", RegexOption.IGNORE_CASE)

        fun defaultMoshi(): Moshi = Moshi.Builder()
            .addLast(KotlinJsonAdapterFactory())
            .build()

        fun isTrustedGitHubHttpsUrl(rawUrl: String): Boolean {
            if (rawUrl.isBlank()) return false
            val uri = runCatching { URI(rawUrl.trim()) }.getOrNull() ?: return false
            val scheme = uri.scheme?.lowercase(Locale.ROOT) ?: return false
            if (scheme != "https") return false
            if (uri.userInfo != null) return false
            val host = uri.host?.lowercase(Locale.ROOT) ?: return false
            return host in allowedHosts || host.endsWith(".githubusercontent.com")
        }

        internal fun selectBestApkAsset(
            assets: List<GitHubAssetPayload>,
            supportedAbis: List<String> = emptyList()
        ): GitHubAssetPayload? {
            val candidates = assets.filter { asset ->
                val name = asset.name.orEmpty().trim().lowercase(Locale.ROOT)
                val url = asset.browserDownloadUrl.orEmpty()
                name.endsWith(".apk") && isTrustedGitHubHttpsUrl(url)
            }
            if (candidates.isEmpty()) return null
            if (candidates.size == 1) return candidates.first()

            // Prefer ABI-specific APK matching device priority order.
            for (abi in supportedAbis) {
                val normalizedAbi = abi.lowercase(Locale.ROOT)
                val match = candidates.firstOrNull {
                    it.name.orEmpty().lowercase(Locale.ROOT).contains(normalizedAbi)
                }
                if (match != null) return match
            }

            // Next prefer universal APK or NexaAI primary APK with no ABI token.
            candidates.firstOrNull {
                it.name.orEmpty().lowercase(Locale.ROOT).contains("universal")
            }?.let { return it }

            candidates.firstOrNull { asset ->
                val lower = asset.name.orEmpty().lowercase(Locale.ROOT)
                lower.startsWith("nexaai-") && knownAbiTokens.none { token -> lower.contains(token) }
            }?.let { return it }

            candidates.firstOrNull { asset ->
                val lower = asset.name.orEmpty().lowercase(Locale.ROOT)
                knownAbiTokens.none { token -> lower.contains(token) }
            }?.let { return it }

            return candidates.first()
        }

        fun normalizeVersion(raw: String): String {
            var cleaned = raw.trim()
            cleaned = LEADING_APP_PREFIX_REGEX.replace(cleaned, "")
            if (cleaned.startsWith("v", ignoreCase = true) &&
                cleaned.length > 1 &&
                cleaned[1].isDigit()
            ) {
                cleaned = cleaned.substring(1)
            }
            return cleaned.trim()
        }

        private data class ParsedVersion(val numbers: List<Int>, val prerelease: String?)

        private fun parseVersionParts(raw: String): ParsedVersion {
            val cleaned = normalizeVersion(raw).substringBefore('+')
            val dashIdx = cleaned.indexOf('-')
            val core = if (dashIdx >= 0) cleaned.substring(0, dashIdx) else cleaned
            val prerelease = if (dashIdx >= 0) {
                cleaned.substring(dashIdx + 1).takeIf { it.isNotBlank() }
            } else {
                null
            }
            val nums = core.split('.').map { segment ->
                segment.takeWhile { it.isDigit() }.toIntOrNull() ?: 0
            }
            return ParsedVersion(if (nums.isEmpty()) listOf(0) else nums, prerelease)
        }

        /**
         * Semantic-style version comparator supporting optional 'NexaAI-' / 'v' prefixes,
         * multi-segment numeric versions, build metadata (+...), and prerelease tags (-beta.1).
         * Returns > 0 if [remote] is newer than [current].
         */
        fun compareVersions(remote: String, current: String): Int {
            val rParsed = parseVersionParts(remote)
            val cParsed = parseVersionParts(current)
            val maxLen = maxOf(rParsed.numbers.size, cParsed.numbers.size)
            for (i in 0 until maxLen) {
                val rv = rParsed.numbers.getOrElse(i) { 0 }
                val cv = cParsed.numbers.getOrElse(i) { 0 }
                if (rv != cv) return rv.compareTo(cv)
            }
            val rPre = rParsed.prerelease
            val cPre = cParsed.prerelease
            if (rPre == cPre) return 0
            if (rPre == null) return 1 // release > prerelease
            if (cPre == null) return -1
            return rPre.compareTo(cPre, ignoreCase = true)
        }

        fun parseVersionCodeFromNotes(body: String): Int? {
            if (body.isBlank()) return null
            return VERSION_CODE_REGEX.find(body)?.groupValues?.getOrNull(1)?.toIntOrNull()
        }

        fun isNewerRelease(
            remoteTag: String,
            remoteBody: String,
            currentVersionName: String,
            currentVersionCode: Int
        ): Boolean {
            val cmp = compareVersions(remoteTag, currentVersionName)
            if (cmp > 0) return true
            if (cmp < 0) return false
            val remoteCode = parseVersionCodeFromNotes(remoteBody)
            return remoteCode != null && remoteCode > currentVersionCode
        }

        fun formatReleaseNotes(rawBody: String?): String {
            val trimmed = rawBody?.replace("\r\n", "\n")?.trim().orEmpty()
            if (trimmed.isBlank()) return ""
            return trimmed.replace(Regex("\n{3,}"), "\n\n")
        }

        fun sanitizeFileName(rawName: String, version: String): String {
            val safe = rawName.trim()
                .substringAfterLast('/')
                .substringAfterLast('\\')
                .replace(Regex("[^A-Za-z0-9._-]"), "_")
                .trim('.', '_')
            return if (safe.lowercase(Locale.ROOT).endsWith(".apk") && safe.length > 4) {
                safe
            } else {
                "NexaAI-v${version.replace(Regex("[^A-Za-z0-9._-]"), "_")}.apk"
            }
        }

        internal fun parseReleasePayload(
            rawJson: String,
            adapter: JsonAdapter<GitHubReleasePayload> =
                defaultMoshi().adapter(GitHubReleasePayload::class.java)
        ): GitHubReleasePayload? {
            if (rawJson.isBlank()) return null
            return runCatching { adapter.fromJson(rawJson) }.getOrNull()
        }

        internal fun buildReleaseFromPayload(
            payload: GitHubReleasePayload,
            supportedAbis: List<String> = emptyList()
        ): GitHubRelease? {
            if (payload.draft == true || payload.prerelease == true) return null
            val tagName = payload.tagName?.trim().orEmpty().ifBlank { payload.name?.trim().orEmpty() }
            if (tagName.isBlank()) return null
            val chosenAsset = selectBestApkAsset(payload.assets.orEmpty(), supportedAbis) ?: return null
            val displayVersion = normalizeVersion(tagName).ifBlank { tagName }
            val notes = formatReleaseNotes(payload.body)
            val htmlUrl = payload.htmlUrl?.takeIf { isTrustedGitHubHttpsUrl(it) } ?: RELEASES_PAGE_URL

            return GitHubRelease(
                tagName = tagName,
                displayVersion = displayVersion,
                releaseName = payload.name?.takeIf { it.isNotBlank() } ?: "v$displayVersion",
                releaseNotes = notes,
                htmlUrl = htmlUrl,
                apkName = sanitizeFileName(chosenAsset.name.orEmpty(), displayVersion),
                apkDownloadUrl = chosenAsset.browserDownloadUrl.orEmpty(),
                apkSizeBytes = chosenAsset.size ?: 0L,
                remoteVersionCode = parseVersionCodeFromNotes(notes)
            )
        }

        internal fun parseLatestReleaseJson(
            rawJson: String,
            supportedAbis: List<String> = emptyList()
        ): GitHubRelease? {
            val payload = parseReleasePayload(rawJson) ?: return null
            return buildReleaseFromPayload(payload, supportedAbis)
        }

        fun formatBytes(bytes: Long): String {
            if (bytes <= 0L) return "0 MB"
            val kb = bytes / 1024.0
            val mb = kb / 1024.0
            return if (mb >= 1.0) {
                String.format(Locale.US, "%.1f MB", mb)
            } else {
                String.format(Locale.US, "%.0f KB", kb.coerceAtLeast(1.0))
            }
        }

        private fun isZipMagic(header: ByteArray): Boolean {
            return header[0] == 0x50.toByte() && // 'P'
                header[1] == 0x4B.toByte() &&    // 'K'
                header[2] == 0x03.toByte() &&
                header[3] == 0x04.toByte()
        }
    }
}

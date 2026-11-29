package com.example.util

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.provider.OpenableColumns
import android.util.Base64
import com.example.data.model.ChatAttachment
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.util.Locale
import java.util.UUID
import kotlin.math.max

object AttachmentHelper {
    private const val MAX_IMAGE_DIM = 1536
    private const val MAX_TEXT_CHARS = 32_000
    private const val MAX_BINARY_BYTES = 8 * 1024 * 1024L

    suspend fun loadAttachment(context: Context, uri: Uri): Result<ChatAttachment> =
        withContext(Dispatchers.IO) {
            runCatching {
                val resolver = context.contentResolver
                val mimeType = resolver.getType(uri) ?: "application/octet-stream"
                var fileName = "attachment"
                var sizeBytes = 0L

                resolver.query(uri, null, null, null, null)?.use { cursor ->
                    val nameIdx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    val sizeIdx = cursor.getColumnIndex(OpenableColumns.SIZE)
                    if (cursor.moveToFirst()) {
                        if (nameIdx >= 0) fileName = cursor.getString(nameIdx) ?: fileName
                        if (sizeIdx >= 0) sizeBytes = cursor.getLong(sizeIdx)
                    }
                }

                val isImage = mimeType.startsWith("image/")
                var base64Data: String? = null
                var extractedText: String? = null
                var effectiveMime = mimeType

                if (isImage) {
                    val bytes = resolver.openInputStream(uri)?.use { it.readBytes() }
                        ?: error("Could not read image bytes")
                    sizeBytes = bytes.size.toLong()
                    val compressed = compressImageBytes(bytes)
                    base64Data = Base64.encodeToString(compressed, Base64.NO_WRAP)
                    effectiveMime = "image/jpeg"
                } else if (isTextLike(mimeType, fileName)) {
                    val rawText = resolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() } ?: ""
                    sizeBytes = rawText.toByteArray().size.toLong()
                    extractedText = if (rawText.length > MAX_TEXT_CHARS) {
                        rawText.take(MAX_TEXT_CHARS) + "\n...[truncated]"
                    } else {
                        rawText
                    }
                } else {
                    val bytes = resolver.openInputStream(uri)?.use { it.readBytes() }
                        ?: error("Could not read file bytes")
                    sizeBytes = bytes.size.toLong()
                    if (sizeBytes > MAX_BINARY_BYTES) {
                        error("File exceeds 8 MB attachment limit")
                    }
                    base64Data = Base64.encodeToString(bytes, Base64.NO_WRAP)
                }

                ChatAttachment(
                    id = UUID.randomUUID().toString(),
                    uriString = uri.toString(),
                    fileName = fileName,
                    mimeType = effectiveMime,
                    sizeBytes = sizeBytes,
                    isImage = isImage,
                    extractedText = extractedText,
                    base64Data = base64Data
                )
            }
        }

    private fun compressImageBytes(rawBytes: ByteArray): ByteArray {
        val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(rawBytes, 0, rawBytes.size, options)
        val maxDim = max(options.outWidth, options.outHeight)
        var sampleSize = 1
        while (maxDim / sampleSize > MAX_IMAGE_DIM) {
            sampleSize *= 2
        }
        val decodeOpts = BitmapFactory.Options().apply { inSampleSize = sampleSize }
        val bitmap = BitmapFactory.decodeByteArray(rawBytes, 0, rawBytes.size, decodeOpts)
            ?: return rawBytes

        val scale = if (max(bitmap.width, bitmap.height) > MAX_IMAGE_DIM) {
            MAX_IMAGE_DIM.toFloat() / max(bitmap.width, bitmap.height).toFloat()
        } else {
            1f
        }
        val finalBitmap = if (scale < 1f) {
            Bitmap.createScaledBitmap(
                bitmap,
                (bitmap.width * scale).toInt().coerceAtLeast(1),
                (bitmap.height * scale).toInt().coerceAtLeast(1),
                true
            )
        } else {
            bitmap
        }

        val out = ByteArrayOutputStream()
        finalBitmap.compress(Bitmap.CompressFormat.JPEG, 85, out)
        if (finalBitmap !== bitmap) finalBitmap.recycle()
        bitmap.recycle()
        return out.toByteArray()
    }

    private fun isTextLike(mimeType: String, fileName: String): Boolean {
        if (mimeType.startsWith("text/")) return true
        val lower = fileName.lowercase(Locale.ROOT)
        val textExtensions = listOf(
            ".txt", ".md", ".json", ".csv", ".xml", ".yaml", ".yml",
            ".kt", ".java", ".js", ".ts", ".tsx", ".py", ".sql", ".html", ".css", ".log", ".sh"
        )
        return textExtensions.any { lower.endsWith(it) } ||
            mimeType == "application/json" ||
            mimeType == "application/xml"
    }

    fun formatSize(bytes: Long): String {
        if (bytes <= 0) return ""
        return when {
            bytes < 1024 -> "${bytes} B"
            bytes < 1024 * 1024 -> "${bytes / 1024} KB"
            else -> String.format(Locale.US, "%.1f MB", bytes / (1024f * 1024f))
        }
    }
}

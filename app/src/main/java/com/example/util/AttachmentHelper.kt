package com.example.util

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.pdf.PdfRenderer
import android.net.Uri
import android.provider.OpenableColumns
import android.util.Base64
import com.example.data.model.ChatAttachment
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.text.PDFTextStripper
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.util.Locale
import java.util.UUID
import kotlin.math.max
import kotlin.math.min

object AttachmentHelper {
    private const val MAX_IMAGE_DIM = 1536
    private const val MAX_PDF_IMAGE_DIM = 1280
    private const val MAX_LARGE_PDF_IMAGE_DIM = 1024
    private const val MAX_PDF_RENDER_PAGES = 50
    private const val MAX_PDF_RENDER_TOTAL_BASE64_CHARS = 18 * 1024 * 1024
    internal const val MAX_EXTRACTED_TEXT_CHARS = 4_000_000
    private const val MAX_INLINE_PDF_BYTES = 25 * 1024 * 1024L
    private const val MAX_PDF_BYTES = 50 * 1024 * 1024L
    private const val MAX_BINARY_BYTES = 32 * 1024 * 1024L

    @Volatile
    private var pdfBoxInitialized = false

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
                val isPdf = mimeType.equals("application/pdf", ignoreCase = true) ||
                    fileName.lowercase(Locale.ROOT).endsWith(".pdf")
                var base64Data: String? = null
                var extractedText: String? = null
                var pageImagesBase64: List<String> = emptyList()
                var effectiveMime = mimeType

                if (isImage) {
                    val bytes = resolver.openInputStream(uri)?.use { it.readBytes() }
                        ?: error("Could not read image bytes")
                    sizeBytes = bytes.size.toLong()
                    val compressed = compressImageBytes(bytes)
                    base64Data = Base64.encodeToString(compressed, Base64.NO_WRAP)
                    effectiveMime = "image/jpeg"
                } else if (isPdf) {
                    val bytes = resolver.openInputStream(uri)?.use { it.readBytes() }
                        ?: error("Could not read PDF bytes")
                    sizeBytes = bytes.size.toLong()
                    if (sizeBytes > MAX_PDF_BYTES) {
                        error("PDF exceeds 50 MB attachment limit")
                    }
                    effectiveMime = "application/pdf"
                    if (sizeBytes <= MAX_INLINE_PDF_BYTES) {
                        base64Data = Base64.encodeToString(bytes, Base64.NO_WRAP)
                    }
                    extractedText = extractPdfText(context.applicationContext, bytes)
                    if (extractedText.isNullOrBlank() || extractedText.count { !it.isWhitespace() } < 40) {
                        pageImagesBase64 = renderPdfPagesAsJpegBase64(context, uri)
                    }
                } else if (isTextLike(mimeType, fileName)) {
                    val rawText = resolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() } ?: ""
                    sizeBytes = rawText.toByteArray().size.toLong()
                    extractedText = capRawTextForMemory(rawText)
                } else {
                    val bytes = resolver.openInputStream(uri)?.use { it.readBytes() }
                        ?: error("Could not read file bytes")
                    sizeBytes = bytes.size.toLong()
                    if (sizeBytes > MAX_BINARY_BYTES) {
                        error("File exceeds 32 MB attachment limit")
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
                    base64Data = base64Data,
                    pageImagesBase64 = pageImagesBase64
                )
            }
        }

    internal fun capRawTextForMemory(
        rawText: String,
        maxChars: Int = MAX_EXTRACTED_TEXT_CHARS
    ): String {
        return if (rawText.length > maxChars) {
            rawText.take(maxChars) + "\n...[truncated at memory safety limit]"
        } else {
            rawText
        }
    }

    internal fun formatPdfPagesText(
        pageTexts: List<String>,
        totalPages: Int = pageTexts.size,
        maxChars: Int = MAX_EXTRACTED_TEXT_CHARS
    ): String? {
        if (pageTexts.isEmpty() || totalPages <= 0) return null
        val sb = StringBuilder()
        pageTexts.forEachIndexed { index, rawPageText ->
            val pageText = rawPageText.trim()
            if (pageText.isNotBlank()) {
                sb.append("[Page ").append(index + 1).append('/').append(totalPages).append("]\n")
                sb.append(pageText).append("\n\n")
            }
            if (sb.length >= maxChars) {
                val capped = sb.toString().trim()
                return if (capped.length > maxChars) {
                    capped.take(maxChars) + "\n...[truncated at memory safety limit]"
                } else {
                    capped
                }
            }
        }
        val result = sb.toString().trim()
        return if (result.isBlank()) null else result
    }

    private fun ensurePdfBox(appContext: Context) {
        if (!pdfBoxInitialized) {
            synchronized(this) {
                if (!pdfBoxInitialized) {
                    runCatching {
                        PDFBoxResourceLoader.init(appContext)
                        pdfBoxInitialized = true
                    }
                }
            }
        }
    }

    private fun extractPdfText(appContext: Context, pdfBytes: ByteArray): String? {
        return runCatching {
            ensurePdfBox(appContext)
            PDDocument.load(ByteArrayInputStream(pdfBytes)).use { doc ->
                if (doc.isEncrypted) return null
                val totalPages = doc.numberOfPages
                if (totalPages <= 0) return null
                val stripper = PDFTextStripper().apply {
                    sortByPosition = true
                }
                val pageTexts = ArrayList<String>(totalPages)
                var totalChars = 0
                for (page in 1..totalPages) {
                    stripper.startPage = page
                    stripper.endPage = page
                    val pageText = stripper.getText(doc)
                    pageTexts += pageText
                    totalChars += pageText.length + 24
                    if (totalChars >= MAX_EXTRACTED_TEXT_CHARS) break
                }
                formatPdfPagesText(pageTexts, totalPages = totalPages)
            }
        }.getOrNull()
    }

    private fun renderPdfPagesAsJpegBase64(context: Context, uri: Uri): List<String> {
        return runCatching {
            val pfd = context.contentResolver.openFileDescriptor(uri, "r") ?: return emptyList()
            pfd.use { descriptor ->
                PdfRenderer(descriptor).use { renderer ->
                    val count = min(renderer.pageCount, MAX_PDF_RENDER_PAGES)
                    val targetMaxDim = if (count > 10) MAX_LARGE_PDF_IMAGE_DIM else MAX_PDF_IMAGE_DIM
                    val jpegQuality = if (count > 10) 74 else 82
                    val encoded = mutableListOf<String>()
                    var accumulatedBase64Chars = 0
                    for (i in 0 until count) {
                        renderer.openPage(i).use { page ->
                            val scale = min(
                                2f,
                                targetMaxDim.toFloat() / max(page.width, page.height).coerceAtLeast(1).toFloat()
                            )
                            val targetW = (page.width * scale).toInt().coerceAtLeast(1)
                            val targetH = (page.height * scale).toInt().coerceAtLeast(1)
                            val bmp = Bitmap.createBitmap(targetW, targetH, Bitmap.Config.ARGB_8888)
                            try {
                                Canvas(bmp).drawColor(Color.WHITE)
                                page.render(bmp, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                                val out = ByteArrayOutputStream()
                                bmp.compress(Bitmap.CompressFormat.JPEG, jpegQuality, out)
                                val b64 = Base64.encodeToString(out.toByteArray(), Base64.NO_WRAP)
                                if (accumulatedBase64Chars + b64.length > MAX_PDF_RENDER_TOTAL_BASE64_CHARS && encoded.isNotEmpty()) {
                                    return@use
                                }
                                encoded += b64
                                accumulatedBase64Chars += b64.length
                            } finally {
                                bmp.recycle()
                            }
                        }
                        if (accumulatedBase64Chars >= MAX_PDF_RENDER_TOTAL_BASE64_CHARS) break
                    }
                    encoded
                }
            }
        }.getOrDefault(emptyList())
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

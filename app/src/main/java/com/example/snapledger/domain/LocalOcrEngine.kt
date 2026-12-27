package com.example.snapledger.domain

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.Text
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.chinese.ChineseTextRecognizerOptions
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlin.math.abs

object LocalOcrEngine {
    private val recognizer by lazy {
        TextRecognition.getClient(ChineseTextRecognizerOptions.Builder().build())
    }

    @Volatile
    private var warmedUp = false

    suspend fun warmup() {
        if (warmedUp) return
        warmedUp = true
        runCatching {
            val dummy = Bitmap.createBitmap(32, 32, Bitmap.Config.ARGB_8888)
            try {
                runRecognizer(InputImage.fromBitmap(dummy, 0))
            } finally {
                dummy.recycle()
            }
        }
    }

    suspend fun recognizeText(context: Context, imageUri: Uri): String {
        val bitmap = withContext(Dispatchers.IO) {
            decodeSubsampledBitmap(context, imageUri) ?: run {
                delay(40L)
                decodeSubsampledBitmap(context, imageUri)
            }
        }
        if (bitmap != null) {
            try {
                return runRecognizer(InputImage.fromBitmap(bitmap, 0))
            } finally {
                bitmap.recycle()
            }
        }
        val fallbackImage = InputImage.fromFilePath(context, imageUri)
        return runRecognizer(fallbackImage)
    }

    suspend fun recognizeBitmap(bitmap: Bitmap): String {
        val image = InputImage.fromBitmap(bitmap, 0)
        return runRecognizer(image)
    }

    private fun decodeSubsampledBitmap(context: Context, uri: Uri): Bitmap? = runCatching {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        context.contentResolver.openInputStream(uri)?.use { stream ->
            BitmapFactory.decodeStream(stream, null, bounds)
        }
        val w = bounds.outWidth
        val h = bounds.outHeight
        if (w <= 0 || h <= 0) return null

        var sampleSize = 1
        while (w / (sampleSize * 2) >= 500 && h / (sampleSize * 2) >= 900) {
            sampleSize *= 2
        }

        val decodeOpts = BitmapFactory.Options().apply {
            inSampleSize = sampleSize
            inPreferredConfig = Bitmap.Config.ARGB_8888
        }
        context.contentResolver.openInputStream(uri)?.use { stream ->
            BitmapFactory.decodeStream(stream, null, decodeOpts)
        }
    }.getOrNull()

    private suspend fun runRecognizer(image: InputImage): String {
        val imgHeight = image.height
        return suspendCancellableCoroutine { cont ->
            recognizer.process(image)
                .addOnSuccessListener { visionText ->
                    if (cont.isActive) cont.resume(reconstructVisualRows(visionText, imgHeight))
                }
                .addOnFailureListener { err ->
                    if (cont.isActive) cont.resumeWithException(err)
                }
        }
    }

    private fun isModernBannerMetaRow(rowText: String): Boolean =
        rowText.contains("撤销") && (rowText.contains("·") || rowText.contains("・"))

    private fun isSelfBannerSignatureRow(rowText: String): Boolean =
        rowText.contains("已自动记账") ||
            rowText.contains("已合并记账") ||
            rowText.contains("草稿待精修") ||
            rowText.contains("下次同商户自动归类") ||
            rowText.contains("换分类") ||
            rowText.contains("改分类") ||
            isModernBannerMetaRow(rowText) ||
            (rowText.contains("撤销") && (rowText.contains("编辑") || rowText.contains("分类")))

    /**
     * Reconstructs reading order strictly top-to-bottom by visual Y coordinate, merging
     * left/right columns that sit on the same horizontal row, and excising SnapLedger's
     * own top floating notification banner if captured during rapid consecutive screenshots.
     */
    private fun reconstructVisualRows(visionText: Text, imageHeight: Int = 0): String {
        data class PositionedLine(
            val text: String,
            val left: Int,
            val top: Int,
            val bottom: Int,
            val centerY: Float,
            val height: Int
        )

        val positioned = mutableListOf<PositionedLine>()
        val fallbackLines = mutableListOf<String>()

        for (block in visionText.textBlocks) {
            for (line in block.lines) {
                val t = line.text.trim()
                if (t.isEmpty()) continue
                val box = line.boundingBox
                if (box == null) {
                    fallbackLines.add(t)
                } else {
                    positioned.add(
                        PositionedLine(
                            text = t,
                            left = box.left,
                            top = box.top,
                            bottom = box.bottom,
                            centerY = (box.top + box.bottom) / 2f,
                            height = (box.bottom - box.top).coerceAtLeast(1)
                        )
                    )
                }
            }
        }

        if (positioned.isEmpty()) return visionText.text.trim()
        positioned.sortBy { it.centerY }

        val rows = mutableListOf<MutableList<PositionedLine>>()
        var anchorY = positioned[0].centerY
        var anchorH = positioned[0].height
        var currentRow = mutableListOf(positioned[0])
        rows.add(currentRow)

        for (i in 1 until positioned.size) {
            val item = positioned[i]
            val threshold = maxOf(anchorH, item.height) * 0.52f
            if (abs(item.centerY - anchorY) <= threshold) {
                currentRow.add(item)
            } else {
                currentRow = mutableListOf(item)
                rows.add(currentRow)
                anchorY = item.centerY
                anchorH = item.height
            }
        }

        // Detect & excise SnapLedger's own top floating banner Y-band on consecutive screenshots
        val topBannerZoneLimitY = if (imageHeight > 0) imageHeight * 0.36f else Float.MAX_VALUE
        var sigMinTop = Int.MAX_VALUE
        var sigMaxBottom = Int.MIN_VALUE
        var sigMaxH = 0
        var hasModernBanner = false
        for (row in rows) {
            row.sortBy { it.left }
            val rowTop = row.minOf { it.top }
            val rowBottom = row.maxOf { it.bottom }
            val rowCenterY = (rowTop + rowBottom) / 2f
            if (rowCenterY > topBannerZoneLimitY) continue
            val rowText = row.joinToString("  ") { it.text }
            if (isSelfBannerSignatureRow(rowText)) {
                if (isModernBannerMetaRow(rowText)) hasModernBanner = true
                if (rowTop < sigMinTop) sigMinTop = rowTop
                if (rowBottom > sigMaxBottom) sigMaxBottom = rowBottom
                val h = (rowBottom - rowTop).coerceAtLeast(16)
                if (h > sigMaxH) sigMaxH = h
            }
        }

        val hasSelfBanner = sigMinTop <= sigMaxBottom
        val upwardMultiplier = if (hasModernBanner) 2.8f else 1.8f
        val exciseMinY = if (hasSelfBanner) sigMinTop - sigMaxH * upwardMultiplier else Float.NaN
        val exciseMaxY = if (hasSelfBanner) sigMaxBottom + sigMaxH * 0.35f else Float.NaN

        return buildString {
            for (row in rows) {
                if (hasSelfBanner) {
                    val rowCenterY = (row.minOf { it.top } + row.maxOf { it.bottom }) / 2f
                    if (rowCenterY in exciseMinY..exciseMaxY) continue
                }
                appendLine(row.joinToString("  ") { it.text })
            }
            for (extra in fallbackLines) {
                if (!isSelfBannerSignatureRow(extra)) {
                    appendLine(extra)
                }
            }
        }.trim()
    }
}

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
import kotlin.math.max
import kotlin.math.min

data class BannerOverlayZone(
    val topRatio: Float,
    val bottomRatio: Float
)

internal data class OcrPositionedLine(
    val text: String,
    val left: Int,
    val top: Int,
    val bottom: Int
) {
    val centerY: Float get() = (top + bottom) / 2f
    val height: Int get() = (bottom - top).coerceAtLeast(1)
}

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

    suspend fun recognizeText(
        context: Context,
        imageUri: Uri,
        overlayZone: BannerOverlayZone? = null
    ): String {
        val bitmap = withContext(Dispatchers.IO) {
            decodeSubsampledBitmap(context, imageUri) ?: run {
                delay(40L)
                decodeSubsampledBitmap(context, imageUri)
            }
        }
        if (bitmap != null) {
            try {
                return runRecognizer(InputImage.fromBitmap(bitmap, 0), overlayZone)
            } finally {
                bitmap.recycle()
            }
        }
        val fallbackImage = InputImage.fromFilePath(context, imageUri)
        return runRecognizer(fallbackImage, overlayZone)
    }

    suspend fun recognizeBitmap(
        bitmap: Bitmap,
        overlayZone: BannerOverlayZone? = null
    ): String {
        val image = InputImage.fromBitmap(bitmap, 0)
        return runRecognizer(image, overlayZone)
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
        // Keep ~1080p phone screenshots at native resolution so small symbols (e.g. "¥", "**") stay sharp
        while (w / (sampleSize * 2) >= 900 && h / (sampleSize * 2) >= 1600) {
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

    private suspend fun runRecognizer(
        image: InputImage,
        overlayZone: BannerOverlayZone? = null
    ): String {
        val imgHeight = image.height
        return suspendCancellableCoroutine { cont ->
            recognizer.process(image)
                .addOnSuccessListener { visionText ->
                    if (cont.isActive) {
                        cont.resume(reconstructVisualRows(visionText, imgHeight, overlayZone))
                    }
                }
                .addOnFailureListener { err ->
                    if (cont.isActive) cont.resumeWithException(err)
                }
        }
    }

    private val modernBannerSepRegex = Regex("""[·・•∙.,，|]""")
    private val modernBannerPayHintRegex = Regex("""(?:微信支付|支付宝|云闪付|银行|花呗|零钱)""")
    private val bannerToggleHintRegex = Regex("""支出\s*收入""")
    private val bannerAmountHintRegex = Regex("""[-+−–—－一]?\s*[¥￥]\s*\d{1,7}(?:,\d{3})*(?:\.\d{1,2})?""")

    private fun isModernBannerMetaRow(rowText: String): Boolean {
        if (!rowText.contains("撤销")) return false
        return rowText.contains("·") ||
            rowText.contains("・") ||
            modernBannerSepRegex.containsMatchIn(rowText) ||
            modernBannerPayHintRegex.containsMatchIn(rowText)
    }

    private fun isSelfBannerSignatureRow(rowText: String): Boolean =
        rowText.contains("已自动记账") ||
            rowText.contains("已合并记账") ||
            rowText.contains("草稿待精修") ||
            rowText.contains("下次同商户自动归类") ||
            rowText.contains("换分类") ||
            rowText.contains("改分类") ||
            isModernBannerMetaRow(rowText) ||
            (rowText.contains("撤销") && (rowText.contains("编辑") || rowText.contains("分类")))

    private fun isToggleRow(rowText: String): Boolean {
        val compact = rowText.trim()
        return bannerToggleHintRegex.containsMatchIn(compact) ||
            compact == "支出" || compact == "收入"
    }

    /**
     * Reconstructs reading order strictly top-to-bottom by visual Y coordinate, merging
     * left/right columns that sit on the same horizontal row, and excising SnapLedger's
     * own top floating notification banner if captured during rapid consecutive screenshots.
     */
    private fun reconstructVisualRows(
        visionText: Text,
        imageHeight: Int = 0,
        overlayZone: BannerOverlayZone? = null
    ): String {
        val positioned = mutableListOf<OcrPositionedLine>()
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
                        OcrPositionedLine(
                            text = t,
                            left = box.left,
                            top = box.top,
                            bottom = box.bottom
                        )
                    )
                }
            }
        }

        if (positioned.isEmpty()) return visionText.text.trim()
        return filterAndReconstructRows(positioned, fallbackLines, imageHeight, overlayZone)
    }

    internal fun filterAndReconstructRows(
        positionedInput: List<OcrPositionedLine>,
        fallbackLines: List<String> = emptyList(),
        imageHeight: Int = 0,
        overlayZone: BannerOverlayZone? = null
    ): String {
        val zoneFiltered = if (overlayZone != null && imageHeight > 0) {
            val padPx = (imageHeight * 0.01f).coerceAtLeast(8f)
            val zoneTopPx = (overlayZone.topRatio.coerceIn(0f, 0.35f) * imageHeight - padPx).coerceAtLeast(0f)
            val zoneBottomPx = (overlayZone.bottomRatio.coerceIn(0f, 0.38f) * imageHeight + padPx)
                .coerceAtMost(imageHeight * 0.40f)
            positionedInput.filterNot { item ->
                val overlap = min(item.bottom.toFloat(), zoneBottomPx) - max(item.top.toFloat(), zoneTopPx)
                item.centerY in zoneTopPx..zoneBottomPx || overlap >= item.height * 0.35f
            }
        } else {
            positionedInput
        }
        if (zoneFiltered.isEmpty()) {
            return fallbackLines.filterNot { isSelfBannerSignatureRow(it) }.joinToString("\n").trim()
        }

        val positioned = zoneFiltered.sortedBy { it.centerY }
        val rows = mutableListOf<MutableList<OcrPositionedLine>>()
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

        val rowTexts = rows.map { row ->
            row.sortBy { it.left }
            row.joinToString("  ") { it.text }
        }

        // Detect & excise SnapLedger's own top floating banner Y-band (or fallback heads-up notification)
        val topBannerZoneLimitY = if (imageHeight > 0) imageHeight * 0.38f else Float.MAX_VALUE
        var sigMinTop = Int.MAX_VALUE
        var sigMaxBottom = Int.MIN_VALUE
        var sigMaxH = 0
        var hasModernBanner = false
        var anchorIdx = -1

        for (idx in rows.indices) {
            val row = rows[idx]
            val rowTop = row.minOf { it.top }
            val rowBottom = row.maxOf { it.bottom }
            val rowCenterY = (rowTop + rowBottom) / 2f
            if (rowCenterY > topBannerZoneLimitY) continue
            val rowText = rowTexts[idx]
            val isUndoOnlyRow = rowText.contains("撤销") &&
                (idx - 3 until idx).any { prevIdx ->
                    prevIdx >= 0 && (
                        isToggleRow(rowTexts[prevIdx]) ||
                            bannerAmountHintRegex.containsMatchIn(rowTexts[prevIdx])
                        )
                }
            if (isSelfBannerSignatureRow(rowText) || isUndoOnlyRow) {
                if (isModernBannerMetaRow(rowText) || isUndoOnlyRow) hasModernBanner = true
                if (rowTop < sigMinTop) sigMinTop = rowTop
                if (rowBottom > sigMaxBottom) sigMaxBottom = rowBottom
                val h = (rowBottom - rowTop).coerceAtLeast(16)
                if (h > sigMaxH) sigMaxH = h
                anchorIdx = idx
            }
        }

        val hasSelfBanner = sigMinTop <= sigMaxBottom
        // Prefer locating the actual "支出 收入" toggle row above the anchor; otherwise use a generous height margin
        // so the larger 17.5sp amount row between the 12sp meta row and toggle row is never left behind.
        var exciseMinY = Float.NaN
        var exciseMaxY = Float.NaN
        if (hasSelfBanner) {
            val toggleTop = if (hasModernBanner && anchorIdx > 0) {
                (anchorIdx - 4 until anchorIdx)
                    .filter { it >= 0 && bannerToggleHintRegex.containsMatchIn(rowTexts[it]) }
                    .minOfOrNull { rows[it].minOf { line -> line.top } }
            } else null
            val fallbackMultiplier = if (hasModernBanner) 5.2f else 1.8f
            val baseMin = if (toggleTop != null) {
                (toggleTop - sigMaxH * 0.6f)
            } else {
                sigMinTop - sigMaxH * fallbackMultiplier
            }
            exciseMinY = baseMin.coerceAtLeast(0f)
            exciseMaxY = sigMaxBottom + sigMaxH * 0.35f
        }

        return buildString {
            for (idx in rows.indices) {
                if (hasSelfBanner) {
                    val row = rows[idx]
                    val rowCenterY = (row.minOf { it.top } + row.maxOf { it.bottom }) / 2f
                    if (rowCenterY in exciseMinY..exciseMaxY) continue
                }
                appendLine(rowTexts[idx])
            }
            for (extra in fallbackLines) {
                if (!isSelfBannerSignatureRow(extra)) {
                    appendLine(extra)
                }
            }
        }.trim()
    }
}

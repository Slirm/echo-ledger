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

data class WechatPaySuccessHeaderResult(
    val text: String,
    val hasGreenBadge: Boolean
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
        overlayZone: BannerOverlayZone? = null,
        maxWidth: Int = 0
    ): String {
        val scaled = scaleDownIfNeeded(bitmap, maxWidth)
        val target = scaled ?: bitmap
        return try {
            val image = InputImage.fromBitmap(target, 0)
            runRecognizer(image, overlayZone)
        } finally {
            if (scaled != null && !scaled.isRecycled) {
                scaled.recycle()
            }
        }
    }

    private fun scaleDownIfNeeded(bitmap: Bitmap, maxWidth: Int): Bitmap? {
        if (maxWidth <= 0 || bitmap.width <= maxWidth) return null
        val scaledH = (bitmap.height.toLong() * maxWidth / bitmap.width).toInt().coerceAtLeast(1)
        return runCatching {
            Bitmap.createScaledBitmap(bitmap, maxWidth, scaledH, true)
        }.getOrNull()?.takeIf { it !== bitmap }
    }

    /**
     * Fast upper-screen OCR tailored for WeChat Pay completion screens:
     * crops only the upper header region (~5%..45% height, excluding status bar and bottom promo ads),
     * scales width down to 720px for faster ML Kit inference,
     * verifies the signature WeChat Pay green badge immediately left of "支付成功",
     * and returns only the clean header text (status + merchant + amount).
     */
    suspend fun recognizeWechatPaySuccessHeader(
        bitmap: Bitmap,
        overlayZone: BannerOverlayZone? = null
    ): WechatPaySuccessHeaderResult {
        if (bitmap.width < 100 || bitmap.height < 200) {
            return WechatPaySuccessHeaderResult("", hasGreenBadge = false)
        }
        val cropTop = (bitmap.height * 0.05f).toInt().coerceIn(0, bitmap.height - 1)
        val cropBottom = (bitmap.height * 0.45f).toInt().coerceIn(cropTop + 1, bitmap.height)
        val cropHeight = cropBottom - cropTop
        if (cropHeight < 80) {
            return WechatPaySuccessHeaderResult("", hasGreenBadge = false)
        }
        val cropped = runCatching {
            Bitmap.createBitmap(bitmap, 0, cropTop, bitmap.width, cropHeight)
        }.getOrNull() ?: return WechatPaySuccessHeaderResult("", hasGreenBadge = false)
        val scaled = scaleDownIfNeeded(cropped, maxWidth = 720)
        val target = scaled ?: cropped

        val adjustedZone = overlayZone?.let { zone ->
            val zTopPx = zone.topRatio * bitmap.height
            val zBotPx = zone.bottomRatio * bitmap.height
            if (zBotPx <= cropTop || zTopPx >= cropBottom) {
                null
            } else {
                BannerOverlayZone(
                    topRatio = ((zTopPx - cropTop) / cropHeight).coerceIn(0f, 1f),
                    bottomRatio = ((zBotPx - cropTop) / cropHeight).coerceIn(0f, 1f)
                )
            }
        }

        return try {
            val visionText = recognizeVisionText(InputImage.fromBitmap(target, 0))
            val text = reconstructVisualRows(visionText, target.height, adjustedZone)
            val hasGreenBadge = detectWechatPaySuccessGreenBadge(target, visionText)
            WechatPaySuccessHeaderResult(text = text, hasGreenBadge = hasGreenBadge)
        } finally {
            if (scaled != null && !scaled.isRecycled) {
                scaled.recycle()
            }
            if (!cropped.isRecycled) {
                cropped.recycle()
            }
        }
    }

    private suspend fun recognizeVisionText(image: InputImage): Text =
        suspendCancellableCoroutine { cont ->
            recognizer.process(image)
                .addOnSuccessListener { visionText ->
                    if (cont.isActive) cont.resume(visionText)
                }
                .addOnFailureListener { err ->
                    if (cont.isActive) cont.resumeWithException(err)
                }
        }

    private fun detectWechatPaySuccessGreenBadge(croppedBitmap: Bitmap, visionText: Text): Boolean {
        for (block in visionText.textBlocks) {
            for (line in block.lines) {
                val raw = line.text.trim()
                if (raw.length > 12) continue
                val phraseIdx = raw.indexOf("支付成功").takeIf { it >= 0 }
                    ?: raw.indexOf("付款成功").takeIf { it >= 0 }
                    ?: continue
                val box = line.boundingBox ?: continue
                val hasLeadingToken = phraseIdx in 1..3
                if (hasWechatGreenBadgeLeftOf(croppedBitmap, box.left, box.top, box.bottom, hasLeadingToken)) {
                    return true
                }
            }
        }
        return false
    }

    /**
     * Checks whether the region immediately to the left of the "支付成功" text box contains
     * WeChat Pay's signature green icon (#07C160 / RGB ~7,193,96).
     * When the icon was not merged into the OCR line box, scans strictly to the left of textLeft
     * so the green "支付成功" glyphs themselves are never mistaken for the badge.
     */
    internal fun hasWechatGreenBadgeLeftOf(
        bitmap: Bitmap,
        textLeft: Int,
        textTop: Int,
        textBottom: Int,
        hasLeadingIconToken: Boolean = false
    ): Boolean {
        val textH = (textBottom - textTop).coerceAtLeast(12)
        val scanRight = if (hasLeadingIconToken) {
            (textLeft + (textH * 1.15f).toInt()).coerceIn(0, bitmap.width)
        } else {
            textLeft.coerceIn(0, bitmap.width)
        }
        val scanLeft = (textLeft - (textH * 2.2f).toInt()).coerceIn(0, scanRight)
        val scanTop = (textTop - (textH * 0.35f).toInt()).coerceIn(0, bitmap.height)
        val scanBottom = (textBottom + (textH * 0.35f).toInt()).coerceIn(scanTop, bitmap.height)
        if (scanRight - scanLeft < 6 || scanBottom - scanTop < 6) return false

        var greenCount = 0
        var totalSamples = 0
        val step = 2
        var y = scanTop
        while (y < scanBottom) {
            var x = scanLeft
            while (x < scanRight) {
                val pixel = bitmap.getPixel(x, y)
                if (isWechatPayGreenPixel(pixel)) {
                    greenCount++
                }
                totalSamples++
                x += step
            }
            y += step
        }
        if (totalSamples == 0) return false
        return greenCount >= 12 && greenCount * 100 >= totalSamples * 4
    }

    internal fun isWechatPayGreenPixel(pixel: Int): Boolean {
        val r = (pixel ushr 16) and 0xFF
        val g = (pixel ushr 8) and 0xFF
        val b = pixel and 0xFF
        return g >= 145 && (g - r) >= 45 && (g - b) >= 35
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

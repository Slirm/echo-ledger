package com.example.snapledger.notification

import android.accessibilityservice.AccessibilityService
import android.animation.ValueAnimator
import android.app.Dialog
import android.content.Context
import android.content.Intent
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorFilter
import android.graphics.Outline
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewOutlineProvider
import android.view.Window
import android.view.WindowManager
import android.view.animation.DecelerateInterpolator
import android.view.animation.LinearInterpolator
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.asAndroidPath
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.VectorGroup
import androidx.compose.ui.graphics.vector.VectorPath
import androidx.compose.ui.graphics.vector.toPath
import com.example.snapledger.MainActivity
import com.example.snapledger.SnapLedgerApp
import com.example.snapledger.data.Bill
import com.example.snapledger.data.BillType
import com.example.snapledger.data.formatCent
import com.example.snapledger.domain.BannerOverlayZone
import com.example.snapledger.domain.LocalRegexParser
import com.example.snapledger.ui.categoryAccentColor
import com.example.snapledger.ui.categoryIcon
import com.example.snapledger.ui.categoryVisualStyle
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

/**
 * Real frosted-glass floating banner hosted in an Accessibility Overlay Dialog Window:
 * - Uses Android 12+ Window.setBackgroundBlurRadius() clipped to the rounded card outline
 *   for genuine Gaussian blur (falls back to higher-opacity frosted milk white if blur is off)
 * - Top-left inside capsule toggle [ 支出 | 收入 ]
 * - Exact same Solar Bold Duotone icon & subtle flat-gradient badge as the main app
 * - Pale airy sky-blue gradient countdown hairline along the bottom edge
 */
class BillFloatingBanner(private val service: AccessibilityService) {

    private val mainHandler = Handler(Looper.getMainLooper())
    private var currentDialog: Dialog? = null
    private var currentCard: View? = null
    @Volatile
    private var activeBannerBillId: Long = 0L
    private var activeBannerUpdater: ((Bill) -> Unit)? = null
    private var autoDismissRunnable: Runnable? = null
    private var progressAnimator: ValueAnimator? = null

    fun show(bill: Bill, merged: Boolean): Boolean {
        if (Looper.myLooper() != Looper.getMainLooper()) {
            mainHandler.post { showOnMainThread(bill, merged) }
            return true
        }
        return showOnMainThread(bill, merged)
    }

    /**
     * Silently updates the currently visible floating banner in place when the same bill
     * is enriched (e.g. notification fallback "微信支付" upgraded to "^善^" moments later).
     * Does not re-animate, vibrate, play sound, or reset the countdown.
     */
    fun updateIfShowing(bill: Bill): Boolean {
        if (bill.id <= 0L) return false
        if (Looper.myLooper() != Looper.getMainLooper()) {
            mainHandler.post { updateIfShowingOnMainThread(bill) }
            return activeBannerBillId == bill.id && currentDialog != null
        }
        return updateIfShowingOnMainThread(bill)
    }

    private fun updateIfShowingOnMainThread(bill: Bill): Boolean {
        val dlg = currentDialog ?: return false
        if (!dlg.isShowing || activeBannerBillId != bill.id) return false
        val updater = activeBannerUpdater ?: return false
        updater(bill)
        return true
    }

    fun dismissImmediate() {
        mainHandler.post {
            cancelTimers()
            removeCurrentDialog()
        }
    }

    private fun showOnMainThread(bill: Bill, @Suppress("UNUSED_PARAMETER") merged: Boolean): Boolean {
        return runCatching {
            val wm = service.getSystemService(WindowManager::class.java) ?: return false
            cancelTimers()
            removeCurrentDialog()

            var activeBill = bill
            val originalType = bill.type
            val originalCategory = bill.category
            val cardRadiusPx = dp(22).toFloat()
            val canCrossWindowBlur = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && wm.isCrossWindowBlurEnabled

            // Window-level frosted background so Android 12+ setBackgroundBlurRadius clips cleanly to 22dp corners
            val frostedWindowBg = GradientDrawable(
                GradientDrawable.Orientation.TL_BR,
                if (canCrossWindowBlur) {
                    intArrayOf(
                        Color.parseColor("#E3FFFFFF"),
                        Color.parseColor("#D9F3F7FE"),
                        Color.parseColor("#E0F0F5FC")
                    )
                } else {
                    intArrayOf(
                        Color.parseColor("#F5FFFFFF"),
                        Color.parseColor("#F0F4F8FF"),
                        Color.parseColor("#F3EFF4FB")
                    )
                }
            ).apply {
                cornerRadius = cardRadiusPx
                setStroke(dp(1), Color.parseColor("#F0FFFFFF"))
            }

            val dialog = Dialog(service, android.R.style.Theme_Translucent_NoTitleBar).apply {
                requestWindowFeature(Window.FEATURE_NO_TITLE)
                setCancelable(false)
                setCanceledOnTouchOutside(false)
            }

            // Card content view clipped to the exact same rounded rectangle so bottom countdown bar stays flush
            val card = LinearLayout(service).apply {
                orientation = LinearLayout.VERTICAL
                outlineProvider = object : ViewOutlineProvider() {
                    override fun getOutline(view: View, outline: Outline) {
                        outline.setRoundRect(0, 0, view.width, view.height, cardRadiusPx)
                    }
                }
                clipToOutline = true
            }

            // Swipe up to dismiss quickly
            var touchDownY = 0f
            card.setOnTouchListener { _, ev ->
                when (ev.actionMasked) {
                    MotionEvent.ACTION_DOWN -> {
                        touchDownY = ev.rawY
                        false
                    }
                    MotionEvent.ACTION_MOVE -> {
                        if (touchDownY - ev.rawY > dp(18)) {
                            animateOutAndDismiss(dialog, card)
                            true
                        } else false
                    }
                    else -> false
                }
            }

            val body = LinearLayout(service).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(dp(16), dp(12), dp(16), dp(12))
            }

            // ===== Bottom edge countdown bar (soft pale sky-blue tech gradient) =====
            val progressTrack = FrameLayout(service).apply {
                setBackgroundColor(Color.parseColor("#100F172A"))
            }
            val progressFill = View(service).apply {
                background = GradientDrawable(
                    GradientDrawable.Orientation.LEFT_RIGHT,
                    intArrayOf(
                        Color.parseColor("#BAE6FD"),
                        Color.parseColor("#7DD3FC"),
                        Color.parseColor("#93C5FD"),
                        Color.parseColor("#A5F3FC")
                    )
                )
                pivotX = 0f
            }
            progressTrack.addView(
                progressFill,
                FrameLayout.LayoutParams(
                    FrameLayout.LayoutParams.MATCH_PARENT,
                    FrameLayout.LayoutParams.MATCH_PARENT
                )
            )

            // ===== Row 0 (Inside top-left): Capsule pill for active tab [ (支出)  收入 ] =====
            val toggleRow = LinearLayout(service).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.START or Gravity.CENTER_VERTICAL
                clipChildren = false
                clipToPadding = false
            }

            val expenseTab = TextView(service).apply {
                text = "支出"
                gravity = Gravity.CENTER
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
                setPadding(dp(14), dp(5), dp(14), dp(5))
            }
            val incomeTab = TextView(service).apply {
                text = "收入"
                gravity = Gravity.CENTER
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
                setPadding(dp(14), dp(5), dp(14), dp(5))
            }

            toggleRow.addView(expenseTab)
            toggleRow.addView(
                incomeTab,
                LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply { marginStart = dp(6) }
            )

            // ===== Row 1: [Solar Duotone Icon on Subtle Gradient Circle] [Merchant] [Amount] =====
            val row1 = LinearLayout(service).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
            }

            val iconContainer = FrameLayout(service)
            val iconView = ImageView(service).apply {
                scaleType = ImageView.ScaleType.FIT_CENTER
            }
            iconContainer.addView(
                iconView,
                FrameLayout.LayoutParams(dp(21.5f), dp(21.5f), Gravity.CENTER)
            )
            row1.addView(iconContainer, LinearLayout.LayoutParams(dp(38), dp(38)))

            val titleView = TextView(service).apply {
                text = activeBill.category.ifBlank { "记账提醒" }
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 15.5f)
                typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
                setTextColor(Color.parseColor("#111827"))
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
                setPadding(dp(12), 0, dp(10), 0)
            }
            row1.addView(
                titleView,
                LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            )

            val amountView = TextView(service).apply {
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 17.5f)
                typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
                fontFeatureSettings = "tnum"
                maxLines = 1
            }
            row1.addView(
                amountView,
                LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                )
            )

            // Tap row 1 to open full edit sheet inside SnapLedger
            row1.setOnClickListener {
                animateOutAndDismiss(dialog, card)
                runCatching {
                    val editIntent = Intent(service, MainActivity::class.java).apply {
                        action = Intent.ACTION_VIEW
                        data = Uri.parse("snapledger://edit/${activeBill.id}")
                        addFlags(
                            Intent.FLAG_ACTIVITY_NEW_TASK or
                                Intent.FLAG_ACTIVITY_SINGLE_TOP or
                                Intent.FLAG_ACTIVITY_CLEAR_TOP
                        )
                    }
                    service.startActivity(editIntent)
                }
            }

            // ===== Row 2: [Category · PayMethod] [撤销] =====
            val row2 = LinearLayout(service).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
            }

            val subtitleView = TextView(service).apply {
                text = buildSubtitle(activeBill.payMethod, activeBill.merchant)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
                setTextColor(Color.parseColor("#4B5563"))
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
            }
            row2.addView(
                subtitleView,
                LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                    marginEnd = dp(8)
                }
            )

            val undoBtn = TextView(service).apply {
                text = "撤销"
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
                typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
                setTextColor(Color.parseColor("#111827"))
                setPadding(dp(12), dp(5), dp(12), dp(5))
                background = roundedBg(
                    fillColor = Color.parseColor("#100F172A"),
                    radiusPx = dp(999).toFloat()
                )
                setOnClickListener {
                    val idToDelete = activeBill.id
                    if (idToDelete > 0L) {
                        SnapLedgerApp.appScope.launch {
                            SnapLedgerApp.db.deleteBill(idToDelete)
                        }
                    }
                    animateOutAndDismiss(dialog, card)
                }
            }
            row2.addView(undoBtn)

            fun styleToggleTab(tab: TextView, selected: Boolean) {
                if (selected) {
                    tab.typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
                    tab.setTextColor(Color.parseColor("#111827"))
                    tab.background = GradientDrawable(
                        GradientDrawable.Orientation.TL_BR,
                        intArrayOf(
                            Color.parseColor("#FFFFFFFF"),
                            Color.parseColor("#F5F8FF")
                        )
                    ).apply {
                        cornerRadius = dp(999).toFloat()
                        setStroke(dp(0.8f), Color.parseColor("#1A0F172A"))
                    }
                    tab.elevation = dp(3).toFloat()
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                        tab.outlineAmbientShadowColor = Color.parseColor("#180F172A")
                        tab.outlineSpotShadowColor = Color.parseColor("#242563EB")
                    }
                } else {
                    tab.typeface = Typeface.create("sans-serif", Typeface.NORMAL)
                    tab.setTextColor(Color.parseColor("#6B7280"))
                    tab.background = null
                    tab.elevation = 0f
                }
            }

            fun renderBillState() {
                val isExpense = activeBill.type == BillType.EXPENSE
                styleToggleTab(expenseTab, isExpense)
                styleToggleTab(incomeTab, !isExpense)

                titleView.text = activeBill.category.ifBlank { "记账提醒" }

                val sign = if (isExpense) "-" else "+"
                val amountColor = if (isExpense) {
                    Color.parseColor("#111827")
                } else {
                    Color.parseColor("#059669")
                }
                amountView.text = "${sign}¥${formatCent(activeBill.amountCent)}"
                amountView.setTextColor(amountColor)

                // Clean borderless squircle without white stroke or elevation halo on frosted glass
                val style = categoryVisualStyle(activeBill.category)
                val squircleRadius = dp(13).toFloat()
                iconContainer.background = GradientDrawable(
                    GradientDrawable.Orientation.TL_BR,
                    intArrayOf(
                        style.bgTopLeft.toArgb(),
                        style.bgBottomRight.toArgb()
                    )
                ).apply {
                    shape = GradientDrawable.RECTANGLE
                    cornerRadius = squircleRadius
                }
                iconContainer.outlineProvider = object : ViewOutlineProvider() {
                    override fun getOutline(view: View, outline: Outline) {
                        outline.setRoundRect(0, 0, view.width, view.height, squircleRadius)
                    }
                }
                iconContainer.clipToOutline = true
                iconContainer.elevation = 0f
                val vector = categoryIcon(activeBill.category, activeBill.merchant)
                iconView.setImageDrawable(
                    ComposeVectorDrawable(
                        vector = vector,
                        primaryArgb = style.primary.toArgb(),
                        secondaryArgb = style.secondary.toArgb()
                    )
                )

                subtitleView.text = buildSubtitle(activeBill.payMethod, activeBill.merchant)
            }

            fun switchType(targetType: BillType) {
                val currentlyExpense = activeBill.type == BillType.EXPENSE
                val targetIsExpense = targetType == BillType.EXPENSE
                if (currentlyExpense == targetIsExpense) return

                val settings = SnapLedgerApp.settings.current()
                val validCats = settings.categoriesForType(targetType)
                val nextCategory = when {
                    targetType == originalType -> originalCategory
                    activeBill.category in validCats -> activeBill.category
                    targetType == BillType.INCOME -> validCats.firstOrNull { it == "其它收入" } ?: validCats.firstOrNull() ?: "其它收入"
                    else -> validCats.firstOrNull {
                        it == "饮料" && (activeBill.merchant.contains("咖啡") ||
                            activeBill.merchant.contains("luckin", ignoreCase = true) ||
                            activeBill.merchant.contains("茶") ||
                            activeBill.merchant.contains("奶"))
                    }
                        ?: validCats.firstOrNull { it == "餐饮" }
                        ?: validCats.firstOrNull()
                        ?: "餐饮"
                }

                val updated = activeBill.copy(type = targetType, category = nextCategory)
                activeBill = updated
                if (updated.id > 0L) {
                    SnapLedgerApp.appScope.launch {
                        SnapLedgerApp.db.updateBill(updated)
                    }
                }
                renderBillState()
                scheduleDismiss(dialog, card, progressFill, 3_600L)
            }

            expenseTab.setOnClickListener { switchType(BillType.EXPENSE) }
            incomeTab.setOnClickListener { switchType(BillType.INCOME) }

            renderBillState()

            body.addView(
                toggleRow,
                LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply { bottomMargin = dp(10) }
            )
            body.addView(row1)
            body.addView(
                row2,
                LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply { topMargin = dp(10) }
            )

            card.addView(body)
            card.addView(
                progressTrack,
                LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    dp(3f)
                )
            )

            dialog.setContentView(card)

            val screenWidth = service.resources.displayMetrics.widthPixels
            val cardWidth = (screenWidth - dp(28)).coerceAtLeast(dp(260))

            dialog.window?.let { w ->
                w.decorView.setPadding(0, 0, 0, 0)
                w.setBackgroundDrawable(frostedWindowBg)
                w.clearFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND)
                w.addFlags(
                    WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                        WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
                        WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN
                )
                w.setElevation(dp(14).toFloat())
                w.setWindowAnimations(0)
                if (canCrossWindowBlur) {
                    w.setBackgroundBlurRadius(dp(36))
                }
                val lp = w.attributes
                lp.type = WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY
                lp.width = cardWidth
                lp.height = WindowManager.LayoutParams.WRAP_CONTENT
                lp.gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL
                lp.y = getStatusBarHeight(service) + dp(8)
                lp.format = PixelFormat.TRANSLUCENT
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                    lp.layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
                } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                    lp.layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
                }
                w.attributes = lp
            }

            card.alpha = 0.25f
            card.translationY = -dp(12).toFloat()
            val estimatedTopRatio = (dialog.window?.attributes?.y ?: (getStatusBarHeight(service) + dp(8)))
                .toFloat() / service.resources.displayMetrics.heightPixels.coerceAtLeast(1)
            val estimatedBottomRatio = (
                (dialog.window?.attributes?.y ?: (getStatusBarHeight(service) + dp(8))) + dp(148)
                ).toFloat() / service.resources.displayMetrics.heightPixels.coerceAtLeast(1)
            val shownAtMs = System.currentTimeMillis()
            recordBannerShown(
                topRatio = estimatedTopRatio.coerceIn(0f, 0.16f),
                bottomRatio = estimatedBottomRatio.coerceIn(0.08f, 0.36f),
                shownAtMs = shownAtMs
            )
            dialog.show()
            currentDialog = dialog
            currentCard = card
            activeBannerBillId = bill.id
            activeBannerUpdater = { updated ->
                activeBill = updated
                renderBillState()
            }
            card.post {
                if (currentDialog !== dialog || card.height <= 0) return@post
                val screenH = service.resources.displayMetrics.heightPixels.coerceAtLeast(1)
                val loc = IntArray(2)
                card.getLocationOnScreen(loc)
                val exactTop = (loc[1] / screenH.toFloat()).coerceIn(0f, 0.20f)
                val exactBottom = ((loc[1] + card.height) / screenH.toFloat()).coerceIn(exactTop + 0.05f, 0.36f)
                updateBannerBounds(shownAtMs, exactTop, exactBottom)
            }

            card.animate()
                .alpha(1f)
                .translationY(0f)
                .setDuration(180L)
                .setInterpolator(DecelerateInterpolator(1.6f))
                .start()

            scheduleDismiss(dialog, card, progressFill, 4_000L)
            true
        }.getOrDefault(false)
    }

    private fun scheduleDismiss(dialog: Dialog, card: View, progressFill: View, delayMs: Long) {
        cancelTimers()
        progressFill.scaleX = 1f
        val animator = ValueAnimator.ofFloat(1f, 0f).apply {
            duration = delayMs
            interpolator = LinearInterpolator()
            addUpdateListener { va ->
                progressFill.scaleX = va.animatedValue as Float
            }
            start()
        }
        progressAnimator = animator

        val runnable = Runnable {
            if (currentDialog === dialog) {
                animateOutAndDismiss(dialog, card)
            }
        }
        autoDismissRunnable = runnable
        mainHandler.postDelayed(runnable, delayMs)
    }

    private fun cancelTimers() {
        autoDismissRunnable?.let { mainHandler.removeCallbacks(it) }
        autoDismissRunnable = null
        progressAnimator?.cancel()
        progressAnimator = null
    }

    private fun animateOutAndDismiss(dialog: Dialog, card: View) {
        cancelTimers()
        if (card.isAttachedToWindow) {
            card.animate()
                .alpha(0f)
                .translationY(-dp(18).toFloat())
                .setDuration(170L)
                .withEndAction {
                    if (currentDialog === dialog) {
                        removeCurrentDialog()
                    } else {
                        runCatching { dialog.dismiss() }
                    }
                }
                .start()
        } else if (currentDialog === dialog) {
            removeCurrentDialog()
        }
    }

    private fun removeCurrentDialog() {
        val dlg = currentDialog ?: return
        currentDialog = null
        currentCard = null
        activeBannerBillId = 0L
        activeBannerUpdater = null
        recordBannerDismissed()
        runCatching { dlg.dismiss() }
    }

    private fun buildSubtitle(payMethod: String, merchant: String): String =
        formatBannerSubtitle(payMethod, merchant)

    private fun dp(value: Int): Int =
        (value * service.resources.displayMetrics.density).roundToInt()

    private fun dp(value: Float): Int =
        (value * service.resources.displayMetrics.density).roundToInt()

    private fun getStatusBarHeight(context: Context): Int {
        val resId = context.resources.getIdentifier("status_bar_height", "dimen", "android")
        return if (resId > 0) context.resources.getDimensionPixelSize(resId) else dp(28)
    }

    private fun roundedBg(
        fillColor: Int,
        radiusPx: Float,
        strokeWidthPx: Int = 0,
        strokeColor: Int = Color.TRANSPARENT
    ): GradientDrawable = GradientDrawable().apply {
        shape = GradientDrawable.RECTANGLE
        cornerRadius = radiusPx
        setColor(fillColor)
        if (strokeWidthPx > 0) {
            setStroke(strokeWidthPx, strokeColor)
        }
    }

    /**
     * Renders a Compose ImageVector directly onto an Android Canvas, mapping
     * Solar Bold Duotone primary & secondary layers to distinct high-contrast colors
     * and preserving EvenOdd fill rules.
     */
    private class ComposeVectorDrawable(
        private val vector: ImageVector,
        private val primaryArgb: Int,
        private val secondaryArgb: Int
    ) : Drawable() {
        private data class DrawLayer(val path: Path, val isSecondary: Boolean)

        private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.FILL
        }
        private var overallAlpha: Int = 255

        private val layers: List<DrawLayer> = buildList {
            collectPaths(vector.root, this)
        }

        private fun collectPaths(group: VectorGroup, out: MutableList<DrawLayer>) {
            for (i in 0 until group.size) {
                when (val node = group[i]) {
                    is VectorPath -> {
                        val composePath = node.pathData.toPath()
                        val androidPath = Path(composePath.asAndroidPath()).apply {
                            fillType = if (node.pathFillType == PathFillType.EvenOdd) {
                                Path.FillType.EVEN_ODD
                            } else {
                                Path.FillType.WINDING
                            }
                        }
                        out.add(DrawLayer(androidPath, isSecondary = node.fillAlpha < 0.9f))
                    }
                    is VectorGroup -> collectPaths(node, out)
                }
            }
        }

        override fun draw(canvas: Canvas) {
            val b = bounds
            val vw = vector.viewportWidth.takeIf { it > 0f } ?: 24f
            val vh = vector.viewportHeight.takeIf { it > 0f } ?: 24f
            val scale = minOf(b.width() / vw, b.height() / vh)
            if (scale <= 0f) return
            val dx = b.left + (b.width() - vw * scale) / 2f
            val dy = b.top + (b.height() - vh * scale) / 2f

            canvas.save()
            canvas.translate(dx, dy)
            canvas.scale(scale, scale)
            for (layer in layers) {
                val baseColor = if (layer.isSecondary) secondaryArgb else primaryArgb
                val layerFactor = if (layer.isSecondary) 0.80f else 1.0f
                val a = (Color.alpha(baseColor) * layerFactor * (overallAlpha / 255f)).roundToInt().coerceIn(0, 255)
                fillPaint.color = (baseColor and 0x00FFFFFF) or (a shl 24)
                canvas.drawPath(layer.path, fillPaint)
            }
            canvas.restore()
        }

        override fun setAlpha(alpha: Int) {
            overallAlpha = alpha.coerceIn(0, 255)
        }

        override fun setColorFilter(colorFilter: ColorFilter?) {
            fillPaint.colorFilter = colorFilter
        }

        @Deprecated("Deprecated in Java")
        override fun getOpacity(): Int = PixelFormat.TRANSLUCENT
    }

    companion object {
        private const val RECENT_DISMISS_GRACE_MS = 3_500L
        private const val VISIBLE_MAX_AGE_MS = 12_000L

        private data class BannerOverlayState(
            val zone: BannerOverlayZone,
            val shownAtMs: Long,
            val dismissedAtMs: Long,
            val isVisible: Boolean
        )

        @Volatile
        private var lastOverlayState: BannerOverlayState? = null

        private fun recordBannerShown(topRatio: Float, bottomRatio: Float, shownAtMs: Long) {
            lastOverlayState = BannerOverlayState(
                zone = BannerOverlayZone(topRatio, bottomRatio),
                shownAtMs = shownAtMs,
                dismissedAtMs = 0L,
                isVisible = true
            )
        }

        private fun updateBannerBounds(shownAtMs: Long, topRatio: Float, bottomRatio: Float) {
            val current = lastOverlayState ?: return
            if (current.shownAtMs == shownAtMs && current.isVisible) {
                lastOverlayState = current.copy(zone = BannerOverlayZone(topRatio, bottomRatio))
            }
        }

        private fun recordBannerDismissed() {
            val current = lastOverlayState ?: return
            if (current.isVisible) {
                lastOverlayState = current.copy(
                    dismissedAtMs = System.currentTimeMillis(),
                    isVisible = false
                )
            }
        }

        /**
         * Returns the screen Y-ratio band of the currently visible or recently dismissed
         * SnapLedger floating banner (including a 1.5s lead buffer for second-precision MediaStore timestamps).
         */
        fun activeOverlayZone(atMs: Long = System.currentTimeMillis()): BannerOverlayZone? {
            val state = lastOverlayState ?: return null
            if (atMs < state.shownAtMs - 1_500L) return null
            return if (state.isVisible) {
                if (atMs - state.shownAtMs <= VISIBLE_MAX_AGE_MS) state.zone else null
            } else {
                if (atMs <= state.dismissedAtMs + RECENT_DISMISS_GRACE_MS) state.zone else null
            }
        }

        internal fun formatBannerSubtitle(payMethod: String, merchant: String): String {
            val cleanPay = payMethod.trim()
            val cleanMerchant = LocalRegexParser.stripLeadingPlatformPrefix(merchant).trim()
            val concretePayee = cleanMerchant.takeIf {
                it.isNotEmpty() && !LocalRegexParser.isGenericPaymentTitle(it, cleanPay)
            }
            return listOfNotNull(
                cleanPay.takeIf { it.isNotEmpty() },
                concretePayee
            ).joinToString(" · ")
        }

        fun categoryColorArgb(category: String): Int =
            categoryAccentColor(category).toArgb()

        fun withAlpha(argb: Int, alpha: Float): Int {
            val a = (alpha.coerceIn(0f, 1f) * 255f).roundToInt()
            return (argb and 0x00FFFFFF) or (a shl 24)
        }
    }
}

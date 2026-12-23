package com.example.snapledger.notification

import android.accessibilityservice.AccessibilityService
import android.animation.ValueAnimator
import android.content.Context
import android.content.Intent
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorFilter
import android.graphics.Outline
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.RectF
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
import android.view.WindowManager
import android.view.animation.DecelerateInterpolator
import android.view.animation.LinearInterpolator
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import com.example.snapledger.MainActivity
import com.example.snapledger.SnapLedgerApp
import com.example.snapledger.data.Bill
import com.example.snapledger.data.BillType
import com.example.snapledger.data.DEFAULT_CATEGORIES
import com.example.snapledger.data.INCOME_CATEGORIES
import com.example.snapledger.data.formatCent
import kotlin.math.roundToInt

/**
 * Refined matte charcoal-slate floating toast rendered via AccessibilityService's
 * TYPE_ACCESSIBILITY_OVERLAY — modeled directly after SnapLedger's Charcoal Mist Minimal
 * design system (high contrast over white payment screens, zero extra permissions,
 * inline 1-tap category picker, and subtle countdown hairline).
 */
class BillFloatingBanner(private val service: AccessibilityService) {

    private val mainHandler = Handler(Looper.getMainLooper())
    private var currentContainer: View? = null
    private var autoDismissRunnable: Runnable? = null
    private var progressAnimator: ValueAnimator? = null

    fun show(bill: Bill, merged: Boolean): Boolean {
        if (Looper.myLooper() != Looper.getMainLooper()) {
            mainHandler.post { showOnMainThread(bill, merged) }
            return true
        }
        return showOnMainThread(bill, merged)
    }

    fun dismissImmediate() {
        mainHandler.post {
            cancelTimers()
            removeCurrentView()
        }
    }

    private fun showOnMainThread(bill: Bill, merged: Boolean): Boolean {
        return runCatching {
            val wm = service.getSystemService(WindowManager::class.java) ?: return false
            cancelTimers()
            removeCurrentView()

            var activeBill = bill
            val cardRadiusPx = dp(20).toFloat()

            val outerHost = FrameLayout(service).apply {
                val hPad = dp(14)
                val topPad = getStatusBarHeight(service) + dp(8)
                setPadding(hPad, topPad, hPad, dp(14))
                clipToPadding = false
                clipChildren = false
            }

            // Card container clipped to rounded rectangle so the bottom countdown hairline sits flush
            val card = LinearLayout(service).apply {
                orientation = LinearLayout.VERTICAL
                background = GradientDrawable(
                    GradientDrawable.Orientation.TL_BR,
                    intArrayOf(
                        Color.parseColor("#323744"),
                        Color.parseColor("#252933")
                    )
                ).apply {
                    cornerRadius = cardRadiusPx
                    setStroke(dp(1), Color.parseColor("#1FFFFFFF"))
                }
                elevation = dp(18).toFloat()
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
                            animateOutAndRemove(outerHost)
                            true
                        } else false
                    }
                    else -> false
                }
            }

            val body = LinearLayout(service).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(dp(16), dp(14), dp(16), dp(12))
            }

            // ===== Row 1: [Icon Badge] [Merchant Title] [Tabular Amount] =====
            val row1 = LinearLayout(service).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
            }

            val iconContainer = FrameLayout(service).apply {
                background = roundedBg(
                    fillColor = Color.parseColor("#1AFFFFFF"),
                    radiusPx = dp(19).toFloat()
                )
            }
            val iconView = ImageView(service).apply {
                setImageDrawable(CategoryGlyphDrawable(activeBill.category, Color.WHITE))
                scaleType = ImageView.ScaleType.CENTER_INSIDE
            }
            iconContainer.addView(
                iconView,
                FrameLayout.LayoutParams(dp(20), dp(20), Gravity.CENTER)
            )
            row1.addView(iconContainer, LinearLayout.LayoutParams(dp(38), dp(38)))

            val titleView = TextView(service).apply {
                text = activeBill.merchant.ifBlank { "自动记账" }
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 15.5f)
                typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
                setTextColor(Color.WHITE)
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
                setPadding(dp(12), 0, dp(10), 0)
            }
            row1.addView(
                titleView,
                LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            )

            val sign = if (activeBill.type == BillType.EXPENSE) "-" else "+"
            val amountColor = when (activeBill.type) {
                BillType.EXPENSE -> Color.WHITE
                BillType.INCOME -> Color.parseColor("#34D399")
                BillType.REFUND -> Color.parseColor("#60A5FA")
            }
            val amountView = TextView(service).apply {
                text = "${sign}¥${formatCent(activeBill.amountCent)}"
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 17f)
                typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
                fontFeatureSettings = "tnum"
                setTextColor(amountColor)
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
                animateOutAndRemove(outerHost)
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

            // ===== Row 2: [Green Dot] [Status · Category · PayMethod] [改分类] [撤销] =====
            val row2 = LinearLayout(service).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
            }

            val statusDot = View(service).apply {
                background = roundedBg(
                    fillColor = if (activeBill.isDraft) Color.parseColor("#F59E0B") else Color.parseColor("#10B981"),
                    radiusPx = dp(4).toFloat()
                )
            }
            row2.addView(
                statusDot,
                LinearLayout.LayoutParams(dp(6), dp(6)).apply { marginEnd = dp(7) }
            )

            val prefixLabel = when {
                activeBill.isDraft -> "草稿待精修"
                merged -> "已合并记账"
                else -> "已自动记账"
            }
            val subtitleView = TextView(service).apply {
                text = buildSubtitle(prefixLabel, activeBill.category, activeBill.payMethod)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
                setTextColor(Color.parseColor("#A8FFFFFF"))
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
            }
            row2.addView(
                subtitleView,
                LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                    marginEnd = dp(8)
                }
            )

            // Bottom edge countdown hairline
            val progressTrack = FrameLayout(service).apply {
                setBackgroundColor(Color.parseColor("#14FFFFFF"))
            }
            val progressFill = View(service).apply {
                setBackgroundColor(
                    if (activeBill.isDraft) Color.parseColor("#F59E0B") else Color.parseColor("#10B981")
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

            // Expandable 2-row category picker (hidden until "改分类" is tapped)
            val categorySection = LinearLayout(service).apply {
                orientation = LinearLayout.VERTICAL
                visibility = View.GONE
            }
            val divider = View(service).apply {
                setBackgroundColor(Color.parseColor("#1AFFFFFF"))
            }
            categorySection.addView(
                divider,
                LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    dp(1)
                ).apply {
                    topMargin = dp(12)
                    bottomMargin = dp(11)
                }
            )
            val categoryGrid = LinearLayout(service).apply {
                orientation = LinearLayout.VERTICAL
            }
            categorySection.addView(categoryGrid)

            lateinit var switchCatBtn: TextView

            fun styleSwitchCatButton(expanded: Boolean) {
                if (expanded) {
                    switchCatBtn.setTextColor(Color.parseColor("#93C5FD"))
                    switchCatBtn.background = roundedBg(
                        fillColor = Color.parseColor("#383B82F6"),
                        radiusPx = dp(14).toFloat(),
                        strokeWidthPx = dp(1),
                        strokeColor = Color.parseColor("#5560A5FA")
                    )
                } else {
                    switchCatBtn.setTextColor(Color.parseColor("#E6FFFFFF"))
                    switchCatBtn.background = roundedBg(
                        fillColor = Color.parseColor("#1AFFFFFF"),
                        radiusPx = dp(14).toFloat()
                    )
                }
            }

            fun rebuildCategoryChips() {
                categoryGrid.removeAllViews()
                val baseCats = SnapLedgerApp.settings.current().categoriesForType(activeBill.type)
                val cats = if (activeBill.category.isNotBlank() && activeBill.category !in baseCats) {
                    baseCats + activeBill.category
                } else baseCats
                val cols = 5
                for (rowCats in cats.chunked(cols)) {
                    val chipRow = LinearLayout(service).apply {
                        orientation = LinearLayout.HORIZONTAL
                    }
                    rowCats.forEachIndexed { idx, cat ->
                        val isSelected = cat == activeBill.category
                        val chip = TextView(service).apply {
                            text = cat
                            gravity = Gravity.CENTER
                            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
                            typeface = if (isSelected) Typeface.DEFAULT_BOLD else Typeface.DEFAULT
                            setTextColor(
                                if (isSelected) Color.parseColor("#34D399") else Color.parseColor("#D8FFFFFF")
                            )
                            setPadding(dp(4), dp(7), dp(4), dp(7))
                            background = if (isSelected) {
                                roundedBg(
                                    fillColor = Color.parseColor("#3310B981"),
                                    radiusPx = dp(15).toFloat(),
                                    strokeWidthPx = dp(1),
                                    strokeColor = Color.parseColor("#B310B981")
                                )
                            } else {
                                roundedBg(
                                    fillColor = Color.parseColor("#14FFFFFF"),
                                    radiusPx = dp(15).toFloat()
                                )
                            }
                            setOnClickListener {
                                val updated = activeBill.copy(category = cat)
                                activeBill = updated
                                SnapLedgerApp.db.updateBill(updated)
                                if (updated.merchant.isNotBlank() && updated.merchant != updated.payMethod) {
                                    SnapLedgerApp.db.saveMerchantRule(updated.merchant, cat)
                                }
                                iconView.setImageDrawable(CategoryGlyphDrawable(cat, Color.WHITE))
                                statusDot.background = roundedBg(Color.parseColor("#10B981"), dp(4).toFloat())
                                subtitleView.text = "已改为「$cat」· 下次同商户自动归类"
                                subtitleView.setTextColor(Color.parseColor("#34D399"))
                                categorySection.visibility = View.GONE
                                styleSwitchCatButton(false)
                                progressTrack.visibility = View.VISIBLE
                                scheduleDismiss(outerHost, progressFill, 1_100L)
                            }
                        }
                        chipRow.addView(
                            chip,
                            LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                                if (idx > 0) marginStart = dp(6)
                            }
                        )
                    }
                    repeat((cols - rowCats.size).coerceAtLeast(0)) {
                        chipRow.addView(
                            View(service),
                            LinearLayout.LayoutParams(0, 1, 1f).apply { marginStart = dp(6) }
                        )
                    }
                    categoryGrid.addView(
                        chipRow,
                        LinearLayout.LayoutParams(
                            LinearLayout.LayoutParams.MATCH_PARENT,
                            LinearLayout.LayoutParams.WRAP_CONTENT
                        ).apply { if (categoryGrid.childCount > 0) topMargin = dp(7) }
                    )
                }
            }

            switchCatBtn = TextView(service).apply {
                text = "改分类"
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
                typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
                setPadding(dp(12), dp(5), dp(12), dp(5))
                setOnClickListener {
                    if (categorySection.visibility == View.VISIBLE) {
                        categorySection.visibility = View.GONE
                        styleSwitchCatButton(false)
                        progressTrack.visibility = View.VISIBLE
                        scheduleDismiss(outerHost, progressFill, 3_000L)
                    } else {
                        cancelTimers()
                        progressTrack.visibility = View.GONE
                        rebuildCategoryChips()
                        categorySection.visibility = View.VISIBLE
                        styleSwitchCatButton(true)
                    }
                }
            }
            styleSwitchCatButton(false)

            val undoBtn = TextView(service).apply {
                text = "撤销"
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
                typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
                setTextColor(Color.parseColor("#8CFFFFFF"))
                setPadding(dp(8), dp(5), dp(2), dp(5))
                setOnClickListener {
                    if (activeBill.id > 0L) {
                        SnapLedgerApp.db.deleteBill(activeBill.id)
                    }
                    animateOutAndRemove(outerHost)
                }
            }

            row2.addView(switchCatBtn)
            row2.addView(
                undoBtn,
                LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply { marginStart = dp(4) }
            )

            body.addView(row1)
            body.addView(
                row2,
                LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply { topMargin = dp(10) }
            )
            body.addView(categorySection)

            card.addView(body)
            card.addView(
                progressTrack,
                LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    dp(2.5f)
                )
            )

            outerHost.addView(
                card,
                FrameLayout.LayoutParams(
                    FrameLayout.LayoutParams.MATCH_PARENT,
                    FrameLayout.LayoutParams.WRAP_CONTENT
                )
            )

            val lp = WindowManager.LayoutParams(
                WindowManager.LayoutParams.MATCH_PARENT,
                WindowManager.LayoutParams.WRAP_CONTENT,
                WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                    WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
                    WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
                PixelFormat.TRANSLUCENT
            ).apply {
                gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                    layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
                } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                    layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
                }
            }

            card.alpha = 0f
            card.translationY = -dp(26).toFloat()
            card.scaleX = 0.96f
            card.scaleY = 0.96f
            wm.addView(outerHost, lp)
            currentContainer = outerHost

            card.animate()
                .alpha(1f)
                .translationY(0f)
                .scaleX(1f)
                .scaleY(1f)
                .setDuration(240L)
                .setInterpolator(DecelerateInterpolator(1.6f))
                .start()

            scheduleDismiss(outerHost, progressFill, 3_600L)
            true
        }.getOrDefault(false)
    }

    private fun scheduleDismiss(target: View, progressFill: View, delayMs: Long) {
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
            if (currentContainer === target) {
                animateOutAndRemove(target)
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

    private fun animateOutAndRemove(target: View) {
        cancelTimers()
        val inner = (target as? FrameLayout)?.getChildAt(0)
        if (inner != null && target.isAttachedToWindow) {
            inner.animate()
                .alpha(0f)
                .translationY(-dp(24).toFloat())
                .scaleX(0.97f)
                .scaleY(0.97f)
                .setDuration(180L)
                .withEndAction {
                    if (currentContainer === target) {
                        removeCurrentView()
                    } else {
                        runCatching {
                            service.getSystemService(WindowManager::class.java)?.removeViewImmediate(target)
                        }
                    }
                }
                .start()
        } else if (currentContainer === target) {
            removeCurrentView()
        }
    }

    private fun removeCurrentView() {
        val view = currentContainer ?: return
        currentContainer = null
        runCatching {
            service.getSystemService(WindowManager::class.java)?.removeViewImmediate(view)
        }
    }

    private fun buildSubtitle(prefix: String, category: String, payMethod: String): String =
        listOfNotNull(
            prefix,
            category.takeIf { it.isNotBlank() },
            payMethod.takeIf { it.isNotBlank() }
        ).joinToString(" · ")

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
     * Crisp 24x24 vector-style glyphs rendered directly via Canvas so the floating overlay
     * stays lightweight with zero extra bitmap or Compose overhead.
     */
    private class CategoryGlyphDrawable(
        private val category: String,
        color: Int
    ) : Drawable() {
        private val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            this.color = color
            style = Paint.Style.STROKE
            strokeWidth = 1.9f
            strokeCap = Paint.Cap.ROUND
            strokeJoin = Paint.Join.ROUND
        }
        private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            this.color = color
            style = Paint.Style.FILL
        }

        override fun draw(canvas: Canvas) {
            val b = bounds
            val size = minOf(b.width(), b.height()).toFloat()
            if (size <= 0f) return
            val scale = size / 24f
            canvas.save()
            canvas.translate(b.left + (b.width() - size) / 2f, b.top + (b.height() - size) / 2f)
            canvas.scale(scale, scale)

            when (category) {
                "餐饮" -> drawDining(canvas)
                "交通" -> drawTransit(canvas)
                "住房" -> drawHome(canvas)
                "购物" -> drawShopping(canvas)
                "娱乐" -> drawEntertainment(canvas)
                "通讯" -> drawPhone(canvas)
                "医疗" -> drawMedical(canvas)
                "教育" -> drawEducation(canvas)
                "投资" -> drawTrend(canvas)
                "工资", "奖金", "副业", "其它收入" -> drawIncome(canvas)
                else -> drawReceipt(canvas)
            }
            canvas.restore()
        }

        private fun drawDining(c: Canvas) {
            // Fork (left)
            c.drawLine(7f, 4f, 7f, 10f, strokePaint)
            c.drawLine(9.2f, 4f, 9.2f, 10f, strokePaint)
            c.drawLine(11.4f, 4f, 11.4f, 10f, strokePaint)
            c.drawArc(RectF(7f, 8.2f, 11.4f, 12.6f), 0f, 180f, false, strokePaint)
            c.drawLine(9.2f, 12.6f, 9.2f, 20f, strokePaint)
            // Knife / Spoon (right)
            val knife = Path().apply {
                moveTo(16.6f, 20f)
                lineTo(16.6f, 4f)
                cubicTo(14.5f, 4.6f, 14.3f, 8.5f, 14.3f, 11.5f)
                lineTo(16.6f, 11.5f)
            }
            c.drawPath(knife, strokePaint)
        }

        private fun drawTransit(c: Canvas) {
            c.drawRoundRect(RectF(4.5f, 6f, 19.5f, 16.5f), 2.5f, 2.5f, strokePaint)
            c.drawLine(4.5f, 11.5f, 19.5f, 11.5f, strokePaint)
            c.drawCircle(8f, 14f, 1f, fillPaint)
            c.drawCircle(16f, 14f, 1f, fillPaint)
            c.drawLine(7f, 16.5f, 6f, 19.5f, strokePaint)
            c.drawLine(17f, 16.5f, 18f, 19.5f, strokePaint)
        }

        private fun drawHome(c: Canvas) {
            val roof = Path().apply {
                moveTo(3.5f, 11f)
                lineTo(12f, 4f)
                lineTo(20.5f, 11f)
            }
            c.drawPath(roof, strokePaint)
            c.drawRoundRect(RectF(6f, 10.5f, 18f, 20f), 1.5f, 1.5f, strokePaint)
            c.drawRect(RectF(10.2f, 14.5f, 13.8f, 20f), strokePaint)
        }

        private fun drawShopping(c: Canvas) {
            c.drawRoundRect(RectF(5f, 8f, 19f, 20f), 2f, 2f, strokePaint)
            c.drawArc(RectF(8.5f, 4.2f, 15.5f, 11.2f), 180f, 180f, false, strokePaint)
        }

        private fun drawEntertainment(c: Canvas) {
            c.drawRoundRect(RectF(3.5f, 8f, 20.5f, 17f), 4f, 4f, strokePaint)
            c.drawLine(8f, 11f, 8f, 14f, strokePaint)
            c.drawLine(6.5f, 12.5f, 9.5f, 12.5f, strokePaint)
            c.drawCircle(15.2f, 11.7f, 0.9f, fillPaint)
            c.drawCircle(17.1f, 13.5f, 0.9f, fillPaint)
        }

        private fun drawPhone(c: Canvas) {
            c.drawRoundRect(RectF(7f, 3.5f, 17f, 20.5f), 2.2f, 2.2f, strokePaint)
            c.drawLine(10.8f, 17.6f, 13.2f, 17.6f, strokePaint)
        }

        private fun drawMedical(c: Canvas) {
            c.drawRoundRect(RectF(4.5f, 4.5f, 19.5f, 19.5f), 4f, 4f, strokePaint)
            c.drawLine(12f, 8.2f, 12f, 15.8f, strokePaint)
            c.drawLine(8.2f, 12f, 15.8f, 12f, strokePaint)
        }

        private fun drawEducation(c: Canvas) {
            val cap = Path().apply {
                moveTo(2.5f, 9.5f)
                lineTo(12f, 5f)
                lineTo(21.5f, 9.5f)
                lineTo(12f, 14f)
                close()
            }
            c.drawPath(cap, strokePaint)
            val body = Path().apply {
                moveTo(6.5f, 11.8f)
                lineTo(6.5f, 16.5f)
                cubicTo(6.5f, 18.2f, 17.5f, 18.2f, 17.5f, 16.5f)
                lineTo(17.5f, 11.8f)
            }
            c.drawPath(body, strokePaint)
        }

        private fun drawTrend(c: Canvas) {
            val line = Path().apply {
                moveTo(4f, 16.5f)
                lineTo(9.5f, 11f)
                lineTo(13.5f, 14.5f)
                lineTo(20f, 7.5f)
            }
            c.drawPath(line, strokePaint)
            c.drawLine(15.5f, 7.5f, 20f, 7.5f, strokePaint)
            c.drawLine(20f, 7.5f, 20f, 12f, strokePaint)
        }

        private fun drawIncome(c: Canvas) {
            c.drawCircle(12f, 12f, 8.2f, strokePaint)
            c.drawLine(9f, 8.2f, 12f, 11.5f, strokePaint)
            c.drawLine(15f, 8.2f, 12f, 11.5f, strokePaint)
            c.drawLine(12f, 11.5f, 12f, 16.2f, strokePaint)
            c.drawLine(9.2f, 12.2f, 14.8f, 12.2f, strokePaint)
            c.drawLine(9.2f, 14.6f, 14.8f, 14.6f, strokePaint)
        }

        private fun drawReceipt(c: Canvas) {
            c.drawRoundRect(RectF(6f, 4f, 18f, 20f), 2f, 2f, strokePaint)
            c.drawLine(9f, 8.5f, 15f, 8.5f, strokePaint)
            c.drawLine(9f, 12f, 15f, 12f, strokePaint)
            c.drawLine(9f, 15.5f, 13f, 15.5f, strokePaint)
        }

        override fun setAlpha(alpha: Int) {
            strokePaint.alpha = alpha
            fillPaint.alpha = alpha
        }

        override fun setColorFilter(colorFilter: ColorFilter?) {
            strokePaint.colorFilter = colorFilter
            fillPaint.colorFilter = colorFilter
        }

        @Deprecated("Deprecated in Java")
        override fun getOpacity(): Int = PixelFormat.TRANSLUCENT
    }

    companion object {
        fun categoryColorArgb(category: String): Int = when (category) {
            "餐饮" -> Color.parseColor("#EF4444")
            "交通" -> Color.parseColor("#3B82F6")
            "住房" -> Color.parseColor("#F59E0B")
            "购物" -> Color.parseColor("#10B981")
            "娱乐" -> Color.parseColor("#8B5CF6")
            "通讯" -> Color.parseColor("#06B6D4")
            "医疗" -> Color.parseColor("#F43F5E")
            "教育" -> Color.parseColor("#6366F1")
            "投资" -> Color.parseColor("#16A34A")
            "工资", "其它收入" -> Color.parseColor("#10B981")
            "奖金" -> Color.parseColor("#F59E0B")
            "副业" -> Color.parseColor("#06B6D4")
            else -> Color.parseColor("#4F7CFF")
        }

        fun withAlpha(argb: Int, alpha: Float): Int {
            val a = (alpha.coerceIn(0f, 1f) * 255f).roundToInt()
            return (argb and 0x00FFFFFF) or (a shl 24)
        }
    }
}

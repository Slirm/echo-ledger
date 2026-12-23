package com.example.snapledger.notification

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Typeface
import android.media.RingtoneManager
import android.net.Uri
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.example.snapledger.MainActivity
import com.example.snapledger.R
import com.example.snapledger.SnapLedgerApp
import com.example.snapledger.collector.PaymentAccessibilityService
import com.example.snapledger.data.Bill
import com.example.snapledger.data.BillType
import com.example.snapledger.data.formatCent

object BillNotifier {
    const val CHANNEL_ID = "snap_ledger_bills_v2"
    const val ACTION_UNDO_BILL = "com.example.snapledger.ACTION_UNDO_BILL"
    const val EXTRA_BILL_ID = "extra_bill_id"
    const val EXTRA_NOTIF_ID = "extra_notif_id"

    fun ensureChannel(context: Context) {
        val manager = context.getSystemService(NotificationManager::class.java) ?: return
        val channel = NotificationChannel(
            CHANNEL_ID,
            "自动记账顶部提醒",
            NotificationManager.IMPORTANCE_HIGH
        ).apply {
            description = "付款识别或截图记账成功后的顶部悬浮横幅提醒"
            enableVibration(true)
            vibrationPattern = longArrayOf(0, 50)
            lockscreenVisibility = Notification.VISIBILITY_PUBLIC
        }
        manager.createNotificationChannel(channel)
    }

    fun showBillSaved(context: Context, bill: Bill, merged: Boolean) {
        val settings = SnapLedgerApp.settings.current()

        // Priority 1: Sleek interactive top floating card when AccessibilityService is active
        if (PaymentAccessibilityService.showFloatingBanner(bill, merged)) {
            if (settings.enableVibration) vibrateShort(context)
            if (settings.enableSound) playSoftSound(context)
            return
        }

        // Priority 2 Fallback: Branded system heads-up notification with custom category badge
        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            return
        }
        ensureChannel(context)

        val notifId = 1000 + (bill.id % 1_000_000L).toInt()
        val sign = if (bill.type == BillType.EXPENSE) "-" else "+"
        val prefix = when {
            bill.isDraft -> "草稿待精修"
            merged -> "已合并记账"
            else -> "已自动记账"
        }
        val title = "$prefix  ${sign}¥${formatCent(bill.amountCent)}"
        val detail = listOfNotNull(
            bill.category.takeIf { it.isNotBlank() },
            bill.merchant.takeIf { it.isNotBlank() },
            bill.payMethod.takeIf { it.isNotBlank() }
        ).joinToString(" · ")

        val undoIntent = Intent(context, BillActionReceiver::class.java).apply {
            action = ACTION_UNDO_BILL
            putExtra(EXTRA_BILL_ID, bill.id)
            putExtra(EXTRA_NOTIF_ID, notifId)
        }
        val undoPi = PendingIntent.getBroadcast(
            context,
            notifId * 2,
            undoIntent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )

        val editIntent = Intent(context, MainActivity::class.java).apply {
            action = Intent.ACTION_VIEW
            data = Uri.parse("snapledger://edit/${bill.id}")
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val editPi = PendingIntent.getActivity(
            context,
            notifId * 2 + 1,
            editIntent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )

        val defaults = (if (settings.enableVibration) NotificationCompat.DEFAULT_VIBRATE else 0) or
            (if (settings.enableSound) NotificationCompat.DEFAULT_SOUND else 0)
        val accentArgb = BillFloatingBanner.categoryColorArgb(bill.category)
        val badgeBitmap = createCategoryBadgeBitmap(context, bill.category, accentArgb)

        val notification = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_snapledger)
            .setLargeIcon(badgeBitmap)
            .setColor(accentArgb)
            .setContentTitle(title)
            .setContentText(detail)
            .setPriority(NotificationCompat.PRIORITY_MAX)
            .setCategory(NotificationCompat.CATEGORY_MESSAGE)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setDefaults(defaults)
            .setWhen(System.currentTimeMillis())
            .setShowWhen(true)
            .setAutoCancel(true)
            .setTimeoutAfter(18_000L)
            .setContentIntent(editPi)
            .addAction(0, "撤销", undoPi)
            .addAction(0, "改分类", editPi)
            .build()

        NotificationManagerCompat.from(context).notify(notifId, notification)
        if (settings.enableVibration) vibrateShort(context)
        if (settings.enableSound) playSoftSound(context)
    }

    private fun createCategoryBadgeBitmap(
        context: Context,
        category: String,
        accentArgb: Int
    ): Bitmap {
        val sizePx = (48f * context.resources.displayMetrics.density).toInt().coerceAtLeast(64)
        val bmp = Bitmap.createBitmap(sizePx, sizePx, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        val radius = sizePx / 2f

        val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = BillFloatingBanner.withAlpha(accentArgb, 0.16f)
            style = Paint.Style.FILL
        }
        canvas.drawCircle(radius, radius, radius, bgPaint)

        val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = accentArgb
            textSize = sizePx * 0.42f
            typeface = Typeface.DEFAULT_BOLD
            textAlign = Paint.Align.CENTER
        }
        val glyph = category.take(1).ifBlank { "账" }
        val fm = textPaint.fontMetrics
        val baselineY = radius - (fm.ascent + fm.descent) / 2f
        canvas.drawText(glyph, radius, baselineY, textPaint)
        return bmp
    }

    private fun playSoftSound(context: Context) {
        runCatching {
            val uri = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION)
            RingtoneManager.getRingtone(context.applicationContext, uri)?.play()
        }
    }

    private fun vibrateShort(context: Context) {
        runCatching {
            val vibrator = if (Build.VERSION.SDK_INT >= 31) {
                context.getSystemService(VibratorManager::class.java)?.defaultVibrator
            } else {
                @Suppress("DEPRECATION")
                context.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
            }
            vibrator?.vibrate(VibrationEffect.createOneShot(50L, VibrationEffect.DEFAULT_AMPLITUDE))
        }
    }
}

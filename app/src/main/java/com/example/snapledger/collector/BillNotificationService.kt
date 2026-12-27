package com.example.snapledger.collector

import android.app.Notification
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import com.example.snapledger.domain.BillPipeline
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

class BillNotificationService : NotificationListenerService() {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun onDestroy() {
        serviceScope.cancel()
        super.onDestroy()
    }

    override fun onNotificationPosted(sbn: StatusBarNotification?) {
        val pkg = sbn?.packageName ?: return
        if (pkg == packageName) return
        if (!isMonitoredPackage(pkg)) return
        val flags = sbn.notification?.flags ?: 0
        if ((flags and Notification.FLAG_GROUP_SUMMARY) != 0) return
        if ((flags and Notification.FLAG_ONGOING_EVENT) != 0) return

        val extras = sbn.notification?.extras ?: return
        val title = extras.getCharSequence(Notification.EXTRA_TITLE)?.toString().orEmpty()
        val text = extras.getCharSequence(Notification.EXTRA_TEXT)?.toString().orEmpty()
        val bigText = extras.getCharSequence(Notification.EXTRA_BIG_TEXT)?.toString().orEmpty()
        val subText = extras.getCharSequence(Notification.EXTRA_SUB_TEXT)?.toString().orEmpty()
        val summaryText = extras.getCharSequence(Notification.EXTRA_SUMMARY_TEXT)?.toString().orEmpty()
        val ticker = sbn.notification?.tickerText?.toString().orEmpty()

        @Suppress("DEPRECATION")
        val msgTexts = (extras.getParcelableArray(Notification.EXTRA_MESSAGES))
            ?.mapNotNull { (it as? android.os.Bundle)?.getCharSequence("text")?.toString() }
            .orEmpty()

        val combined = (listOf(title, bigText.ifBlank { text }, subText, summaryText, ticker) + msgTexts)
            .map { it.trim() }
            .filter { it.isNotBlank() }
            .distinct()
            .joinToString(" ")
            .trim()
        if (combined.isBlank()) return

        val occurredAt = sbn.postTime.takeIf { it > 0L } ?: System.currentTimeMillis()
        serviceScope.launch {
            BillPipeline.processNotificationText(applicationContext, combined, pkg, occurredAt)
        }
    }

    companion object {
        private val allowedPackages = setOf(
            "com.tencent.mm",                        // 微信
            "com.eg.android.AlipayGphone",           // 支付宝
            "com.android.mms",                       // 系统短信 / 小米短信
            "com.google.android.apps.messaging",
            "com.unionpay",                          // 云闪付
            "cmb.pb",                                // 招商银行
            "com.cmbchina.ccd.pluto.cmbActivity",    // 掌上生活
            "com.icbc",                              // 工商银行
            "com.chinamworld.main",                  // 建设银行
            "com.android.bankabc",                   // 农业银行
            "com.chinamworld.bocmbci",               // 中国银行
            "com.bankcomm.Bankcomm",                 // 交通银行
            "com.yitong.mbank.psbc",                 // 邮储银行
            "com.pingan.paces.ccms",                 // 平安口袋银行
            "com.spdbccc.app",                       // 浦大喜奔
            "cn.com.spdb.mobilebank.per",            // 浦发银行
            "com.ecitic.bank.mobile",                // 中信银行
            "com.cebbank.mobile.cemb",               // 光大银行
            "cn.com.cmbc.newmbank",                  // 民生银行
            "com.cib.cibmb",                         // 兴业银行
            "com.cgbchina.xpt",                      // 广发银行
            "com.hxb.mobile.client"                  // 华夏银行
        )

        fun isMonitoredPackage(pkg: String): Boolean = pkg in allowedPackages
    }
}

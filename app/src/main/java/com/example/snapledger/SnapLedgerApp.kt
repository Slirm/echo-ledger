package com.example.snapledger

import android.app.Application
import android.provider.MediaStore
import com.example.snapledger.collector.ScreenshotObserver
import com.example.snapledger.data.LedgerDb
import com.example.snapledger.data.SettingsStore
import com.example.snapledger.domain.LocalOcrEngine
import com.example.snapledger.domain.RecurringBillRunner
import com.example.snapledger.notification.BillNotifier
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

class SnapLedgerApp : Application() {
    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var screenshotObserver: ScreenshotObserver? = null

    override fun onCreate() {
        super.onCreate()
        db = LedgerDb(this)
        settings = SettingsStore(this)
        BillNotifier.ensureChannel(this)
        RecurringBillRunner.runDue(this)
        registerGlobalScreenshotObserver()
        appScope.launch { LocalOcrEngine.warmup() }
    }

    private fun registerGlobalScreenshotObserver() {
        if (screenshotObserver != null) return
        val observer = ScreenshotObserver(applicationContext, appScope)
        runCatching {
            contentResolver.registerContentObserver(
                MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
                true,
                observer
            )
            screenshotObserver = observer
        }
    }

    companion object {
        lateinit var db: LedgerDb
            private set
        lateinit var settings: SettingsStore
            private set
    }
}

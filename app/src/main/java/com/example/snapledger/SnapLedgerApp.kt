package com.example.snapledger

import android.app.Application
import android.content.Context
import android.provider.MediaStore
import com.example.snapledger.collector.ScreenshotObserver
import com.example.snapledger.data.LedgerDb
import com.example.snapledger.data.SettingsStore
import com.example.snapledger.domain.LocalOcrEngine
import com.example.snapledger.domain.RecurringBillRunner
import com.example.snapledger.notification.BillNotifier
import com.example.snapledger.worker.RecurringBillWorker
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

class SnapLedgerApp : Application() {
    private var screenshotObserver: ScreenshotObserver? = null

    override fun onCreate() {
        super.onCreate()
        db = LedgerDb(this)
        settings = SettingsStore(this)
        BillNotifier.ensureChannel(this)
        registerGlobalScreenshotObserver()
        RecurringBillWorker.schedule(this)
        appScope.launch {
            db.refreshFlows()
            RecurringBillRunner.runDue(applicationContext)
            LocalOcrEngine.warmup()
        }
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
        val appScope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

        lateinit var db: LedgerDb
            private set
        lateinit var settings: SettingsStore
            private set

        fun runDueRecurringAsync(context: Context) {
            val appCtx = context.applicationContext
            appScope.launch {
                RecurringBillRunner.runDue(appCtx)
            }
        }
    }
}

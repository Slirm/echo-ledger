package com.example.snapledger.worker

import android.content.Context
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.example.snapledger.SnapLedgerApp
import com.example.snapledger.data.OpenAiBillClient
import com.example.snapledger.domain.BillDeduplicator
import com.example.snapledger.domain.UpsertAction
import com.example.snapledger.notification.BillNotifier

class AiParseWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        val db = SnapLedgerApp.db
        val settings = SnapLedgerApp.settings.current()
        val tasks = db.getPendingTasks()
        if (tasks.isEmpty()) return Result.success()
        if (settings.apiKey.isBlank()) return Result.success()

        var needsRetry = false
        for (task in tasks) {
            if (task.retryCount >= MAX_RETRIES) {
                db.deleteTask(task.id)
                continue
            }
            val parsed = OpenAiBillClient.parseBillText(
                settings = settings,
                rawText = task.rawText,
                source = task.source,
                sourceApp = task.sourceApp,
                occurredAt = task.occurredAt,
                ruleLookup = db::getMerchantRule
            )
            parsed.fold(
                onSuccess = { bill ->
                    db.deleteTask(task.id)
                    if (bill != null) {
                        val res = BillDeduplicator.upsert(db, bill, replaceDraftId = task.draftBillId)
                        if (res.action == UpsertAction.INSERTED) {
                            BillNotifier.showBillSaved(applicationContext, res.bill, res.merged)
                        }
                    } else if (task.draftBillId != null) {
                        db.deleteBill(task.draftBillId)
                    }
                },
                onFailure = {
                    db.incrementTaskRetry(task.id)
                    needsRetry = true
                }
            )
        }
        return if (needsRetry) Result.retry() else Result.success()
    }

    companion object {
        private const val UNIQUE_WORK_NAME = "snap_ledger_ai_parse_queue"
        private const val MAX_RETRIES = 5

        fun enqueue(context: Context) {
            val request = OneTimeWorkRequestBuilder<AiParseWorker>()
                .setConstraints(
                    Constraints.Builder()
                        .setRequiredNetworkType(NetworkType.CONNECTED)
                        .build()
                )
                .build()
            WorkManager.getInstance(context.applicationContext)
                .enqueueUniqueWork(UNIQUE_WORK_NAME, ExistingWorkPolicy.APPEND_OR_REPLACE, request)
        }
    }
}

package com.example.snapledger.notification

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationManagerCompat
import com.example.snapledger.SnapLedgerApp

class BillActionReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != BillNotifier.ACTION_UNDO_BILL) return
        val billId = intent.getLongExtra(BillNotifier.EXTRA_BILL_ID, -1L)
        val notifId = intent.getIntExtra(BillNotifier.EXTRA_NOTIF_ID, -1)
        if (billId > 0L) {
            SnapLedgerApp.db.deleteBill(billId)
        }
        if (notifId > 0) {
            NotificationManagerCompat.from(context).cancel(notifId)
        }
    }
}

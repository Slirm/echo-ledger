package com.example.snapledger.collector

import android.app.Activity
import android.content.ContentResolver
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.widget.Toast
import androidx.core.content.IntentCompat
import com.example.snapledger.SnapLedgerApp
import com.example.snapledger.data.BillSource
import com.example.snapledger.domain.BillPipeline
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class ShareReceiveActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val incoming = intent
        if (incoming?.action != Intent.ACTION_SEND || incoming.type?.startsWith("image/") != true) {
            finish()
            return
        }
        val imageUri = IntentCompat.getParcelableExtra(incoming, Intent.EXTRA_STREAM, Uri::class.java)
        // Only accept content:// URIs per android-intent-security guidelines
        if (imageUri == null || imageUri.scheme != ContentResolver.SCHEME_CONTENT) {
            finish()
            return
        }

        val appContext = applicationContext
        Toast.makeText(appContext, "正在识别账单截图…", Toast.LENGTH_SHORT).show()
        SnapLedgerApp.appScope.launch {
            val resultMsg = BillPipeline.processImageUri(appContext, imageUri, BillSource.SHARE)
            // BillNotifier pops a banner when saved; show a brief Toast when skipped, duplicated, or failed
            if (!resultMsg.contains("已通过本地 OCR 记账")) {
                withContext(Dispatchers.Main) {
                    Toast.makeText(appContext, resultMsg, Toast.LENGTH_SHORT).show()
                }
            }
        }
        finish()
    }
}

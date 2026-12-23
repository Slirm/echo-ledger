package com.example.snapledger.collector

import android.app.Activity
import android.content.ContentResolver
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.widget.Toast
import androidx.core.content.IntentCompat
import com.example.snapledger.data.BillSource
import com.example.snapledger.domain.BillPipeline
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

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
        CoroutineScope(Dispatchers.IO).launch {
            BillPipeline.processImageUri(appContext, imageUri, BillSource.SHARE)
        }
        finish()
    }
}

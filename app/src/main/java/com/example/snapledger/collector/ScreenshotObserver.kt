package com.example.snapledger.collector

import android.content.ContentResolver
import android.content.ContentUris
import android.content.Context
import android.database.ContentObserver
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.MediaStore
import android.util.LruCache
import com.example.snapledger.SnapLedgerApp
import com.example.snapledger.data.BillSource
import com.example.snapledger.domain.BillPipeline
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.abs

class ScreenshotObserver(
    private val context: Context,
    private val scope: CoroutineScope
) : ContentObserver(Handler(Looper.getMainLooper())) {

    private val seenIds = LruCache<Long, Long>(64)
    private val inFlightIds = HashSet<Long>()
    private val fallbackScanActive = AtomicBoolean(false)

    private data class CandidateRow(
        val id: Long,
        val dateAddedSec: Long,
        val displayName: String,
        val path: String,
        val isPending: Boolean
    )

    override fun onChange(selfChange: Boolean, uri: Uri?) {
        super.onChange(selfChange, uri)
        if (!SnapLedgerApp.settings.current().enableScreenshotMonitor) return

        val directId = uri?.let { runCatching { ContentUris.parseId(it) }.getOrNull() }?.takeIf { it > 0L }
        if (directId != null) {
            if (!tryAcquireId(directId)) return
            scope.launch {
                try {
                    pollAndProcessById(directId)
                } finally {
                    releaseInFlight(directId)
                }
            }
        } else {
            if (!fallbackScanActive.compareAndSet(false, true)) return
            scope.launch {
                try {
                    val latest = queryLatestRow() ?: return@launch
                    if (!tryAcquireId(latest.id)) return@launch
                    try {
                        pollAndProcessById(latest.id, initialRow = latest)
                    } finally {
                        releaseInFlight(latest.id)
                    }
                } finally {
                    fallbackScanActive.set(false)
                }
            }
        }
    }

    private fun tryAcquireId(id: Long): Boolean = synchronized(seenIds) {
        val nowMs = System.currentTimeMillis()
        val prev = seenIds.get(id)
        if (prev != null && nowMs - prev < 60_000L) return false
        if (!inFlightIds.add(id)) return false
        true
    }

    private fun markSeen(id: Long) = synchronized(seenIds) {
        seenIds.put(id, System.currentTimeMillis())
    }

    private fun releaseInFlight(id: Long) = synchronized(seenIds) {
        inFlightIds.remove(id)
    }

    private suspend fun pollAndProcessById(id: Long, initialRow: CandidateRow? = null) {
        var row = initialRow ?: queryRowById(id)
        if (row == null || row.isPending) {
            PaymentAccessibilityService.triggerFromPendingMediaInsert(System.currentTimeMillis())
        }
        var attempts = 0
        // Tight 45ms polling while system screenshot service finishes flushing JPEG bytes
        while (attempts < 18) {
            if (row != null) {
                val nowSec = System.currentTimeMillis() / 1000L
                if (abs(nowSec - row.dateAddedSec) > 20L) {
                    markSeen(id)
                    return
                }
                if (row.displayName.contains(context.packageName, ignoreCase = true)) {
                    markSeen(id)
                    return
                }
                // Wait while IS_PENDING == 1 (or DISPLAY_NAME/PATH not populated yet)
                if (!row.isPending) {
                    val isScreenshot = row.path.contains("Screenshots", ignoreCase = true) ||
                        row.displayName.contains("Screenshot", ignoreCase = true) ||
                        row.displayName.contains("截屏")
                    if (!isScreenshot) {
                        markSeen(id)
                        return
                    }
                    markSeen(id)
                    if (BillPipeline.wasInstantScreenshotAlreadyHandled(row.dateAddedSec)) {
                        return
                    }
                    val targetUri = ContentUris.withAppendedId(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, id)
                    BillPipeline.processImageUri(
                        context = context,
                        uri = targetUri,
                        source = BillSource.SCREENSHOT,
                        occurredAt = row.dateAddedSec * 1000L,
                        sourceAppHint = inferAppFromDisplayName(row.displayName)
                    )
                    return
                }
            }
            attempts++
            delay(45L)
            row = queryRowById(id)
        }
    }

    private fun buildProjection(): Array<String> = buildList {
        add(MediaStore.Images.Media._ID)
        add(MediaStore.Images.Media.DATE_ADDED)
        add(MediaStore.Images.Media.DISPLAY_NAME)
        if (Build.VERSION.SDK_INT >= 29) {
            add(MediaStore.Images.Media.RELATIVE_PATH)
            add(MediaStore.Images.Media.IS_PENDING)
        } else {
            @Suppress("DEPRECATION")
            add(MediaStore.Images.Media.DATA)
        }
    }.toTypedArray()

    private fun queryRowById(id: Long): CandidateRow? {
        val itemUri = ContentUris.withAppendedId(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, id)
        val cursor = runCatching {
            context.contentResolver.query(itemUri, buildProjection(), null, null, null)
        }.getOrNull() ?: return null
        return cursor.use { c ->
            if (!c.moveToFirst()) null else readRow(c)
        }
    }

    private fun queryLatestRow(): CandidateRow? {
        val minDateSec = (System.currentTimeMillis() / 1000L) - 20L
        val projection = buildProjection()
        val cursor = runCatching {
            if (Build.VERSION.SDK_INT >= 26) {
                val args = Bundle().apply {
                    putString(ContentResolver.QUERY_ARG_SQL_SELECTION, "${MediaStore.Images.Media.DATE_ADDED} >= ?")
                    putStringArray(ContentResolver.QUERY_ARG_SQL_SELECTION_ARGS, arrayOf(minDateSec.toString()))
                    putString(ContentResolver.QUERY_ARG_SQL_SORT_ORDER, "${MediaStore.Images.Media._ID} DESC")
                    putInt(ContentResolver.QUERY_ARG_LIMIT, 1)
                }
                context.contentResolver.query(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, projection, args, null)
            } else {
                context.contentResolver.query(
                    MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
                    projection,
                    "${MediaStore.Images.Media.DATE_ADDED} >= ?",
                    arrayOf(minDateSec.toString()),
                    "${MediaStore.Images.Media._ID} DESC"
                )
            }
        }.getOrNull() ?: return null
        return cursor.use { c ->
            if (!c.moveToFirst()) null else readRow(c)
        }
    }

    private fun readRow(c: android.database.Cursor): CandidateRow {
        val id = c.getLong(c.getColumnIndexOrThrow(MediaStore.Images.Media._ID))
        val dateAddedSec = c.getLong(c.getColumnIndexOrThrow(MediaStore.Images.Media.DATE_ADDED))
        val name = c.getString(c.getColumnIndexOrThrow(MediaStore.Images.Media.DISPLAY_NAME)).orEmpty()
        val path = if (Build.VERSION.SDK_INT >= 29) {
            c.getString(c.getColumnIndexOrThrow(MediaStore.Images.Media.RELATIVE_PATH)).orEmpty()
        } else {
            @Suppress("DEPRECATION")
            c.getString(c.getColumnIndexOrThrow(MediaStore.Images.Media.DATA)).orEmpty()
        }
        val pending = if (Build.VERSION.SDK_INT >= 29) {
            c.getInt(c.getColumnIndexOrThrow(MediaStore.Images.Media.IS_PENDING)) != 0
        } else false
        return CandidateRow(
            id = id,
            dateAddedSec = dateAddedSec,
            displayName = name,
            path = path,
            isPending = pending
        )
    }

    private fun inferAppFromDisplayName(name: String): String = when {
        name.contains("com.tencent.mm", ignoreCase = true) -> "com.tencent.mm"
        name.contains("AlipayGphone", ignoreCase = true) -> "com.eg.android.AlipayGphone"
        name.contains("pinduoduo", ignoreCase = true) -> "com.xunmeng.pinduoduo"
        name.contains("aweme", ignoreCase = true) || name.contains("lifeservices", ignoreCase = true) -> "com.ss.android.ugc.aweme"
        name.contains("meituan", ignoreCase = true) -> "com.sankuai.meituan"
        name.contains("taobao", ignoreCase = true) -> "com.taobao.taobao"
        name.contains("tmall", ignoreCase = true) -> "com.tmall.wireless"
        name.contains("jingdong", ignoreCase = true) -> "com.jingdong.app.mall"
        name.contains("me.ele", ignoreCase = true) -> "me.ele"
        name.contains("unionpay", ignoreCase = true) -> "com.unionpay"
        else -> "ocr"
    }
}

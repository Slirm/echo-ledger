package com.example.snapledger.data

import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import com.example.snapledger.domain.LocalRegexParser
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

// shortcut: uses platform SQLiteOpenHelper directly instead of Room/KSP to avoid AGP 9.5 + Kotlin 2.2 plugin friction; migrate to Room only if schema migrations grow complex
class LedgerDb(context: Context) : SQLiteOpenHelper(context.applicationContext, "snap_ledger.db", null, 4) {

    private val lock = Any()
    private val _bills = MutableStateFlow<List<Bill>>(emptyList())
    val billsFlow: StateFlow<List<Bill>> = _bills.asStateFlow()

    private val _pendingCount = MutableStateFlow(0)
    val pendingCountFlow: StateFlow<Int> = _pendingCount.asStateFlow()

    private val _merchantRules = MutableStateFlow<List<MerchantRule>>(emptyList())
    val merchantRulesFlow: StateFlow<List<MerchantRule>> = _merchantRules.asStateFlow()

    @Volatile
    private var billsLoaded = false

    @Volatile
    private var rulesLoaded = false

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL(
            """
            CREATE TABLE bills (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                type TEXT NOT NULL,
                amount_cent INTEGER NOT NULL,
                merchant TEXT NOT NULL,
                summary TEXT NOT NULL DEFAULT '',
                category TEXT NOT NULL DEFAULT '其他',
                pay_method TEXT NOT NULL DEFAULT '',
                source TEXT NOT NULL,
                source_app TEXT NOT NULL DEFAULT '',
                occurred_at INTEGER NOT NULL,
                raw_text TEXT NOT NULL DEFAULT '',
                is_draft INTEGER NOT NULL DEFAULT 0,
                include_in_budget INTEGER NOT NULL DEFAULT 1,
                platform_tag TEXT NOT NULL DEFAULT '',
                tx_id TEXT NOT NULL DEFAULT ''
            )
            """.trimIndent()
        )
        db.execSQL("CREATE INDEX idx_bills_occurred_at ON bills(occurred_at DESC)")
        db.execSQL("CREATE INDEX idx_bills_dedup ON bills(amount_cent, type, occurred_at)")
        db.execSQL("CREATE INDEX idx_bills_tx_id ON bills(tx_id)")

        db.execSQL(
            """
            CREATE TABLE pending_tasks (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                raw_text TEXT NOT NULL,
                source TEXT NOT NULL,
                source_app TEXT NOT NULL DEFAULT '',
                occurred_at INTEGER NOT NULL,
                draft_bill_id INTEGER,
                retry_count INTEGER NOT NULL DEFAULT 0
            )
            """.trimIndent()
        )

        db.execSQL(
            """
            CREATE TABLE merchant_rules (
                merchant_keyword TEXT PRIMARY KEY,
                category TEXT NOT NULL,
                updated_at INTEGER NOT NULL
            )
            """.trimIndent()
        )
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        if (oldVersion < 2) {
            runCatching {
                db.execSQL("ALTER TABLE bills ADD COLUMN include_in_budget INTEGER NOT NULL DEFAULT 1")
            }
        }
        if (oldVersion < 3) {
            runCatching {
                db.execSQL("ALTER TABLE bills ADD COLUMN platform_tag TEXT NOT NULL DEFAULT ''")
            }
        }
        if (oldVersion < 4) {
            runCatching {
                db.execSQL("ALTER TABLE bills ADD COLUMN tx_id TEXT NOT NULL DEFAULT ''")
            }
            runCatching {
                db.execSQL("CREATE INDEX IF NOT EXISTS idx_bills_tx_id ON bills(tx_id)")
            }
            runCatching {
                db.rawQuery("SELECT id, raw_text FROM bills WHERE raw_text != ''", null).use { c ->
                    while (c.moveToNext()) {
                        val id = c.getLong(0)
                        val raw = c.getString(1).orEmpty()
                        val txId = LocalRegexParser.extractTransactionId(raw)
                        if (!txId.isNullOrBlank()) {
                            db.execSQL("UPDATE bills SET tx_id = ? WHERE id = ?", arrayOf<Any>(txId, id))
                        }
                    }
                }
            }
        }
    }

    fun insertBill(bill: Bill): Long = synchronized(lock) {
        val id = writableDatabase.insert("bills", null, bill.toContentValues())
        if (id > 0L) {
            val stored = bill.copy(id = id)
            if (billsLoaded) {
                _bills.value = (_bills.value + stored)
                    .sortedWith(compareByDescending<Bill> { it.occurredAt }.thenByDescending { it.id })
            } else {
                refreshBillsLocked()
            }
        }
        id
    }

    fun updateBill(bill: Bill): Unit = synchronized(lock) {
        writableDatabase.update("bills", bill.toContentValues(), "id = ?", arrayOf(bill.id.toString()))
        if (billsLoaded) {
            val current = _bills.value
            var changedOrder = false
            val updated = current.map {
                if (it.id == bill.id) {
                    if (it.occurredAt != bill.occurredAt) changedOrder = true
                    bill
                } else it
            }
            _bills.value = if (changedOrder) {
                updated.sortedWith(compareByDescending<Bill> { it.occurredAt }.thenByDescending { it.id })
            } else updated
        } else {
            refreshBillsLocked()
        }
    }

    fun deleteBill(id: Long): Int = synchronized(lock) {
        val deleted = writableDatabase.delete("bills", "id = ?", arrayOf(id.toString()))
        if (deleted > 0) {
            if (billsLoaded) {
                _bills.value = _bills.value.filterNot { it.id == id }
            } else {
                refreshBillsLocked()
            }
        }
        deleted
    }

    fun findByTxId(
        txId: String,
        amountCent: Long? = null,
        type: BillType? = null
    ): List<Bill> = synchronized(lock) {
        if (txId.isBlank()) return emptyList()
        val clauses = mutableListOf("tx_id = ?")
        val args = mutableListOf(txId)
        if (amountCent != null) {
            clauses.add("amount_cent = ?")
            args.add(amountCent.toString())
        }
        if (type != null) {
            clauses.add("type = ?")
            args.add(type.name)
        }
        readableDatabase.rawQuery(
            "SELECT * FROM bills WHERE ${clauses.joinToString(" AND ")} ORDER BY occurred_at DESC",
            args.toTypedArray()
        ).use { c ->
            buildList {
                while (c.moveToNext()) add(c.toBill())
            }
        }
    }

    fun getBill(id: Long): Bill? = synchronized(lock) {
        readableDatabase.rawQuery("SELECT * FROM bills WHERE id = ?", arrayOf(id.toString())).use { c ->
            if (c.moveToFirst()) c.toBill() else null
        }
    }

    fun getAllBills(): List<Bill> = synchronized(lock) {
        queryAllBillsLocked()
    }

    fun findRecentByAmountAndType(
        amountCent: Long,
        type: BillType,
        fromMillis: Long,
        toMillis: Long
    ): List<Bill> = synchronized(lock) {
        readableDatabase.rawQuery(
            """
            SELECT * FROM bills
            WHERE amount_cent = ? AND type = ? AND occurred_at BETWEEN ? AND ?
            ORDER BY occurred_at DESC
            """.trimIndent(),
            arrayOf(amountCent.toString(), type.name, fromMillis.toString(), toMillis.toString())
        ).use { c ->
            buildList {
                while (c.moveToNext()) add(c.toBill())
            }
        }
    }

    fun enqueueTask(task: PendingTask): Long = synchronized(lock) {
        val cv = ContentValues().apply {
            put("raw_text", task.rawText)
            put("source", task.source.name)
            put("source_app", task.sourceApp)
            put("occurred_at", task.occurredAt)
            if (task.draftBillId != null) put("draft_bill_id", task.draftBillId) else putNull("draft_bill_id")
            put("retry_count", task.retryCount)
        }
        val id = writableDatabase.insert("pending_tasks", null, cv)
        refreshPendingCountLocked()
        id
    }

    fun getPendingTasks(): List<PendingTask> = synchronized(lock) {
        readableDatabase.rawQuery("SELECT * FROM pending_tasks ORDER BY id ASC", null).use { c ->
            buildList {
                while (c.moveToNext()) {
                    val draftIdx = c.getColumnIndexOrThrow("draft_bill_id")
                    add(
                        PendingTask(
                            id = c.getLong(c.getColumnIndexOrThrow("id")),
                            rawText = c.getString(c.getColumnIndexOrThrow("raw_text")),
                            source = BillSource.fromString(c.getString(c.getColumnIndexOrThrow("source"))),
                            sourceApp = c.getString(c.getColumnIndexOrThrow("source_app")),
                            occurredAt = c.getLong(c.getColumnIndexOrThrow("occurred_at")),
                            draftBillId = if (c.isNull(draftIdx)) null else c.getLong(draftIdx),
                            retryCount = c.getInt(c.getColumnIndexOrThrow("retry_count"))
                        )
                    )
                }
            }
        }
    }

    fun deleteTask(id: Long): Unit = synchronized(lock) {
        writableDatabase.delete("pending_tasks", "id = ?", arrayOf(id.toString()))
        refreshPendingCountLocked()
    }

    fun incrementTaskRetry(id: Long): Unit = synchronized(lock) {
        writableDatabase.execSQL("UPDATE pending_tasks SET retry_count = retry_count + 1 WHERE id = ?", arrayOf(id))
    }

    fun saveMerchantRule(merchant: String, category: String): Unit = synchronized(lock) {
        val key = merchant.trim()
        val cat = category.trim()
        if (key.isEmpty() || cat.isEmpty()) return
        val cv = ContentValues().apply {
            put("merchant_keyword", key)
            put("category", cat)
            put("updated_at", System.currentTimeMillis())
        }
        writableDatabase.insertWithOnConflict("merchant_rules", null, cv, SQLiteDatabase.CONFLICT_REPLACE)
        refreshRulesLocked()
    }

    fun renameOrUpdateMerchantRule(oldKeyword: String, newKeyword: String, newCategory: String): Unit = synchronized(lock) {
        val oldKey = oldKeyword.trim()
        val newKey = newKeyword.trim()
        val cat = newCategory.trim()
        if (newKey.isEmpty() || cat.isEmpty()) return
        val db = writableDatabase
        db.beginTransaction()
        try {
            if (oldKey.isNotEmpty() && oldKey != newKey) {
                db.delete("merchant_rules", "merchant_keyword = ?", arrayOf(oldKey))
            }
            val cv = ContentValues().apply {
                put("merchant_keyword", newKey)
                put("category", cat)
                put("updated_at", System.currentTimeMillis())
            }
            db.insertWithOnConflict("merchant_rules", null, cv, SQLiteDatabase.CONFLICT_REPLACE)
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
        refreshRulesLocked()
    }

    fun deleteMerchantRule(keyword: String): Unit = synchronized(lock) {
        val key = keyword.trim()
        if (key.isEmpty()) return
        writableDatabase.delete("merchant_rules", "merchant_keyword = ?", arrayOf(key))
        refreshRulesLocked()
    }

    fun getMerchantRule(merchant: String): String? = synchronized(lock) {
        if (!rulesLoaded) refreshRulesLocked()
        matchMerchantRule(merchant, _merchantRules.value)
    }

    fun getAllMerchantRuleItems(): List<MerchantRule> = synchronized(lock) {
        queryAllMerchantRulesLocked()
    }

    fun getAllMerchantRules(): Map<String, String> = synchronized(lock) {
        queryAllMerchantRulesLocked().associate { it.keyword to it.category }
    }

    fun importBackup(bills: List<Bill>, rules: Map<String, String>): Int = synchronized(lock) {
        val db = writableDatabase
        var added = 0
        db.beginTransaction()
        try {
            val existingKeys = queryAllBillsLocked().map {
                "${it.type.name}|${it.amountCent}|${it.occurredAt}|${it.merchant}"
            }.toMutableSet()
            for (bill in bills) {
                val key = "${bill.type.name}|${bill.amountCent}|${bill.occurredAt}|${bill.merchant}"
                if (existingKeys.add(key)) {
                    db.insert("bills", null, bill.toContentValues())
                    added++
                }
            }
            val now = System.currentTimeMillis()
            for ((merchant, category) in rules) {
                if (merchant.isNotBlank() && category.isNotBlank()) {
                    val cv = ContentValues().apply {
                        put("merchant_keyword", merchant.trim())
                        put("category", category.trim())
                        put("updated_at", now)
                    }
                    db.insertWithOnConflict("merchant_rules", null, cv, SQLiteDatabase.CONFLICT_REPLACE)
                }
            }
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
        refreshBillsLocked()
        refreshRulesLocked()
        added
    }

    fun refreshFlows(): Unit = synchronized(lock) {
        refreshBillsLocked()
        refreshPendingCountLocked()
        refreshRulesLocked()
    }

    private fun refreshBillsLocked() {
        _bills.value = queryAllBillsLocked()
        billsLoaded = true
    }

    private fun refreshPendingCountLocked() {
        _pendingCount.value = readableDatabase.rawQuery("SELECT COUNT(*) FROM pending_tasks", null).use { c ->
            if (c.moveToFirst()) c.getInt(0) else 0
        }
    }

    private fun refreshRulesLocked() {
        _merchantRules.value = queryAllMerchantRulesLocked()
        rulesLoaded = true
    }

    private fun queryAllMerchantRulesLocked(): List<MerchantRule> =
        readableDatabase.rawQuery(
            "SELECT merchant_keyword, category, updated_at FROM merchant_rules ORDER BY updated_at DESC, merchant_keyword ASC",
            null
        ).use { c ->
            buildList {
                while (c.moveToNext()) {
                    add(
                        MerchantRule(
                            keyword = c.getString(0),
                            category = c.getString(1),
                            updatedAt = c.getLong(2)
                        )
                    )
                }
            }
        }

    private fun queryAllBillsLocked(): List<Bill> =
        readableDatabase.rawQuery("SELECT * FROM bills ORDER BY occurred_at DESC, id DESC", null).use { c ->
            buildList {
                while (c.moveToNext()) add(c.toBill())
            }
        }

    private fun Bill.toContentValues() = ContentValues().apply {
        put("type", type.name)
        put("amount_cent", amountCent)
        put("merchant", merchant)
        put("summary", summary)
        put("category", category)
        put("pay_method", payMethod)
        put("source", source.name)
        put("source_app", sourceApp)
        put("occurred_at", occurredAt)
        put("raw_text", rawText)
        put("is_draft", if (isDraft) 1 else 0)
        put("include_in_budget", if (includeInBudget) 1 else 0)
        put("platform_tag", platformTag)
        put("tx_id", LocalRegexParser.extractTransactionId(rawText).orEmpty())
    }

    private fun Cursor.toBill(): Bill {
        val budgetCol = getColumnIndex("include_in_budget")
        val platformCol = getColumnIndex("platform_tag")
        return Bill(
            id = getLong(getColumnIndexOrThrow("id")),
            type = BillType.fromString(getString(getColumnIndexOrThrow("type"))),
            amountCent = getLong(getColumnIndexOrThrow("amount_cent")),
            merchant = getString(getColumnIndexOrThrow("merchant")),
            summary = getString(getColumnIndexOrThrow("summary")),
            category = getString(getColumnIndexOrThrow("category")),
            payMethod = getString(getColumnIndexOrThrow("pay_method")),
            source = BillSource.fromString(getString(getColumnIndexOrThrow("source"))),
            sourceApp = getString(getColumnIndexOrThrow("source_app")),
            occurredAt = getLong(getColumnIndexOrThrow("occurred_at")),
            rawText = getString(getColumnIndexOrThrow("raw_text")),
            isDraft = getInt(getColumnIndexOrThrow("is_draft")) != 0,
            includeInBudget = if (budgetCol >= 0) getInt(budgetCol) != 0 else true,
            platformTag = if (platformCol >= 0) getString(platformCol).orEmpty() else ""
        )
    }
}

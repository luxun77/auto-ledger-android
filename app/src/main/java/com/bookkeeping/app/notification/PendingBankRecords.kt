package com.bookkeeping.app.notification

import android.content.Context
import com.bookkeeping.app.data.local.entity.TransactionEntity
import org.json.JSONArray
import org.json.JSONObject

/**
 * 银行扣款通知的「延迟入库」队列。
 *
 * 银行动账通知多数只是微信/支付宝付款的回声：同一笔钱会先来一条微信通知，再来一条银行通知。
 * 直接入库就会记成两笔。所以银行通知先挂在这里，等 [DELAY_MS] 之后确认没有同金额、同方向的
 * 微信/支付宝记录，才真正入账。
 *
 * 挂起时间很短（8 秒）：真正的去重靠的是「支付渠道记录优先」——
 * 微信/支付宝记录一到，就把同金额的银行记录（无论还在排队还是已入账）作废。
 * 这 8 秒只是为了让「银行通知比微信通知早到几秒」这种常见情况不出现两条记录。
 *
 * 存在 SharedPreferences（不是内存），App 被系统杀掉也不会丢。
 */
object PendingBankRecords {

    /** 挂起多久再决定入不入账 */
    const val DELAY_MS = 8_000L

    private const val PREF_NAME = "PendingBankRecords"
    private const val KEY_ITEMS = "items"
    private const val BROKEN_LOG_INTERVAL_MS = 60_000L

    // 上次记「队列有坏数据」日志的时间（只用于限流，不影响业务）
    @Volatile
    private var lastBrokenLogAtMs = 0L

    data class Item(
        val amountCents: Long,
        val type: String,
        val category: String,
        val merchant: String,
        val note: String,
        val source: String,
        val account: String?,
        val timestamp: Long,
        val dueAt: Long,
    ) {
        fun toEntity(): TransactionEntity = TransactionEntity(
            amountCents = amountCents,
            type = type,
            category = category,
            merchant = merchant,
            note = note,
            source = source,
            account = account,
            timestamp = timestamp,
        )
    }

    fun all(context: Context): List<Item> {
        val raw = runCatching {
            context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
                .getString(KEY_ITEMS, "[]") ?: "[]"
        }.getOrDefault("[]")
        return runCatching {
            val arr = JSONArray(raw)
            val items = mutableListOf<Item>()
            var broken = 0
            for (i in 0 until arr.length()) {
                val item = runCatching { fromJson(arr.getJSONObject(i)) }.getOrNull()
                if (item == null || item.amountCents < 0 || item.type.isBlank() || item.source.isBlank()) {
                    broken++
                } else {
                    items.add(item)
                }
            }
            // 坏数据不静默丢：写一行日志，用户发诊断日志时能看到。
            // all() 每次读都会走到这里，所以一分钟最多记一行，避免刷屏。
            if (broken > 0) {
                val now = System.currentTimeMillis()
                if (now - lastBrokenLogAtMs > BROKEN_LOG_INTERVAL_MS) {
                    lastBrokenLogAtMs = now
                    DiagnosticLog.append(context, "挂起队列有 " + broken + " 条记录损坏，已跳过")
                }
            }
            items
        }.getOrElse { e ->
            // 整个队列都读不出来：不能静默当成空队列，否则下一次 save() 会把原数据覆盖掉
            DiagnosticLog.append(context, "挂起队列读取失败：" + e.javaClass.simpleName)
            emptyList()
        }
    }

    fun enqueue(context: Context, tx: TransactionEntity, dueAt: Long) {
        val items = all(context).toMutableList()
        items.add(
            Item(
                amountCents = tx.amountCents,
                type = tx.type,
                category = tx.category,
                merchant = tx.merchant,
                note = tx.note,
                source = tx.source,
                account = tx.account,
                timestamp = tx.timestamp,
                dueAt = dueAt,
            )
        )
        save(context, items)
    }

    fun matching(context: Context, tx: TransactionEntity, window: Long): List<Item> =
        all(context).filter {
            it.amountCents == tx.amountCents && it.type == tx.type &&
                kotlin.math.abs(it.timestamp - tx.timestamp) <= window &&
                !AutoMerchant.different(it.toEntity(), tx)
        }

    fun supplement(context: Context, item: Item, tx: TransactionEntity) {
        val enriched = AutoMerchant.supplement(item.toEntity(), tx) ?: return
        save(context, all(context).map {
            if (it != item) it else it.copy(
                merchant = enriched.merchant, category = enriched.category, note = enriched.note,
            )
        })
    }

    fun remove(context: Context, item: Item) {
        val items = all(context)
        val keep = items.filterNot { it == item }
        if (keep.size != items.size) save(context, keep)
    }

    fun due(context: Context, now: Long): List<Item> = all(context).filter { it.dueAt <= now }

    fun count(context: Context): Int = all(context).size

    // commit() 而不是 apply()：数据量极小，但能保证马上落盘，国产 ROM 强杀也不丢
    private fun save(context: Context, items: List<Item>) {
        val arr = JSONArray()
        items.forEach { arr.put(toJson(it)) }
        val ok = context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
            .edit().putString(KEY_ITEMS, arr.toString()).commit()
        if (!ok) DiagnosticLog.append(context, "挂起队列写盘失败")
    }

    private fun toJson(item: Item): JSONObject = JSONObject().apply {
        put("amountCents", item.amountCents)
        put("type", item.type)
        put("category", item.category)
        put("merchant", item.merchant)
        put("note", item.note)
        put("source", item.source)
        put("account", item.account ?: "")
        put("timestamp", item.timestamp)
        put("dueAt", item.dueAt)
    }

    // 全部用 opt*：字段缺失时返回默认值而不是抛异常，避免整条记录被静默丢掉
    private fun fromJson(o: JSONObject): Item = Item(
        amountCents = o.optLong("amountCents", -1L),
        type = o.optString("type", ""),
        category = o.optString("category", ""),
        merchant = o.optString("merchant", ""),
        note = o.optString("note", ""),
        source = o.optString("source", ""),
        account = o.optString("account", "").ifBlank { null },
        timestamp = o.optLong("timestamp", 0L),
        dueAt = o.optLong("dueAt", 0L),
    )
}

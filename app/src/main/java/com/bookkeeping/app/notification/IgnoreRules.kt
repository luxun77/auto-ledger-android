package com.bookkeeping.app.notification

import android.content.Context

/**
 * 用户自己设的「这类不要记」规则。
 *
 * 比如总被误判的商户、夹带广告的通知。命中就整条丢弃。
 * 存在本机 SharedPreferences，不联网。
 */
object IgnoreRules {

    private const val PREF_NAME = "IgnoreRules"
    private const val KEY_WORDS = "words"

    fun all(context: Context): Set<String> =
        context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
            .getStringSet(KEY_WORDS, emptySet()) ?: emptySet()

    fun shouldIgnore(context: Context, text: String): Boolean {
        if (text.isBlank()) return false
        return all(context).any { it.isNotBlank() && text.contains(it) }
    }

    fun learn(context: Context, keyword: String) {
        val k = keyword.trim()
        if (k.isEmpty()) return
        val prefs = context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
        val current = prefs.getStringSet(KEY_WORDS, emptySet()) ?: emptySet()
        prefs.edit().putStringSet(KEY_WORDS, current + k).apply()
    }

    fun remove(context: Context, keyword: String) {
        val prefs = context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
        val current = prefs.getStringSet(KEY_WORDS, emptySet()) ?: emptySet()
        prefs.edit().putStringSet(KEY_WORDS, current - keyword).apply()
    }

    fun clear(context: Context) {
        context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
            .edit().remove(KEY_WORDS).apply()
    }

    // 太通用的词不能当关键词，否则会把一整类通知全拦掉
    private val GENERIC_WORDS = listOf(
        "你有一笔", "发生一笔", "支出", "收入", "详情", "点击", "查看", "余额", "账户",
        "尾号", "人民币", "消费", "成功", "通知", "消息", "提醒", "支付宝", "微信",
        "银行", "借记卡", "信用卡", "储蓄卡", "付款", "支付", "扣款", "转账", "红包",
        "自动抓取", "银行短信", "投资", "元",
    )

    /**
     * 给「以后这类不记」按钮猜一个关键词。优先用商户名；
     * 没有商户名时从原始文字里挑一段不像通用词的片段；挑不出来就返回空串，让用户自己填。
     */
    fun suggestKeyword(merchant: String, note: String): String {
        if (merchant.isNotBlank()) return merchant.take(12)
        val cleaned = note.replace(Regex("""^\[[^\]]*]"""), "").trim()
        val candidates = Regex("""[\u4e00-\u9fa5A-Za-z]{3,12}""").findAll(cleaned).map { it.value }
        for (c in candidates) {
            if (GENERIC_WORDS.none { c.contains(it) || it.contains(c) }) return c
        }
        return ""
    }
}

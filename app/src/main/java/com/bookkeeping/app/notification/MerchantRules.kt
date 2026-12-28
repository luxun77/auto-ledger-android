package com.bookkeeping.app.notification

import android.content.Context
import android.content.SharedPreferences

/**
 * 商户 → 分类 的记忆表。
 *
 * 用户在「修改账单」里勾选「以后这个商户都归到这类」后写进来，
 * 之后同一商户的自动抓取直接用记住的分类，不再靠关键词猜。
 *
 * 存储用 SharedPreferences，键是商户名，值是 TransactionCategory.name。
 * 只存本机，不联网。
 */
object MerchantRules {

    private const val PREF_NAME = "merchant_rules"
    private var prefs: SharedPreferences? = null

    fun init(context: Context) {
        if (prefs == null) {
            prefs = context.applicationContext.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
        }
    }

    private fun key(merchant: String): String = merchant.trim()

    /** 记住的分类名；没有记住过返回 null。 */
    fun categoryFor(merchant: String): String? {
        val k = key(merchant)
        if (k.isEmpty()) return null
        return prefs?.getString(k, null)
    }

    fun learn(merchant: String, categoryName: String) {
        val k = key(merchant)
        if (k.isEmpty()) return
        prefs?.edit()?.putString(k, categoryName)?.apply()
    }

    /**
     * 记住过的商户名是新商户名的一部分时也算命中。
     * 例：记住过「瑞幸咖啡」，这次抓到「瑞幸咖啡（国贸店）」，也能用上。
     * 多个能命中时取最长的那个，避免「全家」压过「全家便利店」。
     */
    fun findContaining(merchant: String): String? {
        val m = merchant.trim()
        if (m.length < 2) return null
        val all = prefs?.all ?: return null
        var best: String? = null
        var bestLen = 0
        for ((k, v) in all) {
            if (v !is String) continue
            if (k.length < 2) continue
            if (k.length > bestLen && m.contains(k)) {
                best = v
                bestLen = k.length
            }
        }
        return best
    }

    fun forget(merchant: String) {
        prefs?.edit()?.remove(key(merchant))?.apply()
    }
}

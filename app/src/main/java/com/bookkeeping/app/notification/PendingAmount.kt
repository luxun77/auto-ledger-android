package com.bookkeeping.app.notification

import com.bookkeeping.app.data.local.entity.TransactionEntity

/**
 * 「待确定」：App 看到钱动了，但这一笔没能入账。
 *
 * 两种情况，都记成金额 0 + 备注里带标记，不改数据库结构：
 *  - [MARK] 金额待确认：交易确实发生了，但金额没读出来；
 *  - [MARK_UNBOOKED] 待确定：金额读到了（或有候选），但流程没走完 / 分不清是哪一笔。
 *
 * 金额一律存 0：给 transactions 加字段就得写 Migration，写错会崩库、漏写会清空全部账单；
 * 金额为 0 的条目不参与任何按金额的去重，统计汇总加上它也还是 0，对已有逻辑没有影响。
 * 读到的金额写在备注里（[withCandidate]），用户一眼能看到大概是多少，确认时一键带出。
 *
 * 只有 insertPendingAmount() 造得出来：记一笔和修改面板都要求金额 > 0 才让保存。
 */
object PendingAmount {
    /** 金额完全没读到。 */
    const val MARK = "[金额待确认]"
    /** 金额读到了或有候选，但这一笔没能入账。 */
    const val MARK_UNBOOKED = "[待确定]"

    private val CANDIDATE = Regex("""候选¥([0-9]+(?:\.[0-9]{1,2})?)""")

    fun isPending(tx: TransactionEntity): Boolean =
        tx.note.contains(MARK) || tx.note.contains(MARK_UNBOOKED)

    fun mark(base: String): String = base.trim() + " " + MARK

    fun markUnbooked(base: String): String = base.trim() + " " + MARK_UNBOOKED

    /** 备注里带上 App 读到的金额（分），用户一眼就知道大概是多少。 */
    fun withCandidate(note: String, cents: Long): String =
        if (cents <= 0L) note.trim() else note.trim() + " 候选¥" + "%.2f".format(cents / 100.0)

    /** 备注里记下的候选金额（分）；没有返回 null。 */
    fun candidateCents(note: String): Long? {
        val m = CANDIDATE.find(note) ?: return null
        val v = m.groupValues[1].toDoubleOrNull() ?: return null
        return (v * 100).toLong().takeIf { it > 0L }
    }

    /** 去掉所有标记和候选金额，剩下的就是这笔账的说明。 */
    fun strip(note: String): String =
        note.replace(MARK, "").replace(MARK_UNBOOKED, "").replace(CANDIDATE, "").trim()
}
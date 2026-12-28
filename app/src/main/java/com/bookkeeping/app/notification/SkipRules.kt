package com.bookkeeping.app.notification

/**
 * 「不计收支」过滤：这些交易是资产在自己手里挪动，不是消费。
 *
 * 典型例子：
 *   - 基金申购 / 赎回、理财买入（钱从活期搬到基金里）
 *   - 信用卡还款（消费已经记过了，还款只是还债）
 *   - 零钱提现到银行卡、余额宝转入转出
 *   - （退款不再跳过：用户要求退款也要能记到，按收入入账）
 *
 * 命中就直接不记账。宁可少记，也不要把资产转移算成消费。
 */
object SkipRules {

    private val KEYWORDS = listOf(
        // 投资理财
        "基金", "申购", "赎回", "理财", "定投",
        "余额宝转入", "余额宝转出", "零钱通转入", "零钱通转出",
        // 还债
        "信用卡还款", "还款成功", "已还款",
        // 账户间搬运
        "提现", "零钱提现",
        // 明确标注不计收支的
        "不计收支",
    )

    fun shouldSkip(text: String): Boolean {
        if (text.isBlank()) return false
        return KEYWORDS.any { text.contains(it) }
    }
}

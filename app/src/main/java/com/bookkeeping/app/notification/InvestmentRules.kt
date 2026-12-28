package com.bookkeeping.app.notification

/**
 * 投资类交易识别（基金定投、理财买入等）。
 *
 * 这类交易钱只是从活期账户搬到了基金里，不是消费。但一笔 10 元定投会在手机上留下 2~3 条通知：
 *   - 支付宝「交易提醒」你有一笔10.00元的支出        ← 看不出是投资
 *   - 基金公司「基金定投扣款成功」定投金额为10.00元   ← 只有这条带投资字样
 *   - 银行「发生一笔支出10.00元」                    ← 看不出是投资
 *
 * 处理方式：
 *   1. 带投资字样的通知记成 INVESTMENT 分类（不混进日常支出）
 *   2. 同一时间、同金额的其他通知视为同一笔，丢弃或被替换
 *      —— 关联逻辑在 TransactionRepository.insertIfNotDuplicate
 *   3. 赎回、卖出、分红这类「钱回来了」的不记，避免和买入重复
 */
object InvestmentRules {

    // 买进：钱从活期搬到投资账户
    private val OUTFLOW_KEYWORDS = listOf(
        "定投", "申购", "买入", "基金", "理财", "保险", "养老金", "份额",
        "QDII", "年化", "余额宝转入", "零钱通转入", "帮你投",
    )

    // 卖出 / 赎回 / 分红：钱回来了，不记
    private val INFLOW_KEYWORDS = listOf(
        "赎回", "卖出", "分红", "收益到账", "到期", "本息",
    )

    fun isOutflow(text: String): Boolean {
        if (text.isBlank()) return false
        return OUTFLOW_KEYWORDS.any { text.contains(it) }
    }

    // 基金名：「你的基金示例宽基100指数(QDII)A定投成功」→ 示例宽基100指数(QDII)A
    //         「买入示例海外200指数(QDII)A基金已确认成功」→ 示例海外200指数(QDII)A
    private val FUND_NAME = Regex("""(?:你的基金|买入|申购)(.{2,30}?)(?:定投|基金已确认|基金|已确认|确认)""")

    /** 通知里说的基金名；认不出返回空串。 */
    fun fundName(text: String): String {
        val m = FUND_NAME.find(text) ?: return ""
        return m.groupValues[1].trim()
    }

    /**
     * 这条是不是「确认通知」——钱早就扣了，这只是基金公司事后确认份额。
     * 例如：一笔 10 元定投会来两条通知：「定投扣款成功 10.00」和「申购确认成功 9.99 + 手续费 0.01」，
     * 它们是同一笔钱的两个视角，只能记一条。
     */
    fun isConfirmation(text: String): Boolean =
        text.contains("确认成功") || text.contains("已确认") || text.contains("确认金额")

    fun isInflow(text: String): Boolean {
        if (text.isBlank()) return false
        return INFLOW_KEYWORDS.any { text.contains(it) }
    }
}

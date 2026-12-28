package com.bookkeeping.app.notification

/** 通知、银行动账、支付结果页共用。保留店号和分店名，不把渠道、卡号或按钮当商家。 */
object MerchantParser {
    private const val LABEL = "商户简称|商户信息|商家信息|商家全称|交易商户|消费商户|消费商家|收款单位|对方户名|对方名称|收款商家|收款门店|店铺名称|店铺名|店名|门店名|商户全称|商家名称|商户名称|商家名|商户名|收款方全称|收款方|收款商户|收款人|交易对方|商户|商家|门店"
    private val field = Regex("""(?:$LABEL)(?:[ \t]*(?:[:：]|为[:：]?)[ \t]*(?:\r?\n[ \t]*)?|[ \t]+|[ \t]*\r?\n[ \t]*)([^\n\r，,。；;！!¥￥]{2,64})""")
    private val directed = Regex("""向[ \t]*([^，,。：:\n¥￥]{2,48}?)[ \t]*(?:成功)?(?:付款|支付|转账)""")
    private val phrases = listOf(
        directed,
        Regex("""(?:付款至|支付至|付至|付给商户|支付给商户|向商户|支付到)[ \t:：]*([^，,。；;\n¥￥]{2,64})"""),
        Regex("""(?:于|在)([^，,。：:\n¥￥]{2,40}?)完成(?:一笔)?(?:消费|支付|付款)"""),
        Regex("""(?:财付通|微信支付|支付宝|银联商务|网联)(?:[ \t]*[-—*－／/][ \t]*(?:微信支付|支付宝|特约商户|特约))?[ \t]*[-—*－／/][ \t]*([^，,。；;\n¥￥]{2,64})"""),
        Regex("""(?:支付|付款)[ \t]*[¥￥]?[\d,.]+[ \t]*元?[ \t]*给[ \t]*([^，,。\n¥￥]{2,64})"""),
        Regex("""(?:付款给|支付给|付给|转账给|来自)[ \t]*([^，,。\n¥￥]{2,64})"""),
        Regex("""收到[ \t]*([^，,。\n¥￥]{2,48}?)[ \t]*的转账"""),
        Regex("""在[ \t]*([^，,。\n¥￥]{2,48}?)[ \t]*(?:成功)?(?:消费|支付|付款|扣款)"""),
        Regex("""(?:微信支付|财付通|支付宝)[ \t]*[-—*－][ \t]*([^，,。\n¥￥]{2,64})"""),
        Regex("""[¥￥]\s*[\d,.]+(?:[ \t]*[-—－][ \t]*|[ \t]+)([^，,。\n¥￥]{2,64})"""),
    )
    private val tail = Regex("""\s*(?:[¥￥]\s*\d|(?:人民币\s*)?[\d,]+(?:\.\d+)?\s*元|付款方式|支付方式|交易时间|支付时间|交易类型|商户编号|交易渠道|钱包余额|交易日期|支付渠道|付款时间|交易金额|订单编号|订单号|商户单号|商品说明|商品名称|商品描述|商品详情|商品[：:]|订单内容|订单商品|商品信息|商品明细|商品标题|消费内容|消费项目|付款备注|交易备注|扣款方式|交易单号|付款金额|实付|点击查看|点此查看|查看详情|可用余额|账户余额|已支付|支付成功|付款成功|成功消费|消费人民币|支出人民币|收款时间|收款金额|银行通知|【).*$""")
    private val spaces = Regex("""[\s\u00a0\u3000]+""")
    private val chineseGap = Regex("""(?<=[\u3400-\u9fff]) +(?=[\u3400-\u9fff])""")
    private val privateOrNumeric = Regex("""\d{6,}|(?:\*+\d{2,})|[¥￥%％:：@]|(?:^|[ ])\d+\.\d{1,2}($|[ ])""")
    private val noise = listOf(
        "交易提醒", "支付提醒", "消息通知", "免费提现", "立即", "优惠券", "剩余", "微信收款", "已完成",
        "支付安全", "安全保障", "信用支付", "支付凭证", "收钱码", "扫码收款", "你有一笔", "有疑问",
        "确认收货", "收款账户", "扣费", "充值成功", "下次", "当前", "自动续费", "可用余额",
        "支付成功", "支付完成", "付款成功", "已支付", "已付款", "支付方式", "支付金额", "支付时间",
        "已收款", "收款成功", "已到账", "付款码", "收款码", "微信支付", "支付宝", "财付通",
        "银行卡", "储蓄卡", "信用卡", "借记卡", "银行尾号", "零钱", "余额", "花呗", "尾号",
        "验证码", "密码", "订单", "单号", "流水号", "交易", "账单", "详情", "查看", "返回",
        "优惠", "立减", "领取", "奖励", "积分", "广告", "红包", "转账", "发票", "退款", "扣款",
        "支付有礼", "点击", "点此", "通知", "提醒", "付款方", "可用额度", "限时", "微信号",
        "服务号", "商家服务", "商户服务", "完成", "成功付款", "收款方", "收款人", "商户号",
    )
    private val generic = setOf(
        "微信", "支付", "付款", "收款", "扫码支付", "扫码付款", "二维码付款", "二维码收款", "付款给",
        "对方", "你", "您", "商家", "商户", "商家名称", "商户名称", "店铺", "金额", "备注", "明细",
        "确定", "确认", "取消", "更多", "帮助", "客服", "首页", "我的", "服务", "钱包", "账单",
        "交易成功", "个人收款", "商品", "商品说明", "商品名称", "商品详情", "商品描述", "订单内容", "付款备注", "交易备注", "消费项目", "人民币", "消费", "支出", "收入", "理财",
    )

    fun merchantName(value: String): String = clean(value).takeUnless {
        it == "特约商户" || it == "银联商务" || it == "二维码" || it == "网联" ||
            it.startsWith("向商户") || it.contains("扫码") || it.contains("交易对方")
    }.orEmpty()

    private fun clean(raw: String): String {
        val name = chineseGap.replace(spaces.replace(tail.replace(raw.removePrefix("商户：").removePrefix("商户:").removePrefix("商户 ").trim(), ""), " "), "")
            .trim(' ', '：', ':', '-', '—', '“', '”', '"', '【', '】', '《', '》', '。', '，', ',', '.', '、')
        if (name.length !in 2..48 || name.none { it.isLetter() } || name in generic) return ""
        if (privateOrNumeric.containsMatchIn(name) || noise.any { it in name }) return ""
        if (name.endsWith("银行") || name.endsWith("元") && name.dropLast(1).all { it.isDigit() || it == '.' }) return ""
        return name
    }

    fun isDirectedPayment(text: String): Boolean =
        directed.findAll(text).any { clean(it.groupValues[1]).isNotEmpty() }

    fun fromMessage(text: String): String {
        for (pattern in listOf(field) + phrases) {
            val names = pattern.findAll(text).map { merchantName(it.groupValues[1]) }
                .filter { it.isNotBlank() }.distinct().take(2).toList()
            // 折叠通知里可能混有多笔，不能给某一金额随便配一家店。
            if (names.isNotEmpty()) return names.singleOrNull().orEmpty()
        }
        return ""
    }

    fun fromPaymentPage(text: String): String {
        if ("密码" in text || "验证码" in text) return ""
        val lines = text.lineSequence().map { chineseGap.replace(it.trim(), "") }
            .filter { it.isNotEmpty() }.take(80).toList()
        val explicit = fromMessage(lines.joinToString("\n"))
        if (explicit.isNotEmpty()) return explicit
        if (lines.any { field.containsMatchIn(it) || it in listOf("商户名称", "收款方", "商家名称") }) return ""
        val header = lines.indexOfFirst { it.contains("支付成功") || it.contains("付款成功") ||
            it.contains("已支付") || it.contains("已付款") || it.contains("支付完成") }
        if (header == -1) return ""
        // 无标签时只取成功提示附近独立成行、唯一的名称。
        val product = PurchaseNote.product(text)
        return lines.subList(maxOf(0, header - 1), minOf(lines.size, header + 5))
            .filterNot { it.any { c -> c in "¥￥" } || it.startsWith("Y ") || it == product }

            .map(::clean).filter { it.isNotBlank() }.distinct().singleOrNull().orEmpty()
    }
}

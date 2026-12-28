package com.bookkeeping.app.notification

import com.bookkeeping.app.data.local.entity.TransactionCategory
import com.bookkeeping.app.data.local.entity.TransactionEntity
import com.bookkeeping.app.data.local.entity.TransactionSource
import com.bookkeeping.app.data.local.entity.TransactionType
import java.util.Calendar

/**
 * 在账单内区分商品、历史建议和用户备注，沿用旧版银行时间标记。
 * 这些来源标记只用于合并和防止建议反复学习自身，列表、搜索和编辑都只使用正文。
 */
internal object PurchaseNote {
    const val ARRIVAL = "[银行短信·到达时间] "
    private const val ITEM = "[商品] "
    private const val ROUTINE = "[规律] "
    private const val ORDER = "[订单] "
    private const val HABIT = "[习惯] "
    private val oldHeader = Regex("""^\[(?:自动抓取|无障碍|OCR|银行短信|通知)]\s*""")
    private val itemField = Regex(
        """(?:商品说明|商品名称|商品描述|商品详情|订单内容|订单商品|商品信息|商品明细|商品标题|消费内容|消费项目|付款备注|交易备注|商品)(?:[ \t]*[:：][ \t]*(?:\r?\n[ \t]*)?|[ \t]*\r?\n[ \t]*|[ \t]+)([^，,；;。\n\r¥￥]{1,80})"""
    )
    private val fieldEnd = Regex("""\s*(?:订单号|单号|商家名称|商户名称|商户全称|商户单号|收款方|银行卡|支付方式|付款方式|实付|支付金额|交易金额|交易时间|支付时间|交易单号|交易成功|已支付|查看详情|点此|点击|余额|优惠券|[0-9.]+元|【).*$""")
    private val sensitive = Regex("""\d{5,}|[¥￥@%％]|https?://|www\.|验证码|手机号码|尾号|密码|卡号|单号|流水号|账号|交易号|银行卡|信用卡|储蓄卡|收货地址|住址|身份证|收件人""")
    private val noise = Regex("""微信支付|支付宝|微信收款|微信付款|财付通|支付成功|付款成功|已支付|支付完成|收款码|付款码|二维码|扫码付|交易提醒|扣款|余额|零钱|花呗|通知|点击|点此|查看|支付凭证|立减|优惠券|领取|订单编号|付款给|商品说明|收款方|商户消费|支付订单|交易时间|完成支付|小程序支付|支付服务|WeChat\s*Pay|Alipay""", RegexOption.IGNORE_CASE)
    private val generic = setOf(
        "支付", "付款", "消费", "支出", "收入", "微信", "商家", "商户", "收款", "收款人", "个人收款",
        "商品", "商品详情", "商品购买", "商品消费", "购物消费", "订单", "订单支付", "线上支付", "在线支付",
        "线下消费", "扫码消费", "日常消费", "无", "其他", "其它", "未知", "默认商品", "服务", "商家收款",
        "商户收款", "扫码付款", "二维码收款", "二维码付款", "收钱码收款", "商户订单", "门店消费", "转账", "红包", "扫码", "商家消费", "普通消费", "快捷支付", "小程序",
    )
    private val platforms = setOf("微信支付", "支付宝", "美团", "美团外卖", "饿了么", "京东", "淘宝", "天猫", "拼多多", "抖音", "云闪付")
    private val protectedKinds = listOf("转账", "红包", "退款", "还款", "提现", "收款到账", "基金赎回", "定投")
    private val unreliable = listOf("昨天", "明天", "今天", "本次", "上次", "临时", "代付", "一次性")

    private val categoryNames = TransactionCategory.entries.map { it.displayName }.toSet()
    private val channel = Regex("""^(?:微信支付|微信付款|支付宝(?:通知)?|微信|财付通|云闪付|支付成功|付款成功|已支付|支付通知|消费通知|交易提醒)(?:[\s：:，,。·¥￥\d元.-]|已支付|付款成功|支付成功|通知|交易提醒|消费|付款)*$""")
    fun channelOnly(text: String) = channel.matches(text.trim().take(128))

    private fun useful(text: String): Boolean =
        text.length in 1..36 && text.any { it.isLetter() } && text !in generic && text !in platforms &&
            !noise.containsMatchIn(text) && !sensitive.containsMatchIn(text) &&
            text.none { it in "[]【】\r\n" } && protectedKinds.none { it in text }

    fun product(raw: String, merchant: String = ""): String {
        if (raw.isBlank() || "验证码" in raw || "支付密码" in raw) return ""
        return itemField.findAll(raw.take(4096)).map {
            fieldEnd.replace(it.groupValues[1], "").trim(' ', '：', ':', '-', '·', '“', '”', '"')
        }.filter { useful(it) && AutoMerchant.key(it) != AutoMerchant.key(merchant) }
            .distinct().take(2).toList().singleOrNull().orEmpty()
    }

    fun payment(merchant: String, raw: String, prefix: String = "[自动抓取] "): String =
        fromProduct(merchant, product(raw, merchant), prefix)

    fun fromProduct(merchant: String, product: String, prefix: String): String = when {
        product.isNotBlank() -> ITEM + product
        merchant.isNotBlank() && !channelOnly(merchant) -> merchant
        else -> prefix
    }

    fun routine(tx: TransactionEntity) = tx.source != TransactionSource.MANUAL.name && payload(tx).startsWith(ROUTINE)
    fun order(tx: TransactionEntity) = tx.source != TransactionSource.MANUAL.name &&
        (payload(tx).startsWith(ORDER) || routine(tx))
    fun orderText(tx: TransactionEntity, label: String) = arrival(tx) + ORDER + label

    private fun investment(text: String): String {
        val name = InvestmentRules.fundName(text).takeIf(::useful)
        val action = when {
            "定投" in text -> if (name == null) "基金定投" else "定投"
            "申购" in text -> if (name == null) "基金申购" else "申购"
            "余额宝转入" in text -> "转入余额宝"
            "零钱通转入" in text -> "转入零钱通"
            "保险" in text -> "保险"
            "养老金" in text -> "养老金"
            "理财" in text -> "理财"
            "基金" in text -> "基金"
            else -> "投资"
        }
        return if (name == null) action else "$name · $action"
    }

    private fun arrival(tx: TransactionEntity) =
        if (tx.source == TransactionSource.BANK_SMS.name && tx.note.startsWith(ARRIVAL)) ARRIVAL else ""

    private fun payload(tx: TransactionEntity) = tx.note.removePrefix(arrival(tx))
    fun learned(tx: TransactionEntity) = tx.source != TransactionSource.MANUAL.name && payload(tx).startsWith(HABIT)
    fun item(tx: TransactionEntity) = tx.source != TransactionSource.MANUAL.name && payload(tx).startsWith(ITEM)

    fun visible(tx: TransactionEntity): String {
        if (tx.source == TransactionSource.MANUAL.name) return tx.note
        val value = payload(tx)
        if (order(tx)) return value.removePrefix(ORDER).removePrefix(ROUTINE)
        if (item(tx) || learned(tx)) return value.removePrefix(HABIT).removePrefix(ITEM)
        if (PendingAmount.isPending(tx)) return value
        // 投资去重仍使用原文，列表与编辑框只显示基金名和操作。
        if (value.startsWith("[投资] ") || value.startsWith("[投资·到达时间] ")) return investment(value)
        val oldBankMessage = arrival(tx).isNotEmpty() && tx.merchant.isBlank() &&
            ("银行】" in value || "尾号****" in value || "人民币" in value)
        val captured = oldHeader.containsMatchIn(value) || oldBankMessage
        if (!captured) return value.takeUnless(::channelOnly).orEmpty()
        val plain = oldHeader.replace(value, "").trim()
        if ("红包" in plain && "领取红包" !in plain) return if ("收到" in plain) "收到红包" else "红包"
        if ("转账" in plain) return if ("收到" in plain || "入账" in plain) "收到转账" else "转账"
        if ("退款" in plain) return "退款"
        if (tx.merchant.isNotBlank() && plain == tx.merchant && !channelOnly(plain)) return plain
        return product(plain).ifBlank { MerchantParser.fromMessage(plain) }
    }

    /** 手工填写、或者自动入账后由用户改写的备注。银行到达时间属于内部信息。 */
    fun writtenMemo(tx: TransactionEntity): Boolean {
        val body = payload(tx).trim()
        return body.isNotEmpty() && body != tx.merchant.trim() && !body.startsWith("[") &&
            !PendingAmount.isPending(tx) && body == visible(tx).trim() &&
            (tx.source == TransactionSource.MANUAL.name || protectedKinds.none { body.startsWith(it) })
    }

    fun afterEdit(tx: TransactionEntity, text: String): String {
        if (text == visible(tx).trim()) return tx.note
        return arrival(tx) + text
    }

    fun fallback(tx: TransactionEntity, category: String): String = when {
        tx.source == TransactionSource.MANUAL.name || category != TransactionCategory.OTHER.displayName -> category
        tx.type == TransactionType.INCOME.name -> "收入"
        else -> "消费"
    }

    fun eligible(tx: TransactionEntity): Boolean =
        tx.type == TransactionType.EXPENSE.name && tx.amountCents > 0 &&
            tx.source != TransactionSource.MANUAL.name && useful(tx.merchant) &&
            tx.category != TransactionCategory.TRANSFER.name && tx.category != TransactionCategory.INVESTMENT.name &&
            payload(tx) == tx.merchant && !PendingAmount.isPending(tx)

    const val ROUTINE_WINDOW = 60L * 86_400_000L
    fun missingShop(tx: TransactionEntity) = tx.merchant.isBlank() && tx.amountCents > 0 &&
        tx.type == TransactionType.EXPENSE.name && tx.category == TransactionCategory.OTHER.name &&
        tx.source in setOf("BANK_SMS", "WECHAT", "ALIPAY") &&
        tx.note.trim() in setOf("[自动抓取]", "[银行短信]", "[无障碍]", "[OCR]", ARRIVAL.trim())

    /** 没有店名时仅提示稳定的重复用途。未知账目、推测、平台提示不作为样本。 */
    fun routineHint(tx: TransactionEntity, history: List<TransactionEntity>): TransactionEntity {
        if (!missingShop(tx)) return tx
        fun minutes(timestamp: Long) = Calendar.getInstance().run {
            timeInMillis = timestamp
            get(Calendar.HOUR_OF_DAY) * 60 + get(Calendar.MINUTE)
        }
        val now = minutes(tx.timestamp)
        val examples = history.asSequence().filter {
            it.timestamp in (tx.timestamp - ROUTINE_WINDOW) until tx.timestamp &&
                it.amountCents == tx.amountCents && it.type == tx.type &&
                (it.source == tx.source || it.source == TransactionSource.MANUAL.name) &&
                it.category != TransactionCategory.INVESTMENT.name && it.category != TransactionCategory.TRANSFER.name &&
                !PendingAmount.isPending(it) && !order(it) && !learned(it) &&
                kotlin.math.abs(minutes(it.timestamp) - now) <= 60
        }.mapNotNull { row ->
            val name = row.merchant.trim().takeIf(::useful)
            val memo = if (writtenMemo(row) || item(row)) visible(row).trim().takeIf(::useful) else null
            val key = name ?: memo ?: return@mapNotNull null
            if (key.length !in 2..20 || key in categoryNames || unreliable.any { it in key }) return@mapNotNull null
            key to timeOfDay(row).first
        }.toList()
        val single = examples.map { it.first }.distinct().singleOrNull() ?: return tx
        if (examples.map { it.second }.distinct().size < 3) return tx
        return tx.copy(note = arrival(tx) + ROUTINE + "可能是" + single)
    }

    private fun timeOfDay(tx: TransactionEntity): Pair<Int, Int> {
        val cal = Calendar.getInstance().apply { timeInMillis = tx.timestamp }
        val slot = when (cal[Calendar.HOUR_OF_DAY]) {
            in 5..9 -> 1
            in 10..13 -> 2
            in 14..16 -> 3
            in 17..20 -> 4
            else -> 5
        }
        return (cal[Calendar.YEAR] * 400 + cal[Calendar.DAY_OF_YEAR]) to slot
    }

    private data class Example(val text: String, val cents: Long, val day: Int, val slot: Int)

    const val LOOKBACK = 180L * 86_400_000L

    /** 只参考同一家店在不同日期明确写过的短备注，近期冲突时保留店名。 */
    fun personalize(tx: TransactionEntity, history: List<TransactionEntity>): TransactionEntity {
        if (!eligible(tx)) return tx
        val slot = timeOfDay(tx).second
        val examples = history.asSequence().filter {
            it.timestamp in (tx.timestamp - LOOKBACK) until tx.timestamp && (tx.id == 0L || tx.id != it.id) &&
                it.merchant.equals(tx.merchant, ignoreCase = true) && it.type == tx.type && it.amountCents > 0 &&
                it.category != TransactionCategory.TRANSFER.name && it.category != TransactionCategory.INVESTMENT.name &&
                writtenMemo(it)
        }.mapNotNull { row ->
            val note = payload(row).trim()
            if (!useful(note) || AutoMerchant.key(note) == AutoMerchant.key(row.merchant) ||
                unreliable.any { it in note } || note in categoryNames
            ) return@mapNotNull null
            val (day, period) = timeOfDay(row)
            Example(note, row.amountCents, day, period)
        }.sortedByDescending { it.day }.take(12).toList()

        fun match(pool: List<Example>, days: Int): String? {
            val recent = pool.take(5)
            val latest = recent.firstOrNull()?.text ?: return null
            if (recent.getOrNull(1)?.text != latest) return null
            val same = recent.filter { it.text == latest }
            if (same.size * 4 < recent.size * 3 || same.distinctBy { it.day }.size < days) return null
            return latest
        }

        val samePrice = examples.filter { it.cents == tx.amountCents }
        val samePeriod = examples.filter { it.slot == slot }
        val exact = samePrice.filter { it.slot == slot }
        val chosen = when {
            exact.distinctBy { it.day }.size >= 2 -> match(exact, 2)
            samePrice.distinctBy { it.day }.size >= 2 -> match(samePrice, 2)
            samePeriod.distinctBy { it.day }.size >= 2 -> match(samePeriod, 2)
            else -> match(examples, 3)
        } ?: return tx
        return tx.copy(note = arrival(tx) + HABIT + chosen)
    }
}

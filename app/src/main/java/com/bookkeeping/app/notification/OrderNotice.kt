package com.bookkeeping.app.notification

import com.bookkeeping.app.data.local.entity.TransactionCategory

/** 只给已入账的付款寻找订单线索。订单本身没有创建账单的权限。 */
internal object OrderNotice {
    private val apps = mapOf(
        "com.sankuai.meituan" to "美团", "com.sankuai.meituan.takeoutnew" to "美团外卖",
        "me.ele" to "饿了么", "com.taobao.taobao" to "淘宝", "com.tmall.wireless" to "天猫",
        "com.jingdong.app.mall" to "京东", "com.xunmeng.pinduoduo" to "拼多多",
        "com.xingin.xhs" to "小红书", "com.sankuai.mall" to "小象超市",
        "com.taobao.idlefish" to "闲鱼", "com.wudaokou.hippo" to "盒马",
        "com.dmall.framework" to "多点", "com.luckin.client" to "瑞幸咖啡",
    )
    fun supports(pkg: String) = pkg in apps

    private val confirmed = Regex("""支付成功|已成功支付|已完成支付|付款成功|已付款|已支付|支付完成|商家已接单|商户已接单|已成功接单|下单成功|订单已支付|订单付款成功""")
    private val reject = Regex("""待付款|待支付|待收款|未付款|未支付|未完成|支付失败|付款失败|待发货提醒|支付超时|退款|退货|退单|取消|发货成功|已送达|已发货|验证码|付款码|卡号|密码|返现|免单|抢券|红包|优惠券|立减|赢取|可得|最高省|再买|再下|领取|广告|物流|快递|尾款|预售|拼团中|拼单中""")
    private val paid = Regex("""(?:实付(?:金额)?|支付金额|付款金额|已付金额|支付成功[！!，,。 ]*金额|合计实付|已支付|已付款|成功支付|支付成功|付款成功|实际支付|本次支付|扣款金额)\s*(?:为|[:：])?\s*(?:[¥￥]\s*)?(\d{1,9}(?:\.\d{1,2})?)(?![\d.])\s*(?:元|[，,。\n]|$)""")
    private val noPrice = Regex("""支付成功|付款成功|已成功支付|订单已支付|商家已接单|商户已接单""")
    private val currency = Regex("""[¥￥]\s*\d|\d\s*元|实付金额|支付金额|付款金额""")
    private val orderedAt = Regex("""(?:您|你)在[「“【]?([^，,。\n\r」”】]{2,34}?)[」”】]?(?:的订单|下单|购买|已下单|已支付)""")
    private val accepted = Regex("""[「“【]([^」”】\n]{2,36})[」”】]\s*(?:商家)?已接单""")

    fun parse(pkg: String, title: String?, text: String?, at: Long): Receipt? {
        val platform = apps[pkg] ?: return null
        val body = (title.orEmpty().trim() + "\n" + text.orEmpty().trim()).trim().take(2048).withoutAmountGrouping()
        if (body.isBlank() || reject.containsMatchIn(body) || !confirmed.containsMatchIn(body)) return null
        val amounts = paid.findAll(body).mapNotNull {
            runCatching { it.groupValues[1].toBigDecimal().movePointRight(2).longValueExact() }.getOrNull()
        }.distinct().take(2).toList()
        val cents = amounts.singleOrNull()
        if (amounts.size > 1 || cents == null && currency.containsMatchIn(body) || cents != null && cents <= 0L) return null
        if (cents == null && !noPrice.containsMatchIn(body)) return null
        val shops = (orderedAt.findAll(body) + accepted.findAll(body))
            .map { MerchantParser.merchantName(it.groupValues[1]) }.plus(MerchantParser.fromMessage(body))
            .filter { it.isNotBlank() && it != platform }.distinct().take(2).toList()
        if (shops.size > 1) return null
        val shop = shops.singleOrNull().orEmpty()
        val item = PurchaseNote.product(body, shop)
        val category = when {
            "美团买药" in body || "药品订单" in body -> TransactionCategory.HEALTH
            "超市" in body || "便利店" in body || "闪购" in body -> TransactionCategory.SHOPPING
            "外卖" in body || platform in listOf("饿了么", "美团外卖") -> TransactionCategory.FOOD
            platform == "瑞幸咖啡" -> TransactionCategory.SNACK_DRINK
            platform == "美团" -> TransactionCategory.OTHER
            else -> TransactionCategory.SHOPPING
        }
        val label = when {
            platform == "美团" && category == TransactionCategory.FOOD -> "美团外卖"
            platform == "美团" && "闪购" in body -> "美团闪购"
            platform == "美团" && category == TransactionCategory.HEALTH -> "美团买药"
            else -> platform + "订单"
        }
        return Receipt(at, cents, shop = shop, product = item, label = label, category = category)
    }
}

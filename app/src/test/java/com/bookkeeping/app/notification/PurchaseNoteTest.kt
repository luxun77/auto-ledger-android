package com.bookkeeping.app.notification

import com.bookkeeping.app.data.local.entity.TransactionEntity
import com.bookkeeping.app.notification.accessibility.AlipayPaymentSuccessExtractor
import com.bookkeeping.app.notification.accessibility.WechatPaymentSuccessExtractor
import com.bookkeeping.app.notification.ocr.OcrTextParser
import java.util.Calendar
import org.junit.Assert.*
import org.junit.Test

class PurchaseNoteTest {
    private val day = 86_400_000L
    private val shop = "瑞幸咖啡"
    private val now = Calendar.getInstance().apply { set(2026, Calendar.JANUARY, 15, 8, 10, 0) }.timeInMillis
    private val order = TransactionEntity(amountCents = 1880, type = "EXPENSE", category = "SNACK_DRINK",
        merchant = shop, note = shop, source = "WECHAT", timestamp = now)
    private fun past(days: Int, memo: String = "冰拿铁") =
        order.copy(timestamp = now - days * day, source = "MANUAL", note = memo)
    private val habitual = listOf(past(1), past(2).copy(source = "WECHAT"))
    private fun parse(text: String) =
        NotificationParser.parse(OcrTextParser.PKG_WECHAT, "微信支付", text, now)!!

    @Test fun repeatedUserMemosAreUsedForTheSameShop() {
        val tx = PurchaseNote.personalize(order, habitual)
        assertTrue(PurchaseNote.learned(tx))
        assertEquals("冰拿铁", PurchaseNote.visible(tx))
        assertEquals(order, tx.copy(note = shop))
        assertEquals(tx.note, PurchaseNote.afterEdit(tx, "冰拿铁"))
        assertEquals("燕麦拿铁", PurchaseNote.afterEdit(tx, "燕麦拿铁"))
        assertEquals("冰拿铁", PurchaseNote.visible(PurchaseNote.personalize(order, listOf(
            past(1), past(2).copy(amountCents = 1990)
        ))))
    }

    @Test fun weakOrAmbiguousEvidenceLeavesTheMerchantAlone() {
        val bad = listOf(
            listOf(past(1)), listOf(past(1), past(1)), listOf(past(1), past(181)),
            listOf(past(1), past(2, "美式"), past(3)),
            listOf(past(1), past(2).copy(merchant = "瑞幸咖啡（火车站店）")),
            listOf(past(1), past(2).copy(type = "INCOME")),
            listOf(past(1), past(2).copy(category = "TRANSFER")),
            listOf(past(1), past(0)), listOf(past(1), past(-1)),
        )
        for (rows in bad) assertEquals(order, PurchaseNote.personalize(order, rows))
        for (label in listOf("微信支付", "零食饮品", "今天的午饭", "卡号123456", "扫码消费", "转账给朋友")) {
            assertEquals(order, PurchaseNote.personalize(order, habitual.map { it.copy(note = label) }))
        }
    }

    @Test fun generatedMemosCannotTrainThemselves() {
        val guessed = PurchaseNote.personalize(order, habitual)
        val fromItem = order.copy(note = PurchaseNote.payment(shop, "商品：冰拿铁"))
        for (generated in listOf(guessed, fromItem)) {
            assertEquals(order, PurchaseNote.personalize(order, listOf(past(2), generated.copy(timestamp = now - day))))
        }
        assertEquals("冰拿铁", PurchaseNote.visible(PurchaseNote.personalize(order, listOf(
            past(2), past(1).copy(source = "BANK_SMS", note = PurchaseNote.ARRIVAL + "冰拿铁")
        ))))
    }

    @Test fun productsBeatHabitAndKeepTheShop() {
        val actual = parse("向瑞幸咖啡付款18.80元，商品说明：燕麦拿铁 订单号：123456789")
        assertEquals(shop, actual.merchant)
        assertTrue(PurchaseNote.item(actual))
        assertEquals("燕麦拿铁", PurchaseNote.visible(PurchaseNote.personalize(actual, habitual)))
        val page = "支付成功\n¥18.80\n收款方：瑞幸咖啡\n商品名称\n燕麦拿铁\n支付方式：零钱"
        for (tx in listOf(WechatPaymentSuccessExtractor().extract(page)!!,
            AlipayPaymentSuccessExtractor().extract(page)!!, OcrTextParser.parse(OcrTextParser.PKG_WECHAT, page)!!)) {
            assertEquals("燕麦拿铁", PurchaseNote.visible(tx))
            assertEquals(shop, tx.merchant)
        }
    }

    @Test fun latePaymentDetailsReplaceOnlyAutomaticMemos() {
        val actual = parse("向瑞幸咖啡付款18.80元，商品说明：燕麦拿铁")
        val guessed = PurchaseNote.personalize(order, habitual)
        assertEquals("燕麦拿铁", PurchaseNote.visible(AutoMerchant.supplement(guessed, actual)!!))
        assertNull(AutoMerchant.supplement(guessed.copy(note = "给朋友带的"), actual))
        assertNull(AutoMerchant.supplement(guessed, actual.copy(merchant = "另一家店")))
        val lateShop = AutoMerchant.supplement(parse("已支付¥18.80，点此查看详情"), order)!!
        assertEquals("冰拿铁", PurchaseNote.visible(PurchaseNote.personalize(lateShop, habitual)))
        val noShop = actual.copy(merchant = "")
        assertEquals("燕麦拿铁", PurchaseNote.visible(AutoMerchant.supplement(noShop, order)!!))
    }

    @Test fun avoidBoilerplateAndSensitiveFields() {
        val missing = parse("已支付¥22.00，点此查看详情")
        assertFalse(missing.note.contains("查看"))
        assertEquals("", PurchaseNote.visible(missing))
        assertEquals("消费", PurchaseNote.fallback(missing, "其他"))
        val legacy = missing.copy(note = "[自动抓取] 微信支付 已支付¥22.00，点此查看详情")
        assertEquals("", PurchaseNote.visible(legacy))
        assertEquals(legacy.note, PurchaseNote.afterEdit(legacy, ""))
        assertEquals("", PurchaseNote.visible(missing.copy(note = "微信支付 已支付¥12.00")))
        assertEquals("微信支付", PurchaseNote.visible(past(1, "微信支付")))
        for (s in listOf("商品名称：微信支付", "商品：商家收款", "商品：验证码123456", "商品：支付成功",
            "商品：A12345678", "商品：冰拿铁\n商品：三明治", "商品：瑞幸咖啡", "商品：点击查看详情")) {
            assertEquals(s, "", PurchaseNote.product(s, shop))
        }
    }

    @Test fun bankArrivalMarkerSurvivesDisplayAndChanges() {
        val tx = SmsParser.parse(null, "【招商银行】您的账户在瑞幸咖啡消费人民币18.80元，商品说明：厚乳拿铁", now)!!
        assertTrue(tx.note.startsWith(PurchaseNote.ARRIVAL))
        assertEquals("厚乳拿铁", PurchaseNote.visible(tx))
        assertEquals(PurchaseNote.ARRIVAL + "买咖啡", PurchaseNote.afterEdit(tx, "买咖啡"))
        val edited = tx.copy(merchant = "", note = PurchaseNote.ARRIVAL + "买咖啡")
        assertEquals("买咖啡", PurchaseNote.visible(edited))
        assertTrue(PurchaseNote.writtenMemo(edited))
        assertFalse(PurchaseNote.writtenMemo(tx))
        assertFalse(PurchaseNote.writtenMemo(order))
        assertNull(AutoMerchant.supplement(edited, tx))
    }

    @Test fun investmentDisplayKeepsOriginalDeduplicationData() {
        val tx = order.copy(category = "INVESTMENT", merchant = "",
            note = "[投资] 支付宝 基金定投扣款成功消息通知 你的基金示例宽基100指数(QDII)A定投成功")
        assertEquals("示例宽基100指数(QDII)A · 定投", PurchaseNote.visible(tx))
        assertEquals(tx.note, PurchaseNote.afterEdit(tx, PurchaseNote.visible(tx)))
        assertEquals("基金定投", PurchaseNote.visible(tx.copy(note = "[投资·到达时间] 基金定投扣款成功消息通知")))
    }

    @Test fun noGuessForSpecialTransactionsOrUnknownVendors() {
        for (tx in listOf(order.copy(merchant = "", note = ""), order.copy(type = "INCOME"),
            order.copy(category = "INVESTMENT"), order.copy(category = "TRANSFER"), order.copy(source = "MANUAL"),
            order.copy(amountCents = 0), order.copy(merchant = "美团", note = "美团"), order.copy(note = "自填内容"))) {
            assertFalse(PurchaseNote.eligible(tx))
        }
    }
}

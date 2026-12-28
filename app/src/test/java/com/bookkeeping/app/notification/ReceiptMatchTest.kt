package com.bookkeeping.app.notification

import com.bookkeeping.app.data.local.entity.TransactionEntity
import com.bookkeeping.app.notification.ocr.OcrTextParser
import org.junit.Assert.*
import org.junit.Test
import java.util.Calendar

class ReceiptMatchTest {
    private val at = Calendar.getInstance().run {
        clear()
        set(2024, Calendar.MAY, 16, 9, 30, 0)
        timeInMillis
    }
    private val order = "com.sankuai.meituan"
    private val tx = TransactionEntity(id = 1, amountCents = 500, type = "EXPENSE",
        category = "OTHER", note = "[自动抓取] ", source = "WECHAT", timestamp = at)
    private val receipt = Receipt(at, 500, "WECHAT", "云朵面馆", "牛肉面")

    @Test fun paidAdIsNotAGift() {
        val paid = NotificationParser.parse(OcrTextParser.PKG_ALIPAY, "支付宝",
            "你有一笔1,234.56元的支出，点击领取红包", at)!!
        assertEquals(123456, paid.amountCents)
        assertEquals("EXPENSE", paid.type)
        assertEquals("OTHER", paid.category)
        assertEquals("", PurchaseNote.visible(paid))
        val gift = NotificationParser.parse(OcrTextParser.PKG_WECHAT, "微信支付", "已支付¥20.00，发出红包", at)!!
        assertEquals("红包", gift.note)
        assertEquals("TRANSFER", gift.category)
    }

    @Test fun bankFieldsAndNotificationExpansion() {
        assertEquals("美宜佳南门店", MerchantParser.fromMessage("交易商户：财付通-微信支付-美宜佳南门店，交易金额5元"))
        assertEquals("全家便利店", MerchantParser.fromMessage("交易商户：全家便利店，消费5元"))
        val parts = listOf("交易对方：罗森便利店", "商品名称：鲜牛奶", "支付成功10元，收款方：另一家")
        val enriched = PaymentDetails.complete(tx, parts)
        assertEquals("罗森便利店", enriched.merchant)
        assertEquals("鲜牛奶", PurchaseNote.visible(enriched))
        assertEquals("SHOPPING", enriched.category)
        assertEquals(tx, PaymentDetails.complete(tx, listOf("收款方：一家店","收款方：另一家店")))
        assertEquals(tx, PaymentDetails.complete(tx, listOf("支付成功9元，商家：云朵面馆")))
    }

    @Test fun matchesOrderAndPaymentInEitherOrder() {
        for (lag in listOf(-7000, 2000, 60000)) {
            val hint = OrderNotice.parse(order, "美团外卖支付成功",
                "您在云朵面馆的订单已支付，实付￥5.00，商品：牛肉面", at + lag)!!
            assertEquals(500, hint.cents!!)
            assertEquals("云朵面馆", hint.shop)
            val result = ReceiptMatch.plan(listOf(tx), listOf(hint)).single().after
            assertEquals(tx.copy(category = "FOOD", merchant = "云朵面馆", note = "[商品] 牛肉面"), result)
            assertTrue(ReceiptMatch.plan(listOf(result), listOf(hint)).isEmpty())
        }
    }

    @Test fun ecommerceAndBankShadowPreserveTimeAndDirection() {
        val hint = OrderNotice.parse("com.taobao.taobao", "付款成功",
            "商品名称：帆布背包，实付金额：128.00元", at + 2000)!!
        val bank = tx.copy(amountCents = 12800, source = "BANK_SMS", note = PurchaseNote.ARRIVAL)
        val after = ReceiptMatch.plan(listOf(bank), listOf(hint)).single().after
        assertEquals(bank.copy(note = PurchaseNote.ARRIVAL + "[商品] 帆布背包", category = "SHOPPING"), after)
        assertTrue(ReceiptMatch.plan(listOf(bank), listOf(hint.copy(cents = 12801))).isEmpty())
        assertTrue(ReceiptMatch.plan(emptyList(), listOf(hint)).isEmpty())
    }

    @Test fun noFalseOrderFromShippingOrMarketing() {
        for (text in listOf("优惠券5元", "订单已发货", "支付成功实付5元，退款成功",
            "下单成功，订单待支付", "已付款，实付5元，支付金额8元", "下单成功最高省5元", "付款成功，领取红包",
            "支付成功，实付0.00元", "付款成功，实际金额20元", "验证码1234，请勿透露", "账单支付失败")) {
            assertNull(text, OrderNotice.parse(order, "美团", text, at))
        }
        assertNull(OrderNotice.parse("com.some.random.app", "已支付", "实付5.00元", at))
    }

    @Test fun weakOrderIsOnlyAHintForOneNearbyPurchase() {
        val r = OrderNotice.parse(order, "美团外卖", "商家已接单", at + 2000)!!
        val possible = ReceiptMatch.plan(listOf(tx), listOf(r)).single().after
        assertEquals(tx, possible.copy(note = tx.note))
        assertEquals("可能是美团外卖", PurchaseNote.visible(possible))
        assertFalse(PurchaseNote.writtenMemo(possible))
        val accurate = ReceiptMatch.plan(listOf(possible), listOf(receipt)).single().after
        assertEquals("牛肉面", PurchaseNote.visible(accurate))
        assertTrue(ReceiptMatch.plan(listOf(tx), listOf(r.copy(at = at + 9000))).isEmpty())
        assertTrue(ReceiptMatch.plan(listOf(tx, tx.copy(id = 2, amountCents = 300)), listOf(r)).isEmpty())
    }

    @Test fun rejectsAmbiguityAndPreservesEdits() {
        val fixtures = listOf(tx.copy(source = "MANUAL"), tx.copy(source = "ALIPAY"), tx.copy(note = "给同学带饭"),
            tx.copy(note = ""), tx.copy(category = "TRANSFER"), tx.copy(type = "INCOME"), tx.copy(category = "INVESTMENT"),
            tx.copy(timestamp = at - 95000), tx.copy(merchant = "另一家店", note = "另一家店"))
        for (other in fixtures) assertTrue(ReceiptMatch.plan(listOf(other), listOf(receipt)).isEmpty())
        assertTrue(ReceiptMatch.plan(listOf(tx, tx.copy(id = 2)), listOf(receipt)).isEmpty())
        assertTrue(ReceiptMatch.plan(listOf(tx), listOf(receipt, receipt.copy(shop = "另一家"))).isEmpty())
        val editedCategory = tx.copy(category = "SHOPPING")
        assertEquals("SHOPPING", ReceiptMatch.plan(listOf(editedCategory), listOf(receipt)).single().after.category)
    }

    @Test fun paymentDetailRequiresActualTimeAndCompletedExpense() {
        val body = "账单详情\n云朵面馆\n-5.00\n支付成功\n支付时间\n2024年05月16日 09:30:00\n商品说明\n牛肉面\n支付方式\n零钱"
        val parsed = ReceiptPage.parse(OcrTextParser.PKG_WECHAT, body)!!
        assertEquals(receipt, parsed)
        assertNull(ReceiptPage.parse(OcrTextParser.PKG_WECHAT, body + "\n已退款"))
        assertNull(ReceiptPage.parse(OcrTextParser.PKG_WECHAT, body + "\n-6.00"))
        assertNull(ReceiptPage.parse(OcrTextParser.PKG_WECHAT, body.replace("账单详情", "聊天记录")))
        assertNull(ReceiptPage.parse("other.app", body))
    }

    @Test fun lateWalletReceiptDoesNotEraseAnOrderFromTheBankRecord() {
        val bank = tx.copy(source = "BANK_SMS", note = PurchaseNote.ARRIVAL)
        val order = Receipt(at, 500L, label = "淘宝订单")
        val hinted = ReceiptMatch.plan(listOf(bank), listOf(order)).single().after
        val merged = AutoMerchant.supplement(tx, hinted)!!
        assertEquals("淘宝订单", PurchaseNote.visible(merged))
        assertFalse(merged.note.contains("到达时间"))
        assertNull(AutoMerchant.supplement(tx.copy(note = "手填"), hinted))
        assertNull(AutoMerchant.supplement(tx.copy(amountCents = 501), hinted))
    }

    @Test fun paymentPageDropsPromotionalRedPacketsButKeepsTheSale() {
        val screen = "付款成功\n¥23.00\n收款方：光谷面馆\n点击领取红包"
        val result = OcrTextParser.parse(OcrTextParser.PKG_WECHAT, screen)!!
        assertEquals("FOOD", result.category)
        assertEquals("光谷面馆", result.merchant)
        assertEquals("家佳便利店", MerchantParser.fromMessage("商户名称为家佳便利店，支付金额5.00元"))
    }

    @Test fun noPriceOrderWithAShopIsExplicitlyUncertain() {
        val hint = OrderNotice.parse(order, "商家已接单", "您在春风小馆的订单正在制作", at)!!
        val possible = ReceiptMatch.plan(listOf(tx), listOf(hint)).single().after
        assertEquals("可能是春风小馆", PurchaseNote.visible(possible))
        assertEquals("", possible.merchant)
        assertEquals("OTHER", possible.category)
        assertNull(OrderNotice.parse(order, "支付成功", "您在甲乙店的订单已支付，您在丙丁店的订单已支付", at))
    }

    @Test fun threeDayPatternIsOnlyAnEstimateAndCanBeReplaced() {
        fun sample(days: Int) = tx.copy(id = 10L + days, merchant = "东门便利店",
            note = "东门便利店", category = "SHOPPING", timestamp = at - days * 86_400_000L)
        val rows = listOf(sample(1), sample(2), sample(3))
        val hint = PurchaseNote.routineHint(tx, rows)
        assertEquals("可能是东门便利店", PurchaseNote.visible(hint))
        assertEquals(tx, hint.copy(note = tx.note))
        assertEquals(tx, PurchaseNote.routineHint(tx, rows.take(2) + sample(1)))
        assertEquals(tx, PurchaseNote.routineHint(tx, rows.take(2) + sample(65)))
        assertEquals(tx, PurchaseNote.routineHint(tx, rows.take(2) + hint.copy(timestamp = sample(4).timestamp)))
        assertEquals(tx, PurchaseNote.routineHint(tx, rows + sample(4).copy(merchant = "另一家店")))
        assertEquals(tx, PurchaseNote.routineHint(tx, rows.take(2) + sample(4).copy(amountCents = 501)))
        assertEquals(tx, PurchaseNote.routineHint(tx, rows.take(2) + sample(4).let { it.copy(timestamp = it.timestamp + 7200000) }))
        assertEquals("云朵面馆", ReceiptMatch.plan(listOf(hint), listOf(receipt)).single().after.merchant)
    }
}

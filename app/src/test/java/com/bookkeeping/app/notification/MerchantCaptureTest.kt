package com.bookkeeping.app.notification

import com.bookkeeping.app.notification.accessibility.AlipayPaymentSuccessExtractor
import com.bookkeeping.app.notification.accessibility.WechatPaymentSuccessExtractor
import com.bookkeeping.app.notification.accessibility.WechatTransferExtractor
import com.bookkeeping.app.notification.accessibility.WechatTransferOutExtractor
import com.bookkeeping.app.notification.ocr.OcrTextParser
import org.junit.Assert.*
import org.junit.Test

class MerchantCaptureTest {
    private fun parse(text: String, pkg: String = OcrTextParser.PKG_WECHAT) =
        NotificationParser.parse(pkg, if (pkg == OcrTextParser.PKG_WECHAT) "微信支付" else "支付宝", text, 12345)

    @Test fun directedPaymentKeepsBranchAndExactCents() {
        val tx = parse("向 瑞幸咖啡（国贸2店） 付款 19.99 元")!!
        assertEquals(1999L, tx.amountCents)
        assertEquals("EXPENSE", tx.type)
        assertEquals("瑞幸咖啡（国贸2店）", tx.merchant)
        assertEquals(tx.merchant, tx.note)
        assertEquals("SNACK_DRINK", tx.category)
    }

    @Test fun recipientLabelDoesNotReversePaymentDirection() {
        val tx = parse("已支付¥8.20，收款方：7-Eleven（中山路店），支付方式：银行卡", OcrTextParser.PKG_ALIPAY)!!
        assertEquals("EXPENSE", tx.type)
        assertEquals("7-Eleven（中山路店）", tx.note)
        assertEquals("SHOPPING", tx.category)
        assertEquals("INCOME", parse("小王向你付款 8.20元")!!.type)
        assertEquals("INCOME", parse("收款 8.20元")!!.type)
    }

    @Test fun expandedDetailsAndMultiWordStore() {
        assertEquals("Manner Coffee", parse("已支付¥22.00\n商家名称：Manner Coffee\n订单号：1234567890")!!.note)
        assertEquals("全家便利店", parse("付款给全家便利店12.30元")!!.note)
        assertEquals("小王", parse("收到 小王 的转账 12.00元")!!.merchant)
        assertEquals("麦当劳", parse("已支付¥11.00 - 麦当劳")!!.merchant)
    }

    @Test fun noGuessFromReminderOrUnknown() {
        assertEquals("", parse("已支付¥22.00，点此查看详情")!!.merchant)
        assertEquals("", parse("已支付¥22.00，收款方：微信支付")!!.merchant)
        assertEquals("", parse("已支付¥1.00，商户名称：1234567890123")!!.merchant)
        assertNull(parse("付款失败，向麦当劳付款 12.00元"))
        assertNull(parse("余额不足30.00元"))
        assertNull(parse("验证码 123456，支付金额 10元"))
        assertEquals("", MerchantParser.fromMessage("向星巴克付款12元\n向瑞幸咖啡付款12元"))
    }

    @Test fun pageAndOcrUseSameLabels() {
        val text = "支付成功\n¥19.99\n收款方\n瑞 幸 咖 啡（国贸2店）\n付款方式\n银行卡(1234)\n完成"
        val wechat = WechatPaymentSuccessExtractor().extract(text)!!
        val alipay = AlipayPaymentSuccessExtractor().extract(text)!!
        val ocr = OcrTextParser.parse(OcrTextParser.PKG_WECHAT, text)!!
        for (tx in listOf(wechat, alipay, ocr)) {
            assertEquals("瑞幸咖啡（国贸2店）", tx.note)
            assertEquals(1999L, tx.amountCents)
            assertEquals("EXPENSE", tx.type)
        }
        assertEquals("全家便利店", MerchantParser.fromPaymentPage("支付成功\n全家便利店\n¥22.00\n完成"))
        assertEquals("", MerchantParser.fromPaymentPage("支付成功\n￥22.00\n银行卡\n查看详情\n完成"))
        assertEquals("", MerchantParser.fromPaymentPage("支付成功\n请输入支付密码\n收款方：麦当劳"))
        assertNull(OcrTextParser.parse(OcrTextParser.PKG_WECHAT, "支付成功\n请输入支付密码\n¥1.00"))
    }

    @Test fun bankMerchantKeepsTimeMarker() {
        val tx = SmsParser.parse(null, "【招商银行】您尾号1234的账户在星巴克消费人民币19.99元，余额20元", 1000)!!
        assertEquals(1999L, tx.amountCents)
        assertEquals("星巴克", tx.merchant)
        assertTrue(tx.note.contains("到达时间"))
        assertFalse(tx.note.contains("1234"))
        assertEquals("SNACK_DRINK", tx.category)
    }

    @Test fun lateMerchantSupplementsSameRecordOnly() {
        val first = parse("已支付¥22.00，点此查看详情")!!.copy(id = 42)
        val later = parse("向星巴克付款22元")!!.copy(timestamp = 18000)
        val result = AutoMerchant.supplement(first, later)!!
        assertEquals(first.copy(merchant = "星巴克", note = "星巴克", category = "SNACK_DRINK"), result)
        assertNull(AutoMerchant.supplement(first.copy(note = "和同事聚餐"), later))
        assertNull(AutoMerchant.supplement(first.copy(note = ""), later))
        assertNull(AutoMerchant.supplement(first.copy(source = "MANUAL"), later))
        assertNull(AutoMerchant.supplement(first.copy(type = "INCOME"), later))
        assertNull(AutoMerchant.supplement(first.copy(category = "INVESTMENT"), later))
        assertNull(AutoMerchant.supplement(first, later.copy(source = "ALIPAY")))
        assertNull(AutoMerchant.supplement(first, later.copy(amountCents = 2000)))
        assertNull(AutoMerchant.supplement(result, later.copy(merchant = "全家")))
        assertTrue(AutoMerchant.different(result, later.copy(merchant = "全家")))
        assertEquals("星巴克", AutoMerchant.supplement(first, later.copy(source = "BANK_SMS"))!!.note)
    }

    @Test fun preservesNamesAndRejectsUnconfirmedAmounts() {
        assertEquals("新城便利店", parse("已支付¥22.00 新城便利店")!!.note)
        assertEquals("星巴克", parse("已支付12.00元给星巴克")!!.note)
        assertEquals("麦当劳", MerchantParser.fromPaymentPage("支付成功\n收款方：\n麦当劳\n已完成"))
        assertEquals("", parse("已支付¥22.00 点击查看详情")!!.merchant)
        assertNull(parse("请向商户付款 12.00元"))
        assertNull(SmsParser.parse(null, "【招商银行】验证码123456，即将支付人民币100元", 1000))
    }

    @Test fun sharingLogOmitsOldRawMessagesAndNames() {
        val original = "[12-02 11:11:11] NOTIF pkg=test title=示例 text=私密第一行\n私密第二行\n" +
            "[12-02 11:11:12] SMS from=95555 body=私密短信\n" +
            "[12-02 11:11:13] amount=1234 merchant=私密商家"
        val shared = DiagnosticLog.sanitizeForShare(original)
        assertFalse(shared.contains("私密"))
        assertTrue(shared.contains("amount=1234"))
    }

    @Test fun handlesAmountsWithThousandsSeparators() {
        assertEquals(123456L, parse("已支付¥1,234.56，收款方：国贸商场")!!.amountCents)
        assertEquals(123456L, SmsParser.parse(null, "【招商银行】消费人民币1,234.56元", 0)!!.amountCents)
        val page = "支付成功\n¥1,234.56\n收款方：国贸商场"
        assertEquals(123456L, WechatPaymentSuccessExtractor().extract(page)!!.amountCents)
        assertEquals(123456L, OcrTextParser.parse(OcrTextParser.PKG_WECHAT, page)!!.amountCents)
    }

    @Test fun pendingTransfersAreNotReceipts() {
        assertNull(WechatTransferExtractor().extract("转账\n待确认收款\n¥22.00"))
        assertNull(WechatTransferOutExtractor().extract("转账给小明\n转账金额\n¥22.00"))
    }
}

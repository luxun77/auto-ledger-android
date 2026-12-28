package com.bookkeeping.app.notification

import com.bookkeeping.app.data.local.entity.TransactionCategory
import com.bookkeeping.app.notification.ocr.OcrTextParser
import org.junit.Assert.*
import org.junit.Test

class SnackCategoryTest {
    @Test fun specialistShopsAndBranches() {
        listOf("瑞幸咖啡（国贸2店）", "霸王茶姬", "Manner Coffee", "星巴克", "蜜雪冰城", "赵一鸣零食",
            "良品铺子", "茶百道", "三只松鼠", "零食很忙", "楼下奶茶店", "小李炒货", "luckin coffee")
            .forEach { assertEquals(it, TransactionCategory.SNACK_DRINK, CategoryClassifier.classify(it)) }
    }

    @Test fun preserveMealsAndMixedMerchants() {
        assertEquals(TransactionCategory.FOOD, CategoryClassifier.classify("兰州拉面"))
        assertEquals(TransactionCategory.FOOD, CategoryClassifier.classify("沙县小吃"))
        assertEquals(TransactionCategory.FOOD, CategoryClassifier.classify("肯德基"))
        assertEquals(TransactionCategory.SHOPPING, CategoryClassifier.classify("Costco"))
        assertEquals(TransactionCategory.SHOPPING, CategoryClassifier.classify("全家便利店"))
        assertEquals(TransactionCategory.SHOPPING, CategoryClassifier.classify("京东", "购买咖啡机"))
        assertEquals(TransactionCategory.SNACK_DRINK, CategoryClassifier.classify("全家便利店", "商品：薯片"))
    }

    @Test fun deliveryCanNameTheShopButMealCombosStayMeals() {
        assertEquals(TransactionCategory.SNACK_DRINK, CategoryClassifier.classify("美团外卖", "商户：喜茶"))
        assertEquals(TransactionCategory.SNACK_DRINK, CategoryClassifier.classify("饿了么", "霸王茶姬"))
        assertEquals(TransactionCategory.FOOD, CategoryClassifier.classify("肯德基", "鸡腿堡套餐 + 可口可乐"))
        assertEquals(TransactionCategory.TRANSPORT, CategoryClassifier.classify("美团单车", "星巴克门口停车点"))
    }

    @Test fun incomingPaymentDetailsChangeCategoryAndKeepNote() {
        val old = NotificationParser.parse(OcrTextParser.PKG_WECHAT, "微信支付", "已支付¥18.80", 1000)!!
        val later = NotificationParser.parse(OcrTextParser.PKG_WECHAT, "微信支付", "向古茗付款18.80元", 2000)!!
        val updated = AutoMerchant.supplement(old, later)!!
        assertEquals("古茗", updated.note)
        assertEquals("SNACK_DRINK", updated.category)
        assertEquals(1880L, updated.amountCents)
    }

    @Test fun alipayAndBankKeepMerchant() {
        val alipay = NotificationParser.parse(OcrTextParser.PKG_ALIPAY, "支付宝", "向零食很忙付款32.50元", 1000)!!
        val bank = SmsParser.parse(null, "【招商银行】您在喜茶消费人民币15.00元", 2000)!!
        assertEquals("SNACK_DRINK", alipay.category)
        assertEquals("零食很忙", alipay.note)
        assertEquals("SNACK_DRINK", bank.category)
        assertEquals("喜茶", bank.merchant)
    }
}

package com.bookkeeping.app.notification

import java.util.Calendar
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

// 银行通知/短信正文里的交易时间解析（v10 新增）。
// 使用虚构日期、金额与卡尾号模拟农行通知。
// 「您尾号为0000的农行借记卡于12月10日09:30发生一笔支出12.34元，详情请点击」
class SmsParserTimeTest {

    private val yearNow: Int = Calendar.getInstance().get(Calendar.YEAR)

    private fun at(year: Int, month: Int, day: Int, hour: Int, minute: Int): Long {
        val cal = Calendar.getInstance().apply {
            clear()
            set(year, month - 1, day, hour, minute, 0)
        }
        return cal.timeInMillis
    }

    @Test
    fun abcBankNotificationParsesTransactionTime() {
        val arrival = at(yearNow, 12, 10, 9, 30) + 37_000L
        val body = "您尾号为0000的农行借记卡于12月10日09:30发生一笔支出12.34元，详情请点击"
        assertEquals(at(yearNow, 12, 10, 9, 30), SmsParser.parseTransactionTime(body, arrival))
    }

    @Test
    fun icbcSmsWithShiFenParsesTransactionTime() {
        val arrival = at(yearNow, 6, 15, 18, 30) + 20_000L
        val body = "【工商银行】您尾号1234的工银信用卡，于06月15日18时30分消费人民币25.00元，余额1234.56元"
        assertEquals(at(yearNow, 6, 15, 18, 30), SmsParser.parseTransactionTime(body, arrival))
    }

    @Test
    fun explicitYearIsUsed() {
        val arrival = at(yearNow, 12, 10, 9, 30) + 10_000L
        val body = "您尾号为0000的农行借记卡于" + yearNow + "年12月10日09:30发生一笔支出12.34元"
        assertEquals(at(yearNow, 12, 10, 9, 30), SmsParser.parseTransactionTime(body, arrival))
    }

    @Test
    fun fallsBackWhenNoTimeInText() {
        val arrival = at(yearNow, 12, 10, 9, 30) + 5_000L
        val body = "您尾号为0000的农行借记卡发生一笔支出12.34元，详情请点击"
        assertEquals(arrival, SmsParser.parseTransactionTime(body, arrival))
    }

    @Test
    fun fallsBackWhenOnlyDateWithoutClock() {
        val arrival = at(yearNow, 12, 10, 9, 30)
        val body = "您尾号为0000的农行借记卡账单日12月25日，本期支出12.34元"
        assertEquals(arrival, SmsParser.parseTransactionTime(body, arrival))
    }

    @Test
    fun fallsBackWhenTimeIsTooOld() {
        val arrival = at(yearNow, 12, 10, 9, 30)
        val body = "您尾号为0000的农行借记卡于12月01日09:30发生一笔支出12.34元"
        assertEquals(arrival, SmsParser.parseTransactionTime(body, arrival))
    }

    @Test
    fun fallsBackWhenTimeIsInFuture() {
        val arrival = at(yearNow, 12, 10, 9, 30)
        val body = "您尾号为0000的农行借记卡于12月31日09:30发生一笔支出12.34元"
        assertEquals(arrival, SmsParser.parseTransactionTime(body, arrival))
    }

    // ===== v11：时间戳可靠性 =====

    @Test
    fun noTimeInBodyIsUnreliableAndKeepsArrivalTime() {
        val arrival = at(yearNow, 12, 10, 9, 30) + 5_000L
        val body = "您尾号为0000的农行借记卡发生一笔支出12.34元，详情请点击"
        val t = SmsParser.resolveTransactionTime(body, arrival)
        assertFalse(t.reliable)
        assertEquals(arrival, t.millis)
    }

    @Test
    fun abcBankNotificationIsReliable() {
        val arrival = at(yearNow, 12, 10, 9, 30) + 37_000L
        val body = "您尾号为0000的农行借记卡于12月10日09:30发生一笔支出12.34元，详情请点击"
        val t = SmsParser.resolveTransactionTime(body, arrival)
        assertTrue(t.reliable)
        assertEquals(at(yearNow, 12, 10, 9, 30), t.millis)
    }

    @Test
    fun repaymentDateIsNotTakenAsTransactionTime() {
        // 到达时间在 12/26，还款日 12/25 18:30 落在「两天以内」，
        // 不看语境就会被当成交易时间 → 必须跳过还款日语境，退回到达时间。
        val arrival = at(yearNow, 12, 26, 9, 0)
        val body = "您尾号为0000的农行借记卡本期账单日为12月15日，最后还款日12月25日18:30，发生一笔支出12.34元"
        val t = SmsParser.resolveTransactionTime(body, arrival)
        assertFalse(t.reliable)
        assertEquals(arrival, t.millis)
    }

    @Test
    fun parseKeepsParsedTimeWhenReliable() {
        val arrival = at(yearNow, 12, 10, 9, 30) + 37_000L
        val body = "您尾号为0000的农行借记卡于12月10日09:30发生一笔支出12.34元，详情请点击"
        val tx = SmsParser.parse(null, body, arrival, null)
        assertNotNull(tx)
        assertTrue(tx!!.note.startsWith("[银行短信] "))
        assertEquals(at(yearNow, 12, 10, 9, 30), tx.timestamp)
    }

    @Test
    fun parseMarksArrivalTimeWhenUnreliable() {
        val arrival = at(yearNow, 12, 10, 9, 30) + 5_000L
        val body = "您尾号为0000的农行借记卡发生一笔支出12.34元，详情请点击"
        val tx = SmsParser.parse(null, body, arrival, null)
        assertNotNull(tx)
        assertTrue(tx!!.note.startsWith("[银行短信·到达时间] "))
        assertEquals(arrival, tx.timestamp)
    }
}

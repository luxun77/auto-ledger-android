package com.bookkeeping.app.notification

import java.io.ByteArrayOutputStream
import java.nio.charset.Charset
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import org.junit.Assert.*
import org.junit.Test

class StatementReaderTest {
    private val wx = "交易时间,交易类型,交易对方,商品,收/支,金额(元),支付方式,当前状态,交易单号,商户单号,备注"
    private val row = "2024-05-16 09:30:00,商户消费,云朵面馆,牛肉面,支出,¥18.50,零钱,支付成功,12345,67890,/"
    private fun read(text: String) = StatementReader.read(text.byteInputStream())

    @Test fun readsOnlySuccessesAndDiscardsSensitiveOrIrrelevantData() {
        val content = listOf("\uFEFF微信支付账单明细", wx, row, row.replace("支出", "收入"),
            row.replace("支付成功", "已退款"), row.replace("商户消费","转账"), row.replace("¥18.50","¥0.00"))
        val entry = read(content.joinToString("\r\n")).single()
        assertEquals("WECHAT", entry.source)
        assertEquals("牛肉面", entry.product)
        assertEquals("云朵面馆", entry.shop)
        assertEquals(1850L, entry.cents!!)
        assertFalse(entry.toString().contains("12345"))
    }

    @Test fun readsChineseAlipayCsvAndQuotedFields() {
        val csv = "支付宝交易明细\n交易时间,交易分类,交易对方,对方账号,商品说明,收/支,金额,收/付款方式,交易状态,交易订单号\n" +
            "2024/05/16 10:20:00,日用百货,向阳百货,abc,\"帆布包,蓝色\",支出,\"1,234.50\",银行卡,交易成功,999999999"
        val one = StatementReader.read(csv.toByteArray(Charset.forName("GB18030")).inputStream()).single()
        assertEquals("ALIPAY", one.source)
        assertEquals(123450L, one.cents!!)
        assertEquals("帆布包", one.product)
    }

    private fun xmlBook(sheet: String): ByteArray {
        val data = ByteArrayOutputStream()
        ZipOutputStream(data).use { out ->
            out.putNextEntry(ZipEntry("xl/worksheets/sheet1.xml"))
            out.write(sheet.toByteArray())
            out.closeEntry()
            out.putNextEntry(ZipEntry("xl/sharedStrings.xml"))
            out.write("<sst><si><t>云朵面馆</t></si></sst>".toByteArray())
        }
        return data.toByteArray()
    }

    @Test fun readsSharedStringsAndSerialDatesFromXlsx() {
        fun cells(s: String) = "<row>" + s.split(',').mapIndexed { i, col ->
            when (col) {
                "云朵面馆" -> "<c r=\"C2\" t=\"s\"><v>0</v></c>"
                "零钱" -> ""
                else -> "<c r=\"" + ('A' + i) + "1\" t=\"inlineStr\"><is><t>" + col + "</t></is></c>"
            }
        }.joinToString("") + "</row>"
        val sheet = "<worksheet><sheetData>" + cells(wx) +
            cells(row.replace("2024-05-16 09:30:00", "45428.3958333333")) + "</sheetData></worksheet>"
        val one = StatementReader.read(xmlBook(sheet).inputStream()).single()
        assertEquals("云朵面馆", one.shop)
        assertEquals("牛肉面", one.product)
        assertEquals(1850L, one.cents!!)
        assertEquals(read(wx + "\n" + row).single().at, one.at)
    }

    @Test fun rejectsBadDataAndOversizeFiles() {
        assertTrue(runCatching { read("名字,余额\n小王,0") }.isFailure)
        assertTrue(runCatching { StatementReader.read(ByteArray(8 * 1024 * 1024 + 1).inputStream()) }.isFailure)
        assertTrue(runCatching { StatementReader.read(xmlBook("<!DOCTYPE fake><xx/>").inputStream()) }.isFailure)
        assertTrue(read(wx + "\n" + row.replace("05-16", "02-30")).isEmpty())
    }
}

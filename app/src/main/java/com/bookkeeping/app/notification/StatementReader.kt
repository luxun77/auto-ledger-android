package com.bookkeeping.app.notification

import com.bookkeeping.app.data.local.entity.TransactionCategory
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.io.StringReader
import java.nio.charset.Charset
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale
import java.util.zip.ZipInputStream
import javax.xml.parsers.SAXParserFactory
import org.xml.sax.Attributes
import org.xml.sax.InputSource
import org.xml.sax.helpers.DefaultHandler

/**
 * 只读用户在系统文件选择器中选中的明细。只提取成功的商户付款。
 * 不执行公式、不解包到磁盘、不保存原文件。限制输入和解压大小。
 */
internal object StatementReader {
    private const val LIMIT = 8 * 1024 * 1024
    private const val ROWS = 15000
    private val successful = setOf("支付成功", "交易成功", "付款成功", "已支付", "已付款", "已完成", "扣款成功", "已扣款")
    private val skip = Regex("""转账|红包|还款|提现|退款|理财|基金|定投|转出|充值到零钱|收款到账|信用借还""")
    private fun tidy(raw: String) = raw.trim().trim('\uFEFF', '\u00a0', '\'').trim()

    fun read(stream: InputStream): List<Receipt> {
        val bytes = limited(stream, LIMIT)
        val rows = if (bytes.size > 4 && bytes[0] == 80.toByte() && bytes[1] == 75.toByte()) {
            workbook(bytes)
        } else {
            val utf = bytes.toString(Charsets.UTF_8)
            val source = if ('\uFFFD' in utf) bytes.toString(Charset.forName("GB18030")) else utf
            csv(source)
        }
        val index = rows.take(80).indexOfFirst { row ->
            row.any { it == "交易时间" || it == "支付时间" } && "交易对方" in row && ("收/支" in row || "收支" in row)
        }
        require(index >= 0)
        val headers = rows[index]
        fun field(vararg names: String) = headers.indexOfFirst { it in names }
        val time = field("交易时间", "支付时间")
        val shop = field("交易对方")
        val item = field("商品说明", "商品", "商品名称")
        val amount = field("金额(元)", "金额（元）", "金额", "交易金额(元)", "交易金额（元）")
        val direction = field("收/支", "收支")
        val status = field("交易状态", "当前状态")
        val kind = field("交易分类", "交易类型")
        require(amount >= 0 && status >= 0)
        val title = rows.take(index).take(6).joinToString(" ") { it.firstOrNull().orEmpty().take(80) }
        val channel = when {
            "微信支付" in title || "微信账单" in title -> "WECHAT"
            "支付宝" in title -> "ALIPAY"
            "商品说明" in headers && ("交易订单号" in headers || "交易分类" in headers) -> "ALIPAY"
            "商品" in headers && "交易单号" in headers -> "WECHAT"
            else -> error("unknown statement")
        }
        val format = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.CHINA).apply { isLenient = false }
        return rows.drop(index + 1).mapNotNull { row ->
            fun value(i: Int) = row.getOrNull(i).orEmpty()
            if (value(direction) != "支出" || value(status) !in successful ||
                skip.containsMatchIn(value(kind)) || skip.containsMatchIn(value(item))) return@mapNotNull null
            val raw = value(amount).replace("¥", "").replace("￥", "").trim().withoutAmountGrouping()
            if (!raw.matches(Regex("""\d{1,9}(?:\.\d{1,2})?"""))) return@mapNotNull null
            val cents = raw.toBigDecimal().movePointRight(2).longValueExact()
            if (cents <= 0) return@mapNotNull null
            val at = timeMillis(value(time), format) ?: return@mapNotNull null
            val merchant = MerchantParser.merchantName(value(shop)).takeUnless { it.startsWith("=") }.orEmpty()
            val product = value(item).takeIf { it.isNotEmpty() && !it.startsWith("=") }
                ?.let { PurchaseNote.product("商品名称：" + it, merchant) }.orEmpty()
            if (merchant.isEmpty() && product.isEmpty()) return@mapNotNull null
            val category = when (value(kind)) {
                "餐饮美食" -> TransactionCategory.FOOD
                "日用百货", "服饰装扮", "家居家装", "数码电器", "美容美发", "潮玩手办" -> TransactionCategory.SHOPPING
                "交通出行" -> TransactionCategory.TRANSPORT
                "文化休闲" -> TransactionCategory.ENTERTAINMENT
                "医疗健康" -> TransactionCategory.HEALTH
                "教育培训" -> TransactionCategory.EDUCATION
                else -> TransactionCategory.OTHER
            }
            Receipt(at, cents, channel, merchant, product, category = category)
        }
    }

    private fun timeMillis(value: String, format: SimpleDateFormat): Long? {
        // Excel 可能把本地日期保存成自 1899-12-30 起的天数。
        if (value.matches(Regex("""\d{5}\.\d{1,15}"""))) {
            val days = value.toDouble()
            if (days !in 36526.0..73050.0) return null
            return Calendar.getInstance().apply {
                clear()
                set(1899, 11, 30)
                add(Calendar.DAY_OF_MONTH, days.toInt())
                add(Calendar.SECOND, Math.round((days - days.toInt()) * 86400).toInt())
            }.timeInMillis
        }
        val normalized = value.replace('/','-').replace(Regex("""\s+"""), " ")
        if (!normalized.matches(Regex("""20\d\d-\d{1,2}-\d{1,2} \d{1,2}:\d{2}(:\d{2})?"""))) return null
        val full = if (normalized.count { it == ':' } == 1) normalized + ":00" else normalized
        return runCatching { format.parse(full)?.time }.getOrNull()
    }

    private fun csv(raw: String): List<List<String>> {
        val rows = ArrayList<List<String>>()
        var row = ArrayList<String>()
        val cell = StringBuilder()
        var quote = false
        var i = 0
        while (i <= raw.length) {
            val c = raw.getOrNull(i++) ?: '\n'
            when {
                c == '"' && quote && raw.getOrNull(i) == '"' -> { cell.append('"'); i++ }
                c == '"' && (quote || cell.isEmpty()) -> quote = !quote
                !quote && (c == ',' || c == '\n') -> {
                    require(row.size < 128 && rows.size < ROWS)
                    row.add(tidy(cell.toString()))
                    cell.clear()
                    if (c == '\n') { rows.add(row); row = ArrayList() }
                }
                c != '\r' -> { require(cell.length < 8192); cell.append(c) }
            }
        }
        require(!quote)
        return rows
    }

    private fun limited(input: InputStream, limit: Int): ByteArray {
        val output = ByteArrayOutputStream()
        val buf = ByteArray(8192)
        while (true) {
            val n = input.read(buf)
            if (n < 0) break
            require(output.size() + n <= limit)
            output.write(buf, 0, n)
        }
        return output.toByteArray()
    }

    private fun workbook(bytes: ByteArray): List<List<String>> {
        var strings: ByteArray? = null
        var sheet: ByteArray? = null
        var remaining = LIMIT * 3
        ZipInputStream(ByteArrayInputStream(bytes)).use { zip ->
            var count = 0
            while (true) {
                val name = zip.nextEntry?.name ?: break
                require(++count <= 256)
                val data = limited(zip, remaining)
                remaining -= data.size
                when (name) {
                    "xl/sharedStrings.xml" -> strings = data
                    "xl/worksheets/sheet1.xml" -> sheet = data
                }
            }
        }
        val dict = arrayListOf<String>()
        val rows = arrayListOf<List<String>>()
        fun parse(xml: ByteArray, shared: Boolean) {
            val content = xml.toString(Charsets.UTF_8)
            require("<!DOCTYPE" !in content && "<!ENTITY" !in content && '\u0000' !in content)
            val handler = object : DefaultHandler() {
                var row = arrayListOf<String>()
                val text = StringBuilder()
                var cellType = ""
                var column = 0
                var field = false
                var formula = false
                var depth = 0
                override fun resolveEntity(publicId: String?, systemId: String?) = InputSource(StringReader(""))
                override fun startElement(uri: String?, local: String?, name: String, a: Attributes) {
                    require(++depth <= 48)
                    when (name.substringAfter(':')) {
                        "row" -> row = arrayListOf()
                        "si" -> text.clear()
                        "c" -> {
                            text.clear()
                            formula = false
                            cellType = a.getValue("t").orEmpty()
                            val ref = a.getValue("r").orEmpty().takeWhile { it in 'A'..'Z' }
                            require(ref.length <= 3)
                            column = if (ref.isEmpty()) row.size else ref.fold(0) { v, ch -> v * 26 + (ch - 'A' + 1) } - 1
                        }
                        "f" -> formula = true
                        "v", "t" -> field = true
                    }
                }
                override fun characters(chars: CharArray, start: Int, length: Int) {
                    if (field) {
                        require(text.length + length <= 8192)
                        text.append(chars, start, length)
                    }
                }
                override fun endElement(uri: String?, local: String?, name: String) {
                    depth--
                    when (name.substringAfter(':')) {
                        "v", "t" -> field = false
                        "si" -> if (shared) { require(dict.size < 120000); dict.add(tidy(text.toString())) }
                        "c" -> if (!shared && column in 0..63) {
                            while (row.size <= column) row.add("")
                            row[column] = when {
                                formula -> ""
                                cellType == "s" -> dict.getOrNull(text.toString().toIntOrNull() ?: -1).orEmpty()
                                else -> tidy(text.toString())
                            }
                        }
                        "row" -> if (!shared) { require(rows.size < ROWS); rows.add(row) }
                    }
                }
            }
            SAXParserFactory.newInstance().apply { isNamespaceAware = false; isValidating = false }
                .newSAXParser().parse(InputSource(StringReader(content)), handler)
        }
        strings?.let { parse(it, true) }
        parse(requireNotNull(sheet), false)
        return rows
    }
}

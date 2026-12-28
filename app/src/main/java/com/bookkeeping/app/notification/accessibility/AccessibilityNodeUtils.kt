package com.bookkeeping.app.notification.accessibility

import android.os.SystemClock
import android.view.accessibility.AccessibilityNodeInfo
import java.util.ArrayDeque
import com.bookkeeping.app.notification.withoutAmountGrouping

// 每次窗口事件只读一遍。限定时间、深度和节点数，避免长列表或异常节点树卡住服务。
internal fun AccessibilityNodeInfo.paymentText(expectedPackage: String): String {
    val start = SystemClock.elapsedRealtime()
    val stack = ArrayDeque<Pair<AccessibilityNodeInfo, Int>>()
    val visited = HashSet<AccessibilityNodeInfo>()
    stack.add(this to 0)
    val lines = ArrayList<String>()
    var reads = 0
    while (stack.isNotEmpty() && visited.size < 200 && SystemClock.elapsedRealtime() - start < 350) {
        val (node, depth) = stack.removeLast()
        if (!visited.add(node) || node.isPassword || node.packageName?.toString() != expectedPackage) continue
        val text = node.text?.take(512)?.toString()?.trim().orEmpty()
        val description = node.contentDescription?.take(512)?.toString()?.trim().orEmpty()
        if (text.isNotEmpty()) lines.add(text)
        if (description.isNotEmpty() && description != text) lines.add(description)
        if (depth >= 24) continue
        for (i in minOf(node.childCount, 80) - 1 downTo 0) {
            if (reads++ >= 220 || SystemClock.elapsedRealtime() - start >= 350) break
            node.getChild(i)?.let { stack.add(it to depth + 1) }
        }
    }
    return lines.joinToString("\n")
}

// 提取第一个"X.XX 元" 或 "￥X.XX" 的金额，返回元（Double）。
private val AMOUNT_YUAN = Regex("""([0-9]+(?:\.[0-9]{1,2})?)\s*元""")
private val AMOUNT_SYMBOL = Regex("""[¥￥]\s*([0-9]+(?:\.[0-9]{1,2})?)""")
private val AMOUNT_BARE = Regex("""^[¥￥]?\s*([0-9]+\.[0-9]{2})$""")

fun extractAmountYuan(raw: String): Double? {
    val text = raw.withoutAmountGrouping()
    AMOUNT_SYMBOL.find(text)?.let { return it.groupValues[1].toDoubleOrNull() }
    AMOUNT_YUAN.find(text)?.let { return it.groupValues[1].toDoubleOrNull() }
    AMOUNT_BARE.find(text.trim())?.let { return it.groupValues[1].toDoubleOrNull() }
    return null
}

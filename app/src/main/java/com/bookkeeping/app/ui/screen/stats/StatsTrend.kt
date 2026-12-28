package com.bookkeeping.app.ui.screen.stats

import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.dp
import com.bookkeeping.app.ui.theme.IosColor
import com.bookkeeping.app.ui.theme.IosMotion
import com.bookkeeping.app.ui.theme.IosText
import java.util.Calendar

// 趋势图的一根柱子：一个小时间段里的合计
// 年视图 = 某个月，月视图 = 某一天，日视图 = 某个小时
data class StatsTrendBucket(
    val index: Int,        // 柱子序号（从 0 开始）
    val label: String?,    // 旧的逐根柱子标签，现在不用了：底部刻度统一由周期决定
    val totalCents: Long,  // 这段时间的合计金额（分）
)

// 趋势柱状图：横轴是这段时间里的小格子（年=月 / 月=天 / 日=小时），纵轴是金额。
//
// v1.21 起多了三样东西（用户要求「能看到具体花了多少钱，有对比」）：
//  1. 顶部一行「本期 / 上期 / 变化」，一眼看出比上一期多还是少；
//  2. 一条平均线（虚线），哪几天高于平均一眼看得出来；
//  3. 点任意一根柱子，下面写出这一格具体是多少钱、是哪一天。
@Composable
fun StatsTrendChart(
    buckets: List<StatsTrendBucket>,
    barColor: Color,
    period: StatsPeriod,
    periodStartMs: Long,
    previousTotalCents: Long = 0L,
    modifier: Modifier = Modifier,
) {
    // 一个桶都没有数据：不出图，只写一行提示
    if (buckets.isEmpty() || buckets.all { it.totalCents == 0L }) {
        Text(
            text = "本期还没有记录",
            style = IosText.footnote,
            color = IosColor.secondaryLabel,
            modifier = modifier
                .fillMaxWidth()
                .padding(top = 16.dp, bottom = 16.dp),
        )
        return
    }

    val maxCents = buckets.maxOf { it.totalCents }.coerceAtLeast(1L)
    val totalCents = buckets.sumOf { it.totalCents }
    // 平均线按「本期所有格子」算（年=月均，月=日均，日=时均），
    // 这样能看出哪几天是超平均的日子
    val averageCents = (totalCents / buckets.size).coerceAtLeast(0L)
    // Canvas 的绘制回调不是 composable，颜色要在外面取好
    val outlineColor = IosColor.track
    // 桶太少的时候图矮一点，不然两三根柱子撑着一张大画布很空
    val chartHeight = if (buckets.size < 3) 120.dp else 140.dp
    val axisLabels = trendAxisLabels(period, periodStartMs)

    // 默认选中最高的那根：什么都不点也有东西看
    val maxIndex = buckets.indexOfFirst { it.totalCents == maxCents }
    var selectedIndex by remember(buckets) { mutableStateOf(maxIndex) }
    val selected = buckets.getOrNull(selectedIndex)
    val reveal = remember { Animatable(0f) }
    LaunchedEffect(buckets) {
        reveal.snapTo(0f)
        reveal.animateTo(1f, IosMotion.spec(durationMillis = 360))
    }

    Column(modifier = modifier) {
        // —— 对比行：本期 / 上期 / 变化 ——
        Row(
            modifier = Modifier.fillMaxWidth().padding(start = 8.dp, end = 8.dp),
            verticalAlignment = Alignment.Bottom,
        ) {
            Text(
                text = "本期 ¥" + "%.2f".format(totalCents / 100.0),
                style = IosText.subhead,
                color = IosColor.label,
            )
            Text(
                text = "  上期 ¥" + "%.2f".format(previousTotalCents / 100.0),
                style = IosText.caption,
                color = IosColor.secondaryLabel,
            )
            Box(modifier = Modifier.weight(1f), contentAlignment = Alignment.CenterEnd) {
                Text(
                    text = deltaText(totalCents, previousTotalCents),
                    style = IosText.caption,
                    color = deltaColor(totalCents, previousTotalCents),
                )
            }
        }
        Text(
            text = "最高 ¥" + "%.2f".format(maxCents / 100.0) +
                "  ·  平均 ¥" + "%.2f".format(averageCents / 100.0),
            style = IosText.caption,
            color = IosColor.secondaryLabel,
            modifier = Modifier.padding(start = 8.dp, top = 4.dp, bottom = 4.dp),
        )

        Canvas(
            modifier = Modifier
                .fillMaxWidth()
                .height(chartHeight)
                .padding(horizontal = 8.dp)
                .pointerInput(buckets.size) {
                    detectTapGestures { offset ->
                        val slot = size.width / buckets.size
                        selectedIndex = (offset.x / slot).toInt()
                            .coerceIn(0, buckets.size - 1)
                    }
                }
        ) {
            val n = buckets.size
            val chartW = size.width
            val baselineH = 1.dp.toPx()             // 基线占底部 1dp
            val baselineY = size.height - baselineH
            val chartH = baselineY
            val gap = 2.dp.toPx()
            val minBarW = 8.dp.toPx()
            val maxBarW = 18.dp.toPx()
            val slot = chartW / n
            // 柱子只占格子的 62%，并且限制在 8–18dp：
            // 月视图 31 根不会细得像线，年视图 12 根也不会胖成一堵墙
            var barW = (slot * 0.62f).coerceIn(minBarW, maxBarW)
            if (barW > slot - gap) barW = (slot - gap).coerceAtLeast(1f)

            // 柱子下方的基线
            drawLine(
                color = outlineColor,
                start = Offset(0f, baselineY + baselineH / 2f),
                end = Offset(chartW, baselineY + baselineH / 2f),
                strokeWidth = baselineH,
            )

            // 平均线（虚线）
            if (averageCents > 0L) {
                val avgY = baselineY - (averageCents.toFloat() / maxCents.toFloat()) * chartH
                drawLine(
                    color = outlineColor,
                    start = Offset(0f, avgY),
                    end = Offset(chartW, avgY),
                    strokeWidth = 1.dp.toPx(),
                    pathEffect = PathEffect.dashPathEffect(floatArrayOf(6f, 6f)),
                )
            }

            buckets.forEachIndexed { index, bucket ->
                // 柱子居中站在自己那一格里
                val x = index * slot + (slot - barW) / 2f
                val rawH = (bucket.totalCents.toFloat() / maxCents.toFloat()) * chartH
                if (rawH > 0f && reveal.value > 0f) {
                    // 再小的占比也留 3dp 高，看得见这一格有东西
                    val h = rawH.coerceAtLeast(3.dp.toPx()) * reveal.value
                    val radius = minOf(barW / 2f, h / 2f)
                    // 选中的那根画实色，其余的淡一点，点了哪根一眼看得出来
                    val top = if (index == selectedIndex) barColor else barColor.copy(alpha = 0.38f)
                    drawRoundRect(
                        brush = Brush.verticalGradient(
                            colors = listOf(top, top.copy(alpha = 0.55f)),
                            startY = baselineY - h,
                            endY = baselineY,
                        ),
                        topLeft = Offset(x, baselineY - h),
                        size = Size(barW, h),
                        cornerRadius = CornerRadius(radius, radius),
                    )
                }
            }
        }

        // —— 选中柱子的读数 ——
        if (selected != null) {
            Text(
                text = bucketLabel(period, periodStartMs, selected.index) +
                    "  ¥" + "%.2f".format(selected.totalCents / 100.0) +
                    (if (averageCents > 0L && selected.totalCents > averageCents) "  高于平均" else ""),
                style = IosText.footnote,
                color = IosColor.label,
                modifier = Modifier.padding(start = 8.dp, top = 6.dp),
            )
        }

        // 底部刻度：左 / 中 / 右三个等距标签
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 8.dp, end = 8.dp, top = 4.dp),
        ) {
            axisLabels.forEachIndexed { index, label ->
                val align = when (index) {
                    0 -> Alignment.CenterStart
                    axisLabels.lastIndex -> Alignment.CenterEnd
                    else -> Alignment.Center
                }
                Box(
                    modifier = Modifier.weight(1f),
                    contentAlignment = align,
                ) {
                    Text(
                        text = label,
                        style = IosText.caption,
                        color = IosColor.secondaryLabel,
                    )
                }
            }
        }
    }
}

// 本期相对上期的变化：多花了还是少花了
private fun deltaText(now: Long, before: Long): String {
    if (before <= 0L) return if (now > 0L) "上期无记录" else ""
    val pct = ((now - before).toDouble() / before.toDouble()) * 100.0
    return when {
        pct > 0.5 -> "比上期多 " + "%.0f".format(pct) + "%"
        pct < -0.5 -> "比上期少 " + "%.0f".format(-pct) + "%"
        else -> "和上期持平"
    }
}

@Composable
private fun deltaColor(now: Long, before: Long): Color {
    if (before <= 0L) return IosColor.secondaryLabel
    return if (now > before) IosColor.redText else IosColor.incomeText
}

// 选中的那根柱子是哪一段时间
private fun bucketLabel(period: StatsPeriod, periodStartMs: Long, index: Int): String =
    when (period) {
        StatsPeriod.YEAR -> "${index + 1} 月"
        StatsPeriod.MONTH -> {
            val cal = Calendar.getInstance().apply { timeInMillis = periodStartMs }
            val month = cal.get(Calendar.MONTH) + 1
            "$month 月 ${index + 1} 日"
        }
        StatsPeriod.DAY -> "${index} 点 – ${index + 1} 点"
    }

// 底部三个刻度标签：按当前周期取
// 年：1 月 / 6 月 / 12 月；月：当月 1 号 / 15 号 / 最后一天；日：0 点 / 12 点 / 23 点
private fun trendAxisLabels(period: StatsPeriod, periodStartMs: Long): List<String> =
    when (period) {
        StatsPeriod.YEAR -> listOf("1月", "6月", "12月")
        StatsPeriod.MONTH -> {
            val cal = Calendar.getInstance().apply { timeInMillis = periodStartMs }
            val month = cal.get(Calendar.MONTH) + 1
            val lastDay = cal.getActualMaximum(Calendar.DAY_OF_MONTH)
            listOf("$month/1", "$month/15", "$month/$lastDay")
        }
        StatsPeriod.DAY -> listOf("0点", "12点", "23点")
    }

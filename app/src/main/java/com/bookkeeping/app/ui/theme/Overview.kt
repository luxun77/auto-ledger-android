package com.bookkeeping.app.ui.theme

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.math.BigDecimal
import java.util.Locale

/** 账单、统计和预算共用的概览。渐变局限在右上角，左侧的金额始终清晰。 */
@Composable
fun OverviewCard(
    modifier: Modifier = Modifier,
    tint: Color = Color(0xFF479FFF),
    subtle: Boolean = false,
    content: @Composable ColumnScope.() -> Unit,
) {
    val dark = isSystemInDarkTheme()
    val surface = IosColor.card
    val shape = RoundedCornerShape(25.dp)
    Column(
        modifier.fillMaxWidth()
            .shadow(4.dp, shape, clip = false, ambientColor = Color(0x24365895), spotColor = Color(0x26365895))
            .clip(shape)
            .background(surface)
            .drawWithCache {
                val highlight = Brush.radialGradient(
                    listOf(tint.copy(alpha = if (subtle) (if (dark) 0.12f else 0.065f) else if (dark) 0.32f else 0.22f), tint.copy(alpha = 0f)),
                    center = Offset(size.width * (if (subtle) 0.04f else 0.96f), size.height * 0.04f), radius = size.width * 0.65f,
                )
                val accent = Brush.radialGradient(
                    listOf(Color(0xFF9880FF).copy(alpha = if (dark) 0.21f else 0.13f), Color(0x009880FF)),
                    center = Offset(size.width * 0.50f, -size.height * 0.25f), radius = size.width * 0.55f,
                )
                onDrawBehind { drawRect(highlight); if (!subtle) drawRect(accent) }
            }
            .border(1.dp, Color.White.copy(alpha = if (dark) 0.09f else 0.8f), shape)
            .padding(horizontal = 18.dp, vertical = 16.dp),
        content = content,
    )
}

fun yuan(cents: Long, signed: Boolean = false): String {
    val sign = when {
        cents < 0 -> "−"
        signed && cents > 0 -> "+"
        else -> ""
    }
    return sign + "¥" + String.format(Locale.US, "%,.2f", BigDecimal.valueOf(cents, 2).abs())
}

/** 直接切换精确的分值，避免用 Float 计算大额账单时分位丢失。 */
@Composable
fun MoneyText(
    cents: Long,
    modifier: Modifier = Modifier,
    style: TextStyle = IosText.heroAmount,
    color: Color = IosColor.label,
    signed: Boolean = false,
) {
    val measurer = rememberTextMeasurer()
    val base = LocalTextStyle.current.merge(style)
    BoxWithConstraints(modifier) {
        val width = constraints.maxWidth
        AnimatedContent(
            targetState = cents,
            transitionSpec = {
                val direction = if (targetState > initialState) 1 else -1
                (slideInVertically(IosMotion.spec(durationMillis = 255)) { direction * it / 3 } +
                    fadeIn(IosMotion.spec(durationMillis = 185))) togetherWith
                    (slideOutVertically(IosMotion.spec(durationMillis = 160)) { -direction * it / 3 } +
                        fadeOut(IosMotion.spec(durationMillis = 110)))
            },
            label = "ledgerAmount",
        ) { value ->
            val amount = remember(value, signed) { yuan(value, signed) }
            val fitted = remember(amount, width, base, measurer) {
                // 大字号下 sp 到像素并非线性转换，缩放后重新实测，确保小数点后两位可见。
                var candidate = base
                while (candidate.fontSize.value > 3f) {
                    val measured = measurer.measure(amount, candidate, maxLines = 1, softWrap = false).size.width
                    if (measured <= width - 2) break
                    candidate = candidate.copy(fontSize = (candidate.fontSize.value - 0.5f).sp)
                }
                candidate
            }
            Text(amount, style = fitted, color = color, maxLines = 1, softWrap = false)
        }
    }
}

internal data class ExpenseLayout(val sizeSp: Int, val stacked: Boolean)

/** 同时测量两个金额。并排放不下时改为上下排列，避免只缩小一边或截掉分位。 */
internal fun expenseLayout(
    width: Int,
    gap: Int,
    limit: Int = 26,
    measure: (Int) -> Pair<Int, Int>,
): ExpenseLayout {
    var stackedSize = 0
    for (size in limit downTo 2 step 2) {
        val (month, today) = measure(size)
        if (size >= 18 && month + today + gap <= width) return ExpenseLayout(size, false)
        if (stackedSize == 0 && size <= 32 && maxOf(month, today) <= width) stackedSize = size
        if (size <= 18 && stackedSize > 0) break
    }
    return ExpenseLayout(stackedSize.coerceAtLeast(2), true)
}

@Composable
internal fun ExpenseComparison(monthlyCents: Long, todayCents: Long) {
    val measurer = rememberTextMeasurer(cacheSize = 24)
    val base = LocalTextStyle.current.merge(IosText.heroAmount.copy(letterSpacing = (-0.45).sp))
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val available = constraints.maxWidth
        val gap = with(LocalDensity.current) { 22.dp.roundToPx() }
        AnimatedContent(
            targetState = monthlyCents to todayCents,
            transitionSpec = {
                (fadeIn(IosMotion.spec(durationMillis = 180)) +
                    slideInVertically(IosMotion.spec(durationMillis = 220)) { it / 8 }) togetherWith
                    fadeOut(IosMotion.spec(durationMillis = 105))
            },
            label = "expenseComparison",
        ) { (monthly, daily) ->
            val left = remember(monthly) { yuan(monthly) }
            val right = remember(daily) { yuan(daily) }
            val layout = remember(left, right, available, gap, base, measurer) {
                expenseLayout(available - 2, gap) { size ->
                    val style = base.copy(fontSize = size.sp)
                    fun width(value: String) = measurer.measure(expenseDigits(value, size), style, softWrap = false, maxLines = 1).size.width
                    width(left) to width(right)
                }
            }
            val style = base.copy(fontSize = layout.sizeSp.sp, lineHeight = (layout.sizeSp + 4).sp)
            if (layout.stacked) {
                Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    ExpenseValue("本月支出", left, style, primary = true)
                    ExpenseValue("今日支出", right, style)
                }
            } else {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    ExpenseValue("本月支出", left, style, primary = true)
                    ExpenseValue("今日支出", right, style, Alignment.End)
                }
            }
        }
    }
}

@Composable
private fun ExpenseValue(
    label: String,
    amount: String,
    style: TextStyle,
    alignment: Alignment.Horizontal = Alignment.Start,
    primary: Boolean = false,
) {
    Column(horizontalAlignment = alignment, verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(label, style = IosText.caption, fontWeight = FontWeight.Medium,
            color = if (primary) IosColor.blueText else IosColor.secondaryLabel)
        Text(expenseDigits(amount, style.fontSize.value.toInt()), style = style,
            fontWeight = if (primary) FontWeight.Bold else FontWeight.Medium,
            color = if (primary) IosColor.label else IosColor.label.copy(alpha = 0.72f),
            maxLines = 1, softWrap = false)
    }
}

/** 保留两位小数，整数和币种符号分级；同一行两个金额始终共用同一套字号。 */
private fun expenseDigits(value: String, size: Int): AnnotatedString = buildAnnotatedString {
    val minor = SpanStyle(fontSize = (size * 0.68f).sp, fontWeight = FontWeight.Medium)
    val symbol = value.indexOf('¥') + 1
    val decimal = value.lastIndexOf('.')
    withStyle(minor) { append(value.substring(0, symbol)) }
    append(value.substring(symbol, decimal))
    withStyle(minor) { append(value.substring(decimal)) }
}

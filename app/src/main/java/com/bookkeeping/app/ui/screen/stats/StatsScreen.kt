package com.bookkeeping.app.ui.screen.stats

import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import com.bookkeeping.app.data.local.entity.TransactionType
import com.bookkeeping.app.ui.theme.IosCard
import com.bookkeeping.app.ui.theme.IosColor
import com.bookkeeping.app.ui.theme.IosEnter
import com.bookkeeping.app.ui.theme.IosMotion
import com.bookkeeping.app.ui.theme.IosSegmented
import com.bookkeeping.app.ui.theme.IosText
import com.bookkeeping.app.ui.theme.MoneyText
import com.bookkeeping.app.ui.theme.OverviewCard
import com.bookkeeping.app.ui.theme.iosClickable

@Composable
fun StatsScreen(viewModel: StatsViewModel = hiltViewModel()) {
    val stats by viewModel.categoryStats.collectAsState()
    val totalCents by viewModel.totalCents.collectAsState()
    val viewingType by viewModel.viewingType.collectAsState()
    val trendBuckets by viewModel.trendBuckets.collectAsState()
    val previousTotalCents by viewModel.previousTotalCents.collectAsState()
    val periodInfo by viewModel.periodInfo.collectAsState()
    val canGoNext by viewModel.canGoNext.collectAsState()

    val barColor = if (viewingType == TransactionType.INCOME) IosColor.income else IosColor.blue

    // 换周期或翻页时这个 key 会变，下面几个卡片就会重新播一次入场动画
    val contentKey = "${periodInfo.period.name}_${periodInfo.offset}"

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(IosColor.background)
    ) {
        LazyColumn(
            modifier = Modifier
                .fillMaxSize(),
            contentPadding = PaddingValues(bottom = 32.dp),
        ) {
            // 页面大标题 + 周期翻页
            item(key = "title") {
                Row(
                    modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 14.dp, bottom = 14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = "统计",
                        style = IosText.largeTitle,
                        color = IosColor.label,
                    )
                    PeriodNavigator(
                        title = periodInfo.title.replace(" ", ""),
                        canGoNext = canGoNext,
                        onPrevious = { viewModel.showPreviousPeriod() },
                        onNext = { viewModel.showNextPeriod() },
                        modifier = Modifier.weight(1f).padding(start = 18.dp),
                    )
                }
            }

            // 周期切换：年 / 月 / 日
            item(key = "period_segmented") {
                IosSegmented(
                    options = StatsPeriod.entries.map { it.label },
                    selectedIndex = StatsPeriod.entries.indexOf(periodInfo.period),
                    onSelect = { index -> viewModel.setPeriod(StatsPeriod.entries[index]) },
                    modifier = Modifier
                        .padding(horizontal = 16.dp)
                        .fillMaxWidth(),
                )
            }

            // 总金额卡片
            item(key = "total") {
                TotalCard(
                    totalCents = totalCents,
                    type = viewingType,
                    stats = stats,
                    onTypeSelect = { type -> viewModel.setViewingType(type) },
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 16.dp, end = 16.dp, top = 16.dp),
                )
            }

            // 分类占比（横向条形列表）
            item(key = "category_breakdown_$contentKey") {
                IosEnter(index = 0) {
                    IosCard(modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 16.dp)) {
                        Text(
                            text = "分类占比",
                            style = IosText.headline,
                            color = IosColor.label,
                        )
                        CategoryBreakdown(
                            stats = stats,
                            viewingType = viewingType,
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(top = 12.dp),
                        )
                    }
                }
            }

            // 趋势柱状图（年看每月、月看每天、日看每小时）
            item(key = "trend_chart_$contentKey") {
                IosEnter(index = 1) {
                    IosCard(modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 12.dp)) {
                        Text(
                            text = periodInfo.period.trendTitle,
                            style = IosText.headline,
                            color = IosColor.label,
                        )
                        StatsTrendChart(
                            buckets = trendBuckets,
                            previousTotalCents = previousTotalCents,
                            barColor = barColor,
                            period = periodInfo.period,
                            periodStartMs = periodInfo.startMs,
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(top = 8.dp),
                        )
                    }
                }
            }

        }
    }
}

// 周期翻页：‹ 2026 年 12 月 ›
// 已经回到当前这一期时，右边的「›」变灰，点不动
@Composable
private fun PeriodNavigator(
    title: String,
    canGoNext: Boolean,
    onPrevious: () -> Unit,
    onNext: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        PeriodArrow(
            previous = true,
            enabled = true,
            onClick = onPrevious,
        )
        Text(
            text = title,
            style = IosText.subhead,
            color = IosColor.label,
            textAlign = TextAlign.Center,
            modifier = Modifier
                .weight(1f)
                .padding(horizontal = 8.dp),
        )
        PeriodArrow(
            previous = false,
            enabled = canGoNext,
            onClick = onNext,
        )
    }
}

@Composable
private fun PeriodArrow(previous: Boolean, enabled: Boolean, onClick: () -> Unit) {
    Box(
        modifier = Modifier.size(42.dp)
            .then(if (enabled) Modifier.iosClickable(pressedScale = 0.9f, onClick = onClick) else Modifier)
            .background(IosColor.card, CircleShape),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            if (previous) Icons.AutoMirrored.Filled.KeyboardArrowLeft else Icons.AutoMirrored.Filled.KeyboardArrowRight,
            contentDescription = if (previous) "上一期" else "下一期",
            tint = if (enabled) IosColor.blueText else IosColor.tertiaryLabel,
        )
    }
}

@Composable
private fun TotalCard(
    totalCents: Long,
    type: TransactionType,
    stats: List<CategoryStat>,
    onTypeSelect: (TransactionType) -> Unit,
    modifier: Modifier = Modifier,
) {
    val income = type == TransactionType.INCOME
    OverviewCard(modifier, tint = if (income) IosColor.income else IosColor.blue) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f).padding(end = 12.dp)) {
                IosSegmented(
                    options = listOf("支出", "收入"),
                    selectedIndex = if (income) 1 else 0,
                    onSelect = { onTypeSelect(if (it == 1) TransactionType.INCOME else TransactionType.EXPENSE) },
                    modifier = Modifier.width(134.dp),
                )
                MoneyText(
                    totalCents, Modifier.padding(top = 10.dp),
                    color = if (income) IosColor.incomeText else IosColor.label,
                )
            }
            CategoryRing(stats)
        }
    }
}

@Composable
private fun CategoryRing(stats: List<CategoryStat>) {
    val track = IosColor.track
    val parts = remember(stats) { stats.map { categoryColor(it.category) to it.percentage } }
    val progress = remember { Animatable(0f) }
    LaunchedEffect(parts) {
        progress.snapTo(0f)
        progress.animateTo(1f, IosMotion.spec(durationMillis = 425))
    }
    Box(Modifier.size(98.dp), contentAlignment = Alignment.Center) {
        Canvas(Modifier.fillMaxSize().padding(6.dp)) {
            val stroke = Stroke(11.dp.toPx())
            drawCircle(track, style = stroke)
            var start = -90f
            parts.forEach { (color, fraction) ->
                val angle = 360f * fraction
                val gap = if (parts.size == 1) 0f else minOf(3f, angle * 0.15f)
                drawArc(color, start + gap / 2f, (angle - gap) * progress.value, false, style = stroke)
                start += angle
            }
        }
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(stats.sumOf { it.count }.toString(), style = IosText.title2, color = IosColor.label)
            Text("笔", style = IosText.caption, color = IosColor.secondaryLabel)
        }
    }
}

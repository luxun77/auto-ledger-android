package com.bookkeeping.app.ui.screen.stats

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.bookkeeping.app.data.local.entity.TransactionType
import com.bookkeeping.app.ui.screen.transactions.categoryVisual
import com.bookkeeping.app.ui.theme.IosColor
import com.bookkeeping.app.ui.theme.IosMotion
import com.bookkeeping.app.ui.theme.IosText
import com.bookkeeping.app.ui.theme.MoneyText
import java.util.Locale

@Composable
fun CategoryBreakdown(
    stats: List<CategoryStat>,
    viewingType: TransactionType,
    modifier: Modifier = Modifier,
) {
    if (stats.isEmpty()) {
        Text("本期还没有记录", style = IosText.footnote, color = IosColor.secondaryLabel, modifier = modifier)
        return
    }
    Column(modifier, verticalArrangement = Arrangement.spacedBy(16.dp)) {
        stats.forEach { stat ->
            val visual = categoryVisual(stat.category)
            val fraction by animateFloatAsState(
                stat.percentage.coerceIn(0f, 1f), IosMotion.spec(), label = "categoryShare",
            )
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(11.dp)) {
                Box(Modifier.size(36.dp).background(visual.color.copy(alpha = IosColor.tileAlpha), CircleShape),
                    contentAlignment = Alignment.Center) {
                    Icon(visual.icon, null, tint = visual.color, modifier = Modifier.size(20.dp))
                }
                Column(Modifier.weight(1f)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(stat.category.displayName, style = IosText.subhead, color = IosColor.label)
                        Text(
                            "  " + stat.count + " 笔 · " + String.format(Locale.US, "%.1f%%", stat.percentage * 100),
                            style = IosText.caption, color = IosColor.secondaryLabel,
                        )
                        Box(Modifier.weight(1f), contentAlignment = Alignment.CenterEnd) {
                            MoneyText(stat.totalCents, style = IosText.amount,
                                color = if (viewingType == TransactionType.INCOME) IosColor.incomeText else IosColor.label)
                        }
                    }
                    Box(Modifier.padding(top = 6.dp).fillMaxWidth().height(5.dp).background(IosColor.track, CircleShape)) {
                        Box(Modifier.fillMaxHeight().fillMaxWidth(fraction).background(visual.color, CircleShape))
                    }
                }
            }
        }
    }
}

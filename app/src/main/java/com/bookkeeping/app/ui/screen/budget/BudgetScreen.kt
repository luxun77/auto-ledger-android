package com.bookkeeping.app.ui.screen.budget

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ReceiptLong
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import com.bookkeeping.app.data.local.entity.TransactionCategory
import com.bookkeeping.app.ui.screen.transactions.categoryVisual
import com.bookkeeping.app.ui.sound.DialogSound
import com.bookkeeping.app.ui.sound.UiSound
import com.bookkeeping.app.ui.theme.IosCard
import com.bookkeeping.app.ui.theme.IosColor
import com.bookkeeping.app.ui.theme.IosEmptyHint
import com.bookkeeping.app.ui.theme.IosEnter
import com.bookkeeping.app.ui.theme.IosMotion
import com.bookkeeping.app.ui.theme.IosPill
import com.bookkeeping.app.ui.theme.IosPrimaryButton
import com.bookkeeping.app.ui.theme.IosShape
import com.bookkeeping.app.ui.theme.IosSheet
import com.bookkeeping.app.ui.theme.IosText
import com.bookkeeping.app.ui.theme.IosTextButton
import com.bookkeeping.app.ui.theme.MoneyText
import com.bookkeeping.app.ui.theme.OverviewCard
import com.bookkeeping.app.ui.theme.iosClickable
import com.bookkeeping.app.ui.theme.yuan

// 预算页（方案 A · iOS 原生感）。
// 一条可滚动的列表：总预算卡 → 分类预算（有才显示）→ 本月支出构成。
// 以前只有「总预算卡 + 分类预算」，没设分类预算时下半页整块是空的；
// 所以加了「每天还能花 / 照这样花本月会花」两个数字，和自动生成的「本月支出构成」。
@Composable
fun BudgetScreen(viewModel: BudgetViewModel = hiltViewModel()) {
    val budget by viewModel.budget.collectAsState()
    val expenseByCategory by viewModel.expenseByCategory.collectAsState()
    val totalExpense by viewModel.totalExpenseCents.collectAsState()
    // 预算周期：从「每月几号」开始（发工资日），到下个月同一天的前一天结束
    val cycle by viewModel.cycle.collectAsState()
    val daysRemaining = cycle.daysRemaining
    val daysElapsed = cycle.daysElapsed
    val daysInMonth = cycle.daysTotal

    // 对话框状态
    var showEditTotal by remember { mutableStateOf(false) }
    var showAddCategory by remember { mutableStateOf(false) }
    var editingCategory by remember { mutableStateOf<TransactionCategory?>(null) }
    var showCyclePicker by remember { mutableStateOf(false) }

    val hasBudget = budget.monthlyTotalCents > 0L
    val remainingCents = (budget.monthlyTotalCents - totalExpense).coerceAtLeast(0L)
    // 每天还能花：剩余预算 ÷ 剩余天数
    val perDayCents = if (hasBudget && daysRemaining > 0) remainingCents / daysRemaining else 0L
    // 按目前速度本月会花多少：已花 ÷ 已过天数 × 本月天数
    val projectedCents = if (daysElapsed > 0) totalExpense * daysInMonth / daysElapsed else totalExpense
    // 已过这些天平均每天花多少：给「照这样花」这个数字做解释，免得看不懂它怎么算出来的
    val perDaySpentCents = if (daysElapsed > 0) totalExpense / daysElapsed else totalExpense

    // 支出构成：只列真的花过钱的分类，金额多的排前面
    val breakdown = remember(expenseByCategory) {
        expenseByCategory.entries
            .filter { it.value > 0L }
            .sortedByDescending { it.value }
            .map { it.key to it.value }
    }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .background(IosColor.background),
        contentPadding = PaddingValues(bottom = 32.dp),
    ) {
        item(key = "title") {
            Text(
                text = "预算",
                style = IosText.largeTitle,
                color = IosColor.label,
                modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 16.dp),
            )
        }

        item(key = "total") {
            TotalBudgetCard(
                budgetCents = budget.monthlyTotalCents,
                spentCents = totalExpense,
                perDayCents = perDayCents,
                projectedCents = projectedCents,
                perDayHint = "还剩 " + daysRemaining + " 天",
                projectedHint = "日均 " + yuan(perDaySpentCents),
                cycleLabel = cycle.label,
                onEdit = { showEditTotal = true },
                onEditCycle = { showCyclePicker = true },
                modifier = Modifier.padding(horizontal = 16.dp),
            )
        }

        item(key = "category_header") {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 16.dp, end = 4.dp, top = 20.dp, bottom = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "分类预算",
                    style = IosText.headline,
                    color = IosColor.label,
                    modifier = Modifier.weight(1f),
                )
                IosTextButton(
                    text = "+ 添加",
                    onClick = { showAddCategory = true },
                )
            }
        }

        if (budget.perCategory.isNotEmpty()) {
            item(key = "category_list") {
                IosCard(
                    modifier = Modifier.padding(horizontal = 16.dp),
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 2.dp),
                ) {
                    budget.perCategory.entries.toList().forEachIndexed { index, entry ->
                        IosEnter(index = index) {
                            Column {
                                if (index > 0) {
                                    CategorySeparator()
                                }
                                CategoryBudgetRow(
                                    category = entry.key,
                                    budgetCents = entry.value,
                                    spentCents = expenseByCategory[entry.key] ?: 0L,
                                    onEdit = { editingCategory = entry.key },
                                    onRemove = { viewModel.removeCategoryBudget(entry.key) },
                                )
                            }
                        }
                    }
                }
            }
        }

        item(key = "breakdown_header") {
            Text(
                text = "周期支出构成",
                style = IosText.headline,
                color = IosColor.label,
                modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 20.dp, bottom = 8.dp),
            )
        }

        if (breakdown.isEmpty()) {
            item(key = "breakdown_empty") {
                IosEmptyHint(
                    icon = Icons.AutoMirrored.Filled.ReceiptLong,
                    title = "这个周期还没有支出",
                    body = "记一笔之后，这里会按分类列出花了多少",
                )
            }
        } else {
            item(key = "breakdown_list") {
                IosCard(
                    modifier = Modifier.padding(horizontal = 16.dp),
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 2.dp),
                ) {
                    breakdown.forEachIndexed { index, pair ->
                        IosEnter(index = index) {
                            Column {
                                if (index > 0) {
                                    CategorySeparator()
                                }
                                SpendingShareRow(
                                    category = pair.first,
                                    spentCents = pair.second,
                                    totalCents = totalExpense,
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    // 总预算对话框
    if (showEditTotal) {
        DialogSound()
        EditBudgetDialog(
            title = "设置月预算",
            initialYuan = budget.monthlyTotalCents / 100.0,
            pickCategory = false,
            onDismiss = { showEditTotal = false },
            onConfirm = { _, yuan ->
                viewModel.setMonthlyTotal(yuan)
                showEditTotal = false
            },
        )
    }

    // 添加分类预算对话框
    if (showAddCategory) {
        DialogSound()
        EditBudgetDialog(
            title = "添加分类预算",
            pickCategory = true,
            excludeCategories = budget.perCategory.keys,
            onDismiss = { showAddCategory = false },
            onConfirm = { cat, yuan ->
                if (cat != null) viewModel.setCategoryBudget(cat, yuan)
                showAddCategory = false
            },
        )
    }

    // 预算周期起始日
    if (showCyclePicker) {
        DialogSound()
        CycleStartDaySheet(
            current = budget.cycleStartDay,
            onDismiss = { showCyclePicker = false },
            onPick = { day ->
                viewModel.setCycleStartDay(day)
                showCyclePicker = false
            },
        )
    }

    // 编辑某分类预算对话框
    editingCategory?.let { cat ->
        DialogSound()
        EditBudgetDialog(
            title = "${cat.displayName} 预算",
            initialYuan = (budget.perCategory[cat] ?: 0L) / 100.0,
            pickCategory = false,
            initialCategory = cat,
            onDismiss = { editingCategory = null },
            onConfirm = { _, yuan ->
                viewModel.setCategoryBudget(cat, yuan)
                editingCategory = null
            },
        )
    }
}

@Composable
private fun TotalBudgetCard(
    budgetCents: Long,
    spentCents: Long,
    perDayCents: Long,
    projectedCents: Long,
    perDayHint: String,
    projectedHint: String,
    cycleLabel: String,
    onEdit: () -> Unit,
    onEditCycle: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val hasBudget = budgetCents > 0
    val ratio = if (hasBudget) (spentCents.toFloat() / budgetCents.toFloat()) else 0f
    val remainingCents = (budgetCents - spentCents).coerceAtLeast(0L)
    val overSpent = spentCents > budgetCents && hasBudget

    // 刚从「没超」变成「超支」时提醒一声；一打开页面就超支的不响，免得每次进来都吓一跳
    val context = LocalContext.current
    var wasOverSpent by remember { mutableStateOf(overSpent) }
    LaunchedEffect(overSpent) {
        if (overSpent && !wasOverSpent) UiSound.play(context, UiSound.Kind.WARN)
        wasOverSpent = overSpent
    }

    OverviewCard(modifier, tint = if (overSpent) IosColor.red else Color(0xFF3AC6BE)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                when {
                    !hasBudget -> "本期支出"
                    overSpent -> "已超支"
                    else -> "剩余预算"
                },
                style = IosText.subhead, color = IosColor.label, modifier = Modifier.weight(1f),
            )
            Text(cycleLabel + "  ›", style = IosText.footnote, color = IosColor.blueText,
                modifier = Modifier.iosClickable(onClick = onEditCycle).padding(vertical = 6.dp))
        }
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().iosClickable(onClick = onEdit)) {
            MoneyText(
                when {
                    !hasBudget -> spentCents
                    overSpent -> spentCents - budgetCents
                    else -> remainingCents
                },
                modifier = Modifier.weight(1f),
                color = if (overSpent) IosColor.redText else IosColor.label,
            )
            if (hasBudget) Text("调整", style = IosText.subhead, color = IosColor.blueText)
        }
        if (!hasBudget) {
            IosPrimaryButton("设置月预算", onClick = onEdit, modifier = Modifier.fillMaxWidth().padding(top = 14.dp))
        } else {
            BudgetProgressBar(ratio = ratio, modifier = Modifier.fillMaxWidth().padding(top = 14.dp))
            Row(modifier = Modifier.fillMaxWidth().padding(top = 8.dp)) {
                Text("已用 " + yuan(spentCents), style = IosText.footnote, color = IosColor.secondaryLabel, modifier = Modifier.weight(1f))
                Text("预算 " + yuan(budgetCents), style = IosText.footnote, color = IosColor.secondaryLabel)
            }
            Row(
                modifier = Modifier.fillMaxWidth().padding(top = 14.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                PaceTile("每天可用", perDayCents, false, perDayHint, Modifier.weight(1f))
                PaceTile("预计总支出", projectedCents, projectedCents > budgetCents, projectedHint, Modifier.weight(1f))
            }
        }
    }
}

@Composable
private fun PaceTile(label: String, cents: Long, warn: Boolean, hint: String, modifier: Modifier) {
    Column(modifier.background(IosColor.fill, IosShape.small).padding(horizontal = 12.dp, vertical = 10.dp)) {
        Text(label, style = IosText.caption, color = IosColor.secondaryLabel)
        MoneyText(cents, Modifier.padding(vertical = 3.dp), IosText.amount, if (warn) IosColor.redText else IosColor.label)
        Text(hint, style = IosText.caption, color = IosColor.secondaryLabel)
    }
}

// 预算周期从每月几号开始：1–28 号，选 1 就是自然月
@Composable
private fun CycleStartDaySheet(
    current: Int,
    onDismiss: () -> Unit,
    onPick: (Int) -> Unit,
) {
    IosSheet(title = "预算从每月几号开始", onDismiss = onDismiss) { close ->
        Text(
            text = "从发工资那天开始，到下个月同一天的前一天结束。选 1 号就是原来的自然月。",
            style = IosText.caption,
            color = IosColor.secondaryLabel,
            modifier = Modifier.padding(top = 4.dp, bottom = 12.dp),
        )
        (1..28).chunked(4).forEach { row ->
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                row.forEach { day ->
                    Box(
                        modifier = Modifier.weight(1f),
                        contentAlignment = Alignment.Center,
                    ) {
                        IosPill(
                            label = day.toString(),
                            selected = day == current,
                            onClick = { close { onPick(day) } },
                        )
                    }
                }
            }
        }
    }
}

// 分类预算行：分类名 + 已用/预算 + 进度条 + 删除按钮
@Composable
private fun CategoryBudgetRow(
    category: TransactionCategory,
    budgetCents: Long,
    spentCents: Long,
    onEdit: () -> Unit,
    onRemove: () -> Unit,
) {
    val ratio = if (budgetCents > 0) (spentCents.toFloat() / budgetCents.toFloat()) else 0f
    val overSpent = spentCents > budgetCents
    val visual = categoryVisual(category)

    Column(modifier = Modifier.padding(vertical = 12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(visual.icon, null, tint = visual.color, modifier = Modifier.padding(end = 12.dp).size(24.dp))
            Column(
                modifier = Modifier
                    .weight(1f)
                    .iosClickable(onClick = onEdit)
            ) {
                Text(
                    text = category.displayName,
                    style = IosText.body,
                    color = IosColor.label,
                )
                Text(
                    text = "¥${"%.2f".format(spentCents / 100.0)} / ¥${"%.2f".format(budgetCents / 100.0)}",
                    style = IosText.footnote,
                    color = if (overSpent) IosColor.redText else IosColor.secondaryLabel,
                    modifier = Modifier.padding(top = 2.dp),
                )
            }
            Box(
                modifier = Modifier
                    .size(36.dp)
                    .iosClickable(pressedScale = 0.9f, onClick = onRemove),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = Icons.Default.Delete,
                    contentDescription = "删除",
                    tint = IosColor.tertiaryLabel,
                    modifier = Modifier.size(18.dp),
                )
            }
        }
        BudgetProgressBar(
            ratio = ratio,
            color = if (ratio < 0.8f) visual.color else progressColor(ratio),
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 8.dp),
        )
        if (overSpent) {
            Text(
                text = "已超支 ¥${"%.2f".format((spentCents - budgetCents) / 100.0)}",
                style = IosText.caption,
                color = IosColor.redText,
                modifier = Modifier.padding(top = 4.dp),
            )
        }
    }
}

// 支出构成行：分类图标 + 分类名 + 本月已花 + 占本月总支出的比例条
@Composable
private fun SpendingShareRow(
    category: TransactionCategory,
    spentCents: Long,
    totalCents: Long,
) {
    val visual = categoryVisual(category)
    val share = if (totalCents > 0L) spentCents.toFloat() / totalCents.toFloat() else 0f

    Column(modifier = Modifier.padding(vertical = 12.dp)) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(36.dp)
                    .clip(CircleShape)
                    .background(visual.color.copy(alpha = IosColor.tileAlpha)),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = visual.icon,
                    contentDescription = category.displayName,
                    tint = visual.color,
                    modifier = Modifier.size(18.dp),
                )
            }
            Text(
                text = category.displayName,
                style = IosText.body,
                color = IosColor.label,
                modifier = Modifier.weight(1f),
            )
            Text(
                text = "¥" + "%.2f".format(spentCents / 100.0),
                style = IosText.amount,
                color = IosColor.label,
            )
        }
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.padding(top = 8.dp),
        ) {
            BudgetProgressBar(
                ratio = share,
                color = visual.color,
                modifier = Modifier.weight(1f),
            )
            Text(
                text = "%.0f%%".format(share * 100),
                style = IosText.caption,
                color = IosColor.secondaryLabel,
                modifier = Modifier.padding(start = 8.dp),
            )
        }
    }
}

// 行间细线：左边留出缩进
@Composable
private fun CategorySeparator() {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 16.dp)
            .height(1.dp)
            .background(IosColor.separator)
    )
}

// 进度条：轨道浅灰，进度色按占比走；传了 color 就用传进来的颜色
@Composable
private fun BudgetProgressBar(ratio: Float, modifier: Modifier = Modifier, color: Color? = null) {
    val animated by animateFloatAsState(
        targetValue = ratio.coerceIn(0f, 1f),
        animationSpec = IosMotion.spec<Float>(durationMillis = IosMotion.fastMs),
        label = "budgetProgress",
    )
    Box(
        modifier = modifier
            .height(6.dp)
            .clip(IosShape.pill)
            .background(IosColor.track)
    ) {
        Box(
            modifier = Modifier
                .fillMaxHeight()
                .fillMaxWidth(animated)
                .clip(IosShape.pill)
                .background(color ?: progressColor(ratio))
        )
    }
}

// 进度条颜色：< 80% 蓝，80-100% 橙，超支红
@Composable
private fun progressColor(ratio: Float): Color = when {
    ratio < 0.8f -> IosColor.blue
    ratio < 1.0f -> IosColor.warn
    else -> IosColor.red
}

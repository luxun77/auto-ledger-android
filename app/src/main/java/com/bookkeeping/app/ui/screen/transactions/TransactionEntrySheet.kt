package com.bookkeeping.app.ui.screen.transactions

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.Storefront
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.bookkeeping.app.data.local.entity.TransactionCategory
import com.bookkeeping.app.data.local.entity.TransactionEntity
import com.bookkeeping.app.data.local.entity.TransactionType
import com.bookkeeping.app.notification.PendingAmount
import com.bookkeeping.app.notification.PurchaseNote
import com.bookkeeping.app.ui.sound.UiSound
import com.bookkeeping.app.ui.theme.*
import java.math.BigDecimal
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
internal fun TransactionEntrySheet(
    initialCategory: TransactionCategory,
    transaction: TransactionEntity? = null,
    onDismiss: () -> Unit,
    onDelete: (() -> Unit)? = null,
    onIgnore: (() -> Unit)? = null,
    onSave: (Long, TransactionType, TransactionCategory, String, String, Boolean) -> Unit,
) {
    val context = LocalContext.current
    val focus = LocalFocusManager.current
    val pending = transaction?.let(PendingAmount::isPending) == true
    val title = when {
        pending -> "补上金额"
        transaction != null -> "编辑账单"
        else -> "记一笔"
    }
    val date = remember(transaction?.timestamp) {
        SimpleDateFormat("M月d日  HH:mm", Locale.CHINA).format(Date(transaction?.timestamp ?: System.currentTimeMillis()))
    }
    var amount by rememberSaveable {
        mutableStateOf(if (transaction == null || pending) "" else BigDecimal.valueOf(transaction.amountCents, 2).toPlainString())
    }
    val startType = if (transaction != null) transaction.type else if (initialCategory == TransactionCategory.SALARY)
        TransactionType.INCOME.name else TransactionType.EXPENSE.name
    var income by rememberSaveable { mutableStateOf(startType == TransactionType.INCOME.name) }
    // 来回切换收支时分别保留分类，编辑旧账时包含所有历史选项。
    var expenseCategory by rememberSaveable {
        mutableStateOf(if (startType == TransactionType.EXPENSE.name) initialCategory else TransactionCategory.FOOD)
    }
    var incomeCategory by rememberSaveable {
        mutableStateOf(if (startType == TransactionType.INCOME.name) initialCategory else TransactionCategory.SALARY)
    }
    val category = if (income) incomeCategory else expenseCategory
    var expandIncome by rememberSaveable { mutableStateOf(false) }
    val options = if (income) incomeChoices(incomeCategory, expandIncome) else expenseChoices(expenseCategory)
    var merchant by rememberSaveable { mutableStateOf(transaction?.merchant.orEmpty()) }
    val originalNote = remember(transaction) { transaction?.let(PurchaseNote::visible).orEmpty() }
    var note by rememberSaveable { mutableStateOf(originalNote) }
    var learnCategory by rememberSaveable { mutableStateOf(transaction?.merchant?.isNotBlank() == true) }
    val cents = remember(amount) {
        runCatching { amount.toBigDecimal().movePointRight(2).longValueExact() }.getOrNull()?.takeIf { it > 0L }
    }
    IosSheet(
        title = title,
        onDismiss = onDismiss,
        heading = {
            Row(
                Modifier.fillMaxWidth().padding(start = 21.dp, end = 18.dp, top = 5.dp, bottom = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    Text(title, style = IosText.title2, color = IosColor.label)
                    Text(date, style = IosText.caption, color = IosColor.secondaryLabel)
                }
                IosSegmented(
                    options = listOf("支出", "收入"),
                    selectedIndex = if (income) 1 else 0,
                    onSelect = { income = it == 1; focus.clearFocus() },
                    modifier = Modifier.fillMaxWidth(0.46f),
                )
            }
        },
        saveEnabled = cents != null,
        onSave = save@{ close ->
            val value = cents ?: return@save
            val type = if (income) TransactionType.INCOME else TransactionType.EXPENSE
            val shop = merchant.trim()
            val memo = note.trim()
            val learn = learnCategory
            focus.clearFocus()
            close {
                UiSound.play(context, UiSound.Kind.SAVE)
                onSave(value, type, category, shop, memo, learn)
            }
        },
    ) { close ->
        EntryAmount(amount, { amount = it }, income)
        if (pending) Text("补上实际金额后，这笔账才会计入统计。", color = IosColor.secondaryLabel,
            style = IosText.footnote, modifier = Modifier.padding(bottom = 8.dp))
        if (income && incomeCategory in standardIncome) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                IosTextButton(if (expandIncome) "常用分类" else "全部分类", { expandIncome = !expandIncome })
            }
        }
        TransactionCategoryPillGrid(
            selected = category,
            onSelect = { if (income) incomeCategory = it else expenseCategory = it; focus.clearFocus() },
            options = options,
            modifier = Modifier.background(IosColor.card, RoundedCornerShape(23.dp)).padding(10.dp),
        )
        Column(
            Modifier.padding(top = 12.dp).fillMaxWidth().background(IosColor.card, RoundedCornerShape(20.dp)),
        ) {
            LedgerField(Icons.Outlined.Storefront, "商家", "店名或对方姓名", merchant, { merchant = it }, ImeAction.Next)
            Box(Modifier.padding(start = 48.dp).fillMaxWidth().height(0.5.dp).background(IosColor.separator))
            LedgerField(Icons.Outlined.Edit, "备注", "填写用途（选填）", note, { note = it }, ImeAction.Done)
        }
        if (note == originalNote && transaction != null && PurchaseNote.learned(transaction)) {
            Text("沿用这家店的常用备注，可直接修改", style = IosText.caption, color = IosColor.secondaryLabel,
                modifier = Modifier.padding(top = 8.dp, start = 6.dp))
        }
        if (transaction?.merchant?.isNotBlank() == true) {
            Row(Modifier.fillMaxWidth().padding(top = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                IosCheck(learnCategory) { learnCategory = it }
                Text("记住这家店的分类", style = IosText.footnote, color = IosColor.secondaryLabel,
                    modifier = Modifier.iosClickable { learnCategory = !learnCategory })
            }
        }
        if (onDelete != null || onIgnore != null) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Center) {
                if (onIgnore != null) IosTextButton("以后这类不记", { close(onIgnore) })
                if (onDelete != null) IosTextButton("删除账单", { close(onDelete) }, color = IosColor.redText)
            }
        }
    }
}

@Composable
private fun EntryAmount(amount: String, onChange: (String) -> Unit, income: Boolean) {
    val focus = LocalFocusManager.current
    val color = if (income) IosColor.incomeText else IosColor.label
    val style = IosText.heroAmount.copy(
        fontSize = when { amount.length > 9 -> 28.sp; amount.length > 7 -> 34.sp; else -> 42.sp },
        lineHeight = 52.sp, color = color, textAlign = TextAlign.Start,
    )
    val measurer = rememberTextMeasurer()
    val amountWidth = with(LocalDensity.current) {
        measurer.measure(amount.ifEmpty { "0.00" }, style, maxLines = 1).size.width.toDp() + 3.dp
    }
    BasicTextField(
        value = amount, onValueChange = { input -> editableYuan(input)?.let(onChange) },
        modifier = Modifier.fillMaxWidth().semantics { contentDescription = "金额，单位元" },
        textStyle = style, singleLine = true, cursorBrush = SolidColor(IosColor.blue),
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal, imeAction = ImeAction.Done),
        keyboardActions = KeyboardActions(onDone = { focus.clearFocus() }),
        decorationBox = { inner ->
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 14.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.Center,
            ) {
                Text("¥", style = style.copy(fontSize = 30.sp),
                    color = if (amount.isEmpty()) IosColor.tertiaryLabel else color,
                    modifier = Modifier.padding(end = 4.dp).offset(y = 3.dp))
                Box(Modifier.width(amountWidth), contentAlignment = Alignment.CenterStart) {
                    if (amount.isEmpty()) Text("0.00", style = style, color = IosColor.tertiaryLabel)
                    inner()
                }
            }
        },
    )
}

@Composable
private fun LedgerField(
    icon: ImageVector, label: String, hint: String, value: String, onChange: (String) -> Unit, action: ImeAction,
) {
    val focus = LocalFocusManager.current
    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Icon(icon, null, tint = IosColor.secondaryLabel, modifier = Modifier.size(20.dp))
        Text(label, style = IosText.subhead, color = IosColor.label)
        BasicTextField(
            value = value, onValueChange = onChange, singleLine = true,
            modifier = Modifier.weight(1f).semantics { contentDescription = label },
            textStyle = IosText.body.copy(color = IosColor.label), cursorBrush = SolidColor(IosColor.blue),
            keyboardOptions = KeyboardOptions(imeAction = action),
            keyboardActions = KeyboardActions(onDone = { focus.clearFocus() }),
            decorationBox = { inner ->
                Box(Modifier.fillMaxWidth().heightIn(min = 52.dp), contentAlignment = Alignment.CenterStart) {
                    if (value.isEmpty()) Text(hint, style = IosText.subhead, color = IosColor.tertiaryLabel)
                    inner()
                }
            },
        )
    }
}

internal fun expenseChoices(selected: TransactionCategory) = TransactionCategory.entries.filter {
    it != TransactionCategory.SALARY || it == selected
}

private val standardIncome = listOf(
    TransactionCategory.SALARY, TransactionCategory.TRANSFER,
    TransactionCategory.INVESTMENT, TransactionCategory.OTHER,
)
internal fun incomeChoices(selected: TransactionCategory, expanded: Boolean = false) =
    if (!expanded && selected in standardIncome) standardIncome
    else standardIncome + TransactionCategory.entries.filterNot { it in standardIncome }

/** 尽量等分行数，例如 13 个选项分成 4/3/3/3，过滤预算后也不会多出孤立的末行。 */
internal fun <T> categoryRows(items: List<T>, columns: Int): List<List<T>> {
    if (items.isEmpty()) return emptyList()
    val count = (items.size + columns - 1) / columns
    var start = 0
    return List(count) { i ->
        val size = items.size / count + if (i < items.size % count) 1 else 0
        items.subList(start, start + size).also { start += size }
    }
}

@Composable
internal fun TransactionCategoryPillGrid(
    selected: TransactionCategory?,
    onSelect: (TransactionCategory) -> Unit,
    modifier: Modifier = Modifier,
    options: List<TransactionCategory> = TransactionCategory.entries,
) {
    BoxWithConstraints(modifier.fillMaxWidth()) {
        val style = IosText.footnote.copy(fontWeight = FontWeight.SemiBold)
        val measurer = rememberTextMeasurer()
        val widest = remember(measurer, options, style) {
            options.maxOfOrNull { measurer.measure(it.displayName, style, maxLines = 1).size.width } ?: 0
        }
        val cell = with(LocalDensity.current) { widest.toDp() }.coerceAtLeast(52.dp) + 2.dp
        val columns = ((maxWidth + 4.dp) / (cell + 4.dp)).toInt().coerceIn(1, 4)
        val compact = maxWidth < 300.dp
        Column(verticalArrangement = Arrangement.spacedBy(if (compact) 3.dp else 6.dp)) {
            categoryRows(options, columns).forEach { row ->
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    row.forEach { item ->
                        val active = selected == item
                        val visual = categoryVisual(item)
                        val fill by animateColorAsState(
                            if (active) IosColor.blueButton else visual.color.copy(alpha = IosColor.tileAlpha),
                            IosMotion.spec(durationMillis = 160), label = "choiceFill",
                        )
                        val scale by animateFloatAsState(
                            if (active) 1.08f else 1f, spring(0.68f, 580f), label = "categoryScale",
                        )
                        Column(
                            modifier = Modifier.weight(1f)
                                .semantics { this.selected = active }
                                .iosClickable(pressedScale = 0.93f) { onSelect(item) }
                                .padding(vertical = if (compact) 3.dp else 5.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(5.dp),
                        ) {
                            Box(Modifier.size(38.dp).scale(scale).background(fill, CircleShape),
                                contentAlignment = Alignment.Center) {
                                Icon(visual.icon, null, tint = if (active) Color.White else visual.color,
                                    modifier = Modifier.size(21.dp))
                                if (active) Box(Modifier.align(Alignment.BottomEnd)
                                    .offset(x = 3.dp, y = 2.dp).size(16.dp).background(IosColor.card, CircleShape)
                                    .padding(1.5.dp).background(IosColor.blueButton, CircleShape),
                                    contentAlignment = Alignment.Center) {
                                    Icon(Icons.Filled.Check, null, tint = Color.White, modifier = Modifier.size(11.dp))
                                }
                            }
                            Text(item.displayName, style = IosText.footnote,
                                fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal,
                                color = if (active) IosColor.blueText else IosColor.label)
                        }
                    }
                }
            }
        }
    }
}

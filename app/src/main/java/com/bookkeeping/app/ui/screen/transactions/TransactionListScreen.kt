package com.bookkeeping.app.ui.screen.transactions

import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.filled.ReceiptLong
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.sp
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.bookkeeping.app.data.local.entity.TransactionCategory
import com.bookkeeping.app.data.local.entity.TransactionEntity
import com.bookkeeping.app.data.local.entity.TransactionSource
import com.bookkeeping.app.data.local.entity.TransactionType
import com.bookkeeping.app.notification.IgnoreRules
import com.bookkeeping.app.notification.NotificationListenerHelper
import com.bookkeeping.app.notification.PaymentNotificationListenerService
import com.bookkeeping.app.notification.PendingAmount
import com.bookkeeping.app.notification.PurchaseNote
import com.bookkeeping.app.notification.SmsPermissionHelper
import com.bookkeeping.app.ui.screen.settings.AccessibilityHealth
import com.bookkeeping.app.ui.screen.settings.AccessibilityHealthSheet
import com.bookkeeping.app.ui.screen.settings.rememberAccessibilityHealth
import com.bookkeeping.app.ui.sound.DialogSound
import com.bookkeeping.app.ui.sound.UiSound
import com.bookkeeping.app.ui.theme.ExpenseComparison
import com.bookkeeping.app.ui.theme.IosColor
import com.bookkeeping.app.ui.theme.IosEmptyHint
import com.bookkeeping.app.ui.theme.IosEnter
import com.bookkeeping.app.ui.theme.IosField
import com.bookkeeping.app.ui.theme.IosMotion
import com.bookkeeping.app.ui.theme.IosPill
import com.bookkeeping.app.ui.theme.IosPrimaryButton
import com.bookkeeping.app.ui.theme.IosPulseDot
import com.bookkeeping.app.ui.theme.IosShape
import com.bookkeeping.app.ui.theme.IosSheet
import com.bookkeeping.app.ui.theme.IosText
import com.bookkeeping.app.ui.theme.IosTextButton
import com.bookkeeping.app.ui.theme.MoneyText
import com.bookkeeping.app.ui.theme.OverviewCard
import com.bookkeeping.app.ui.theme.iosClickable
import com.bookkeeping.app.ui.theme.yuan
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

@Composable
fun TransactionListScreen(
    viewModel: TransactionViewModel = hiltViewModel()
) {
    val transactions by viewModel.displayedTransactions.collectAsState()
    val monthlyExpense by viewModel.monthlyExpenseCents.collectAsState()
    val monthlyIncome by viewModel.monthlyIncomeCents.collectAsState()
    val monthlyInvestment by viewModel.monthlyInvestmentCents.collectAsState()
    val todayExpense by viewModel.todayExpenseCents.collectAsState()
    val selectedCategory by viewModel.categoryFilter.collectAsState()
    var showAddSheet by remember { mutableStateOf(false) }
    var editing by remember { mutableStateOf<TransactionEntity?>(null) }
    // 哪一行正露着右边的「删除」按钮：同一时间只允许一行，列表一滚动就收回
    var revealedId by remember { mutableStateOf<Long?>(null) }
    val listState = rememberLazyListState()
    LaunchedEffect(listState.isScrollInProgress) {
        if (listState.isScrollInProgress) revealedId = null
    }

    var ignoringTx by remember { mutableStateOf<TransactionEntity?>(null) }

    // 监听 Activity 生命周期：每次回到前台时重新检查两类权限状态
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    var notificationListenerEnabled by remember { mutableStateOf(NotificationListenerHelper.isEnabled(context)) }
    var smsPermissionGranted by remember { mutableStateOf(SmsPermissionHelper.isGranted(context)) }
    val health = rememberAccessibilityHealth()
    var showPermissions by remember { mutableStateOf(false) }
    var showHealth by remember { mutableStateOf(false) }
    // 通知监听「权限开着但服务没连上」：进程重启后系统可能不重新绑定它。
    // 系统绑定要几秒，所以先等一会儿再判断，免得刚打开 App 就误报。
    var notifListenerConnected by remember { mutableStateOf(true) }
    // 回到前台时重新自检一次：用户可能刚在系统设置里开关过
    var recheckTick by remember { mutableStateOf(0) }
    LaunchedEffect(notificationListenerEnabled, recheckTick) {
        if (!notificationListenerEnabled) notifListenerConnected = true
        if (!notificationListenerEnabled) return@LaunchedEffect
        // 系统绑定服务要几秒：先等一会儿再判断，免得刚打开 App 就误报
        delay(8_000L)
        if (notificationListenerEnabled) {
            notifListenerConnected = PaymentNotificationListenerService.connectedAtMs > 0L
        }
    }
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                notificationListenerEnabled = NotificationListenerHelper.isEnabled(context)
                smsPermissionGranted = SmsPermissionHelper.isGranted(context)
                recheckTick++
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    // 先提交删除操作，列表收起动画由 LazyColumn 负责，切换页面不会取消删除。
    val requestDelete: (TransactionEntity) -> Unit = { tx ->
        revealedId = null
        UiSound.play(context, UiSound.Kind.TAP)
        viewModel.delete(tx)
    }

    // 新账目和金额变动使用不同的提示音。
    // 少了一笔（删除）不响，第一次进页面不响。
    val amountSignature = monthlyExpense + todayExpense + monthlyIncome + monthlyInvestment
    // 换分类筛选时列表条数会变，那不是新账目，不响。
    var lastCount by remember { mutableStateOf(transactions.size) }
    var lastAmounts by remember { mutableStateOf(amountSignature) }
    var lastFilter by remember { mutableStateOf(selectedCategory) }
    LaunchedEffect(transactions.size, amountSignature, selectedCategory) {
        if (selectedCategory == lastFilter) {
            if (transactions.size > lastCount) {
                // 手动记的那笔在保存时已经响过一声了，这里不再响第二声
                val newest = transactions.firstOrNull()
                // App 不在前台时不响：后台抓到账就出声很吓人（用户反馈过）
                val inForeground = lifecycleOwner.lifecycle.currentState
                    .isAtLeast(Lifecycle.State.RESUMED)
                if (newest != null && newest.amountCents > 0L &&
                    newest.source != TransactionSource.MANUAL.name && inForeground
                ) {
                    UiSound.play(context, UiSound.Kind.NOTIFY)
                }
            } else if (transactions.size == lastCount && amountSignature != lastAmounts) {
                if (lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) {
                    UiSound.play(context, UiSound.Kind.TICK)
                }
            }
        }
        lastCount = transactions.size
        lastAmounts = amountSignature
        lastFilter = selectedCategory
    }

    // SMS 权限请求 launcher
    val smsPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { results ->
        smsPermissionGranted = results.values.all { it }
    }

    // 按天分组，并给每一行算好「组内位置」（决定圆角）和「全局序号」（决定入场错峰）
    var searching by remember { mutableStateOf(false) }
    var query by remember { mutableStateOf("") }
    val keyword = query.trim()
    val matches = remember(transactions, keyword) {
        if (keyword.isEmpty()) transactions else transactions.filter {
            it.merchant.contains(keyword, ignoreCase = true) || PurchaseNote.visible(it).contains(keyword, ignoreCase = true)
        }
    }
    val dayGroups = remember(matches) { buildDayGroups(matches) }
    val closeSearch = { query = ""; searching = false }
    BackHandler(enabled = searching && editing == null, onBack = closeSearch)
    LaunchedEffect(searching, keyword, selectedCategory, showPermissions) {
        if (searching || showPermissions) listState.scrollToItem(0)
    }

    val missing = listOf(!notificationListenerEnabled, !smsPermissionGranted, health == AccessibilityHealth.OFF).count { it }
    Scaffold(
        containerColor = IosColor.background,
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        topBar = {
            if (searching) {
                val focus = remember { FocusRequester() }
                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    IosField(
                        value = query, onValueChange = { query = it },
                        placeholder = "搜索商家或备注", modifier = Modifier.weight(1f).focusRequester(focus),
                    )
                    IosTextButton(text = "取消", onClick = closeSearch, modifier = Modifier.padding(start = 12.dp))
                }
                LaunchedEffect(focus) { focus.requestFocus() }
            } else {
                HomeHeader(
                    missing = missing,
                    expanded = showPermissions,
                    togglePermissions = { showPermissions = !showPermissions },
                    onAdd = { revealedId = null; showAddSheet = true },
                    onSearch = { revealedId = null; searching = true },
                )
            }
        },
    ) { innerPadding ->
        LazyColumn(
            state = listState,
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
            contentPadding = PaddingValues(bottom = 24.dp),
        ) {
            if (!searching) {
                item(key = "summary") {
                    IosEnter(index = 1) {
                        MonthlySummaryCard(
                            monthlyExpenseCents = monthlyExpense,
                            todayExpenseCents = todayExpense,
                            monthlyIncomeCents = monthlyIncome,
                            monthlyInvestmentCents = monthlyInvestment,
                        )
                    }
                }

                if (health == AccessibilityHealth.DISCONNECTED) {
                    item(key = "accessibility") {
                        IosBanner(IosColor.red, "无障碍服务未连接", cta = "检查连接") { showHealth = true }
                    }
                }
                if (notificationListenerEnabled && !notifListenerConnected) {
                    item(key = "notification") {
                        IosBanner(IosColor.red, "通知监听未连接", cta = "修复") {
                            PaymentNotificationListenerService.requestRebind(context)
                            NotificationListenerHelper.openSettings(context)
                        }
                    }
                }
                if (missing > 0) {
                    item(key = "permissions") {
                        AnimatedVisibility(showPermissions) {
                            Column {
                                if (health == AccessibilityHealth.OFF) {
                                    IosBanner(IosColor.warn, "无障碍", "从付款页识别金额和商家", "去开启") { showHealth = true }
                                }
                                if (!notificationListenerEnabled) {
                                    IosBanner(IosColor.warn, "通知监听", "从微信、支付宝等通知记账", "去开启") {
                                        NotificationListenerHelper.openSettings(context)
                                    }
                                }
                                if (!smsPermissionGranted) {
                                    IosBanner(IosColor.warn, "短信权限", "从银行交易短信记账", "去授权") {
                                        smsPermissionLauncher.launch(SmsPermissionHelper.REQUIRED_PERMISSIONS)
                                    }
                                }
                            }
                        }
                    }
                }
            } else {
                item(key = "search_count") {
                    Text("共 " + matches.size + " 笔", style = IosText.footnote, color = IosColor.secondaryLabel,
                        modifier = Modifier.padding(horizontal = 18.dp, vertical = 6.dp))
                }
            }

            item(key = "filter") {
                CategoryFilterRow(
                    selected = selectedCategory,
                    onSelect = { category ->
                        if (category != selectedCategory) UiSound.play(context, UiSound.Kind.TAP)
                        viewModel.setCategoryFilter(category)
                    },
                )
            }

            if (matches.isEmpty() && searching) {
                item(key = "no_matches") {
                    Text("没有匹配的账单，试试其他关键词或分类", style = IosText.footnote,
                        color = IosColor.secondaryLabel, modifier = Modifier.padding(18.dp))
                }
            } else if (matches.isEmpty()) {
                item(key = "empty") { EmptyState(filterActive = selectedCategory != null) }
            } else {
                dayGroups.forEach { group ->
                    item(key = "day_" + group.dayKey) {
                        IosEnter(index = group.rows.firstOrNull()?.order ?: 0) {
                            DayHeader(group = group)
                        }
                    }
                    items(group.rows, key = { it.tx.id }) { model ->
                        Box(Modifier.animateItem(
                            fadeInSpec = IosMotion.spec(durationMillis = 190),
                            placementSpec = IosMotion.spec<IntOffset>(),
                            fadeOutSpec = IosMotion.spec(durationMillis = 160),
                        )) {
                            TransactionRow(
                                model = model,
                                revealed = revealedId == model.tx.id,
                                onRevealChange = { open -> revealedId = if (open) model.tx.id else null },
                                onRequestDelete = { requestDelete(model.tx) },
                                onClick = { revealedId = null; editing = model.tx },
                            )
                        }
                    }
                }
            }
        }
    }

    if (showHealth) AccessibilityHealthSheet(health) { showHealth = false }
    if (showAddSheet) {
        DialogSound()
        AddTransactionDialog(
            initialCategory = selectedCategory ?: TransactionCategory.FOOD,
            onDismiss = { showAddSheet = false },
            onConfirm = { amount, type, category, merchant, note ->
                viewModel.addTransaction(amount, type, category, merchant, note)
                showAddSheet = false
            }
        )
    }

    editing?.let { tx ->
        DialogSound()
        EditTransactionDialog(
            transaction = tx,
            onDismiss = { editing = null },
            onSave = { updated, remember, rememberMerchant ->
                viewModel.updateTransaction(updated, remember, rememberMerchant)
                editing = null
            },
            onIgnore = if (tx.source != TransactionSource.MANUAL.name && tx.type == TransactionType.EXPENSE.name &&
                tx.category == TransactionCategory.OTHER.name && !PendingAmount.isPending(tx)
            ) {
                { editing = null; ignoringTx = tx }
            } else null,
            onDelete = {
                requestDelete(tx)
                editing = null
            },
        )
    }

    ignoringTx?.let { tx ->
        DialogSound()
        IgnoreConfirmDialog(
            transaction = tx,
            onDismiss = { ignoringTx = null },
            onConfirm = { keyword ->
                viewModel.ignoreAndDelete(tx, keyword)
                ignoringTx = null
            },
        )
    }
}

// === 顶部的月份大标题 ===

@Composable
private fun HomeHeader(
    missing: Int, expanded: Boolean, togglePermissions: () -> Unit,
    onAdd: () -> Unit, onSearch: () -> Unit,
) {
    val now = Calendar.getInstance()
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp),
    ) {
        Column(Modifier.weight(1f).then(if (missing > 0) Modifier.iosClickable(onClick = togglePermissions) else Modifier)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                Text(now.get(Calendar.YEAR).toString() + " 年", style = IosText.footnote, color = IosColor.secondaryLabel)
                if (missing > 0) {
                    IosPulseDot(IosColor.warn, size = 6.dp)
                    Text(
                        if (expanded) "收起权限" else "权限 " + missing + " 项未开 ›",
                        style = IosText.caption, color = IosColor.blueText,
                    )
                }
            }
            Text(text = (now.get(Calendar.MONTH) + 1).toString() + "月账单", style = IosText.title2.copy(fontSize = 24.sp, lineHeight = 31.sp),
                color = IosColor.label)
        }
        Box(
            modifier = Modifier.padding(end = 10.dp).size(46.dp).clip(CircleShape)
                .background(IosColor.card).iosClickable(onClick = onSearch),
            contentAlignment = Alignment.Center,
        ) {
            Icon(Icons.Default.Search, contentDescription = "搜索商家或备注", tint = IosColor.label)
        }
        IosFab(onClick = onAdd)
    }
}

@Composable
private fun MonthlySummaryCard(
    monthlyExpenseCents: Long,
    todayExpenseCents: Long,
    monthlyIncomeCents: Long,
    monthlyInvestmentCents: Long,
) {
    OverviewCard(Modifier.padding(start = 16.dp, end = 16.dp, bottom = 4.dp), subtle = true) {
        ExpenseComparison(monthlyExpenseCents, todayExpenseCents)
        Box(Modifier.padding(vertical = 13.dp).fillMaxWidth().height(0.5.dp).background(IosColor.separator))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            SummaryStat("收入", monthlyIncomeCents, Modifier.weight(1f), Alignment.Start)
            SummaryStat("投资", monthlyInvestmentCents, Modifier.weight(1f), Alignment.CenterHorizontally)
            SummaryStat("结余", monthlyIncomeCents - monthlyExpenseCents, Modifier.weight(1f), Alignment.End)
        }
    }
}

@Composable
private fun SummaryStat(label: String, cents: Long, modifier: Modifier, alignment: Alignment.Horizontal) {
    Column(modifier, horizontalAlignment = alignment) {
        Text(label, style = IosText.caption, color = IosColor.secondaryLabel)
        MoneyText(cents, Modifier.padding(top = 2.dp),
            IosText.amount.copy(fontSize = 14.sp, lineHeight = 19.sp, fontWeight = FontWeight.Medium),
            if (cents < 0) IosColor.redText else IosColor.label.copy(alpha = 0.8f))
    }
}

// === 提醒横幅 ===

@Composable
private fun IosBanner(
    dotColor: Color,
    title: String,
    body: String? = null,
    cta: String,
    onClick: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 4.dp)
            .iosClickable(onClick = onClick)
            .shadow(2.dp, IosShape.small, clip = false)
            .clip(IosShape.small)
            .background(IosColor.card)
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        IosPulseDot(color = dotColor)
        Column(modifier = Modifier.weight(1f)) {
            Text(text = title, style = IosText.subhead, color = IosColor.label)
            if (body != null) {
                Text(
                    text = body,
                    style = IosText.caption,
                    color = IosColor.secondaryLabel,
                    modifier = Modifier.padding(top = 2.dp),
                )
            }
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = cta,
                style = IosText.footnote.copy(fontWeight = FontWeight.SemiBold),
                color = IosColor.blueText,
            )
            Icon(
                imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                contentDescription = null,
                tint = IosColor.blueText,
                modifier = Modifier.size(16.dp),
            )
        }
    }
}

// === 分类筛选 ===

@Composable
private fun CategoryFilterRow(
    selected: TransactionCategory?,
    onSelect: (TransactionCategory?) -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        IosPill(label = "全部", selected = selected == null, onClick = { onSelect(null) })
        TransactionCategory.entries.forEach { cat ->
            IosPill(
                label = cat.displayName,
                selected = selected == cat,
                onClick = { onSelect(if (selected == cat) null else cat) },
                leadingIcon = categoryVisual(cat).icon,
            )
        }
    }
}

// === 按天分组的列表 ===

private data class RowModel(
    val tx: TransactionEntity,
    val indexInDay: Int,
    val daySize: Int,
    val order: Int,
)

private data class DayGroup(
    val dayKey: String,
    val expenseCents: Long,
    val incomeCents: Long,
    val rows: List<RowModel>,
)

private fun buildDayGroups(transactions: List<TransactionEntity>): List<DayGroup> {
    var order = 0
    return transactions
        .groupBy { dayKey(it.timestamp) }
        .map { (key, items) ->
            DayGroup(
                dayKey = key,
                expenseCents = items.filter { it.type == TransactionType.EXPENSE.name }.sumOf { it.amountCents },
                incomeCents = items.filter { it.type == TransactionType.INCOME.name }.sumOf { it.amountCents },
                rows = items.mapIndexed { i, tx -> RowModel(tx, i, items.size, order++) },
            )
        }
}

@Composable
private fun DayHeader(group: DayGroup) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 20.dp, end = 20.dp, top = 6.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = dayLabel(group.dayKey),
            style = IosText.footnote,
            color = IosColor.secondaryLabel,
            modifier = Modifier.weight(1f),
        )
        if (group.incomeCents > 0) {
            Text(
                text = yuan(group.incomeCents, signed = true),
                style = IosText.footnote,
                color = IosColor.incomeText,
                modifier = Modifier.padding(end = 10.dp),
            )
        }
        if (group.expenseCents > 0) {
            Text(
                text = "−" + yuan(group.expenseCents),
                style = IosText.footnote,
                color = IosColor.secondaryLabel,
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun TransactionRow(
    model: RowModel,
    revealed: Boolean,
    onRevealChange: (Boolean) -> Unit,
    onRequestDelete: () -> Unit,
    onClick: () -> Unit,
) {
    val tx = model.tx
    val type = runCatching { TransactionType.valueOf(tx.type) }.getOrDefault(TransactionType.EXPENSE)
    val category = runCatching { TransactionCategory.valueOf(tx.category) }.getOrDefault(TransactionCategory.OTHER)
    val visual = categoryVisual(category)
    val isIncome = type == TransactionType.INCOME
    // 金额没读到的那几笔：不显示 ¥0.00，直接写「待确认」，免得被当成 0 元交易
    val isPending = PendingAmount.isPending(tx)
    val amountText = if (isPending) {
        "待确认"
    } else {
        (if (isIncome) "+" else "−") + yuan(tx.amountCents)
    }
    val amountColor = when {
        isPending -> IosColor.warnText
        isIncome -> IosColor.incomeText
        else -> IosColor.label
    }

    // 无障碍截图抓到的账目，商户名会带一个「[OCR]」前缀：标题里去掉它，来源行里标一下「OCR」
    val isOcr = tx.merchant.startsWith(OCR_MARK) || tx.note.startsWith(OCR_MARK)
    val memo = remember(tx) { PurchaseNote.visible(tx) }
    val shop = tx.merchant.removePrefix(OCR_MARK).trim().takeUnless {
        tx.source != TransactionSource.MANUAL.name && PurchaseNote.channelOnly(it)
    }.orEmpty()
    val fallback = PurchaseNote.fallback(tx, category.displayName)
    val showMemo = memo.isNotBlank() && memo != shop && !isPending &&
        category != TransactionCategory.INVESTMENT && category != TransactionCategory.TRANSFER &&
        !memo.startsWith("[") && (PurchaseNote.item(tx) || PurchaseNote.learned(tx) || PurchaseNote.order(tx) || PurchaseNote.writtenMemo(tx))
    val missing = tx.source != TransactionSource.MANUAL.name && !isPending && shop.isBlank() &&
        memo.isBlank() && category == TransactionCategory.OTHER
    val time = timeOnlyFormat.format(Date(tx.timestamp))
    val title = when {
        missing -> time + if (tx.type == TransactionType.INCOME.name) " 入账" else " 付款"
        showMemo -> memo
        else -> TransactionText.title(shop, memo, fallback)
    }
    val detail = when {
        isPending -> "待确认"
        showMemo && shop.isNotBlank() -> shop
        PurchaseNote.routine(tx) -> "按历史推测"
        PurchaseNote.order(tx) -> "订单提示"
        title != category.displayName && title != fallback -> category.displayName
        else -> ""
    }
    val sourceText = sourceLabel(tx.source) + (if (isOcr) " · OCR" else "")
    val sub = if (missing) sourceText + if (tx.type == TransactionType.INCOME.name) " · 未注明对方" else " · 未注明商家"
        else listOf(time, detail, sourceText)
        .filter { it.isNotBlank() }.joinToString(" · ")
    // 同一天的行拼成一张白卡：只有第一行有上圆角、最后一行有下圆角
    val shape = RoundedCornerShape(
        topStart = if (model.indexInDay == 0) 20.dp else 0.dp,
        topEnd = if (model.indexInDay == 0) 20.dp else 0.dp,
        bottomStart = if (model.indexInDay == model.daySize - 1) 20.dp else 0.dp,
        bottomEnd = if (model.indexInDay == model.daySize - 1) 20.dp else 0.dp,
    )

    // 删除参考鲨鱼记账等主流记账 App 的做法：左滑只是露出红色「删除」按钮，不会真的删；
    // 点一下「删除」就直接删掉，不再弹二次确认（用户明确要求：点删除就结束）。
    // 删掉的每一笔都会写进诊断日志，删错了能查得到。
    // 这一行往左推多少：只露出右边一条红色「删除」，行本身还在，和 iOS 邮件、鲨鱼记账一样
    val density = LocalDensity.current
    val revealWidth = 96.dp
    val revealPx = with(density) { revealWidth.toPx() }
    val offset = remember { Animatable(if (revealed) revealPx else 0f) }
    val showDelete by remember { derivedStateOf { offset.value > 0.5f } }
    val scope = rememberCoroutineScope()
    var dragging by remember { mutableStateOf(false) }

    // 父层改状态（别的行露出、列表滚动、面板弹出）时跟着收放
    LaunchedEffect(revealed) {
        if (dragging) return@LaunchedEffect
        val target = if (revealed) revealPx else 0f
        if (abs(offset.value - target) > 0.5f) {
            offset.animateTo(target, IosMotion.spec(durationMillis = 260))
        }
    }

    val dragState = rememberDraggableState { delta ->
        scope.launch { offset.snapTo((offset.value - delta).coerceIn(0f, revealPx * 1.15f)) }
    }

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp)
            .clip(shape)
            .draggable(
                orientation = Orientation.Horizontal,
                state = dragState,
                onDragStarted = { dragging = true },
                onDragStopped = { velocity ->
                    dragging = false
                    // 推过三分之一、或者干脆一甩才露出；轻轻碰一下不算，不会误触
                    val open = offset.value > revealPx * 0.35f ||
                        (velocity < -600f && offset.value > 8f)
                    onRevealChange(open)
                    offset.animateTo(
                        if (open) revealPx else 0f,
                        IosMotion.spec(durationMillis = 260),
                    )
                },
            ),
    ) {
        if (showDelete) Box(
            modifier = Modifier
                .matchParentSize()
                .clip(shape)
                .background(IosColor.red),
            contentAlignment = Alignment.CenterEnd,
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.Center,
                modifier = Modifier
                    .width(revealWidth)
                    .fillMaxHeight()
                    .clickable { onRequestDelete() },
            ) {
                Icon(
                    imageVector = Icons.Default.Delete,
                    contentDescription = "删除",
                    tint = Color.White,
                    modifier = Modifier.size(20.dp),
                )
                Text(
                    text = "删除",
                    style = IosText.subhead,
                    color = Color.White,
                    modifier = Modifier.padding(start = 6.dp),
                )
            }
        }
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .offset { IntOffset(-offset.value.roundToInt(), 0) }
                // 点已展开的行可收起删除按钮
                .iosClickable { if (revealed) onRevealChange(false) else onClick() }
                .clip(shape)
                .background(IosColor.card),
        ) {
            if (model.indexInDay > 0) {
                Box(
                    modifier = Modifier
                        .align(Alignment.TopStart)
                        .fillMaxWidth()
                        .padding(start = 62.dp)
                        .height(0.5.dp)
                        .background(IosColor.separator),
                )
            }
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp, vertical = 12.dp),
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
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = title,
                        style = IosText.subhead,
                        color = IosColor.label,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = sub,
                        style = IosText.caption,
                        color = IosColor.secondaryLabel,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(top = 2.dp),
                    )
                }
                Text(text = amountText, style = IosText.amount.copy(fontSize = 16.sp, fontWeight = FontWeight.Medium), color = amountColor)
            }
        }
    }
}

// === 空状态 ===

@Composable
private fun EmptyState(filterActive: Boolean) {
    IosEmptyHint(
        icon = Icons.AutoMirrored.Filled.ReceiptLong,
        title = if (filterActive) "该分类下还没有记录" else "还没有账单",
        body = if (filterActive) null else "点右下角的加号记第一笔",
        modifier = Modifier.heightIn(min = 240.dp),
    )
}

// === 右下角加号 ===

@Composable
private fun IosFab(onClick: () -> Unit) {
    Box(
        modifier = Modifier
            .size(46.dp)
            .iosClickable(pressedScale = 0.92f, onClick = onClick)
            .shadow(3.dp, CircleShape, clip = false)
            .clip(CircleShape)
            .background(IosColor.blue),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            imageVector = Icons.Default.Add,
            contentDescription = "记一笔",
            tint = Color.White,
            modifier = Modifier.size(26.dp),
        )
    }
}

@Composable
private fun IgnoreConfirmDialog(
    transaction: TransactionEntity,
    onDismiss: () -> Unit,
    onConfirm: (String) -> Unit,
) {
    var keyword by remember {
        mutableStateOf(IgnoreRules.suggestKeyword(transaction.merchant, PurchaseNote.visible(transaction)))
    }
    IosSheet(title = "以后这类不记", onDismiss = onDismiss) { close ->
        Text(
            text = if (keyword.isBlank())
                "这条没有商户名，请自己填一个能认出它的词（比如商家名）。填了以后，含这个词的通知都不记账。"
            else
                "以后通知或短信里出现下面这个词，就整条不记账。这一笔也会被删掉。",
            style = IosText.footnote,
            color = IosColor.secondaryLabel,
            modifier = Modifier.padding(top = 10.dp, bottom = 10.dp),
        )
        IosField(
            value = keyword,
            onValueChange = { keyword = it },
            placeholder = "关键词",
        )
        IosPrimaryButton(
            text = "确定",
            enabled = keyword.isNotBlank(),
            onClick = {
                val word = keyword
                close { onConfirm(word) }
            },
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 18.dp),
        )
        IosTextButton(
            text = "取消",
            onClick = { close { onDismiss() } },
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 4.dp),
        )
    }
}

// === 时间分组辅助 ===

// 无障碍截图抓到的账目，商户名前面会带这个标记
private const val OCR_MARK = "[OCR]"

private val dayKeyFormat = SimpleDateFormat("yyyy-MM-dd", Locale.getDefault())
private val timeOnlyFormat = SimpleDateFormat("HH:mm", Locale.getDefault())
private val monthDayFormat = SimpleDateFormat("MM月dd日", Locale.getDefault())

// 把毫秒时间戳转成 "yyyy-MM-dd" 字符串作为分组 key
private fun dayKey(timestampMs: Long): String = dayKeyFormat.format(Date(timestampMs))

// 把 dayKey 转成展示用的标签："今天" / "昨天" / "MM月dd日"
private fun dayLabel(dayKey: String): String {
    val today = Calendar.getInstance().apply {
        set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
    }
    val todayKey = dayKeyFormat.format(today.time)
    val yesterdayKey = dayKeyFormat.format(Date(today.timeInMillis - 86_400_000L))
    return when (dayKey) {
        todayKey -> "今天"
        yesterdayKey -> "昨天"
        else -> {
            // 解析回 Date，然后格式化为 MM月dd日
            runCatching { monthDayFormat.format(dayKeyFormat.parse(dayKey)!!) }.getOrDefault(dayKey)
        }
    }
}

private fun sourceLabel(source: String): String = when (source) {
    TransactionSource.WECHAT.name -> "微信"
    TransactionSource.ALIPAY.name -> "支付宝"
    TransactionSource.BANK_SMS.name -> "银行通知"
    TransactionSource.MANUAL.name -> "手动"
    else -> "其他"
}

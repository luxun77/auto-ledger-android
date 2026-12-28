package com.bookkeeping.app.ui.screen.transactions

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.bookkeeping.app.data.local.entity.TransactionCategory
import com.bookkeeping.app.data.local.entity.TransactionEntity
import com.bookkeeping.app.data.local.entity.TransactionSource
import com.bookkeeping.app.data.local.entity.TransactionType
import com.bookkeeping.app.data.repository.TransactionRepository
import com.bookkeeping.app.notification.IgnoreRules
import com.bookkeeping.app.notification.MerchantRules
import com.bookkeeping.app.notification.PendingAmount
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import java.util.Calendar
import javax.inject.Inject
import kotlin.math.roundToLong
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

@OptIn(ExperimentalCoroutinesApi::class)
@HiltViewModel
class TransactionViewModel @Inject constructor(
    private val repository: TransactionRepository,
    @ApplicationContext private val appContext: Context,
) : ViewModel() {

    init {
        // App 打开时，把已经到期的「银行通知挂起记录」入账。
        // 走 IO 线程：冲刷要读 SharedPreferences 并同步写盘，不能卡主线程。
        viewModelScope.launch(Dispatchers.IO) { repository.flushDuePending() }
    }

    // 当前选中的分类筛选；null = 不筛选（显示全部）
    private val _categoryFilter = MutableStateFlow<TransactionCategory?>(null)
    val categoryFilter: StateFlow<TransactionCategory?> = _categoryFilter

    // 原始所有交易（数据库 → Flow → StateFlow）
    private val allTransactions: StateFlow<List<TransactionEntity>> = repository.observeAll()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    // 过滤后用于显示的交易列表 = allTransactions × categoryFilter
    // combine 把两个 Flow 合并：任一变化都触发重新计算
    // 嵌入式类比：两个输入信号通过组合逻辑产生新的输出
    val displayedTransactions: StateFlow<List<TransactionEntity>> =
        combine(allTransactions, _categoryFilter) { list, filter ->
            if (filter == null) list else list.filter { it.category == filter.name }
        }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    // 「金额待确认」：交易确实发生了，但金额没读到，等用户补。首页横幅和面板用。
    val pendingAmountTransactions: StateFlow<List<TransactionEntity>> = allTransactions
        .map { list -> list.filter { PendingAmount.isPending(it) } }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    // 每分钟报一次「现在几点」：App 一直开着跨过 0 点（或跨月）时，
    // 下面的范围会跟着换掉。以前的写法是创建时算一次，跨天之后数字就停在昨天了。
    private val clock: StateFlow<Long> = flow {
        while (true) {
            emit(System.currentTimeMillis())
            delay(60_000L)
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), System.currentTimeMillis())

    // 本月支出/收入：注意基于全部数据（不受 filter 影响）
    val monthlyExpenseCents: StateFlow<Long> = clock
        .map { currentMonthRange() }
        .distinctUntilChanged()
        .flatMapLatest { (start, end) -> repository.observeTotalExpenseBetween(start, end) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), 0L)

    val monthlyIncomeCents: StateFlow<Long> = clock
        .map { currentMonthRange() }
        .distinctUntilChanged()
        .flatMapLatest { (start, end) -> repository.observeTotalIncomeBetween(start, end) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), 0L)

    // 本月投资（定投、理财买入），单独看，不混进日常支出
    val monthlyInvestmentCents: StateFlow<Long> = clock
        .map { currentMonthRange() }
        .distinctUntilChanged()
        .flatMapLatest { (start, end) -> repository.observeTotalInvestmentBetween(start, end) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), 0L)

    // 今日支出：口径和「本月支出」一致（不含投资），紧挨着本月支出显示
    val todayExpenseCents: StateFlow<Long> = clock
        .map { todayRange() }
        .distinctUntilChanged()
        .flatMapLatest { (start, end) -> repository.observeTotalExpenseBetween(start, end) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), 0L)

    // 「以后这类不记」：记住关键词，并把这笔删掉
    fun ignoreAndDelete(entity: TransactionEntity, keyword: String) {
        viewModelScope.launch {
            IgnoreRules.learn(appContext, keyword)
            repository.delete(entity, "用户设为「这类不记」，关键词=" + keyword)
        }
    }

    fun setCategoryFilter(category: TransactionCategory?) {
        _categoryFilter.value = category
    }

    fun addTransaction(
        amountYuan: Double,
        type: TransactionType,
        category: TransactionCategory,
        merchant: String,
        note: String,
    ) {
        viewModelScope.launch {
            val entity = TransactionEntity(
                amountCents = (amountYuan * 100).roundToLong(),
                type = type.name,
                category = category.name,
                merchant = merchant,
                note = note,
                source = TransactionSource.MANUAL.name,
                timestamp = System.currentTimeMillis(),
            )
            repository.insert(entity)
        }
    }

    fun delete(entity: TransactionEntity) {
        viewModelScope.launch { repository.delete(entity, "用户在账单列表删除") }
    }

    // 修改一笔账单。rememberCategory=true 时把「抓取时得到的商户名 → 分类」记下来，以后自动套用。
    fun updateTransaction(
        updated: TransactionEntity,
        rememberCategory: Boolean,
        rememberMerchant: String = updated.merchant,
    ) {
        viewModelScope.launch {
            // 补上金额后这笔就不再是「待确定」：把备注里的标记和候选金额抹掉
            val cleaned = if (PendingAmount.isPending(updated)) {
                updated.copy(note = PendingAmount.strip(updated.note))
            } else {
                updated
            }
            repository.update(cleaned)
            if (rememberCategory && rememberMerchant.isNotBlank()) {
                MerchantRules.learn(rememberMerchant, updated.category)
            }
        }
    }

    // 待确定条目一键确认：按 App 读到的候选金额直接入账。
    // 金额读不到时返回 false，让用户手动填。
    fun confirmPending(entity: TransactionEntity): Boolean {
        val cents = PendingAmount.candidateCents(entity.note) ?: return false
        viewModelScope.launch {
            repository.update(
                entity.copy(
                    amountCents = cents,
                    note = PendingAmount.strip(entity.note),
                ),
            )
        }
        return true
    }

    private fun todayRange(): Pair<Long, Long> {
        val cal = Calendar.getInstance().apply {
            set(Calendar.HOUR_OF_DAY, 0)
            set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }
        val start = cal.timeInMillis
        cal.add(Calendar.DAY_OF_MONTH, 1)
        return start to cal.timeInMillis
    }

    private fun currentMonthRange(): Pair<Long, Long> {
        val cal = Calendar.getInstance().apply {
            set(Calendar.DAY_OF_MONTH, 1)
            set(Calendar.HOUR_OF_DAY, 0)
            set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }
        val start = cal.timeInMillis
        cal.add(Calendar.MONTH, 1)
        val end = cal.timeInMillis
        return start to end
    }
}

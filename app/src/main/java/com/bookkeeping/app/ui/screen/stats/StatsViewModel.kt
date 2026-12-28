package com.bookkeeping.app.ui.screen.stats

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.bookkeeping.app.data.local.entity.TransactionCategory
import com.bookkeeping.app.data.local.entity.TransactionEntity
import com.bookkeeping.app.data.local.entity.TransactionType
import com.bookkeeping.app.data.repository.TransactionRepository
import com.bookkeeping.app.notification.PendingAmount
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.util.Calendar
import javax.inject.Inject

// 统计页 ViewModel：按「年 / 月 / 日」三个周期统计收支，可以一直往前翻。
// 金额口径和改动前完全一样：支出不含「投资」（定投不算消费），收入按 type 过滤。
@HiltViewModel
class StatsViewModel @Inject constructor(
    private val repository: TransactionRepository,
) : ViewModel() {

    // 收入还是支出（切换显示哪个方向的统计）
    private val _viewingType = MutableStateFlow(TransactionType.EXPENSE)
    val viewingType: StateFlow<TransactionType> = _viewingType

    // 当前周期（年 / 月 / 日）+ 往回翻了几期 -> 这一期的时间范围和标题
    // 默认「月」、默认当前这一期
    private val _periodInfo = MutableStateFlow(StatsPeriodInfo.of(StatsPeriod.MONTH, 0))
    val periodInfo: StateFlow<StatsPeriodInfo> = _periodInfo

    // 已经翻回当前这一期时，右边的「›」就点不动了
    val canGoNext: StateFlow<Boolean> = _periodInfo
        .map { it.offset < 0 }
        .stateIn(viewModelScope, SharingStarted.Eagerly, false)

    // 当前周期内的交易。周期一变，就换一次数据库订阅。
    private val _transactions = MutableStateFlow<List<TransactionEntity>>(emptyList())

    // 上一期同长度区间的交易，只用来算「本期 vs 上期」的对比数
    private val _prevTransactions = MutableStateFlow<List<TransactionEntity>>(emptyList())

    init {
        viewModelScope.launch {
            var subscription: Job? = null
            var generation = 0
            _periodInfo.collect { info ->
                // 换周期：退掉旧的订阅，订阅新的这一段
                val current = ++generation
                subscription?.cancel()
                subscription = launch {
                    val prev = StatsPeriodInfo.of(info.period, info.offset - 1)
                    combine(
                        repository.observeBetween(info.startMs, info.endMs),
                        repository.observeBetween(prev.startMs, prev.endMs),
                    ) { now, before -> now to before }
                        .collect { (now, before) ->
                            // 期间又翻页了的话，这一批数据已经过期，丢掉
                            if (current == generation) {
                                _transactions.value = now
                                _prevTransactions.value = before
                            }
                        }
                }
            }
        }
    }

    // 当前周期各分类的聚合（金额降序）
    val categoryStats: StateFlow<List<CategoryStat>> = combine(
        _transactions,
        _viewingType,
    ) { transactions, type ->
        // 1. 按 type 过滤。支出不含「投资」（定投不是消费），口径和首页一致
        val filtered = filterByType(transactions, type)
        if (filtered.isEmpty()) return@combine emptyList()

        // 2. 按 category 分组聚合
        val total = filtered.sumOf { it.amountCents }
        filtered
            .groupBy { runCatching { TransactionCategory.valueOf(it.category) }.getOrDefault(TransactionCategory.OTHER) }
            .map { (cat, list) ->
                val catTotal = list.sumOf { it.amountCents }
                CategoryStat(
                    category = cat,
                    totalCents = catTotal,
                    count = list.size,
                    percentage = if (total > 0) catTotal.toFloat() / total else 0f,
                )
            }
            .sortedByDescending { it.totalCents }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    // 当前周期该方向的总金额（分）
    val totalCents: StateFlow<Long> = categoryStats
        .map { list -> list.sumOf { it.totalCents } }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), 0L)

    // 趋势图：年视图按 12 个月，月视图按当月每一天，日视图按当天 24 小时
    val trendBuckets: StateFlow<List<StatsTrendBucket>> = combine(
        _transactions,
        _viewingType,
        _periodInfo,
    ) { transactions, type, info ->
        buildTrendBuckets(info, transactions, type)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    // 上一期同方向的合计，用来和本期对比
    val previousTotalCents: StateFlow<Long> = combine(
        _prevTransactions,
        _viewingType,
    ) { transactions, type ->
        filterByType(transactions, type).sumOf { it.amountCents }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), 0L)

    fun setViewingType(type: TransactionType) {
        _viewingType.value = type
    }

    // 换周期（年 / 月 / 日）。换完回到「当前这一期」，不会停在旧周期的那一页
    fun setPeriod(period: StatsPeriod) {
        if (_periodInfo.value.period == period) return
        _periodInfo.value = StatsPeriodInfo.of(period, 0)
    }

    // 往回翻一期（上一月 / 上一年 / 上一天）
    fun showPreviousPeriod() {
        val current = _periodInfo.value
        val offset = (current.offset - 1).coerceAtLeast(MIN_OFFSET)
        if (offset == current.offset) return
        _periodInfo.value = StatsPeriodInfo.of(current.period, offset)
    }

    // 往前翻一期。已经到当前这一期就不再翻了（按钮是灰的）
    fun showNextPeriod() {
        val current = _periodInfo.value
        if (current.offset >= 0) return
        _periodInfo.value = StatsPeriodInfo.of(current.period, current.offset + 1)
    }

    // 过滤：只看当前方向；支出不含「投资」（定投不算消费）
    private fun filterByType(
        transactions: List<TransactionEntity>,
        type: TransactionType,
    ): List<TransactionEntity> = transactions.filter {
        it.type == type.name &&
            // 金额待确认（金额 0）不参与统计：补上金额之前它不贡献任何数字，
            // 混进来只会在分类里多出一行「0 元、1 笔」
            !PendingAmount.isPending(it) &&
            !(type == TransactionType.EXPENSE && it.category == TransactionCategory.INVESTMENT.name)
    }

    // 趋势图分桶：年视图按月、月视图按天、日视图按小时
    private fun buildTrendBuckets(
        info: StatsPeriodInfo,
        transactions: List<TransactionEntity>,
        type: TransactionType,
    ): List<StatsTrendBucket> {
        val filtered = filterByType(transactions, type)
        val cal = Calendar.getInstance()

        return when (info.period) {
            // 年：12 根柱子，每根是一个月（1 月 ~ 12 月）
            StatsPeriod.YEAR -> {
                val sums = LongArray(12)
                filtered.forEach { tx ->
                    cal.timeInMillis = tx.timestamp
                    sums[cal.get(Calendar.MONTH)] += tx.amountCents
                }
                (0..11).map { month ->
                    StatsTrendBucket(
                        index = month,
                        // 横轴隔一个标一次：1 月、3 月、5 月……，免得挤在一起
                        label = if (month % 2 == 0) "${month + 1}月" else null,
                        totalCents = sums[month],
                    )
                }
            }

            // 月：每天一根柱子。每月天数不一样（28/29/30/31），按这一期实际天数来
            StatsPeriod.MONTH -> {
                val days = Calendar.getInstance().apply { timeInMillis = info.startMs }
                    .getActualMaximum(Calendar.DAY_OF_MONTH)
                val sums = LongArray(days)
                filtered.forEach { tx ->
                    cal.timeInMillis = tx.timestamp
                    sums[cal.get(Calendar.DAY_OF_MONTH) - 1] += tx.amountCents
                }
                (0 until days).map { day ->
                    StatsTrendBucket(
                        index = day,
                        // 横轴标 1、8、15、22、29 号
                        label = if (day % 7 == 0) "${day + 1}" else null,
                        totalCents = sums[day],
                    )
                }
            }

            // 日：24 根柱子，每根是一个小时（0 点 ~ 23 点）
            StatsPeriod.DAY -> {
                val sums = LongArray(24)
                filtered.forEach { tx ->
                    cal.timeInMillis = tx.timestamp
                    sums[cal.get(Calendar.HOUR_OF_DAY)] += tx.amountCents
                }
                (0..23).map { hour ->
                    StatsTrendBucket(
                        index = hour,
                        // 横轴标 0 点、6 点、12 点、18 点
                        label = if (hour % 6 == 0) "${hour}点" else null,
                        totalCents = sums[hour],
                    )
                }
            }
        }
    }

    companion object {
        // 最多往回翻多少期（防止一直点把年份翻成负数）。1200 期 ≈ 1200 年，够翻了
        private const val MIN_OFFSET = -1200
    }
}

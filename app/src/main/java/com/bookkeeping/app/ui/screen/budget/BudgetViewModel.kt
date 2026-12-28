package com.bookkeeping.app.ui.screen.budget

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.bookkeeping.app.data.budget.BudgetPreferences
import com.bookkeeping.app.data.budget.BudgetSettings
import com.bookkeeping.app.data.local.entity.TransactionCategory
import com.bookkeeping.app.data.local.entity.TransactionType
import com.bookkeeping.app.data.repository.TransactionRepository
import com.bookkeeping.app.notification.PendingAmount
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.util.Calendar
import javax.inject.Inject

/**
 * 一个预算周期：从「每月几号」开始，到下个月同一天的前一天结束。
 * 起始日是 1 号时就是原来的自然月；设成发工资日（10 号 / 15 号…）就按工资周期算。
 */
data class BudgetCycle(
    val startMs: Long,
    val endMs: Long,
    val daysElapsed: Int,    // 已经过了几天（含今天），至少 1
    val daysTotal: Int,      // 这个周期一共几天
    val daysRemaining: Int,  // 还剩几天（含今天）
    val label: String,       // 例如「11月10日 – 12月9日」
)

@HiltViewModel
class BudgetViewModel @Inject constructor(
    private val budgetPrefs: BudgetPreferences,
    private val transactionRepository: TransactionRepository,
) : ViewModel() {

    val budget: StateFlow<BudgetSettings> = budgetPrefs.observe()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), BudgetSettings())

    // 预算周期：跟着「每月几号开始」的设置走
    val cycle: StateFlow<BudgetCycle> = budgetPrefs.observe()
        .map { cycleFor(it.cycleStartDay) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), cycleFor(1))

    // 这个周期里各分类的支出（cents）。只统计 EXPENSE。
    @OptIn(ExperimentalCoroutinesApi::class)
    val expenseByCategory: StateFlow<Map<TransactionCategory, Long>> =
        cycle.flatMapLatest { c ->
            transactionRepository.observeBetween(c.startMs, c.endMs)
                .map { txs ->
                    // 金额待确认（金额 0）不算进预算：补上金额之前它不占额度。
                    // 住房（房租/物业）和投资（定投/理财）不占预算额度（v1.21，用户要求）：
                    // 它们是固定支出或资产搬家，不是可以靠省吃俭用腾出来的可支配开销，
                    // 算进预算的话月初一交房租额度就少一大截，剩下的数字没有参考意义。
                    // 账单照常记录、统计页照常显示，只是不扣预算。
                    txs.filter {
                        it.type == TransactionType.EXPENSE.name &&
                            !PendingAmount.isPending(it) &&
                            it.category != TransactionCategory.HOUSING.name &&
                            it.category != TransactionCategory.INVESTMENT.name
                    }
                        .groupBy {
                            runCatching { TransactionCategory.valueOf(it.category) }
                                .getOrDefault(TransactionCategory.OTHER)
                        }
                        .mapValues { (_, list) -> list.sumOf { it.amountCents } }
                }
        }
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyMap())

    // 这个周期的总支出
    val totalExpenseCents: StateFlow<Long> = expenseByCategory
        .map { it.values.sum() }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), 0L)

    fun setMonthlyTotal(yuan: Double) {
        viewModelScope.launch {
            budgetPrefs.setMonthlyTotal((yuan * 100).toLong())
        }
    }

    fun setCategoryBudget(category: TransactionCategory, yuan: Double) {
        viewModelScope.launch {
            budgetPrefs.setCategoryBudget(category, (yuan * 100).toLong())
        }
    }

    fun removeCategoryBudget(category: TransactionCategory) {
        viewModelScope.launch {
            budgetPrefs.setCategoryBudget(category, 0L)
        }
    }

    /** 预算周期从每月几号开始（1–28）。1 = 自然月，和以前一样。 */
    fun setCycleStartDay(day: Int) {
        viewModelScope.launch {
            budgetPrefs.setCycleStartDay(day)
        }
    }

    private fun cycleFor(startDay: Int): BudgetCycle {
        val day = startDay.coerceIn(1, 28)
        val now = Calendar.getInstance()
        val today = now.get(Calendar.DAY_OF_MONTH)
        val start = (now.clone() as Calendar).apply {
            // 今天还没到这个月的起始日：这个周期从上个月的起始日开始
            if (today < day) add(Calendar.MONTH, -1)
            set(Calendar.DAY_OF_MONTH, day)
            set(Calendar.HOUR_OF_DAY, 0)
            set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }
        val end = (start.clone() as Calendar).apply { add(Calendar.MONTH, 1) }
        val lastDay = (end.clone() as Calendar).apply { add(Calendar.DAY_OF_MONTH, -1) }
        val todayStart = (now.clone() as Calendar).apply {
            set(Calendar.HOUR_OF_DAY, 0)
            set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }
        val daysTotal = daysBetween(start.timeInMillis, end.timeInMillis).coerceAtLeast(1)
        val daysElapsed = (daysBetween(start.timeInMillis, todayStart.timeInMillis) + 1)
            .coerceIn(1, daysTotal)
        val daysRemaining = (daysTotal - daysElapsed + 1).coerceAtLeast(1)
        val label = (start.get(Calendar.MONTH) + 1).toString() + "月" +
            start.get(Calendar.DAY_OF_MONTH) + "日 – " +
            (lastDay.get(Calendar.MONTH) + 1).toString() + "月" +
            lastDay.get(Calendar.DAY_OF_MONTH) + "日"
        return BudgetCycle(
            startMs = start.timeInMillis,
            endMs = end.timeInMillis,
            daysElapsed = daysElapsed,
            daysTotal = daysTotal,
            daysRemaining = daysRemaining,
            label = label,
        )
    }

    // 两个时间点之间隔几天（按天算，不受夏令时那一小时影响）
    private fun daysBetween(fromMs: Long, toMs: Long): Int =
        Math.round((toMs - fromMs) / 86_400_000.0).toInt()
}

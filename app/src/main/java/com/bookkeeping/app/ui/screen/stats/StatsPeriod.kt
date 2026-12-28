package com.bookkeeping.app.ui.screen.stats

import java.util.Calendar

// 统计周期：年 / 月 / 日
// label：分段控件上的字；totalLabel：总金额卡的小标题；trendTitle：趋势卡的标题
enum class StatsPeriod(val label: String, val totalLabel: String, val trendTitle: String) {
    YEAR("年", "本年", "每月趋势"),
    MONTH("月", "本月", "每日趋势"),
    DAY("日", "今日", "每小时趋势"),
}

// 一个周期的完整信息：标题 + 起止时间（毫秒，左闭右开，和数据库查询口径一致）
data class StatsPeriodInfo(
    val period: StatsPeriod,
    val offset: Int,     // 0 = 当前这一期，-1 = 上一期，以此类推
    val startMs: Long,   // 这一期的开始时间（含）
    val endMs: Long,     // 下一期的开始时间（不含）
    val title: String,   // 标题：2026 年 / 2026 年 12 月 / 2026 年 12 月 9 日
) {
    companion object {
        // 按「周期 + 往回翻几期」算出这一期的时间和标题。
        // 用 Calendar（系统默认时区）：跨年、跨月、闰年、每月天数不同都交给它处理，
        // 不用自己数天数，免得踩到 2 月 29 日、4 月 31 日这种坑。
        fun of(period: StatsPeriod, offset: Int): StatsPeriodInfo {
            val cal = Calendar.getInstance()
            // 时间归零到当天 00:00:00.000
            cal.set(Calendar.HOUR_OF_DAY, 0)
            cal.set(Calendar.MINUTE, 0)
            cal.set(Calendar.SECOND, 0)
            cal.set(Calendar.MILLISECOND, 0)

            return when (period) {
                StatsPeriod.YEAR -> {
                    // 从 1 月 1 日往后推 offset 年。起点永远是 1 月 1 日，所以闰年不会出问题
                    cal.set(Calendar.DAY_OF_MONTH, 1)
                    cal.set(Calendar.MONTH, Calendar.JANUARY)
                    cal.add(Calendar.YEAR, offset)
                    val year = cal.get(Calendar.YEAR)
                    val start = cal.timeInMillis
                    cal.add(Calendar.YEAR, 1)
                    StatsPeriodInfo(period, offset, start, cal.timeInMillis, "$year 年")
                }

                StatsPeriod.MONTH -> {
                    // 从 1 号往后推 offset 个月。每月天数不同（28/29/30/31）交给 Calendar 处理
                    cal.set(Calendar.DAY_OF_MONTH, 1)
                    cal.add(Calendar.MONTH, offset)
                    val year = cal.get(Calendar.YEAR)
                    val month = cal.get(Calendar.MONTH) + 1   // Calendar 的月份从 0 开始
                    val start = cal.timeInMillis
                    cal.add(Calendar.MONTH, 1)
                    StatsPeriodInfo(period, offset, start, cal.timeInMillis, "$year 年 $month 月")
                }

                StatsPeriod.DAY -> {
                    cal.add(Calendar.DAY_OF_MONTH, offset)
                    val year = cal.get(Calendar.YEAR)
                    val month = cal.get(Calendar.MONTH) + 1
                    val day = cal.get(Calendar.DAY_OF_MONTH)
                    val start = cal.timeInMillis
                    cal.add(Calendar.DAY_OF_MONTH, 1)
                    StatsPeriodInfo(period, offset, start, cal.timeInMillis, "$year 年 $month 月 $day 日")
                }
            }
        }
    }
}

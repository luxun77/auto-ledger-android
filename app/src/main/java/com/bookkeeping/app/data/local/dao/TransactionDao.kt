package com.bookkeeping.app.data.local.dao

import androidx.room.Dao
import androidx.room.Delete
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import com.bookkeeping.app.data.local.entity.TransactionEntity
import kotlinx.coroutines.flow.Flow

// DAO = Data Access Object
// 这是 Room 的"接口模板"，写出 SQL 注解，Room 自动生成实现类。
// 嵌入式类比：声明寄存器读写接口，Room 帮你生成具体的访问代码。
//
// 去重相关的查询一律带「收支方向 type」：收入和支出即使同金额也是两笔不同的钱，
// 绝不能互相当成重复（v8 审查发现的问题）。
@Dao
interface TransactionDao {

    // 插入。如果 id 冲突就替换。返回新插入的 id
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(transaction: TransactionEntity): Long

    @Update
    suspend fun update(transaction: TransactionEntity)

    // 用户可能正在编辑这笔。只在原始值仍未变动时补齐，绝不整行覆盖。
    @Query("""
        UPDATE transactions SET merchant = :merchant, note = :note, category = :category
        WHERE id = :id AND merchant = :oldMerchant AND note = :oldNote AND category = :oldCategory
          AND amountCents = :amountCents AND type = :type AND timestamp = :timestamp
    """)
    suspend fun supplementMerchant(
        id: Long, oldMerchant: String, oldNote: String, oldCategory: String, amountCents: Long, type: String,
        timestamp: Long, merchant: String, note: String, category: String,
    ): Int

    // 只读同商家的近期支出，限制返回条数。按原始店名匹配，不混用不同分店。
    @Query("""
        SELECT * FROM transactions
        WHERE merchant = :merchant COLLATE NOCASE AND type = 'EXPENSE' AND amountCents > 0
          AND timestamp >= :startMs AND timestamp < :beforeMs
        ORDER BY timestamp DESC, id DESC LIMIT 40
    """)
    suspend fun recentPurchases(merchant: String, startMs: Long, beforeMs: Long): List<TransactionEntity>

    @Delete
    suspend fun delete(transaction: TransactionEntity)

    // 查所有交易，按时间倒序。
    // Flow<List<...>> 表示"响应式":数据库变了，订阅者自动收到新列表。
    // 嵌入式类比：寄存器变化时自动触发中断给上层。
    @Query("SELECT * FROM transactions ORDER BY timestamp DESC")
    fun observeAll(): Flow<List<TransactionEntity>>

    // 查指定时间范围内的（用于"本月"统计等）
    @Query("SELECT * FROM transactions WHERE timestamp >= :startMs AND timestamp < :endMs ORDER BY timestamp DESC")
    fun observeBetween(startMs: Long, endMs: Long): Flow<List<TransactionEntity>>

    // 统计某段时间内的总支出（单位:分）。COALESCE 处理"没数据时返回 0 而不是 null"
    @Query("SELECT COALESCE(SUM(amountCents), 0) FROM transactions WHERE type = 'EXPENSE' AND timestamp >= :startMs AND timestamp < :endMs")
    fun observeTotalExpenseBetween(startMs: Long, endMs: Long): Flow<Long>

    // 总收入（单位:分）
    @Query("SELECT COALESCE(SUM(amountCents), 0) FROM transactions WHERE type = 'INCOME' AND timestamp >= :startMs AND timestamp < :endMs")
    fun observeTotalIncomeBetween(startMs: Long, endMs: Long): Flow<Long>

    @Query("SELECT * FROM transactions WHERE id = :id")
    suspend fun getById(id: Long): TransactionEntity?

    // 有没有同金额、同方向的微信/支付宝记录（银行通知延迟入库时用来判断自己是不是影子）
    @Query("""
        SELECT COUNT(*) FROM transactions
        WHERE amountCents = :amountCents AND type = :type AND source IN ('WECHAT', 'ALIPAY')
          AND timestamp >= :startMs AND timestamp <= :endMs
    """)
    suspend fun countRecentAppRecords(
        amountCents: Long,
        type: String,
        startMs: Long,
        endMs: Long,
    ): Int

    // 时间窗内同金额、同方向的银行记录（支付渠道记录晚到时，把这些影子记录删掉）
    @Query("""
        SELECT * FROM transactions
        WHERE amountCents = :amountCents AND type = :type AND source = 'BANK_SMS'
          AND timestamp >= :startMs AND timestamp <= :endMs
    """)
    suspend fun findRecentBankSameAmount(
        amountCents: Long,
        type: String,
        startMs: Long,
        endMs: Long,
    ): List<TransactionEntity>

    // 时间窗内同金额、同方向的投资记录
    // 用来处理「支付宝支出提醒比基金定投通知晚到」：那条支出提醒是同一笔定投的另一个视角
    @Query("""
        SELECT COUNT(*) FROM transactions
        WHERE amountCents = :amountCents AND type = :type AND category = 'INVESTMENT'
          AND timestamp >= :startMs AND timestamp <= :endMs
    """)
    suspend fun countRecentInvestmentRecords(
        amountCents: Long,
        type: String,
        startMs: Long,
        endMs: Long,
    ): Int

    // 时间窗内同方向、金额落在 [minCents, maxCents] 的记录。
    // 定投回声判定用：支付宝「定投成功 10.00」和「交易提醒 9.99」是同一笔钱，
    // 金额可能差几分钱，严格同金额匹配会把那条提醒当成另一笔支出（例如：两次定投记成三笔）。
    @Query("""
        SELECT * FROM transactions
        WHERE type = :type AND amountCents >= :minCents AND amountCents <= :maxCents
          AND timestamp >= :startMs AND timestamp <= :endMs
    """)
    suspend fun findRecentAmountRange(
        type: String,
        minCents: Long,
        maxCents: Long,
        startMs: Long,
        endMs: Long,
    ): List<TransactionEntity>

    // 一次性取全部（按时间升序），「一键清理重复记录」用
    @Query("SELECT * FROM transactions ORDER BY timestamp ASC")
    suspend fun getAllOnce(): List<TransactionEntity>

    // 日常支出：排除「投资」分类（定投、理财买入不算消费）
    @Query("""
        SELECT COALESCE(SUM(amountCents), 0) FROM transactions
        WHERE type = 'EXPENSE' AND category != 'INVESTMENT'
          AND timestamp >= :startMs AND timestamp < :endMs
    """)
    fun observeTotalExpenseExcludingInvestmentBetween(startMs: Long, endMs: Long): Flow<Long>

    // 投资总额（单独看）
    @Query("""
        SELECT COALESCE(SUM(amountCents), 0) FROM transactions
        WHERE category = 'INVESTMENT' AND timestamp >= :startMs AND timestamp < :endMs
    """)
    fun observeTotalInvestmentBetween(startMs: Long, endMs: Long): Flow<Long>

    // 用于自动抓取路径去重：在时间窗口内找同金额、同方向的记录（不限来源）。
    // 同一笔付款可能被「微信 OCR」和「银行 App 通知」各抓一次，所以不能只按来源去重。
    @Query("""
        SELECT * FROM transactions
        WHERE amountCents = :amountCents AND type = :type
          AND timestamp >= :windowStartMs AND timestamp <= :windowEndMs
    """)
    suspend fun findRecentSameAmount(
        amountCents: Long,
        type: String,
        windowStartMs: Long,
        windowEndMs: Long,
    ): List<TransactionEntity>
}

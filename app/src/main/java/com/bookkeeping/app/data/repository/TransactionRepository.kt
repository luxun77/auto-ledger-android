package com.bookkeeping.app.data.repository

import android.content.Context
import com.bookkeeping.app.data.local.dao.TransactionDao
import com.bookkeeping.app.data.local.entity.TransactionCategory
import com.bookkeeping.app.data.local.entity.TransactionEntity
import com.bookkeeping.app.data.local.entity.TransactionSource
import com.bookkeeping.app.notification.AutoMerchant
import com.bookkeeping.app.notification.PurchaseNote
import com.bookkeeping.app.notification.NotePreferences
import com.bookkeeping.app.notification.Receipt
import com.bookkeeping.app.notification.ReceiptChange
import com.bookkeeping.app.notification.ReceiptMatch
import kotlinx.coroutines.CancellationException
import com.bookkeeping.app.notification.DiagnosticLog
import com.bookkeeping.app.notification.InvestmentRules
import com.bookkeeping.app.notification.PendingAmount
import com.bookkeeping.app.notification.PendingBankRecords
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.math.abs

// Repository：业务层与数据层的桥梁。
// 上层（ViewModel）只跟 Repository 打交道，不直接接触 DAO/网络/SharedPreferences。
//
// 去重的基本原则（v11）：
//   1. 同一笔钱只记一次；两笔不同的钱都要记。分不清的时候，倾向于「都记下来并写日志」，
//      因为少记一条用户永远发现不了，多记一条用户看得见、可以删。
//   2. 判定依据越具体越好：金额 + 收支方向 + 交易时间（不是通知到达时间）+ 商户名。
//   3. 任何一条被丢弃或被删除的记录都要写诊断日志，不能静默发生。
@Singleton
class TransactionRepository @Inject constructor(
    private val dao: TransactionDao,
    @ApplicationContext private val appContext: Context,
) {
    fun observeAll(): Flow<List<TransactionEntity>> = dao.observeAll()

    fun observeBetween(startMs: Long, endMs: Long): Flow<List<TransactionEntity>> =
        dao.observeBetween(startMs, endMs)

    // 日常支出（不含投资）
    fun observeTotalExpenseBetween(startMs: Long, endMs: Long): Flow<Long> =
        dao.observeTotalExpenseExcludingInvestmentBetween(startMs, endMs)

    fun observeTotalIncomeBetween(startMs: Long, endMs: Long): Flow<Long> =
        dao.observeTotalIncomeBetween(startMs, endMs)

    // 投资总额（定投、理财买入）
    fun observeTotalInvestmentBetween(startMs: Long, endMs: Long): Flow<Long> =
        dao.observeTotalInvestmentBetween(startMs, endMs)

    suspend fun insert(transaction: TransactionEntity): Long = dao.insert(transaction)

    // ============ 自动抓取统一入口 ============
    //
    // INSERTED  = 已入账
    // DUPLICATE = 判定为重复/影子，丢弃
    // PENDING   = 银行动账通知，先挂起几秒，确认没有同金额同方向的微信/支付宝记录再入账
    enum class AutoSubmitResult { INSERTED, DUPLICATE, PENDING }

    // 通知监听、短信、无障碍三条通道会同时来，必须串行处理，
    // 否则「查重 → 入库」之间会被插进来另一条，造成重复记账。
    private val autoMutex = Mutex()

    /** 账单文件和交易详情只补原行。批量确认前重新匹配，正在编辑或已改变的账单跳过。 */
    private suspend fun receiptPlan(receipts: List<Receipt>): List<ReceiptChange> {
        if (receipts.isEmpty()) return emptyList()
        val rows = dao.findRecentAmountRange("EXPENSE", 1, Long.MAX_VALUE,
            receipts.minOf { it.at } - ReceiptMatch.WINDOW, receipts.maxOf { it.at } + ReceiptMatch.WINDOW)
        return ReceiptMatch.plan(rows, receipts)
    }

    internal suspend fun previewReceipts(receipts: List<Receipt>): List<ReceiptChange> =
        autoMutex.withLock { receiptPlan(receipts) }

    internal suspend fun supplementReceipts(
        receipts: List<Receipt>, approved: Set<ReceiptChange>? = null,
    ): Int = autoMutex.withLock {
        var total = 0
        for (change in receiptPlan(receipts)) {
            if (approved != null && change !in approved) continue
            val (old, result) = change
            val updated = if (approved == null) withPurchaseNote(result) else result
            total += dao.supplementMerchant(old.id, old.merchant, old.note, old.category, old.amountCents,
                old.type, old.timestamp, updated.merchant, updated.note, updated.category)
        }
        if (total > 0) DiagnosticLog.append(appContext, "已根据订单或账单明细补全 " + total + " 笔")
        total
    }

    suspend fun submitAuto(tx: TransactionEntity): AutoSubmitResult = autoMutex.withLock {
        // 顺手把已经到期的挂起记录处理掉
        flushDuePendingLocked()

        val isBank = tx.source == TransactionSource.BANK_SMS.name
        val isInvestment = tx.category == TransactionCategory.INVESTMENT.name

        if (isBank && !isInvestment) {
            // 银行动账通知多数只是微信/支付宝付款的回声（同一笔钱的两个视角）。
            // 前后几分钟内已经有同金额、同方向的支付渠道记录 → 直接丢。
            if (hasRecentAppRecord(tx)) {
                val shadowMs = bankShadowWindow(tx)
                logDrop(tx, "前后 " + (shadowMs / 60_000L) + " 分钟内已有同金额的微信/支付宝记录，是同一笔付款的回声")
                return@withLock AutoSubmitResult.DUPLICATE
            }
            // 队列里已经有同金额、同方向的银行通知（同一笔来了两条）→ 丢。
            // 窗口：时间戳可靠时 60 秒（两笔真实的同金额刷卡必须各记一条）；
            // 时间戳不可靠（正文里没解析出交易时间，用的是到达时间）时放宽到 5 分钟。
            val sameWindow = sameSourceWindow(tx)
            val pending = PendingBankRecords.matching(appContext, tx, sameWindow)
            if (pending.isNotEmpty()) {
                pending.singleOrNull()?.let { PendingBankRecords.supplement(appContext, it, tx) }
                logDrop(tx, (sameWindow / 1000L).toString() + " 秒内已有同金额的银行通知，是同一笔的重复通知")
                return@withLock AutoSubmitResult.DUPLICATE
            }
            PendingBankRecords.enqueue(
                appContext,
                tx,
                System.currentTimeMillis() + PendingBankRecords.DELAY_MS,
            )
            return@withLock AutoSubmitResult.PENDING
        }

        // 银行有时比支付通知先拿到店名。只在候选唯一时沿用，重新按商家过滤要移除的记录。
        val window = bankShadowWindow(tx)
        val pending = if (isBank) emptyList() else PendingBankRecords.matching(appContext, tx, window)
        val shadows = if (isBank) emptyList() else dao.findRecentBankSameAmount(
            tx.amountCents, tx.type, tx.timestamp - window, tx.timestamp + window,
        ).filter { it.category != TransactionCategory.INVESTMENT.name && !merchantsDiffer(it, tx) }
        // 银行记录已被手工补过备注时，迟到的支付通知不能替换它。
        if (!isInvestment && shadows.any(PurchaseNote::writtenMemo)) {
            return@withLock AutoSubmitResult.DUPLICATE
        }
        val candidates = (shadows + pending.map { it.toEntity() })
            .filter { it.merchant.isNotBlank() || PurchaseNote.item(it) || PurchaseNote.order(it) }.distinctBy { AutoMerchant.key(it.merchant) }
        val enriched = candidates.singleOrNull()?.let { AutoMerchant.supplement(tx, it) } ?: tx
        val id = insertIfNotDuplicate(enriched)
        if (id == null) return@withLock AutoSubmitResult.DUPLICATE

        if (!isBank) {
            val removable = pending.filterNot { merchantsDiffer(it.toEntity(), enriched) }
            removable.forEach { PendingBankRecords.remove(appContext, it) }
            if (removable.isNotEmpty()) {
                DiagnosticLog.append(appContext, "移除同一笔付款的挂起银行记录 " + removable.size + " 条")
            }
            for (old in shadows) {
                if (!merchantsDiffer(old, enriched)) {
                    dao.delete(old)
                    logDelete(old, "支付渠道记录已入库，这是同一笔付款的银行回声")
                }
            }
        }
        AutoSubmitResult.INSERTED
    }

    // ============ 「金额待确认」专用入口 ============
    //
    // 交易确实发生了，但金额没读到（微信支付页的大号数字 OCR 读不出）。
    // 不能走 submitAuto：去重是按金额判的，金额 0 会把一分钟内的第二笔待确认当成重复丢掉。
    // 一个抓账会话最多只会产生一笔待确认，这里只做一道 5 秒的保险，防止同一会话被重复调用。
    // 金额为 0 的条目永远不会被真实金额的去重查询命中，也不会被当成别人的回声。
    suspend fun insertPendingAmount(tx: TransactionEntity): Boolean = autoMutex.withLock {
        flushDuePendingLocked()
        val recent = dao.findRecentSameAmount(
            amountCents = tx.amountCents,
            type = tx.type,
            windowStartMs = tx.timestamp - PENDING_GUARD_MS,
            windowEndMs = tx.timestamp + PENDING_GUARD_MS,
        )
        if (recent.any { PendingAmount.isPending(it) && it.source == tx.source }) {
            DiagnosticLog.append(appContext, "待确定条目 5 秒内已记过，跳过 type=" + tx.type)
            return@withLock false
        }
        dao.insert(tx)
        DiagnosticLog.append(
            appContext,
            "记为待确定 type=" + tx.type + " source=" + tx.source +
                " merchant=" + tx.merchant.take(20) + " note=" + tx.note,
        )
        true
    }

    // 把到期的挂起银行记录处理掉。返回新入账的条数。
    // 调用时机：挂起时间到了（各通道自己定的延时任务）、App 打开时、每次有新的自动记录进来时。
    suspend fun flushDuePending(): Int = autoMutex.withLock { flushDuePendingLocked() }

    private suspend fun flushDuePendingLocked(): Int {
        val dueItems = PendingBankRecords.due(appContext, System.currentTimeMillis())
        if (dueItems.isEmpty()) return 0

        var inserted = 0
        var dropped = 0
        for (item in dueItems) {
            val tx = item.toEntity()
            // null = 处理时出错，留在队列里下次再试（宁可晚点记，也不能丢）
            val result = runCatching {
                if (hasRecentAppRecord(tx)) {
                    logDrop(tx, "挂起期间出现了同金额的微信/支付宝记录，是同一笔付款的回声")
                    false
                } else {
                    insertIfNotDuplicate(tx) != null
                }
            }
            val outcome = result.getOrNull()
            if (outcome == null) {
                // 处理失败不能静默：写一行日志，用户发诊断日志时看得到（v11）
                DiagnosticLog.append(
                    appContext,
                    "挂起记录处理异常 amount=" + tx.amountCents +
                        " 异常=" + (result.exceptionOrNull()?.javaClass?.simpleName ?: "未知"),
                )
                continue
            }
            PendingBankRecords.remove(appContext, item)
            if (outcome) inserted++ else dropped++
        }
        DiagnosticLog.append(
            appContext,
            "挂起冲刷：到期 " + dueItems.size + " 条，入账 " + inserted + " 条，丢弃 " + dropped + " 条",
        )
        return inserted
    }

    // 这笔金额前后几分钟内有没有同方向的微信/支付宝记录
    // 窗口：时间戳可靠时前后各 2 分钟；不可靠（用的是到达时间）时放宽到 5 分钟，
    // 否则银行消息晚到几分钟就会当成新的一笔，重复入账。
    private suspend fun hasRecentAppRecord(tx: TransactionEntity): Boolean {
        val window = bankShadowWindow(tx)
        val matches = dao.findRecentSameAmount(
            tx.amountCents, tx.type, tx.timestamp - window, tx.timestamp + window,
        ).filter { (it.source == TransactionSource.WECHAT.name || it.source == TransactionSource.ALIPAY.name) &&
            !merchantsDiffer(it, tx) && (it.category != TransactionCategory.INVESTMENT.name || tx.merchant.isBlank()) }
        matches.singleOrNull()?.let { supplementMerchant(it, tx) }
        return matches.isNotEmpty()
    }

    private suspend fun withPurchaseNote(tx: TransactionEntity): TransactionEntity {
        val missing = PurchaseNote.missingShop(tx)
        if (!missing && !PurchaseNote.eligible(tx)) return tx
        return try {
            if (!NotePreferences.enabled(appContext)) return tx
            if (missing) {
                val history = dao.findRecentSameAmount(tx.amountCents, tx.type,
                    tx.timestamp - PurchaseNote.ROUTINE_WINDOW, tx.timestamp - 1)
                return PurchaseNote.routineHint(tx, history)
            }
            val rows = dao.recentPurchases(tx.merchant, tx.timestamp - PurchaseNote.LOOKBACK, tx.timestamp)
            PurchaseNote.personalize(tx, rows)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            // 自动备注是可选增强，读取历史失败不影响这笔消费入账。
            tx
        }
    }

    private suspend fun supplementMerchant(old: TransactionEntity, newer: TransactionEntity) {
        val updated = withPurchaseNote(AutoMerchant.supplement(old, newer) ?: return)
        val changed = dao.supplementMerchant(old.id, old.merchant, old.note, old.category, old.amountCents, old.type,
            old.timestamp, updated.merchant, updated.note, updated.category)
        if (changed > 0) DiagnosticLog.append(appContext, "已补齐商家和备注 id=" + old.id)
    }

    // 自动抓取路径专用：窗口内同金额同方向视为重复，跳过入库。
    // 返回 null 表示重复，返回 Long 表示新插入的 id。
    //
    // 规则：
    //   0. 收入和支出永远不算重复（去重键带收支方向）
    //   1. 商户名不同的两条记录是两笔不同的钱（连发两个同额红包、两家店各买 20 元），都记
    //   2. 投资类（基金定投等）：同一笔投资会来 2~3 条通知，只有带「基金/定投」字样的那条
    //      能认出是投资。没带商户名的支付宝/银行通知是同一笔的回声，可以被投资记录替换；
    //      带商户名的记录是真实消费，不碰。
    //   3. 同来源 + 同金额 + 同种类 → 重复（同一笔被通知和 OCR 各抓一次），窗口 60 秒
    //   4. 同来源 + 同金额 + 种类明确不同（转账 vs 红包）→ 两笔真交易，都记
    //   5. 跨来源且其中一方是银行动账通知 → 同一笔付款的两个视角，只留信息更全的微信/支付宝记录
    suspend fun insertIfNotDuplicate(
        transaction: TransactionEntity,
        windowMs: Long = SAME_SOURCE_WINDOW_MS,
    ): Long? {
        val isInvestment = transaction.category == TransactionCategory.INVESTMENT.name

        // 普通支出记录到达时，先看前后几分钟有没有同金额的投资记录：
        // 「支付宝支出提醒 / 银行扣款通知」比「基金定投成功」晚到时，它就是同一笔定投的另一个视角。
        // 只对「可能是回声」的记录生效：来源是支付宝或银行、而且没有商户名。
        // 带商户名的记录（向星巴克付款 10 元）是真实消费，绝不能因为金额巧合被丢。
        // 金额允许差一点点：例如「定投成功 10.00」和「交易提醒 9.99」是同一笔钱，
        // 严格同金额匹配会把那条提醒当成另一笔支出，两次定投记成三笔。
        if (!isInvestment && isEchoCandidate(transaction)) {
            val tol = echoToleranceCents(transaction.amountCents)
            val nearInvestment = dao.findRecentAmountRange(
                type = transaction.type,
                minCents = transaction.amountCents - tol,
                maxCents = transaction.amountCents + tol,
                startMs = transaction.timestamp - INVEST_WINDOW_MS,
                endMs = transaction.timestamp + INVEST_WINDOW_MS,
            ).any { it.category == TransactionCategory.INVESTMENT.name }
            if (nearInvestment) {
                logDrop(
                    transaction,
                    "前后 " + (INVEST_WINDOW_MS / 60_000L) + " 分钟内已有金额相近的投资记录，是同一笔定投的回声",
                )
                return null
            }
        }

        // 投资关联窗口放宽：银行扣款通知和基金公司的确认通知可能差一会儿
        // 银行来源且时间戳不可靠（正文里没解析出交易时间，用的是到达时间）时，
        // 同来源窗口也要放宽到 5 分钟，否则晚到的银行消息盖不住 → 重复入账。
        val effectiveWindow = when {
            isInvestment -> INVEST_WINDOW_MS
            transaction.source == TransactionSource.BANK_SMS.name && isUnreliableTime(transaction) ->
                SAME_SOURCE_WINDOW_UNRELIABLE_MS
            else -> windowMs
        }
        if (isInvestment) {
            // 同一笔定投的普通支出视角（金额可能差几分钱）先换成投资记录。
            // 例如：支付宝先来「交易提醒 9.99」，后到「定投成功 10.00」，严格同金额匹配盖不住。
            val tol = echoToleranceCents(transaction.amountCents)
            val echoes = dao.findRecentAmountRange(
                type = transaction.type,
                minCents = transaction.amountCents - tol,
                maxCents = transaction.amountCents + tol,
                startMs = transaction.timestamp - INVEST_WINDOW_MS,
                endMs = transaction.timestamp + INVEST_WINDOW_MS,
            ).filter { it.category != TransactionCategory.INVESTMENT.name && isEchoCandidate(it) }
            for (old in echoes) {
                dao.delete(old)
                logDelete(
                    old,
                    "同一笔定投的普通支出视角（定投 " + transaction.amountCents + " 分），换成投资记录",
                )
            }
        }

        if (isInvestment) {
            // 同一笔投资的两条通知：「定投扣款成功 10.00」和「申购确认成功 9.99（+手续费 0.01）」。
            // 钱只扣了一次，这两条是同一笔的两个视角。例如：两只基金各记 2 笔，一共记了 4 笔。
            // 基金名相同 + 金额相近就认成同一笔，保留扣款那条（信息更全）。
            // 只在涉及「确认通知」时才合并：两条都是扣款通知说明真的定投了两次（每月定投），不能合并。
            val tolFund = echoToleranceCents(transaction.amountCents)
            val newFund = InvestmentRules.fundName(transaction.note)
            val newIsConfirm = InvestmentRules.isConfirmation(transaction.note)
            if (newFund.isNotBlank()) {
                val sameFund = dao.findRecentAmountRange(
                    type = transaction.type,
                    minCents = transaction.amountCents - tolFund,
                    maxCents = transaction.amountCents + tolFund,
                    startMs = transaction.timestamp - INVEST_CONFIRM_WINDOW_MS,
                    endMs = transaction.timestamp + INVEST_CONFIRM_WINDOW_MS,
                ).filter { it.category == TransactionCategory.INVESTMENT.name }
                for (old in sameFund) {
                    if (InvestmentRules.fundName(old.note) != newFund) continue
                    val oldIsConfirm = InvestmentRules.isConfirmation(old.note)
                    if (!newIsConfirm && !oldIsConfirm) continue
                    if (oldIsConfirm && !newIsConfirm) {
                        dao.delete(old)
                        logDelete(old, "同一笔投资的确认通知，扣款通知信息更全，换成扣款记录")
                    } else {
                        logDrop(transaction, "同一只基金已有金额相近的投资记录，确认通知和扣款通知是同一笔")
                        return null
                    }
                }
            }
        }

        val nearby = dao.findRecentSameAmount(
            amountCents = transaction.amountCents,
            type = transaction.type,
            windowStartMs = transaction.timestamp - effectiveWindow,
            windowEndMs = transaction.timestamp + effectiveWindow,
        )
        if (nearby.isEmpty()) return dao.insert(withPurchaseNote(transaction))

        val newKind = kindOf(transaction.note)
        // 同额多笔时优先匹配已知的同一家店，避免把店名补给另一笔空记录。
        val sameSource = nearby.filter { it.source == transaction.source && !merchantsDiffer(it, transaction) }
        for (old in nearby.sortedByDescending { it.source == transaction.source && it.merchant.isNotBlank() }) {
            val oldIsInvestment = old.category == TransactionCategory.INVESTMENT.name
            if (isInvestment) {
                if (oldIsInvestment) {
                    // 同一只基金的重复通知（备注完全一样）才丢弃；不同基金要各记一条
                    if (old.note == transaction.note) {
                        logDrop(transaction, "同一只基金的重复通知")
                        return null
                    }
                } else if ((old.source == TransactionSource.BANK_SMS.name ||
                        old.source == TransactionSource.ALIPAY.name) &&
                    old.merchant.isBlank()
                ) {
                    // 之前被银行动账通知 / 支付宝交易提醒记成了普通支出，现在知道是投资 → 换成投资记录。
                    // 只删没带商户名的：带商户名的是真实消费，不能碰。
                    dao.delete(old)
                    logDelete(old, "同一笔定投的普通支出视角，换成投资记录")
                }
            } else if (oldIsInvestment) {
                if (isEchoCandidate(transaction)) {
                    // 同一笔投资的其他视角（银行扣款、支付宝交易提醒），丢弃。
                    // 只有「可能是回声」的记录才丢：来源是支付宝/银行、而且没带商户名。
                    logDrop(transaction, "已有同金额的投资记录，这是同一笔定投的另一个视角")
                    return null
                }
                // 新记录带商户名、或者来自微信/手动：它是一笔真实消费，只是金额恰好相同。
                // 投资记录永不因为「金额巧合」被删，这两条各记一笔（v11）。
                continue
            } else if (old.source == transaction.source) {
                val oldKind = kindOf(old.note)
                val bothSpecific = oldKind != KIND_OTHER && newKind != KIND_OTHER
                if (bothSpecific && oldKind != newKind) continue // 转账 vs 红包：两笔真交易
                if (merchantsDiffer(old, transaction)) continue // 商户不同：两笔真交易
                if (sameSource.size == 1) supplementMerchant(old, transaction)
                logDrop(transaction, "同来源 " + (effectiveWindow / 1000L) + " 秒内已有同金额记录")
                return null
            } else if (old.source == TransactionSource.BANK_SMS.name ||
                transaction.source == TransactionSource.BANK_SMS.name
            ) {
                if (merchantsDiffer(old, transaction)) continue
                if (transaction.source == TransactionSource.BANK_SMS.name) {
                    logDrop(transaction, "已有同金额的微信/支付宝或手动记录")
                    return null
                }
                // 银行记录等支付渠道插入成功后再清理。
            }
        }
        return dao.insert(withPurchaseNote(transaction))
    }

    // 一键清理：删掉「同一笔钱被不同通道记了多条」的重复记录。
    // 只处理来源不同、金额和收支方向都相同的重复，手动记的账永不删。
    // 返回删掉的条数。
    suspend fun cleanupDuplicates(): Int = autoMutex.withLock {
        val all = dao.getAllOnce()
        val kept = mutableListOf<TransactionEntity>()
        var deleted = 0
        for (tx in all) {
            // 「金额待确认」（金额 0）不参与重复清理：它没有金额可比较，删了用户就没处补了
            if (PendingAmount.isPending(tx)) {
                kept.add(tx)
                continue
            }
            if (tx.source == TransactionSource.MANUAL.name) {
                kept.add(tx)
                continue
            }
            val idx = kept.indexOfFirst { c ->
                // 金额完全相同；或者一条是投资、另一条是「可能是回声」的普通记录且金额只差一点点
                //（例如：定投成功 10.00 + 交易提醒 9.99 是同一笔钱）
                val nearEcho = nearInvestmentEcho(c, tx)
                (c.amountCents == tx.amountCents || nearEcho) &&
                    c.type == tx.type &&
                    c.source != TransactionSource.MANUAL.name &&
                    // 定投回声这一对本来就来自同一个渠道（支付宝提醒 + 支付宝定投通知），不能要求来源不同
                    (nearEcho || c.source != tx.source) &&
                    abs(c.timestamp - tx.timestamp) <= cleanupWindowFor(c, tx) &&
                    // 两只基金各 10 元是两笔真投资，备注里的基金名不同，不能合并
                    !(c.category == TransactionCategory.INVESTMENT.name &&
                        tx.category == TransactionCategory.INVESTMENT.name &&
                        c.note != tx.note) &&
                    // 商户名不同的两条是两笔不同的钱（微信 20 元 + 支付宝 20 元），不能合并
                    !merchantsDiffer(c, tx) &&
                    // 投资记录只和「可能是回声」的普通记录合并：带商户名的真实消费不能被当成定投的影子删掉
                    investmentPairAllowed(c, tx)
            }
            if (idx < 0) {
                kept.add(tx)
                continue
            }
            val old = kept[idx]
            // 留信息更全的那条：投资优先，其次支付渠道（带商户/收款人），最后银行
            // 删除必须有日志：用户发诊断日志时能看到到底删了哪一条、为什么删（v11）
            if (betterThan(tx, old)) {
                logDelete(old, "一键清理重复：同一笔钱的重复记录，保留信息更全的那条")
                dao.delete(old)
                kept[idx] = tx
            } else {
                logDelete(tx, "一键清理重复：同一笔钱的重复记录，保留信息更全的那条")
                dao.delete(tx)
            }
            deleted++
        }
        return@withLock deleted
    }

    // 清理重复时的判定窗口：涉及银行时用影子窗口，否则用普通窗口；
    // 任一方时间戳不可靠（用的是到达时间）时放宽到 5 分钟。
    private fun cleanupWindowFor(a: TransactionEntity, b: TransactionEntity): Long {
        val involvesBank = a.source == TransactionSource.BANK_SMS.name ||
            b.source == TransactionSource.BANK_SMS.name
        if (!involvesBank) return CLEANUP_WINDOW_MS
        return if (isUnreliableTime(a) || isUnreliableTime(b)) {
            BANK_SHADOW_WINDOW_UNRELIABLE_MS
        } else {
            BANK_SHADOW_WINDOW_MS
        }
    }

    private fun betterThan(new: TransactionEntity, old: TransactionEntity): Boolean {
        val newInv = new.category == TransactionCategory.INVESTMENT.name
        val oldInv = old.category == TransactionCategory.INVESTMENT.name
        if (newInv != oldInv) return newInv
        val newIsApp = new.source == TransactionSource.WECHAT.name ||
            new.source == TransactionSource.ALIPAY.name
        val oldIsApp = old.source == TransactionSource.WECHAT.name ||
            old.source == TransactionSource.ALIPAY.name
        return newIsApp && !oldIsApp
    }

    // 时间戳不可靠：正文里没解析出交易时间，用的是短信/通知的到达时间（备注里有标记）。
    // 这种记录和真实交易时间之间可能差几分钟，去重窗口要跟着放宽。
    private fun isUnreliableTime(tx: TransactionEntity): Boolean = tx.note.contains("到达时间")

    // 同来源窗口（同一笔被通知和 OCR 各抓一次 / 同一笔银行通知来了两条）
    private fun sameSourceWindow(tx: TransactionEntity): Long =
        if (isUnreliableTime(tx)) SAME_SOURCE_WINDOW_UNRELIABLE_MS else SAME_SOURCE_WINDOW_MS

    // 跨来源影子窗口（银行通知 vs 微信/支付宝记录）
    private fun bankShadowWindow(tx: TransactionEntity): Long =
        if (isUnreliableTime(tx)) BANK_SHADOW_WINDOW_UNRELIABLE_MS else BANK_SHADOW_WINDOW_MS

    // 定投回声判定允许的金额差：1%，最少 2 分、最多 5 角。
    // 例如：定投成功写「定投金额 10.00」，支付宝交易提醒写「支出 9.99」，差 1 分钱。
    private fun echoToleranceCents(amountCents: Long): Long =
        (amountCents / 100).coerceIn(2L, 50L)

    // 一条是投资、另一条是「可能是回声」的普通记录，金额差在容差内 → 同一笔定投的两个视角
    private fun nearInvestmentEcho(a: TransactionEntity, b: TransactionEntity): Boolean {
        val aInv = a.category == TransactionCategory.INVESTMENT.name
        val bInv = b.category == TransactionCategory.INVESTMENT.name
        if (aInv == bInv) return false
        if (!isEchoCandidate(if (aInv) b else a)) return false
        val tol = echoToleranceCents(maxOf(a.amountCents, b.amountCents))
        return abs(a.amountCents - b.amountCents) <= tol
    }

    // 「可能是同一笔钱的回声」：来自支付宝或银行，而且没带商户名。
    // 带商户名的记录（向星巴克付款 10 元）是明确的真实消费，不参与「金额巧合」的关联。
    private fun isEchoCandidate(tx: TransactionEntity): Boolean =
        tx.merchant.isBlank() &&
            (tx.source == TransactionSource.ALIPAY.name || tx.source == TransactionSource.BANK_SMS.name)

    // 两条记录都带商户名、而且不是同一个商户 → 两笔不同的钱
    private fun merchantsDiffer(a: TransactionEntity, b: TransactionEntity): Boolean =
        AutoMerchant.different(a, b)

    // 投资记录和普通记录配对时，普通记录必须是「可能是回声」的那类（支付宝/银行、且没带商户名）。
    // 带商户名或来自微信/手动的记录是真实消费，不能因为金额巧合被当成定投的影子合并掉（v11）。
    private fun investmentPairAllowed(a: TransactionEntity, b: TransactionEntity): Boolean {
        val aInv = a.category == TransactionCategory.INVESTMENT.name
        val bInv = b.category == TransactionCategory.INVESTMENT.name
        if (aInv == bInv) return true
        return isEchoCandidate(if (aInv) b else a)
    }

    // 从备注里判断这笔是转账还是红包。备注里没写清楚的一律算 OTHER（保守去重）。
    private fun kindOf(note: String): String = when {
        note.contains("红包") -> KIND_RED_PACKET
        note.contains("转账") -> KIND_TRANSFER
        else -> KIND_OTHER
    }

    // 被丢弃的记录一律写日志：少记一条用户永远发现不了，日志里必须能查到
    private fun logDrop(tx: TransactionEntity, reason: String) {
        DiagnosticLog.append(
            appContext,
            "丢弃 amount=" + tx.amountCents + " type=" + tx.type + " source=" + tx.source +
                " 有商家=" + tx.merchant.isNotBlank() + " 原因=" + reason,
        )
    }

    private fun logDelete(tx: TransactionEntity, reason: String) {
        DiagnosticLog.append(
            appContext,
            "删除已有记录 amount=" + tx.amountCents + " type=" + tx.type + " source=" + tx.source + " 原因=" + reason,
        )
    }

    suspend fun update(transaction: TransactionEntity) = dao.update(transaction)

    // 用户手动删除同样要写日志：左滑删除没有二次确认，误删了要能从诊断日志里查回来
    suspend fun delete(transaction: TransactionEntity, reason: String = "用户手动删除") {
        logDelete(transaction, reason)
        dao.delete(transaction)
    }

    companion object {
        private const val KIND_TRANSFER = "TRANSFER"
        private const val KIND_RED_PACKET = "RED_PACKET"
        private const val KIND_OTHER = "OTHER"

        // 投资关联窗口：2 分钟
        private const val INVEST_WINDOW_MS = 2 * 60_000L
        // 基金确认通知可能比扣款通知晚好几天（12-10 买入，12-14 才确认）
        private const val INVEST_CONFIRM_WINDOW_MS = 30L * 24 * 60 * 60 * 1000
        // 同一笔「金额待确认」的防重复窗口：5 秒（一个会话只产生一笔，这只是保险）
        private const val PENDING_GUARD_MS = 5_000L
        // 清理重复时的判定窗口：2 分钟
        private const val CLEANUP_WINDOW_MS = 2 * 60_000L
        // 银行通知「是不是某笔微信/支付宝付款的回声」的判定窗口：前后各 2 分钟。
        // 银行通知/短信正文里的交易时间已经被解析成记录时间戳，所以真实回声的时间差只有几秒，
        // 2 分钟足够；窗口越宽，越容易把两笔真实的同金额消费误当成回声。
        private const val BANK_SHADOW_WINDOW_MS = 2 * 60_000L
        // 同一来源的重复（同一笔被通知和 OCR 各抓一次 / 同一笔银行通知来了两条）：60 秒
        private const val SAME_SOURCE_WINDOW_MS = 60_000L
        // 时间戳不可靠（正文里没解析出交易时间，用的是到达时间）时，同来源窗口放宽到 5 分钟：
        // 银行消息可能比支付渠道记录晚几分钟才到，窄窗口盖不住 → 会重复入账。
        private const val SAME_SOURCE_WINDOW_UNRELIABLE_MS = 5 * 60_000L
        // 跨来源影子窗口同理放宽到 5 分钟
        private const val BANK_SHADOW_WINDOW_UNRELIABLE_MS = 5 * 60_000L
    }
}

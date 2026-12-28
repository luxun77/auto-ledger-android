package com.bookkeeping.app.notification

import android.content.ComponentName
import android.content.Context
import android.os.Bundle
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import android.util.Log
import com.bookkeeping.app.BuildConfig
import com.bookkeeping.app.data.repository.TransactionRepository
import dagger.hilt.android.EntryPointAccessors
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

// 监听全系统通知。当支付宝/微信发出支付成功通知时被回调。
// 嵌入式类比：注册了一个"中断处理函数"，系统在通知到达时调用我们。
class PaymentNotificationListenerService : NotificationListenerService() {
    private val errors = kotlinx.coroutines.CoroutineExceptionHandler { _, error ->
        DiagnosticLog.append(applicationContext, "通知入账异常 " + error.javaClass.simpleName)
    }

    private lateinit var repository: TransactionRepository

    // 后台协程作用域。Service 销毁时一起 cancel。
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO + errors)

    // 延时冲刷单独用一个作用域：Service 被系统回收（onDestroy 取消 scope）时，
    // 已经排好的「8 秒后冲刷」不能跟着被取消，否则挂起记录要等用户打开 App 才入账。
    private val flushScope = CoroutineScope(SupervisorJob() + Dispatchers.IO + errors)

    override fun onCreate() {
        super.onCreate()
        // Hilt EntryPoint 方式拿到 Repository（@AndroidEntryPoint 不支持本类）
        val entryPoint = EntryPointAccessors.fromApplication(
            applicationContext,
            NotificationListenerEntryPoint::class.java
        )
        repository = entryPoint.transactionRepository()
        if (BuildConfig.DEBUG) Log.d(TAG, "Service created")
    }

    override fun onListenerConnected() {
        super.onListenerConnected()
        // 诊断日志里记一笔：以后「没收到支付通知」就能分清是通知没来，还是监听服务被系统杀了
        connectedAtMs = System.currentTimeMillis()
        DiagnosticLog.append(applicationContext, "NOTIF LISTENER 通知监听已连接")
    }

    override fun onListenerDisconnected() {
        super.onListenerDisconnected()
        // 系统解绑通知监听（进程被杀、权限被收回）时记一笔：这是「付了钱没记」最常见的原因
        connectedAtMs = 0L
        DiagnosticLog.append(applicationContext, "NOTIF LISTENER 通知监听被系统断开")
    }

    override fun onDestroy() {
        connectedAtMs = 0L
        DiagnosticLog.append(applicationContext, "NOTIF LISTENER 通知监听已断开")
        scope.cancel()
        super.onDestroy()
    }

    // 通知到达时回调（关键入口）
    override fun onNotificationPosted(sbn: StatusBarNotification) {
        try {
            parseNotification(sbn)
        } catch (e: Exception) {
            DiagnosticLog.append(applicationContext, "通知解析异常 " + e.javaClass.simpleName)
        }
    }

    private fun parseNotification(sbn: StatusBarNotification) {
        val packageName = sbn.packageName ?: return
        val extras = sbn.notification?.extras ?: return
        val title = extras.getCharSequence("android.title")?.toString()
        val summary = extras.getCharSequence("android.text")?.toString()
        // 折叠通知的摘要只有「已支付¥22.00」，展开后的原文（bigText / textLines）才带商家名。
        // 例如：微信支付通知的 text 只有金额，记下来的账完全看不出是哪家店。
        val bigText = extras.getCharSequence("android.bigText")?.toString()
        val subText = extras.getCharSequence("android.subText")?.toString()
        val textLines = (extras.getCharSequenceArray("android.textLines") ?: arrayOf<CharSequence>())
            .joinToString("\n") { it.toString() }
        val text = listOfNotNull(summary, bigText, textLines.takeIf { it.isNotBlank() }, subText)
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .distinct()
            .joinToString("\n")
            .takeIf { it.isNotEmpty() }

        // 不在 release 构建中记录通知内容（含 PII：金额/商户/付款方式）
        if (BuildConfig.DEBUG) {
            Log.d(TAG, "Notification from $packageName")
        }

        // 诊断日志：只记和钱有关的通知。视频、招聘、社交这些应用的通知又长又没用，
        // 写进去只会把真正有用的记录挤掉；同一条通知被系统反复重发时也只记一次。
        if (isWatchedPackage(packageName) || looksLikeMoney(title, text)) {
            val line = "NOTIF pkg=$packageName length=${text?.length ?: 0}"
            if (!isDuplicateNotif(line)) DiagnosticLog.append(applicationContext, line)
        }

        // 同一分钟的订单和支付回执到达顺序不固定。平台消息只作补充，不会凭订单新建支出。
        if (OrderNotice.supports(packageName)) {
            if ((sbn.notification.flags and android.app.Notification.FLAG_GROUP_SUMMARY) == 0) {
                val hint = OrderNotice.parse(packageName, title, text, sbn.postTime)
                if (hint != null && !IgnoreRules.shouldIgnore(applicationContext, title.orEmpty() + " " + text.orEmpty())) {
                    queueOrder(hint, sbn.key)
                }
            }
            return
        }
        val parsed = NotificationParser.parse(
            packageName = packageName,
            title = title,
            text = text,
            timestampMs = sbn.postTime,
            context = applicationContext,
        )
        if (parsed == null) {
            val reason = NotificationParser.lastReject ?: "不认识的格式"
            // 只给「和钱有关」的通知记原因：微信聊天通知每条都记会把日志刷爆。
            // 同一条原因 1 分钟内只记一次。
            if (isWatchedPackage(packageName) || looksLikeMoney(title, text)) {
                val line = "  通知未入账：" + reason
                if (!isDuplicateReject(line)) DiagnosticLog.append(applicationContext, line)
            }
            return
        }

        // 仅已确认的微信/支付宝付款允许使用同一通知的扩展字段。
        val payment = if (isWatchedPackage(packageName) && parsed.type == "EXPENSE") {
            val extra = if ((sbn.notification.flags and android.app.Notification.FLAG_GROUP_SUMMARY) == 0)
                additionalDetails(extras, sbn.postTime) else emptyList()
            runCatching { PaymentDetails.complete(parsed, extra) }.getOrDefault(parsed)
        } else parsed
        if (payment.type == "EXPENSE") {
            val clue = when {
                PurchaseNote.item(payment) -> "商品"
                payment.merchant.isNotBlank() -> "商家"
                payment.category != "OTHER" -> "类别"
                else -> "无明细"
            }
            DiagnosticLog.append(applicationContext, "付款回执 线索=" + clue +
                " 通道=" + payment.source + " 无障碍已连=" +
                (com.bookkeeping.app.notification.accessibility.AccessibilityCaptureService.connectedAtMs > 0L))
        }

        // 在后台协程里入库（IO 不能在主线程）。
        // submitAuto（v8）：微信/支付宝立刻入账；银行动账通知先挂起几秒，
        // 确认没有同金额同方向的支付渠道记录才入账，避免同一笔钱被记成两笔。
        scope.launch {
            // NonCancellable：服务被系统回收时这一条也要写完，不能半路丢
            val result = withContext(NonCancellable) { repository.submitAuto(payment) }
            when (result) {
                TransactionRepository.AutoSubmitResult.INSERTED ->
                    if (BuildConfig.DEBUG) {
                        Log.i(TAG, "Auto-captured transaction amount=" + parsed.amountCents + " source=" + parsed.source)
                    } else {
                        Log.i(TAG, "Auto-captured transaction")
                    }
                TransactionRepository.AutoSubmitResult.DUPLICATE ->
                    if (BuildConfig.DEBUG) Log.d(TAG, "Skipped duplicate notification")
                TransactionRepository.AutoSubmitResult.PENDING -> {
                    DiagnosticLog.append(
                        applicationContext,
                        "  银行通知挂起 amount=" + parsed.amountCents + "，8 秒后确认无同金额微信/支付宝记录再入账",
                    )
                    scheduleFlush()
                }
            }
        }
    }

    @Suppress("DEPRECATION")
    private fun additionalDetails(extras: Bundle, postTime: Long): List<String> = runCatching {
        val latest = (extras.getParcelableArray("android.messages")?.lastOrNull() as? Bundle)
            ?.takeIf { kotlin.math.abs(it.getLong("time") - postTime) <= 30_000L }
            ?.getCharSequence("text")?.toString()?.takeIf { "元" in it || "¥" in it || "￥" in it }
        listOfNotNull(extras.getCharSequence("android.title.big")?.toString(),
            extras.getCharSequence("android.summaryText")?.toString(), latest)
            .map { it.take(800) }.distinct()
    }.getOrDefault(emptyList())

    // 只在短时匹配中使用已结构化的字段，通知更新使用同一个键合并。
    private val orders = linkedMapOf<String, Receipt>()
    private var orderJob: kotlinx.coroutines.Job? = null

    private fun queueOrder(receipt: Receipt, key: String) {
        val now = System.currentTimeMillis()
        if (kotlin.math.abs(now - receipt.at) > 120_000) return
        orders.entries.removeAll { now - it.value.at > 120_000L }
        val previous = orders[key]
        if (previous != null && now - previous.at < 8_000 && previous.cents != null && receipt.cents == null) return
        if (orders.size >= 32) orders.remove(orders.keys.first())
        orders[key] = receipt
        val snapshot = orders.values.toList()
        DiagnosticLog.append(applicationContext, "收到订单线索 含实付金额=" + (receipt.cents != null))
        orderJob?.cancel()
        orderJob = flushScope.launch {
            // 等银行挂起窗口结束后双向匹配。第二次照顾订单先于支付通知的情形。
            delay(18_000)
            repository.supplementReceipts(snapshot)
            delay(85_000)
            repository.supplementReceipts(snapshot)
            withContext(Dispatchers.Main) { if (orders.values.toList() == snapshot) orders.clear() }
        }
    }

    private var lastNotifLine: String? = null
    private var lastNotifAtMs: Long = 0L
    private var lastRejectLine: String? = null
    private var lastRejectAtMs: Long = 0L

    private fun isWatchedPackage(pkg: String): Boolean = pkg == PKG_WECHAT || pkg == PKG_ALIPAY

    private fun looksLikeMoney(title: String?, text: String?): Boolean {
        val s = (title ?: "") + (text ?: "")
        return MONEY_HINTS.any { s.contains(it) }
    }

    // 同一条通知被系统反复重发（群消息、进度条）时只记一次
    private fun isDuplicateNotif(line: String): Boolean {
        val now = System.currentTimeMillis()
        if (line == lastNotifLine && now - lastNotifAtMs < NOTIF_DEDUPE_MS) return true
        lastNotifLine = line
        lastNotifAtMs = now
        return false
    }

    private fun isDuplicateReject(line: String): Boolean {
        val now = System.currentTimeMillis()
        if (line == lastRejectLine && now - lastRejectAtMs < NOTIF_DEDUPE_MS) return true
        lastRejectLine = line
        lastRejectAtMs = now
        return false
    }

    // 挂起时间到了自己回来处理一次，不用等用户打开 App
    private fun scheduleFlush() {
        flushScope.launch {
            delay(PendingBankRecords.DELAY_MS + 500L)
            runCatching { repository.flushDuePending() }
        }
    }

    companion object {
        private const val TAG = "BkNotifListener"

        /**
         * 本进程里通知监听有没有连上（0 = 从没连上）。
         * 权限还开着不等于服务连上了：进程被系统杀掉后，国产 ROM 常常不重新绑定它，
         * 这时所有支付通知、银行 App 通知一条都收不到。
         */
        @Volatile
        var connectedAtMs: Long = 0L
            private set

        /** 系统没绑定时，主动请求它重新绑定一次。权限被撤销时这个调用无效。 */
        fun requestRebind(context: Context) {
            runCatching {
                requestRebind(ComponentName(context, PaymentNotificationListenerService::class.java))
            }.onFailure {
                DiagnosticLog.append(context, "NOTIF LISTENER 请求重新绑定失败：" + it.javaClass.simpleName)
            }
        }
        private const val NOTIF_DEDUPE_MS = 60_000L
        private const val PKG_WECHAT = "com.tencent.mm"
        private const val PKG_ALIPAY = "com.eg.android.AlipayGphone"
        private val MONEY_HINTS = listOf(
            "转账", "支付", "付款", "收款", "红包", "入账", "动账", "消费", "余额", "元", "¥", "￥",
        )
    }
}

package com.bookkeeping.app.notification.accessibility

import com.bookkeeping.app.notification.PurchaseNote
import com.bookkeeping.app.notification.ReceiptPage
import com.bookkeeping.app.notification.NotificationParser
import android.accessibilityservice.AccessibilityService
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.view.accessibility.AccessibilityManager
import android.accessibilityservice.AccessibilityServiceInfo
import android.os.SystemClock
import android.graphics.Bitmap
import android.os.Build
import android.provider.Settings
import android.util.Log
import android.view.Display
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import com.bookkeeping.app.BuildConfig
import com.bookkeeping.app.data.local.entity.TransactionCategory
import com.bookkeeping.app.data.local.entity.TransactionEntity
import com.bookkeeping.app.data.local.entity.TransactionSource
import com.bookkeeping.app.data.local.entity.TransactionType
import com.bookkeeping.app.data.repository.TransactionRepository
import com.bookkeeping.app.notification.CategoryClassifier
import com.bookkeeping.app.notification.DiagnosticLog
import com.bookkeeping.app.notification.IgnoreRules
import com.bookkeeping.app.notification.SkipRules
import com.bookkeeping.app.notification.ocr.OcrTextParser
import com.bookkeeping.app.notification.ocr.ScreenshotOcr
import dagger.hilt.android.EntryPointAccessors
import java.util.Locale
import java.util.concurrent.Executors
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.asExecutor
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlin.math.roundToLong

// 无障碍兜底服务：微信、支付宝的支付页不让第三方无障碍服务读节点（实测只能读到系统状态栏），
// 所以这里走「按页面类名判断流程 → 截屏 → 离线 OCR → 文本匹配」。
//
// 页面切换序列本身就是「有没有真的付款」的证据：
//   金额页(RemittanceUI / LuckyMoneyNewPrepareUI) → 支付密码弹窗(dialog.k2)
//   → 结果页(UIPageFragmentActivity) → 回到聊天(LauncherUI)
// 只有「密码弹窗 + 结果页」都出现过、并且读到支出方向标记，才认为钱真的付出去了。
//
// 隐私约束（v6）：
//   1. 已经有金额时不再截结果页——那一页常常是支付密码页
//   2. 任何含「密码」字样的页面，识别出的文字一律不写日志
//   3. 日志里的微信号、6 位以上数字（卡号、订单号）打码
//   4. 截图只存在内存里，用完立刻释放，不落盘
class AccessibilityCaptureService : AccessibilityService() {

    private lateinit var repository: TransactionRepository
    // 页面切换、识别结果和重试都在同一个工作线程更新会话。主线程不读远程节点、不跑 OCR。
    private val worker = Executors.newSingleThreadExecutor().asCoroutineDispatcher()
    private val errors = CoroutineExceptionHandler { _, error ->
        logLine("SERVICE 工作异常 " + error.javaClass.simpleName)
    }
    private val scope = CoroutineScope(SupervisorJob() + worker + errors)
    @Volatile private var binding: Any? = null
    private var lastContentAt = 0L
    private var lastWindow = -1
    private var contentReads = 0
    private var currentPackage = ""
    private var retryJob: kotlinx.coroutines.Job? = null
    private lateinit var extractors: Map<String, List<AccessibilityExtractor>>

    // 同一窗口从后台回到前台仍可能发出「支付成功」。只留窗口号和页面摘要，不缓存原文。
    private val seenReceipts = linkedMapOf<Int, Pair<Int, Long>>()
    private var lastFingerprint: String? = null
    private var lastEmitAtMs: Long = 0L

    private var currentRole: PageRole = PageRole.OTHER
    private var lastStateAtMs: Long = 0L
    private var detailWindow = false

    private var session = MoneySession()
    private var sessionActive = false

    private var shotInFlight = false
    private var queuedShot: Triple<String, PageRole, Boolean>? = null
    private var queuedDelayMs: Long = 0L
    private var lastShotAtMs: Long = 0L
    private val shotExecutor = Dispatchers.IO.asExecutor()

    override fun onServiceConnected() {
        super.onServiceConnected()
        val token = Any()
        binding = token
        scope.launch {
            if (binding !== token) return@launch
            retryJob?.cancel()
            session = MoneySession()
            sessionActive = false
            currentRole = PageRole.OTHER
            currentPackage = ""
            shotInFlight = false
            queuedShot = null
            queuedDelayMs = 0L
            repository = EntryPointAccessors.fromApplication(
                applicationContext, AccessibilityServiceEntryPoint::class.java,
            ).transactionRepository()
            extractors = mapOf(
                PKG_ALIPAY to listOf(AlipayPaymentSuccessExtractor(), AlipayTransferExtractor()),
                PKG_WECHAT to listOf(
                    WechatPaymentSuccessExtractor(), WechatTransferOutExtractor(), WechatRedPacketOutExtractor(),
                    WechatTransferExtractor(), WechatRedPacketExtractor(),
                ),
            )
            synchronized(connection) {
                if (binding !== token) return@launch
                owner = token
                connection.value = System.currentTimeMillis()
            }
            if (BuildConfig.DEBUG) Log.d(TAG, "AccessibilityCaptureService connected")
            logLine("SERVICE CONNECTED 无障碍服务已连接 版本=" + BuildConfig.VERSION_NAME)
        }
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        // AccessibilityEvent 由系统回收，回调结束后只保留简单字段。
        val token = binding ?: return
        val pkg = event?.packageName?.toString() ?: return
        if (pkg != PKG_WECHAT && pkg != PKG_ALIPAY) return
        val stateChange = event.eventType == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED
        val at = SystemClock.elapsedRealtime()
        if (!stateChange) {
            if (event.eventType != AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED || at - lastContentAt < 350L) return
            lastContentAt = at
        }
        val className = event.className?.toString().orEmpty()
        val windowId = event.windowId
        scope.launch {
            if (binding !== token || owner !== token || SystemClock.elapsedRealtime() - at > 2_000L) return@launch
            val now = System.currentTimeMillis()
            if (stateChange) {
                val role = pageRole(pkg, className)
                currentRole = role
                currentPackage = pkg
                lastWindow = windowId
                contentReads = 0
                detailWindow = listOf("bill", "wallet", "receipt", "trade", "orderdetail").any { className.contains(it, ignoreCase = true) }
                lastStateAtMs = now
                retryJob?.cancel()
                queuedShot = null
                queuedDelayMs = 0L
                if (pkg != PKG_WECHAT && sessionActive) endSession("切换支付应用")
                logLine("EVT pkg=$pkg role=$role")
                // 先让已知页面的截屏开始，不用等节点树查询。支付弹窗只检查提示词。
                if (role == PageRole.PAY_DIALOG) {
                    val payDialog = sessionActive || readPage(pkg, windowId).let { text -> PAY_DIALOG_HINTS.any { it in text } }
                    if (payDialog) {
                        seenReceipts.clear()
                        onPageChanged(pkg, role, now)
                    }
                    return@launch
                }
                onPageChanged(pkg, role, now)
                if (role != PageRole.CHAT_PAGE && binding === token) {
                    runNodeExtractors(pkg, readPage(pkg, windowId))
                }
                return@launch
            }

            if (now - lastStateAtMs > PAGE_STALE_MS || currentPackage != pkg || lastWindow != windowId) return@launch
            if (currentRole == PageRole.SEND_TRANSFER || currentRole == PageRole.SEND_RED_PACKET) {
                if (sessionActive && !session.sawPayDialog && !session.isIncome) maybeShoot(pkg, currentRole, now)
            } else if (currentRole == PageRole.RESULT_PAGE || currentRole == PageRole.CANDIDATE ||
                currentRole == PageRole.OTHER && detailWindow) {
                // 付款成功页的店名可能比金额晚渲染。只补读支付页，复用同一笔账。
                if (contentReads++ < 3) runNodeExtractors(pkg, readPage(pkg, windowId), paymentsOnly = true)
            }
        }
    }

    private enum class PageRole {
        SEND_TRANSFER,     // 微信转账金额页（收款页也是这个类名，靠文字区分）
        SEND_RED_PACKET,   // 微信发红包金额页
        RECEIVE_PAGE,      // 拆红包 / 红包详情页（收入）
        PAY_DIALOG,        // 支付密码弹窗
        RESULT_PAGE,       // 支付确认/结果页（常常就是密码页）
        CHAT_PAGE,         // 聊天页/首页
        CANDIDATE,         // 支付宝疑似支付页
        OTHER,
    }

    private enum class MoneyKind { TRANSFER, RED_PACKET, UNKNOWN }

    private class MoneySession {
        var kind: MoneyKind = MoneyKind.UNKNOWN
        var lastTouchAtMs: Long = 0L
        var pendingAmount: Double? = null
        var counterparty: String = ""
        var sawPayDialog = false
        var sawResultPage = false
        var outgoingMarkerSeen = false
        var paidHintSeen = false
        var emitted = false
        var chatShotDone = false
        var resultRetries = 0
        var amountRetries = 0
        // 支付成功页上读到的商家名（小程序 / 商家码付款没有转账对象，只能靠它）
        var merchantHint: String = ""
        var itemHint: String = ""
        // 没有金额页、只见到支付密码弹窗就开出来的会话（小程序 / 商家码 / 付款码付款）
        var startedByDialog = false

        // 收入（收到的转账 / 红包）
        var isIncome = false
        var incomeConfirmed = false
        // 收款流程证据：见过「钱还没到账」的页面（sawUnconfirmedPage），
        // 或者见过密码弹窗/结果页（sawFlowPage）。重新点开旧页面时两样都没有。
        var sawUnconfirmedPage = false
        var sawFlowPage = false
        // 收款页/结果页上读到的金额（可信）
        val incomeAmounts = mutableListOf<Double>()
        // 聊天页上读到的金额（可能是别人的消息，只在没有可信金额时才用）
        val chatAmounts = mutableListOf<Double>()
        var incomeAmbiguousLogged = false
        // 密码弹窗开头的会话里，已经拍过几张「类名不认识的页面」（小程序的结果页认不出来）
        var otherShots = 0
    }

    private fun pageRole(pkg: String, className: String): PageRole {
        val c = className.lowercase(Locale.ROOT)
        if (pkg == PKG_WECHAT) {
            return when {
                c.contains("luckymoney") && c.contains("prepare") -> PageRole.SEND_RED_PACKET
                c.contains("luckymoney") -> PageRole.RECEIVE_PAGE
                c.contains("remittance") -> PageRole.SEND_TRANSFER
                c.contains("dialog") -> PageRole.PAY_DIALOG
                c.contains("uipagefragmentactivity") || c.contains("walletpayuicenter") ||
                    c.contains("walletorderinfo") || c.contains("walletpayresult") -> PageRole.RESULT_PAGE
                c.contains("launcherui") || c.contains("chatting") -> PageRole.CHAT_PAGE
                else -> PageRole.OTHER
            }
        }
        val page = c.substringAfterLast('.')
        if (listOf("pay", "transfer", "redpacket", "hongbao", "wallet", "cashier", "trade")
                .any { page.contains(it) }
        ) {
            return PageRole.CANDIDATE
        }
        return PageRole.OTHER
    }

    // —— 页面切换 → 会话状态机 ——

    private fun onPageChanged(pkg: String, role: PageRole, now: Long) {
        // 支付宝只用通知和支付页面节点，不使用截屏。
        if (pkg != PKG_WECHAT) return
        if (sessionActive && now - session.lastTouchAtMs > SESSION_TTL_MS) endSession("超时")

        when (role) {
            PageRole.SEND_TRANSFER, PageRole.SEND_RED_PACKET -> {
                val kind = if (role == PageRole.SEND_RED_PACKET) MoneyKind.RED_PACKET else MoneyKind.TRANSFER
                if (!sessionActive) {
                    session = MoneySession()
                    session.kind = kind
                    sessionActive = true
                    logLine("  会话开始 kind=$kind")
                } else if (session.kind == MoneyKind.UNKNOWN) {
                    session.kind = kind
                }
                session.lastTouchAtMs = now
                if (!session.emitted) maybeShoot(pkg, role, now, urgent = true)
            }

            PageRole.RECEIVE_PAGE -> {
                // 拆红包 / 红包详情：这是收入，不是支出
                if (sessionActive && !session.isIncome) endSession("进入收款/红包详情页")
                if (!sessionActive) {
                    session = MoneySession()
                    session.kind = MoneyKind.RED_PACKET
                    session.isIncome = true
                    sessionActive = true
                    logLine("  会话开始 收入红包")
                }
                session.lastTouchAtMs = now
                if (!session.emitted) maybeShoot(pkg, role, now, urgent = true)
            }

            PageRole.PAY_DIALOG -> {
                // 微信所有弹窗（相册、转发、朋友圈、菜单、预览图）都用同一批 ui.widget.dialog.xx 类名，
                // 类名认不出哪个是支付密码弹窗。例如：点开一张旧图、点一次转发都会开一个「付款会话」。
                // 已经在一个转账/红包流程里（刚从金额页过来）时，弹窗几乎肯定是密码弹窗，直接认；
                // 没有会话、凭空出现的弹窗，必须读弹窗上的文字确认。
                if (!sessionActive) {
                    // 小程序、商家码、付款码这些付款方式没有「金额页」，App 认不出来；
                    // 但支付密码弹窗是每一种付款都绕不开的。见到它就开一个「未知种类」的会话，
                    // 让后面的结果页被截屏识别，避免漏掉小程序内的支付。
                    // 这样的会话只有「结果页上读到支付成功 + 金额」才会入账，不会凭弹窗本身记一笔。
                    session = MoneySession()
                    session.kind = MoneyKind.UNKNOWN
                    session.startedByDialog = true
                    session.lastTouchAtMs = now
                    sessionActive = true
                    logLine("  没有金额页：见到支付密码弹窗，按未知付款开一个会话")
                }
                if (sessionActive) {
                    session.sawFlowPage = true
                    session.lastTouchAtMs = now
                }
                if (sessionActive && !session.isIncome) {
                    session.sawPayDialog = true
                    logLine("  见到支付密码弹窗")
                }
            }

            PageRole.RESULT_PAGE -> {
                if (!sessionActive) return
                session.lastTouchAtMs = now
                session.sawFlowPage = true
                if (session.isIncome) {
                    if (!session.emitted) maybeShoot(pkg, role, now, urgent = true)
                    return
                }
                session.sawResultPage = true
                logLine("  见到结果页 付款确认=${session.sawPayDialog}")
                if (session.pendingAmount == null) {
                    // 还没有金额才截这一页。这一页常常就是支付密码页，
                    // 已经读到金额就不截，避免把密码页拍下来。
                    maybeShoot(pkg, role, now, urgent = true)
                } else {
                    logLine("  已有金额 ${session.pendingAmount}，跳过这一页截屏")
                }
                tryEmitOutgoing(pkg, session, null)
            }

            PageRole.CHAT_PAGE -> {
                if (!sessionActive) return
                session.lastTouchAtMs = now
                // 还有截图在识别（多半是金额页那张），等它出结果再决定，否则会漏记
                if (shotInFlight) return
                if (session.emitted) {
                    endSession("已入账")
                    return
                }
                // 只有还缺金额时才拍聊天页（聊天页有隐私内容，能不拍就不拍）。
                // 密码弹窗开头的会话（小程序 / 商家码付款）结果不会出现在聊天里，更不拍。
                if (session.pendingAmount == null && !session.chatShotDone && !session.startedByDialog) {
                    session.chatShotDone = true
                    maybeShoot(pkg, role, now, urgent = true)
                    return
                }
                if (session.isIncome) tryEmitIncome(pkg, session) else tryEmitOutgoing(pkg, session, null)
                endSession("回到聊天")
            }

            else -> {
                // 小程序付款的结果页是 App 不认识的类名（例如商家的「交易详情」页），
                // 只认 RESULT_PAGE 的话整笔就漏了。密码弹窗开头的会话里，别的页面也拍一张，
                // 有次数上限：既不漏掉结果页，也不把一整屏聊天记录拍进日志。
                if (sessionActive && session.startedByDialog && session.sawPayDialog &&
                    !session.emitted && session.pendingAmount == null &&
                    session.otherShots < MAX_OTHER_SHOTS
                ) {
                    session.otherShots++
                    session.lastTouchAtMs = now
                    logLine("  密码弹窗开头的会话：这一页类名不认识，拍一张看看是不是结果页（第 " + session.otherShots + " 次）")
                    maybeShoot(pkg, role, now, urgent = true)
                }
            }
        }
    }

    private fun endSession(reason: String) {
        if (!sessionActive) return
        val s = session
        val extra = if (!s.emitted) "（未入账：${diagnose(s)}）" else ""
        logLine("  会话结束：$reason$extra")
        sessionActive = false
        retryJob?.cancel()
        queuedShot = null
        queuedDelayMs = 0L
        session = MoneySession()
        // v1.18：不再产生「待确认」条目。用户明确不要这个功能——
        // 没入账就不记，宁可漏一条，也不要在列表里堆一堆要用户手动处理的垃圾。
        // 卡在哪一步照样写进诊断日志，发日志过来一样查得到。
    }

    private val PAY_DIALOG_HINTS = listOf(
        "支付密码", "请输入支付密码", "确认支付", "立即支付", "指纹支付", "面容支付",
    )

    private fun diagnose(s: MoneySession): String = when {
        s.isIncome && s.incomeConfirmed && !s.sawUnconfirmedPage && !s.sawFlowPage ->
            "没见到收款过程（可能是重新点开旧页面）"
        s.isIncome && !s.incomeConfirmed -> "没读到「已收款/已领取」，可能还没收"
        s.isIncome -> "没读到金额（页面上没有，或识别不出）"
        !s.sawPayDialog -> "没见到支付密码弹窗"
        !s.sawResultPage -> "没见到支付确认页"
        !s.outgoingMarkerSeen && !s.paidHintSeen -> "没读到支出方向标记（可能其实是收款）"
        s.pendingAmount == null -> "没读到金额"
        else -> "未知"
    }

    // —— 截屏 + 离线 OCR ——

    private fun maybeShoot(pkg: String, role: PageRole, now: Long, urgent: Boolean = false) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return
        // 补拍/重拍时页面可能已经切走：拍到别的页面却按原来的角色解析，会把别的金额算进来
        if (!sessionActive || currentPackage != pkg || role != currentRole || binding == null) {
            logLine("  页面已切到 $currentRole，放弃拍 $role")
            return
        }
        // 必须能确认当前前台仍是目标支付应用，避免在切换应用后误拍。
        if (!hasTargetWindow(pkg)) return
        // urgent = 页面切换：必须拍。间隔限制只用来压制输入金额时的连续触发。
        if (shotInFlight || (!urgent && now - lastShotAtMs < SHOT_INTERVAL_MS)) {
            queuedShot = Triple(pkg, role, urgent)
            return
        }
        queuedShot = null
        lastShotAtMs = now
        shotInFlight = true

        val captured = session
        val token = binding
        fun finish(result: ScreenshotOcr.PageText?) {
            scope.launch {
                if (binding !== token) return@launch
                try {
                    if (session === captured && currentPackage == pkg && result != null) {
                        handleOcr(pkg, role, result, System.currentTimeMillis())
                    }
                } finally {
                    shotInFlight = false
                    if (queuedShot != null) {
                        drainQueuedShot()
                    } else if (sessionActive && session === captured && currentRole == PageRole.CHAT_PAGE && role != currentRole) {
                        onPageChanged(pkg, currentRole, System.currentTimeMillis())
                    }
                }
            }
        }

        runCatching {
            takeScreenshot(
                Display.DEFAULT_DISPLAY,
                shotExecutor,
                object : AccessibilityService.TakeScreenshotCallback {
                    override fun onSuccess(screenshot: AccessibilityService.ScreenshotResult) {
                        var bitmap: Bitmap? = null
                        var result: ScreenshotOcr.PageText? = null
                        try {
                            bitmap = toSoftwareBitmap(screenshot) ?: return
                            if (binding !== token || !hasTargetWindow(pkg)) return
                            if (!ScreenshotOcr.ensureInit(applicationContext)) {
                                logLine("  OCR 初始化失败")
                                return
                            }
                            result = ScreenshotOcr.recognizePage(bitmap, withInvert = role == PageRole.RECEIVE_PAGE)
                        } catch (t: Throwable) {
                            logLine("  OCR 处理异常 " + t.javaClass.simpleName)
                        } finally {
                            bitmap?.recycle()
                            finish(result)
                        }
                    }

                    override fun onFailure(errorCode: Int) {
                        logLine("  截图失败 errorCode=$errorCode")
                        finish(null)
                    }
                },
            )
        }.onFailure {
            logLine("  截图异常 " + it.javaClass.simpleName)
            shotInFlight = false
        }
    }

    private fun drainQueuedShot() {
        val next = queuedShot ?: return
        val wait = queuedDelayMs
        val captured = session
        queuedShot = null
        queuedDelayMs = 0L
        retryJob?.cancel()
        retryJob = scope.launch {
            delay(wait)
            if (session === captured && sessionActive && !captured.emitted) {
                maybeShoot(next.first, next.second, System.currentTimeMillis(), next.third)
            }
        }
    }

    private fun toSoftwareBitmap(screenshot: AccessibilityService.ScreenshotResult): Bitmap? {
        val buffer = screenshot.hardwareBuffer
        return try {
            val hardware = Bitmap.wrapHardwareBuffer(buffer, screenshot.colorSpace)
            hardware?.copy(Bitmap.Config.ARGB_8888, false)
        } finally {
            buffer.close()
        }
    }

    // 截图识别流程（整页缩小 + 上半页放大）放在 ScreenshotOcr 里，抓账和「OCR 自检」共用同一份。

    private fun handleOcr(pkg: String, role: PageRole, result: ScreenshotOcr.PageText, now: Long) {
        // 截图是在页面切换之前拍下的，返回时页面可能已经切走：那张图是「上一页 + 下一页」叠在一起的残影。
        // 模拟器实测：金额页切到密码弹窗的瞬间被拍到，300.00 被读成 4300.00，还覆盖了已经读对的那一遍。
        // 页面已经不是原来那一页，整张作废——宁可这一笔变成「金额待确认」，也不能记错。
        if (role != currentRole) {
            logLine("  OCR[$role] 返回时页面已切到 $currentRole，整张作废")
            return
        }
        // 取金额用和以前一样的文本：整页那一遍已经读到金额就只用它，否则把上半页那一遍拼进来。
        // 日志里两遍都写，外加「金额候选」和「用的是哪一遍」，方便定位「金额读错」。
        // 文字判断（已收款 / 待你收款 / 转账金额这些词）用和以前一样的文本；
        // 整页和上半页都空白时，退而用缩小那一遍或反色那一遍读到的字。
        val useFull = OcrTextParser.extractAmounts(result.full, allowBare = true).isNotEmpty()
        val text = when {
            useFull -> result.full
            result.merged.isNotBlank() -> result.merged
            result.small.isNotBlank() -> result.small
            result.inverted.isNotBlank() -> result.inverted
            else -> ""
        }
        val logText = buildString {
            append(result.merged)
            if (result.small.isNotBlank()) append("\n[缩小600] ").append(result.small)
            if (result.inverted.isNotBlank()) append("\n[反色] ").append(result.inverted)
        }
        // 金额只从「整页 → 整页缩小 600 → 反色」里取，绝不从放大那一遍取：
        // 实测放大只会把大号数字认错（红包 8.88 被读成 58.85），宁可漏记也不能记错。
        val useSmall = !useFull && result.small.isNotBlank() &&
            OcrTextParser.extractAmounts(result.small, allowBare = true).isNotEmpty()
        val useInverted = !useFull && !useSmall && result.inverted.isNotBlank() &&
            OcrTextParser.extractAmounts(result.inverted, allowBare = true).isNotEmpty()
        val amountText = when {
            useFull -> result.full
            useSmall -> result.small
            useInverted -> result.inverted
            else -> text
        }
        val sourceLabel = when {
            useFull -> "整页"
            useSmall -> "缩小600"
            useInverted -> "反色"
            else -> "整页+上半页"
        }
        // 截到的是本应用自己的界面（用户切回来看账单时会发生）：整张作废，不碰会话状态
        if (OcrTextParser.looksLikeOwnApp(logText)) {
            logLine("  OCR[$role] 截到的是本应用自己的界面，整张作废")
            return
        }
        // 用户自己设的「这类不记」
        if (IgnoreRules.shouldIgnore(applicationContext, logText)) {
            logLine("  OCR[$role] 命中用户忽略规则，丢弃")
            if (sessionActive) endSession("命中忽略规则")
            return
        }
        if (text.isBlank()) {
            logLine("  OCR[$role] 没识别出文字")
            maybeRetryAmountPage(pkg, role)
            maybeRetryResultPage(pkg, role)
            return
        }

        // 支付密码页：页面上只有数字键盘和「请输入支付密码」，OCR 会把键盘上的 1 和 0
        // 拼成「1.0」当成金额，造成一条虚假的转账。
        // 之前只是把这页的原文在日志里打码，金额照样取——这一页的金额一律不能用。
        // 宁可漏记也不能记错：金额以微信/支付宝的支付通知为准。
        if (OcrTextParser.hasPasswordHint(text) || OcrTextParser.hasPasswordHint(logText)) {
            logLine("  OCR[$role] 是支付密码页，金额不可信，本次不取金额")
            return
        }

        if (role != PageRole.CHAT_PAGE && ReceiptPage.isDetail(text)) {
            // 有交易时间的历史凭证只能补充已入账交易。
            ReceiptPage.parse(pkg, text)?.let { receipt ->
                scope.launch(Dispatchers.IO) { repository.supplementReceipts(listOf(receipt)) }
            }
            return
        }
        if (pkg != PKG_WECHAT) return
        if (!sessionActive || now - session.lastTouchAtMs > SESSION_TTL_MS) return
        val s = session
        val isChat = role == PageRole.CHAT_PAGE

        // —— 旧账单防护（v1.18）——
        // 用户点开一笔早就完成的转账/红包详情页时，页面序列和新交易一模一样，金额也读得到。
        // 详情页上写着交易时间：最新那个时间早于现在好几分钟，就说明这是旧账单，不是刚刚发生的交易。
        if (!isChat) {
            if (OcrTextParser.looksLikeExpired(text)) {
                logLine("  OCR[$role] 页面写着已过期/已退还，整段作废")
                endSession("点开的是已过期的旧账单")
                return
            }
            val newest = OcrTextParser.extractTxTimes(text).maxOrNull()
            if (newest != null && now - newest > STALE_TX_MS) {
                logLine("  OCR[$role] 页面上的交易时间早于现在 ${(now - newest) / 60_000L} 分钟，是旧账单，整段作废")
                endSession("点开的是旧账单")
                return
            }
        }
        val amounts = OcrTextParser.extractAmounts(amountText, allowBare = true)
        val amount = amounts.firstOrNull()
        logLine("  OCR[$role] 金额=$amount 候选=$amounts 来源=$sourceLabel 命中词=" +
            OcrTextParser.matchedHints(logText))

        // 收款流程证据：这一页上钱还没到账（没有「已收款/已领取」），说明这是一次正在进行的收款。
        // 重新点开一个已经「已收款」的旧页面时不会有这种页面，就不该再记一笔。
        if (!isChat && !OcrTextParser.hasIncomeConfirm(text)) {
            s.sawUnconfirmedPage = true
        }

        if (SkipRules.shouldSkip(text)) {
            endSession("命中不计收支规则")
            return
        }

        // —— 收款（收入）分支 ——
        // 聊天页里的历史消息可能有「已收款」，不能当证据，所以只看非聊天页。
        val incomingSignal = !isChat && OcrTextParser.hasIncomingHint(text) && !s.outgoingMarkerSeen
        if (s.isIncome || incomingSignal) {
            if (!s.isIncome) {
                s.isIncome = true
                logLine("  判定为收款流程")
            }
            if (OcrTextParser.hasIncomeConfirm(text)) s.incomeConfirmed = true
            if (amount != null) {
                if (isChat) s.chatAmounts.addAll(amounts) else s.incomeAmounts.addAll(amounts)
                if (!isChat) s.pendingAmount = amount
            }
            tryEmitIncome(pkg, s)
            if (isChat) endSession("收款流程结束") else if (amount == null) maybeRetryAmountPage(pkg, role)
            return
        }

        // —— 支出分支 ——
        // 没有金额页的流程（小程序 / 商家码付款）：金额只认「同一页上有支付成功」的那种。
        // 密码页、指纹页上的数字键盘会被读成 1.0 之类的金额，不能用。
        // 小程序付款的结果页类名认不出来（role 是 OTHER），但只要这一页写着「支付成功」，
        // 它就是结果页：按结果页处理，读不到金额也能记「金额待确认」。
        if (s.startedByDialog && OcrTextParser.hasPaidHint(text) && !s.sawResultPage) {
            s.sawResultPage = true
            logLine("  这一页有「支付成功」，按结果页处理（类名未知）")
        }
        val trusted = if (s.startedByDialog && !OcrTextParser.hasPaidHint(text)) null else amount
        if (s.startedByDialog && amount != null && trusted == null) {
            logLine("  没有金额页的流程：这一页没有「支付成功」，金额 $amount 不可信，不取")
        }
        if (!isChat && trusted != null && trusted > 0) {
            if (s.pendingAmount != null && s.pendingAmount != trusted) {
                logLine("  金额页读数变化 ${s.pendingAmount} → $trusted")
            }
            s.pendingAmount = trusted
            val cp = if (s.kind == MoneyKind.TRANSFER) OcrTextParser.extractCounterparty(text) else ""
            if (cp.isNotEmpty()) s.counterparty = cp
        }
        // 小程序 / 商家码付款没有「转账给谁」，商家名只能从支付成功页上找，
        // 找到之后自动分类才有依据（用户要求：读到商家名称就帮我分类）。
        if (!isChat && s.kind == MoneyKind.UNKNOWN) {
            val m = OcrTextParser.extractMerchant(result.merged).ifBlank { OcrTextParser.extractMerchant(text) }
            if (m.isNotEmpty()) s.merchantHint = m
            val product = PurchaseNote.product(result.merged, m).ifBlank { PurchaseNote.product(text, m) }
            if (product.isNotEmpty()) s.itemHint = product
        }
        if (!isChat) {
            if (OcrTextParser.hasOutgoingMarker(text)) s.outgoingMarkerSeen = true
            if (OcrTextParser.hasPaidHint(text)) s.paidHintSeen = true
        }

        if (isChat) {
            tryEmitOutgoing(pkg, s, null)
            endSession("转账流程结束")
            return
        }

        if (amount == null) maybeRetryAmountPage(pkg, role)
        if (!tryEmitOutgoing(pkg, s, trusted)) maybeRetryResultPage(pkg, role)
    }

    // 金额页刚切过来时页面可能还没画完（例如：文字都读到了，唯独大号金额没有），
    // 没读到金额就隔一会儿补拍一张，每个会话最多补一次。
    private fun maybeRetryAmountPage(pkg: String, role: PageRole) {
        if (role != PageRole.SEND_TRANSFER && role != PageRole.SEND_RED_PACKET && role != PageRole.RECEIVE_PAGE) return
        val s = session
        if (!sessionActive || s.emitted || s.pendingAmount != null || s.incomeAmounts.isNotEmpty()) return
        if (s.amountRetries >= MAX_AMOUNT_RETRIES) return
        s.amountRetries++
        queuedShot = Triple(pkg, role, true)
        queuedDelayMs = RETRY_DELAY_MS
        logLine("  金额页没读到金额，${RETRY_DELAY_MS}ms 后补拍（第 ${s.amountRetries} 次）")
    }

    // 结果页只出现一瞬间，动画中途截到的图常常认不出字，隔一会儿重拍。
    private fun maybeRetryResultPage(pkg: String, role: PageRole) {
        if (role != PageRole.RESULT_PAGE) return
        val s = session
        if (!sessionActive || s.emitted || s.pendingAmount != null) return
        if (s.resultRetries >= MAX_RESULT_RETRIES) return
        s.resultRetries++
        queuedShot = Triple(pkg, role, true)
        queuedDelayMs = RETRY_DELAY_MS
        logLine("  结果页没读到金额，${RETRY_DELAY_MS}ms 后重拍（第 ${s.resultRetries} 次）")
    }

    // 支出入账。返回 true 表示这一笔已经处理完（入账或判定为重复）。
    private fun tryEmitOutgoing(pkg: String, s: MoneySession, pageAmount: Double?): Boolean {
        if (s.emitted) return false
        if (!s.sawPayDialog || !s.sawResultPage) return false
        // 页面序列像付款还不够：微信收款流程也会走同样的页面。
        // 必须另外读到「转账金额/塞钱进红包」这类支出方向标记，或「支付成功」字样。
        if (!s.outgoingMarkerSeen && !s.paidHintSeen) return false
        val amount = pageAmount?.takeIf { it > 0 } ?: s.pendingAmount
        if (amount == null || amount <= 0) return false

        val tx = buildTx(pkg, s, amount)
        if (!shouldEmit(tx)) {
            logLine("  支出命中但指纹重复，跳过")
            return false
        }
        s.emitted = true
        logLine("  OCR MATCH 支出 kind=${s.kind} amount=${tx.amountCents} 有商家=${tx.merchant.isNotBlank()} " +
            "依据：方向标记=${s.outgoingMarkerSeen} 付款字样=${s.paidHintSeen}")
        persist(tx)
        return true
    }

    // 收入入账。必须先读到「已收款/已领取」这类到账字样，且金额唯一。
    private fun tryEmitIncome(pkg: String, s: MoneySession): Boolean {
        if (s.emitted || !s.isIncome || !s.incomeConfirmed) return false
        // 只看到「已收款」页面、没见到收款过程 → 多半是重新点开旧页面，不能再记一笔
        if (!s.sawUnconfirmedPage && !s.sawFlowPage) {
            logLine("  只看到「已收款」页面、没见到收款过程（多半是重新点开旧页面），不入账")
            return false
        }
        // 优先用收款页上的金额；聊天页上的数字可能来自别人的消息，只做兜底
        val trusted = (s.incomeAmounts + listOfNotNull(s.pendingAmount)).filter { it > 0 }.distinct()
        val candidates = if (trusted.isNotEmpty()) trusted else s.chatAmounts.filter { it > 0 }.distinct()
        if (candidates.isEmpty()) return false
        if (candidates.size > 1) {
            if (!s.incomeAmbiguousLogged) {
                s.incomeAmbiguousLogged = true
                logLine("  已确认收款，但读到多个金额 $candidates，无法确定是哪一笔，本次不入账")
            }
            return false
        }
        val tx = buildIncomeTx(pkg, s, candidates[0])
        if (!shouldEmit(tx)) {
            logLine("  收入命中但指纹重复，跳过")
            return false
        }
        s.emitted = true
        logLine("  OCR MATCH 收入 kind=${s.kind} amount=${tx.amountCents}")
        persist(tx)
        return true
    }

    private fun buildTx(pkg: String, s: MoneySession, amount: Double): TransactionEntity {
        val source = if (pkg == PKG_ALIPAY) TransactionSource.ALIPAY else TransactionSource.WECHAT
        val note = when (s.kind) {
            MoneyKind.RED_PACKET -> "[OCR] 发出红包"
            MoneyKind.TRANSFER -> "[OCR] 转账支出"
            MoneyKind.UNKNOWN -> PurchaseNote.fromProduct(s.merchantHint, s.itemHint, "[OCR] ")
        }
        val category = if (s.kind == MoneyKind.UNKNOWN) {
            CategoryClassifier.classify(s.counterparty.ifBlank { s.merchantHint }, s.itemHint)
        } else {
            TransactionCategory.TRANSFER
        }
        return TransactionEntity(
            amountCents = (amount * 100).roundToLong(),
            type = TransactionType.EXPENSE.name,
            category = category.name,
            merchant = s.counterparty.ifBlank { s.merchantHint },
            note = note,
            source = source.name,
            account = if (pkg == PKG_ALIPAY) "支付宝" else "微信",
            timestamp = System.currentTimeMillis(),
        )
    }

    private fun buildIncomeTx(pkg: String, s: MoneySession, amount: Double): TransactionEntity {
        val source = if (pkg == PKG_ALIPAY) TransactionSource.ALIPAY else TransactionSource.WECHAT
        val note = if (s.kind == MoneyKind.RED_PACKET) "[OCR] 收到红包" else "[OCR] 收到转账"
        return TransactionEntity(
            amountCents = (amount * 100).roundToLong(),
            type = TransactionType.INCOME.name,
            category = TransactionCategory.TRANSFER.name,
            merchant = s.counterparty,
            note = note,
            source = source.name,
            account = if (pkg == PKG_ALIPAY) "支付宝" else "微信",
            timestamp = System.currentTimeMillis(),
        )
    }

    // —— 节点提取（只在节点确实属于目标 App 时才跑） ——

    private fun runNodeExtractors(pkg: String, text: String, paymentsOnly: Boolean = false) {
        if (text.isBlank() || binding == null || OcrTextParser.hasPasswordHint(text) || "验证码" in text ||
            OcrTextParser.looksLikeExpired(text) || SkipRules.shouldSkip(text) ||
            IgnoreRules.shouldIgnore(applicationContext, text)) return
        if (ReceiptPage.isDetail(text)) {
            detailWindow = true
            val receipt = ReceiptPage.parse(pkg, text) ?: return
            scope.launch(Dispatchers.IO) { repository.supplementReceipts(listOf(receipt)) }
            return
        }
        val latest = OcrTextParser.extractTxTimes(text).maxOrNull()
        if (latest != null && System.currentTimeMillis() - latest > STALE_TX_MS) return
        val list = extractors[pkg] ?: return
        val payment = NotificationParser.withoutPromotion(text)
        for (ext in if (paymentsOnly) list.take(1) else list) {
            val tx = ext.extract(payment) ?: continue
            val time = SystemClock.elapsedRealtime()
            val pageKey = 31 * pkg.hashCode() + text.hashCode()
            val seen = seenReceipts[lastWindow]
            if (lastWindow >= 0 && seen != null && seen.first == pageKey && time - seen.second < STALE_TX_MS) {
                logLine("  同一窗口重复显示付款结果，跳过")
                return
            }
            if (shouldEmit(tx)) {
                if (lastWindow >= 0) {
                    if (seenReceipts.size >= 12) seenReceipts.remove(seenReceipts.keys.first())
                    seenReceipts[lastWindow] = pageKey to time
                }
                logLine("  MATCH " + ext.javaClass.simpleName + " 有商家=" + tx.merchant.isNotBlank())
                persist(tx)
            }
            break
        }
    }

    private fun hasTargetWindow(pkg: String): Boolean = runCatching {
        val active = rootInActiveWindow
        if (active != null) active.packageName?.toString() == pkg
        else windows.any { it.isActive && it.root?.packageName?.toString() == pkg }
    }.getOrDefault(false)

    private fun readPage(pkg: String, windowId: Int): String = try {
        val active = rootInActiveWindow
        val root = if (active?.windowId == windowId && active.packageName?.toString() == pkg) active
            else windows.firstOrNull { it.id == windowId && it.isActive }?.root
        if (root?.packageName?.toString() == pkg) root.paymentText(pkg) else ""
    } catch (e: Exception) {
        logLine("SERVICE 读取节点异常 " + e.javaClass.simpleName)
        ""
    }

    private fun logLine(msg: String) {
        DiagnosticLog.append(applicationContext, msg)
    }

    // 指纹带上「种类」，否则先转 1 元、再发 1 元红包会被当成同一笔。
    private fun shouldEmit(tx: TransactionEntity): Boolean {
        val kind = when {
            tx.note.contains("红包") -> "RP"
            tx.note.contains("转账") -> "TR"
            else -> "OT"
        }
        val fp = "${tx.source}|${tx.amountCents}|${tx.type}|$kind|${tx.merchant}|${PurchaseNote.item(tx)}"
        val now = System.currentTimeMillis()
        if (fp == lastFingerprint && now - lastEmitAtMs < FINGERPRINT_TTL_MS) return false
        lastFingerprint = fp
        lastEmitAtMs = now
        return true
    }

    private fun persist(tx: TransactionEntity) {
        scope.launch(Dispatchers.IO) {
            // NonCancellable：服务被系统回收时这一条也要写完，不能半路丢
            val result = withContext(NonCancellable) { repository.submitAuto(tx) }
            when (result) {
                TransactionRepository.AutoSubmitResult.INSERTED ->
                    logLine("  已入账 amount=" + tx.amountCents)
                TransactionRepository.AutoSubmitResult.DUPLICATE ->
                    logLine("  入库跳过：窗口内已有同金额记录")
                TransactionRepository.AutoSubmitResult.PENDING ->
                    logLine("  挂起：银行通知等 8 秒再确认")
            }
        }
    }

    override fun onInterrupt() {
        // 系统要求覆盖。我们没有要中断的工作。
    }

    private fun disconnect() {
        synchronized(connection) {
            val token = binding ?: return
            binding = null
            if (owner === token) {
                owner = null
                connection.value = 0L
            }
        }
        val app = applicationContext
        shotExecutor.execute { DiagnosticLog.append(app, "SERVICE DISCONNECTED 无障碍服务已断开") }
    }

    override fun onUnbind(intent: Intent?): Boolean {
        disconnect()
        return super.onUnbind(intent)
    }

    override fun onDestroy() {
        disconnect()
        scope.cancel()
        worker.close()
        super.onDestroy()
    }

    companion object {
        private const val TAG = "BkAccessibility"
        @Volatile private var owner: Any? = null
        private val connection = MutableStateFlow(0L)
        val connectedSince = connection.asStateFlow()
        val connectedAtMs: Long get() = connection.value
        private const val FINGERPRINT_TTL_MS = 30_000L

        private const val SESSION_TTL_MS = 90_000L
        private const val PAGE_STALE_MS = 8_000L
        private const val SHOT_INTERVAL_MS = 900L
        private const val RETRY_DELAY_MS = 700L
        private const val MAX_RESULT_RETRIES = 2
        // 密码弹窗开头的会话里，最多拍几张「类名不认识的页面」
        private const val MAX_OTHER_SHOTS = 3
        private const val MAX_AMOUNT_RETRIES = 1
        // 详情页上的交易时间比现在早这么多，就认定是用户点开的旧账单，不记
        private const val STALE_TX_MS = 5 * 60_000L

        const val PKG_ALIPAY = "com.eg.android.AlipayGphone"
        const val PKG_WECHAT = "com.tencent.mm"

        fun isEnabled(context: Context): Boolean {
            if (connectedAtMs != 0L) return true
            val expected = ComponentName(context, AccessibilityCaptureService::class.java)
            val configured = runCatching {
                Settings.Secure.getString(context.contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES)
                    .orEmpty().split(':').any { ComponentName.unflattenFromString(it) == expected }
            }.getOrDefault(false)
            if (configured) return true
            return runCatching {
                context.getSystemService(AccessibilityManager::class.java)
                    ?.getEnabledAccessibilityServiceList(AccessibilityServiceInfo.FEEDBACK_ALL_MASK)
                    ?.any { ComponentName.unflattenFromString(it.id) == expected } == true
            }.getOrDefault(false)
        }
    }
}

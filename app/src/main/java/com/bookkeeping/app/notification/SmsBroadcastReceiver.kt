package com.bookkeeping.app.notification

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.provider.Telephony
import android.util.Log
import com.bookkeeping.app.BuildConfig
import com.bookkeeping.app.data.repository.TransactionRepository
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import javax.inject.Inject

// 接收 SMS_RECEIVED 广播，解析银行短信入库。
// Hilt 直接支持 BroadcastReceiver：@AndroidEntryPoint 就能 @Inject。
//
// 嵌入式类比：注册"短信到达"中断的 ISR。
@AndroidEntryPoint
class SmsBroadcastReceiver : BroadcastReceiver() {

    @Inject lateinit var repository: TransactionRepository

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Telephony.Sms.Intents.SMS_RECEIVED_ACTION) return

        // 一条短信可能因长度被拆成多条 PDU，Telephony 帮我们合并
        val messages = Telephony.Sms.Intents.getMessagesFromIntent(intent) ?: return
        if (messages.isEmpty()) return

        // 拼接同一条短信的所有 part
        val sender = messages.first().originatingAddress
        val fullBody = messages.joinToString(separator = "") { it.messageBody ?: "" }
        val timestamp = messages.first().timestampMillis

        // 不把短信原文、号码或账户信息写入诊断日志。
        val parsed = SmsParser.parse(sender, fullBody, timestamp, context.applicationContext) ?: return
        DiagnosticLog.append(context.applicationContext, "SMS 已解析 type=" + parsed.type)

        // submitAuto（v8）：银行短信先挂起几秒，确认没有同金额同方向的微信/支付宝记录才入账
        scope.launch {
            val appCtx = context.applicationContext
            // NonCancellable：进程被回收时这一条也要写完
            val result = try {
                withContext(NonCancellable) { repository.submitAuto(parsed) }
            } catch (e: Exception) {
                DiagnosticLog.append(appCtx, "短信入账异常 " + e.javaClass.simpleName)
                return@launch
            }
            when (result) {
                TransactionRepository.AutoSubmitResult.INSERTED -> {
                    if (BuildConfig.DEBUG) {
                        Log.i(TAG, "Auto-captured bank SMS: amount=" + parsed.amountCents)
                    } else {
                        Log.i(TAG, "Auto-captured bank SMS")
                    }
                    DiagnosticLog.append(appCtx, "  SMS 已入账")
                }
                TransactionRepository.AutoSubmitResult.DUPLICATE ->
                    DiagnosticLog.append(appCtx, "  SMS 丢弃：已有同金额记录（同一笔的另一个视角）")
                TransactionRepository.AutoSubmitResult.PENDING -> {
                    DiagnosticLog.append(appCtx, "  SMS 挂起：银行通知等 8 秒再确认")
                    scheduleFlush()
                }
            }
        }
    }

    // 挂起时间到了自己回来处理一次，不用等用户打开 App
    private fun scheduleFlush() {
        scope.launch {
            delay(PendingBankRecords.DELAY_MS + 500L)
            runCatching { repository.flushDuePending() }
        }
    }

    companion object {
        private const val TAG = "BkSmsReceiver"
    }
}

package com.bookkeeping.app

import android.app.Application
import android.os.PowerManager
import com.bookkeeping.app.data.settings.SettingsPreferences
import com.bookkeeping.app.notification.DiagnosticLog
import com.bookkeeping.app.notification.KeepAliveService
import com.bookkeeping.app.notification.MerchantRules
import com.bookkeeping.app.notification.NotificationListenerHelper
import com.bookkeeping.app.notification.PaymentNotificationListenerService
import com.bookkeeping.app.notification.ServiceWatchdog
import dagger.hilt.android.HiltAndroidApp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

@HiltAndroidApp
class BookkeepingApplication : Application() {
    override fun onCreate() {
        super.onCreate()
        MerchantRules.init(this)
        ServiceWatchdog.start(this)
        // 无障碍冷启动也会走这里。偏好读取、历史日志迁移等磁盘操作不能阻塞系统绑定。
        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            try {
                restoreCapture()
            } catch (e: Exception) {
                DiagnosticLog.append(applicationContext, "恢复后台服务失败 " + e.javaClass.simpleName)
            }
        }
    }

    private fun restoreCapture() {
        val keepAliveWanted = runCatching {
            SettingsPreferences(this).keepAliveEnabledBlocking()
        }.getOrDefault(false)
        val batteryExempt = runCatching {
            getSystemService(PowerManager::class.java)?.isIgnoringBatteryOptimizations(packageName) == true
        }.getOrDefault(false)
        // 进程启动记一笔：系统把 App 杀掉又拉起时，日志里能看出是什么时候断的、断了多久
        DiagnosticLog.append(
            this,
            "PROCESS START 进程启动 保活开关=" + keepAliveWanted + " 省电豁免=" + batteryExempt,
        )
        // 进程被杀后系统不一定会重新绑定通知监听（国产 ROM 很常见）：权限还开着，服务却没连上，
        // 支付通知和银行 App 通知就全漏了。这里主动请求系统重新绑定一次。
        if (NotificationListenerHelper.isEnabled(this)) {
            PaymentNotificationListenerService.requestRebind(this)
            DiagnosticLog.append(this, "NOTIF LISTENER 已请求系统重新绑定")
        }
        // 用户开过保活就立刻把前台服务挂上：进程刚被系统拉起来时优先级最低，
        // 不马上提上去的话几秒内又会被杀，通知监听永远绑不上。
        if (keepAliveWanted) {
            runCatching { KeepAliveService.start(this) }
                .onFailure {
                    DiagnosticLog.append(this, "KEEP ALIVE 进程启动时拉起失败：" + it.javaClass.simpleName)
                }
        }
    }
}

package com.bookkeeping.app.notification

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.bookkeeping.app.data.settings.SettingsPreferences
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/**
 * 提醒通知上的「开启后台保活」按钮。
 * 用户点一下就把保活开关写进设置并立刻启动前台服务，不用再翻到设置页。
 */
class KeepAliveActionReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent?) {
        val app = context.applicationContext
        val pending = goAsync()
        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            try {
                SettingsPreferences(app).setKeepAliveEnabled(true)
                KeepAliveService.start(app)
                DiagnosticLog.append(app, "KEEP ALIVE 用户从提醒通知开启了保活")
            } catch (t: Throwable) {
                DiagnosticLog.append(app, "KEEP ALIVE 从提醒通知开启失败：" + t.javaClass.simpleName)
            } finally {
                pending.finish()
            }
        }
    }
}

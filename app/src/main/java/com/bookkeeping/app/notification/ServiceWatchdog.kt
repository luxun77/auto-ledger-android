package com.bookkeeping.app.notification

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.bookkeeping.app.R
import com.bookkeeping.app.data.settings.SettingsPreferences
import com.bookkeeping.app.notification.accessibility.AccessibilityCaptureService
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * 抓账服务自检：每隔一会儿看看两个服务是不是真的连上了。
 *
 * 「权限开着」和「服务连上」是两回事：进程被系统杀掉之后，国产 ROM 常常不重新绑定服务，
 * 用户看到的还是「已开启」，但一条通知、一个页面事件都收不到。
 *
 * 能自己做的：通知监听可以调 requestRebind() 请系统重新绑一次；保活服务开了的话顺手再拉起来，
 * 进程优先级上去之后系统才肯重新绑定监听。
 * 做不到的：无障碍服务没有「请求重新绑定」的 API，App 也不能替用户去拨系统开关
 * （那需要 WRITE_SECURE_SETTINGS，只有 adb / 系统应用能拿）。
 * 所以无障碍这边只能发一条通知把用户请到系统设置页，由用户自己关掉再打开。
 */
object ServiceWatchdog {

    private const val CHECK_INTERVAL_MS = 30_000L
    private const val REBIND_COOLDOWN_MS = 120_000L
    private const val REMIND_COOLDOWN_MS = 900_000L
    private const val SNAPSHOT_COOLDOWN_MS = 600_000L
    private const val CHANNEL_ID = "capture_health"
    private const val NOTIF_ID_ACCESSIBILITY = 2001
    private const val NOTIF_ID_NOTIF_LISTENER = 2002
    private const val REQ_KEEP_ALIVE_ACTION = 3001

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var started = false
    private var lastRebindAtMs = 0L
    private var lastKeepAliveTryAtMs = 0L
    private var lastRemindAtMs = 0L
    private var lastSnapshotAtMs = 0L
    private var lastBrokenSignature = ""

    @Synchronized
    fun start(context: Context) {
        if (started) return
        started = true
        val app = context.applicationContext
        scope.launch {
            // 进程刚起来时系统绑定服务要几秒，先等一轮再查，免得刚启动就误报
            delay(CHECK_INTERVAL_MS)
            while (true) {
                runCatching { checkOnce(app) }
                delay(CHECK_INTERVAL_MS)
            }
        }
    }

    private fun checkOnce(context: Context) {
        val now = System.currentTimeMillis()
        val notifEnabled = NotificationListenerHelper.isEnabled(context)
        val notifConnected = PaymentNotificationListenerService.connectedAtMs != 0L
        val accEnabled = AccessibilityCaptureService.isEnabled(context)
        val accConnected = AccessibilityCaptureService.connectedAtMs != 0L
        val keepAliveWanted = runCatching {
            SettingsPreferences(context).keepAliveEnabledBlocking()
        }.getOrDefault(false)
        val keepAliveRunning = KeepAliveService.running

        val notifBroken = notifEnabled && !notifConnected
        val accBroken = accEnabled && !accConnected
        val broken = notifBroken || accBroken

        if (notifBroken && now - lastRebindAtMs >= REBIND_COOLDOWN_MS) {
            lastRebindAtMs = now
            DiagnosticLog.append(context, "WATCHDOG 通知监听开着但没连上，自动请求重新绑定")
            PaymentNotificationListenerService.requestRebind(context)
        }

        // 监听断了的时候顺手把保活服务拉起来：只请求重绑没用，系统对低优先级进程不给绑。
        if (broken && keepAliveWanted && !keepAliveRunning && now - lastKeepAliveTryAtMs >= REBIND_COOLDOWN_MS) {
            lastKeepAliveTryAtMs = now
            runCatching { KeepAliveService.start(context) }
                .onFailure {
                    DiagnosticLog.append(context, "WATCHDOG 拉起保活失败：" + it.javaClass.simpleName)
                }
        }

        if (broken) {
            val signature = "监听=" + stateText(notifEnabled, notifConnected) +
                " 无障碍=" + stateText(accEnabled, accConnected) +
                " 保活=" + keepAliveText(keepAliveWanted, keepAliveRunning) +
                " 省电豁免=" + (if (isBatteryExempt(context)) "是" else "否")
            // 状态变了就记一条；没变每 10 分钟记一条，免得刷屏
            if (signature != lastBrokenSignature || now - lastSnapshotAtMs >= SNAPSHOT_COOLDOWN_MS) {
                lastBrokenSignature = signature
                lastSnapshotAtMs = now
                DiagnosticLog.append(context, "WATCHDOG 状态快照 " + signature)
            }
        } else {
            lastBrokenSignature = ""
        }

        if (broken && now - lastRemindAtMs >= REMIND_COOLDOWN_MS) {
            lastRemindAtMs = now
            DiagnosticLog.append(context, "WATCHDOG 抓账服务没连上，已发提醒通知")
            remind(context, notifBroken, accBroken, keepAliveWanted)
        }
    }

    private fun stateText(enabled: Boolean, connected: Boolean): String = when {
        !enabled -> "未开"
        connected -> "已连"
        else -> "未连"
    }

    private fun keepAliveText(wanted: Boolean, running: Boolean): String = when {
        running -> "运行中"
        wanted -> "已开未运行"
        else -> "未开"
    }

    private fun isBatteryExempt(context: Context): Boolean {
        val pm = context.getSystemService(PowerManager::class.java) ?: return false
        return runCatching { pm.isIgnoringBatteryOptimizations(context.packageName) }.getOrDefault(false)
    }

    /** 发一条通知把用户请到系统设置页。通知权限没给就安静跳过（首页横幅照样会显示）。 */
    private fun remind(context: Context, notifBroken: Boolean, accBroken: Boolean, keepAliveWanted: Boolean) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) !=
                PackageManager.PERMISSION_GRANTED
        ) return
        if (!accBroken && !notifBroken) return
        ensureChannel(context)

        val settingsAction = if (accBroken) {
            Settings.ACTION_ACCESSIBILITY_SETTINGS
        } else {
            "android.settings.ACTION_NOTIFICATION_LISTENER_SETTINGS"
        }
        val intent = Intent(settingsAction).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        val pending = PendingIntent.getActivity(
            context,
            if (accBroken) NOTIF_ID_ACCESSIBILITY else NOTIF_ID_NOTIF_LISTENER,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        var body = if (accBroken && notifBroken) {
            "微信转账/红包和支付通知都收不到。点开把两个开关各关一次再打开"
        } else if (accBroken) {
            "微信转账、红包收不到。点开把开关关掉再打开"
        } else {
            "支付通知收不到。点开把开关关掉再打开"
        }
        if (!keepAliveWanted) {
            body += "；或者直接点下面的「开启后台保活」，能明显减少被系统清理的次数"
        }
        val builder = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle("自动记账没连上")
            .setContentText(body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setContentIntent(pending)
            .setAutoCancel(true)
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .setCategory(NotificationCompat.CATEGORY_STATUS)
        if (!keepAliveWanted) {
            val actionPending = PendingIntent.getBroadcast(
                context,
                REQ_KEEP_ALIVE_ACTION,
                Intent(context, KeepAliveActionReceiver::class.java),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
            builder.addAction(R.mipmap.ic_launcher, "开启后台保活", actionPending)
        }
        runCatching {
            NotificationManagerCompat.from(context)
                .notify(if (accBroken) NOTIF_ID_ACCESSIBILITY else NOTIF_ID_NOTIF_LISTENER, builder.build())
        }
    }

    fun ensureChannel(context: Context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val manager = context.getSystemService(NotificationManager::class.java) ?: return
        if (manager.getNotificationChannel(CHANNEL_ID) != null) return
        manager.createNotificationChannel(
            NotificationChannel(CHANNEL_ID, "抓账状态提醒", NotificationManager.IMPORTANCE_DEFAULT).apply {
                description = "自动记账服务没连上时提醒你去修复"
            },
        )
    }
}

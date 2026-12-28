package com.bookkeeping.app.ui.screen.settings

import android.app.ActivityManager
import android.app.ApplicationExitInfo
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.widget.Toast
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import com.bookkeeping.app.notification.accessibility.AccessibilityCaptureService
import com.bookkeeping.app.ui.theme.IosColor
import com.bookkeeping.app.ui.theme.IosPrimaryButton
import com.bookkeeping.app.ui.theme.IosSheet
import com.bookkeeping.app.ui.theme.IosText
import com.bookkeeping.app.ui.theme.IosTextButton
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.withContext

internal enum class AccessibilityHealth(val label: String) {
    OFF("未开启"), WAITING("连接中"), DISCONNECTED("未连接"), CONNECTED("已连接")
}

@Composable
internal fun rememberAccessibilityHealth(): AccessibilityHealth {
    val context = LocalContext.current.applicationContext
    val owner = LocalLifecycleOwner.current
    val health by produceState(AccessibilityHealth.WAITING, owner) {
        owner.lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            AccessibilityCaptureService.connectedSince.collectLatest { since ->
                if (since > 0) {
                    value = AccessibilityHealth.CONNECTED
                } else if (!AccessibilityCaptureService.isEnabled(context)) {
                    value = AccessibilityHealth.OFF
                } else {
                    value = AccessibilityHealth.WAITING
                    delay(6_000)
                    value = if (AccessibilityCaptureService.isEnabled(context)) {
                        AccessibilityHealth.DISCONNECTED
                    } else AccessibilityHealth.OFF
                }
            }
        }
    }
    return health
}

private fun lastExit(context: Context): String? {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return null
    return runCatching {
        val manager = context.getSystemService(ActivityManager::class.java) ?: return null
        val record = manager.getHistoricalProcessExitReasons(context.packageName, 0, 5)
            .firstOrNull { it.processName == context.packageName } ?: return null
        val reason = when (record.reason) {
            ApplicationExitInfo.REASON_ANR -> "应用无响应"
            ApplicationExitInfo.REASON_CRASH -> "应用崩溃"
            ApplicationExitInfo.REASON_CRASH_NATIVE -> "原生组件崩溃"
            ApplicationExitInfo.REASON_LOW_MEMORY -> "系统内存不足"
            ApplicationExitInfo.REASON_EXCESSIVE_RESOURCE_USAGE -> "资源占用过高"
            ApplicationExitInfo.REASON_USER_REQUESTED -> "应用被停止"
            else -> return null
        }
        val time = SimpleDateFormat("MM-dd HH:mm", Locale.CHINA).format(Date(record.timestamp))
        "上次应用退出  $time · $reason\n这条记录来自系统，可能与本次断开无关。"
    }.getOrNull()
}

private fun openSystemPage(context: Context, intent: Intent) {
    try {
        context.startActivity(intent)
    } catch (_: Exception) {
        Toast.makeText(context, "请在手机设置中搜索「无障碍」或「自动记账」", Toast.LENGTH_LONG).show()
    }
}

@Composable
internal fun AccessibilityHealthSheet(health: AccessibilityHealth, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val exit by produceState<String?>(null) {
        value = withContext(Dispatchers.IO) { lastExit(context.applicationContext) }
    }
    IosSheet(title = "无障碍服务", onDismiss = onDismiss) { close ->
        val message = when (health) {
            AccessibilityHealth.CONNECTED -> "已连接，可以接收微信和支付宝的页面事件。"
            AccessibilityHealth.WAITING -> "正在等待系统连接，通常需要几秒钟。"
            AccessibilityHealth.OFF -> "请到系统无障碍设置，找到「已安装的服务」或「下载的应用」，开启「自动记账」。"
            AccessibilityHealth.DISCONNECTED -> "系统开关已开，服务还没连上。请关掉「自动记账」，等几秒再打开，然后回到这里检查。"
        }
        Text(health.label, style = IosText.title2,
            color = if (health == AccessibilityHealth.CONNECTED) IosColor.incomeText else IosColor.warnText)
        Text(message, style = IosText.body, color = IosColor.label, modifier = Modifier.padding(top = 6.dp))
        Text(
            "开启后会读取微信和支付宝的交易页面。微信部分流程会在本机截屏识别金额和商家，截图用完即释放。不开启也可通过已授权的通知记账。",
            style = IosText.footnote, color = IosColor.secondaryLabel, modifier = Modifier.padding(top = 12.dp),
        )
        Text("开了又关，或系统提示服务故障", style = IosText.subhead,
            color = IosColor.label, modifier = Modifier.padding(top = 18.dp))
        Text(
            "先打开应用详情，检查是否允许后台运行。若锁屏后经常断开，可在本应用设置中开启「常驻通知保活」。仍有问题时，请记下故障时间，保留诊断日志。",
            style = IosText.footnote, color = IosColor.secondaryLabel, modifier = Modifier.padding(top = 6.dp),
        )
        exit?.let {
            Text(it, style = IosText.footnote, color = IosColor.secondaryLabel, modifier = Modifier.padding(top = 12.dp))
        }
        IosPrimaryButton(
            text = "打开系统无障碍设置",
            onClick = { openSystemPage(context, Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)) },
            modifier = Modifier.fillMaxWidth().padding(top = 20.dp),
        )
        IosTextButton(
            text = "查看应用详情与电池设置",
            onClick = { openSystemPage(context, Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                Uri.fromParts("package", context.packageName, null))) },
            modifier = Modifier.fillMaxWidth().padding(top = 6.dp),
        )
        IosTextButton(text = "完成", onClick = { close(onDismiss) }, modifier = Modifier.fillMaxWidth())
    }
}

package com.bookkeeping.app.ui.screen.settings

import android.content.Intent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material.icons.automirrored.filled.ReceiptLong
import android.net.Uri
import android.provider.Settings
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.AccessibilityNew
import androidx.compose.material.icons.filled.AccountBalanceWallet
import androidx.compose.material.icons.filled.Block
import androidx.compose.material.icons.filled.BugReport
import androidx.compose.material.icons.filled.DeleteSweep
import androidx.compose.material.icons.filled.DocumentScanner
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.NotificationsActive
import androidx.compose.material.icons.filled.PhoneAndroid
import androidx.compose.material.icons.filled.Sms
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.material.icons.filled.Edit
import com.bookkeeping.app.notification.NotePreferences
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.bookkeeping.app.notification.DiagnosticLog
import com.bookkeeping.app.notification.NotificationListenerHelper
import com.bookkeeping.app.notification.PaymentNotificationListenerService
import com.bookkeeping.app.notification.SmsPermissionHelper
import com.bookkeeping.app.ui.sound.DialogSound
import com.bookkeeping.app.ui.sound.UiSound
import com.bookkeeping.app.ui.theme.IosCard
import com.bookkeeping.app.ui.theme.IosColor
import com.bookkeeping.app.ui.theme.IosPrimaryButton
import com.bookkeeping.app.ui.theme.IosSectionHeader
import com.bookkeeping.app.ui.theme.IosSheet
import com.bookkeeping.app.ui.theme.IosSwitch
import com.bookkeeping.app.ui.theme.IosText
import com.bookkeeping.app.ui.theme.OverviewCard
import com.bookkeeping.app.ui.theme.iosClickable

// 设置页：iOS 分组列表。
// 每组 = 灰色小标题 + 白卡（每行：彩色图标 + 标题 + 状态/操作 + 箭头）+ 卡下面一段灰色脚注。
// 长说明不再塞进卡片里；各品牌后台白名单步骤收进底部面板。

private val ROM_STEPS = listOf(
    "小米 / Redmi" to "设置 → 应用设置 → 应用管理 → 找到本应用 → 「自启动」打开 +「省电策略」选「无限制」",
    "华为 / 荣耀" to "设置 → 应用 → 应用启动管理 → 找到本应用 → 关闭「自动管理」→ 手动管理三项全开",
    "OPPO / 一加 / realme" to "设置 → 电池 → 应用耗电管理 → 找到本应用 → 允许后台运行 + 允许关联启动",
    "vivo / iQOO" to "设置 → 电池 → 后台应用管理 → 找到本应用 → 允许后台运行",
    "三星" to "设置 → 设备维护 → 电池 → 未受监视应用 → 添加本应用",
    "原生 Android (Pixel)" to "一般不用动。如有问题：设置 → 电池 → 电池优化 → 本应用 → 不优化",
)

@Composable
fun SettingsScreen(viewModel: SettingsViewModel = hiltViewModel()) {
    val keepAlive by viewModel.keepAliveEnabled.collectAsState()
    val uiSoundEnabled by viewModel.uiSoundEnabled.collectAsState()
    val cleanupMessage by viewModel.cleanupMessage.collectAsState()
    val ignoreWords by viewModel.ignoreWords.collectAsState()
    val context = LocalContext.current
    val status by viewModel.statementStatus.collectAsState()
    val reading by viewModel.reading.collectAsState()
    val review by viewModel.review.collectAsState()
    val pickStatement = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) viewModel.loadStatement(uri)
    }
    var useLocalNotes by remember { mutableStateOf(NotePreferences.enabled(context)) }

    // 三个权限的「是否已被系统勾选」状态。用户从系统设置返回时（ON_RESUME）重新读一次。
    val lifecycleOwner = LocalLifecycleOwner.current
    val health = rememberAccessibilityHealth()
    var showHealth by remember { mutableStateOf(false) }
    var notificationListenerEnabled by remember {
        mutableStateOf(NotificationListenerHelper.isEnabled(context))
    }
    var smsPermissionGranted by remember {
        mutableStateOf(SmsPermissionHelper.isGranted(context))
    }
    // 开关开着 ≠ 服务连上：进程被杀后系统可能不重新绑定，这时抓账全漏
    var notifConnected by remember {
        mutableStateOf(PaymentNotificationListenerService.connectedAtMs > 0L)
    }
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                notificationListenerEnabled = NotificationListenerHelper.isEnabled(context)
                smsPermissionGranted = SmsPermissionHelper.isGranted(context)
                notifConnected = PaymentNotificationListenerService.connectedAtMs > 0L
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    var showRomGuide by remember { mutableStateOf(false) }
    var showOcrTest by remember { mutableStateOf(false) }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(IosColor.background),
    ) {
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(bottom = 40.dp),
        ) {
            item(key = "title") {
                Text(
                    text = "设置",
                    style = IosText.largeTitle,
                    color = IosColor.label,
                    modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 12.dp),
                )
            }

            item(key = "profile") {
                ProfileHeaderCard(Modifier.padding(horizontal = 16.dp))
            }

            item(key = "perm_header") { IosSectionHeader(text = "自动记账权限") }
            item(key = "perm") {
                GroupCard {
                    SettingRow(
                        icon = Icons.Filled.AccessibilityNew,
                        tint = IosColor.tileSky,
                        title = "无障碍",
                        subtitle = "付款页识别与故障排查",
                        value = health.label,
                        valueColor = when (health) {
                            AccessibilityHealth.CONNECTED -> IosColor.incomeText
                            AccessibilityHealth.DISCONNECTED -> IosColor.warnText
                            else -> IosColor.blueText
                        },
                        onClick = { showHealth = true },
                    )
                    GroupSeparator()
                    SettingRow(
                        icon = Icons.Filled.Notifications,
                        tint = IosColor.tileBlue,
                        title = "通知使用权",
                        subtitle = "微信、支付宝等支付通知",
                        value = when {
                            !notificationListenerEnabled -> "去开启"
                            !notifConnected -> "未连接"
                            else -> "已开启"
                        },
                        valueColor = when {
                            !notificationListenerEnabled -> IosColor.blueText
                            !notifConnected -> IosColor.warnText
                            else -> IosColor.incomeText
                        },
                        onClick = {
                            runCatching {
                                context.startActivity(
                                    Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS),
                                )
                            }
                        },
                    )
                    GroupSeparator()
                    SettingRow(
                        icon = Icons.Filled.Sms,
                        tint = IosColor.tileGreen,
                        title = "短信权限",
                        subtitle = "银行交易短信",
                        value = if (smsPermissionGranted) "已开启" else "去开启",
                        valueColor = if (smsPermissionGranted) IosColor.incomeText else IosColor.blueText,
                        onClick = {
                            runCatching {
                                val intent = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
                                    data = Uri.fromParts("package", context.packageName, null)
                                }
                                context.startActivity(intent)
                            }
                        },
                    )
                }
            }

            item(key = "note_header") { IosSectionHeader(text = "自动备注") }
            item(key = "note_learning") {
                Column {
                    GroupCard {
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            IconTile(icon = Icons.Filled.Edit, tint = IosColor.tileBlue)
                            Text("沿用常用备注", style = IosText.body, color = IosColor.label,
                                modifier = Modifier.padding(start = 12.dp).weight(1f))
                            IosSwitch(checked = useLocalNotes, onCheckedChange = {
                                NotePreferences.setEnabled(context, it)
                                useLocalNotes = it
                            })
                        }
                        GroupSeparator()
                        SettingRow(
                            icon = Icons.AutoMirrored.Filled.ReceiptLong, tint = IosColor.tileGreen,
                            title = "从账单补全备注", subtitle = "微信或支付宝 · CSV / XLSX",
                            value = if (reading) "核对中" else "选文件", valueColor = IosColor.blueText,
                            onClick = {
                                if (!reading) pickStatement.launch(arrayOf(
                                    "text/csv", "text/comma-separated-values", "text/plain", "application/csv",
                                    "application/vnd.ms-excel", "application/octet-stream",
                                    "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet",
                                ))
                            },
                        )
                    }
                    GroupFootnote(status.ifEmpty {
                        "优先使用商品和商家信息。开启后参考同店近 180 天的备注。没有店名时，仅提示近 60 天多次出现的同额、同时段用途。\n旧账可选择解压后的交易明细，预览后补全。仅在本机处理。"
                    })
                }
            }

            item(key = "keep_alive_header") { IosSectionHeader(text = "后台运行") }
            item(key = "keep_alive") {
                Column {
                    GroupCard {
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            IconTile(icon = Icons.Filled.NotificationsActive, tint = IosColor.tileOrange)
                            Text(
                                text = "保留常驻通知",
                                style = IosText.body,
                                color = IosColor.label,
                                modifier = Modifier.padding(start = 12.dp).weight(1f),
                            )
                            IosSwitch(
                                checked = keepAlive,
                                onCheckedChange = viewModel::setKeepAlive,
                            )
                        }
                    }
                    GroupFootnote(
                        if (keepAlive) {
                            "常驻通知已开启，有助于保持后台服务运行。"
                        } else {
                            "若经常漏记，开启常驻通知有助于保持后台服务运行。"
                        },
                    )
                }
            }

            item(key = "sound_header") { IosSectionHeader(text = "声音") }
            item(key = "sound") {
                Column {
                    GroupCard {
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            IconTile(icon = Icons.AutoMirrored.Filled.VolumeUp, tint = IosColor.tileSky)
                            Text(
                                text = "界面音效",
                                style = IosText.body,
                                color = IosColor.label,
                                modifier = Modifier.padding(start = 12.dp).weight(1f),
                            )
                            IosSwitch(
                                checked = uiSoundEnabled,
                                onCheckedChange = viewModel::setUiSoundEnabled,
                            )
                        }
                    }
                    GroupFootnote("为记账、保存和预算超支等操作播放提示音。")
                }
            }

            item(key = "cleanup_header") { IosSectionHeader(text = "账目清理") }
            item(key = "cleanup") {
                Column {
                    GroupCard {
                        SettingRow(
                            icon = Icons.Filled.DeleteSweep,
                            tint = IosColor.tileBlue,
                            title = "清理重复记录",
                            value = "一键清理",
                            valueColor = IosColor.blueText,
                            showChevron = false,
                            onClick = { viewModel.cleanupDuplicates(); UiSound.play(context, UiSound.Kind.SUCCESS) },
                        )
                        if (ignoreWords.isNotEmpty()) {
                            GroupSeparator()
                            SettingRow(
                                icon = Icons.Filled.Block,
                                tint = IosColor.tileRed,
                                title = "「这类不记」规则（${ignoreWords.size} 条）",
                                value = "清空",
                                valueColor = IosColor.redText,
                                showChevron = false,
                                onClick = { viewModel.clearIgnoreWords() },
                            )
                        }
                    }
                    GroupFootnote(
                        buildString {
                            append("同一笔钱被微信/支付宝和银行通知各记了一条时，只保留信息更全的那条；手动记的账不会动。")
                            if (ignoreWords.isNotEmpty()) {
                                append("\n当前不记的词：").append(ignoreWords.joinToString("、"))
                            }
                            cleanupMessage?.let { append("\n").append(it) }
                        },
                    )
                }
            }

            item(key = "diagnostic_header") { IosSectionHeader(text = "诊断") }
            item(key = "diagnostic") {
                Column {
                    GroupCard {
                        SettingRow(
                            icon = Icons.Filled.BugReport,
                            tint = IosColor.tileSky,
                            title = "诊断日志",
                            subtitle = "查看本机运行记录",
                            value = "分享",
                            valueColor = IosColor.blueText,
                            showChevron = false,
                            onClick = {
                                val ok = DiagnosticLog.share(context)
                                if (ok) UiSound.play(context, UiSound.Kind.SUCCESS)
                                if (!ok) {
                                    android.widget.Toast.makeText(
                                        context,
                                        "还没有日志：先在微信里收一笔或付一笔，再回来点分享",
                                        android.widget.Toast.LENGTH_SHORT,
                                    ).show()
                                }
                            },
                        )
                        GroupSeparator()
                        SettingRow(
                            icon = Icons.Filled.DocumentScanner,
                            tint = IosColor.tileGreen,
                            title = "OCR 自检",
                            subtitle = "用付款截图测试文字识别",
                            value = "试试",
                            valueColor = IosColor.blueText,
                            onClick = { showOcrTest = true },
                        )
                        GroupSeparator()
                        SettingRow(
                            icon = Icons.Filled.DeleteSweep,
                            tint = IosColor.tileRed,
                            title = "清空诊断日志",
                            value = "清空",
                            valueColor = IosColor.redText,
                            showChevron = false,
                            onClick = {
                                DiagnosticLog.clear(context)
                                UiSound.play(context, UiSound.Kind.SUCCESS)
                                android.widget.Toast.makeText(
                                    context,
                                    "已清空",
                                    android.widget.Toast.LENGTH_SHORT,
                                ).show()
                            },
                        )
                    }
                    GroupFootnote("日志可能包含账单信息，分享前请仔细检查。")
                }
            }

            item(key = "rom_header") { IosSectionHeader(text = "后台白名单") }
            item(key = "rom") {
                Column {
                    GroupCard {
                        SettingRow(
                            icon = Icons.Filled.PhoneAndroid,
                            tint = IosColor.tileBlue,
                            title = "各品牌设置步骤",
                            value = "查看",
                            valueColor = IosColor.blueText,
                            onClick = { showRomGuide = true },
                        )
                    }
                    GroupFootnote("若无障碍经常断开，可按手机品牌查看后台运行设置。")
                }
            }
        }
    }

    review?.let { StatementReviewSheet(it.changes, viewModel::finishReview) }
    if (showHealth) AccessibilityHealthSheet(health) { showHealth = false }
    if (showRomGuide) {
        DialogSound()
        IosSheet(title = "后台白名单设置步骤", onDismiss = { showRomGuide = false }) { close ->
            Text(
                text = "为什么需要",
                style = IosText.subhead,
                color = IosColor.label,
            )
            Text(
                text = "小米、华为、OPPO、vivo 等国产系统默认会激进省电，把不常用的应用进程彻底杀掉，" +
                    "导致支付通知到达时本应用没被系统拉起，漏抓账单。",
                style = IosText.footnote,
                color = IosColor.secondaryLabel,
                modifier = Modifier.padding(top = 4.dp, bottom = 4.dp),
            )
            ROM_STEPS.forEachIndexed { index, (brand, path) ->
                if (index > 0) GroupSeparator(startIndent = 0.dp)
                Column(modifier = Modifier.padding(vertical = 10.dp)) {
                    Text(text = brand, style = IosText.subhead, color = IosColor.label)
                    Text(
                        text = path,
                        style = IosText.footnote,
                        color = IosColor.secondaryLabel,
                        modifier = Modifier.padding(top = 3.dp),
                    )
                }
            }
            Spacer(modifier = Modifier.height(10.dp))
            IosPrimaryButton(
                text = "知道了",
                onClick = { close { showRomGuide = false } },
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }

    if (showOcrTest) {
        DialogSound()
        OcrSelfTestSheet(onDismiss = { showOcrTest = false })
    }
}

// —— 头部卡片 ——

@Composable
private fun ProfileHeaderCard(modifier: Modifier = Modifier) {
    OverviewCard(modifier) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                modifier = Modifier.size(54.dp).clip(RoundedCornerShape(15.dp))
                    .background(Brush.linearGradient(listOf(Color(0xFF52B8FF), Color(0xFF1167EF)))),
                contentAlignment = Alignment.Center,
            ) {
                Icon(Icons.Filled.AccountBalanceWallet, null, tint = Color.White, modifier = Modifier.size(30.dp))
            }
            Column(modifier = Modifier.padding(start = 14.dp)) {
                Text("自动记账", style = IosText.title2, color = IosColor.label)
                Text(
                    "v" + com.bookkeeping.app.BuildConfig.VERSION_NAME + "  ·  账单仅保存在本机",
                    style = IosText.footnote, color = IosColor.secondaryLabel, modifier = Modifier.padding(top = 3.dp),
                )
            }
        }
    }
}

// —— 分组卡片与行 ——

@Composable
private fun GroupCard(content: @Composable ColumnScope.() -> Unit) {
    IosCard(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 0.dp),
        content = content,
    )
}

@Composable
private fun GroupSeparator(startIndent: Dp = 50.dp) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = startIndent)
            .height(0.5.dp)
            .background(IosColor.separator),
    )
}

// 卡下面的灰色脚注：长说明放这里，不占卡片
@Composable
private fun GroupFootnote(text: String) {
    Text(
        text = text,
        style = IosText.footnote,
        color = IosColor.secondaryLabel,
        modifier = Modifier.padding(start = 30.dp, end = 30.dp, top = 8.dp),
    )
}

// 行首的彩色小方块图标
@Composable
private fun IconTile(icon: ImageVector, tint: Color) {
    Box(
        modifier = Modifier
            .size(30.dp)
            .clip(RoundedCornerShape(8.dp))
            .background(Brush.verticalGradient(listOf(tint.copy(alpha = 0.78f), tint))),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = Color.White,
            modifier = Modifier.size(18.dp),
        )
    }
}

// 一行：图标 + 标题 + 右侧状态/操作 + 箭头。整行可点。
@Composable
private fun SettingRow(
    icon: ImageVector,
    tint: Color,
    title: String,
    value: String,
    valueColor: Color,
    subtitle: String? = null,
    showChevron: Boolean = true,
    onClick: (() -> Unit)? = null,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .then(if (onClick != null) Modifier.iosClickable(onClick = onClick) else Modifier)
            .padding(vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        IconTile(icon = icon, tint = tint)
        Column(
            modifier = Modifier
                .padding(start = 12.dp)
                .weight(1f),
        ) {
            Text(
                text = title,
                style = IosText.body,
                color = IosColor.label,
            )
            if (subtitle != null) {
                Text(
                    text = subtitle,
                    style = IosText.footnote,
                    color = IosColor.secondaryLabel,
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(top = 2.dp),
                )
            }
        }
        Text(text = value, style = IosText.callout, color = valueColor)
        if (showChevron) {
            Icon(
                imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                contentDescription = null,
                tint = IosColor.tertiaryLabel,
                modifier = Modifier.padding(start = 4.dp).size(18.dp),
            )
        }
    }
}

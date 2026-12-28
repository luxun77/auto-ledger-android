package com.bookkeeping.app.ui.sound

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.platform.LocalContext

/**
 * 面板 / 弹窗的开关声：出现时「啵」一声，关掉时更轻的一声。
 *
 * 用法：放在 `if (显示面板) { ... }` 里面、面板的上面一行。
 * 面板一出现就响打开声；面板从界面里消失（点取消、保存、点外面都算）就响关闭声。
 */
@Composable
fun DialogSound() {
    val context = LocalContext.current
    LaunchedEffect(Unit) { UiSound.play(context, UiSound.Kind.OPEN) }
    DisposableEffect(Unit) {
        onDispose { UiSound.play(context, UiSound.Kind.CLOSE) }
    }
}

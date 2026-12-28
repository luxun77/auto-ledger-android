package com.bookkeeping.app.ui.theme

import androidx.compose.ui.graphics.Color

// 方案 A · iOS 原生感 的调色板。
// 界面优先用 IosColor（会自动切浅色/深色）；这里同时给 Material3 的角色做映射，
// 保证还没改到的 Material3 组件（对话框、输入框、Snackbar）不会跑出紫色。

val IosBlue = Color(0xFF087DF2)
val IosGreen = Color(0xFF30D158)
val IosSwitchGreen = Color(0xFF34C759)
val IosSky = Color(0xFF64D2FF)
val IosOrange = Color(0xFFFF9F0A)
val IosRed = Color(0xFFFF3B30)
val IosRedDark = Color(0xFFFF453A)

val IosBackgroundLight = Color(0xFFF3F4F8)
val IosBackgroundDark = Color(0xFF090A0D)
val IosCardLight = Color(0xFFFFFFFF)
val IosCardDark = Color(0xFF1B1C21)
val IosFillLight = Color(0x103C3C43)
val IosFillDark = Color(0xFF2C2C2E)
val IosSeparatorLight = Color(0x213C3C43)
val IosSeparatorDark = Color(0x21FFFFFF)
val IosLabelLight = Color(0xFF1C1C1E)
val IosLabelDark = Color(0xFFF5F5F7)
val IosMuted = Color(0xFF8E8E93)
val IosTertiaryLight = Color(0xFF868793)
val IosTertiaryDark = Color(0xFF636366)
val IosTrackLight = Color(0xFFE4E5EC)
val IosTrackDark = Color(0xFF3A3A3C)
val IosTabBarLight = Color(0xF2F9F9FB)
val IosTabBarDark = Color(0xFA202126)

val IosBlueTintLight = Color(0xFFE3F0FF)
val IosBlueTintDark = Color(0xFF102A45)
val IosGreenTintLight = Color(0xFFE3F9EA)
val IosGreenTintDark = Color(0xFF0F2E1A)
val IosRedTintLight = Color(0xFFFFE6E4)
val IosRedTintDark = Color(0xFF3B1512)

// 文字用（深一档）：小字、状态文字、金额文字用，保证在白卡片上对比度 ≥ 4.5:1。
// 大色块、图标、进度条继续用上面的鲜亮色，不要换成这一组。
val IosBlueTextLight = Color(0xFF0066CC)
val IosBlueTextDark = Color(0xFF4DA3FF)
val IosSecondaryLight = Color(0xFF62636E)
val IosSecondaryDark = Color(0xFFA0A0A5)
val IosIncomeTextLight = Color(0xFF17803A)
val IosInvestmentTextLight = Color(0xFF0077B5)
val IosWarnTextLight = Color(0xFFA85B00)
val IosRedTextLight = Color(0xFFD92B20)
val IosTertiaryDarkText = Color(0xFF8E8E93)

// 主按钮底色：配白字要 4.5:1（#0A84FF 只有 3.65:1）。
val IosButtonBlue = Color(0xFF0668DD)

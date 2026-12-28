package com.bookkeeping.app.ui.theme

import androidx.compose.material3.Typography

// Material3 的字阶映射到 iOS 字阶。界面里优先直接用 IosText，
// 这里保证没用 IosText 的地方（对话框、输入框）也是同一套大小。
val Typography = Typography(
    displaySmall = IosText.heroAmount,
    headlineSmall = IosText.title2,
    titleLarge = IosText.title2,
    titleMedium = IosText.headline,
    titleSmall = IosText.subhead,
    bodyLarge = IosText.body,
    bodyMedium = IosText.callout,
    bodySmall = IosText.footnote,
    labelLarge = IosText.subhead,
    labelMedium = IosText.footnote,
    labelSmall = IosText.caption,
)

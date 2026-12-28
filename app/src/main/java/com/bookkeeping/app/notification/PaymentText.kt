package com.bookkeeping.app.notification

// 只移除合法千分位分隔符，避免把 ¥1,234.56 识别成 ¥1 或 234.56 元。
private val groupSeparator = Regex("""(?<=\d)[,，](?=\d{3}(?:[,，]\d{3})*(?!\d))""")

internal fun String.withoutAmountGrouping(): String =
    if (',' in this || '，' in this) groupSeparator.replace(this, "") else this

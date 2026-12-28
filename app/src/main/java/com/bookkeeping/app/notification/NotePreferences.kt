package com.bookkeeping.app.notification

import android.content.Context

/** 只保存开关。历史来自本机账本，不另建用户画像或上传。 */
internal object NotePreferences {
    private fun settings(context: Context) =
        context.getSharedPreferences("purchase_notes", Context.MODE_PRIVATE)

    fun enabled(context: Context) = settings(context).getBoolean("local_history", true)
    fun setEnabled(context: Context, enabled: Boolean) {
        settings(context).edit().putBoolean("local_history", enabled).apply()
    }
}

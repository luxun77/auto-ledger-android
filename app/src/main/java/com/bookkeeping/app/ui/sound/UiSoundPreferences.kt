package com.bookkeeping.app.ui.sound

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.preferencesDataStore
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.runBlocking
import javax.inject.Inject
import javax.inject.Singleton

// 音效开关单独存一份 DataStore：和 SettingsPreferences 用的是同一种存储方式（DataStore），
// 只是不放在数据层里，避免和记账数据混在一起。
private val Context.uiSoundDataStore: DataStore<Preferences> by preferencesDataStore(name = "ui_sound_prefs")

/** 「界面音效」开关的存取。默认开启，没存过就是开的。 */
@Singleton
class UiSoundPreferences @Inject constructor(
    @ApplicationContext private val context: Context,
) {
    fun observeEnabled(): Flow<Boolean> =
        context.applicationContext.uiSoundDataStore.data.map { it[KEY_ENABLED] ?: true }

    suspend fun setEnabled(enabled: Boolean) {
        context.applicationContext.uiSoundDataStore.edit { it[KEY_ENABLED] = enabled }
    }

    // 同步读快照值：播音效时要在同一刻知道开没开，不能等 Flow。
    // DataStore 本地读很快，和 MainActivity 读保活开关是同一个用法。
    fun enabledBlocking(): Boolean = runBlocking {
        context.applicationContext.uiSoundDataStore.data.first()[KEY_ENABLED] ?: true
    }

    companion object {
        private val KEY_ENABLED = booleanPreferencesKey("ui_sound_enabled")
    }
}

package com.bookkeeping.app.ui.screen.settings

import android.content.Context
import android.net.Uri
import com.bookkeeping.app.notification.StatementReader
import com.bookkeeping.app.notification.Receipt
import com.bookkeeping.app.notification.ReceiptChange
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.bookkeeping.app.data.repository.TransactionRepository
import com.bookkeeping.app.data.settings.SettingsPreferences
import com.bookkeeping.app.notification.IgnoreRules
import com.bookkeeping.app.notification.KeepAliveService
import com.bookkeeping.app.ui.sound.UiSound
import com.bookkeeping.app.ui.sound.UiSoundPreferences
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

@HiltViewModel
class SettingsViewModel @Inject constructor(
    @ApplicationContext private val appContext: Context,
    private val prefs: SettingsPreferences,
    private val soundPrefs: UiSoundPreferences,
    private val repository: TransactionRepository,
) : ViewModel() {

    val keepAliveEnabled: StateFlow<Boolean> = prefs.observeKeepAliveEnabled()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), false)

    // 界面音效开关，默认开启。存的地方和别的设置一样是 DataStore。
    val uiSoundEnabled: StateFlow<Boolean> = soundPrefs.observeEnabled()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), true)

    internal data class Review(val receipts: List<Receipt>, val changes: List<ReceiptChange>)
    internal val review = MutableStateFlow<Review?>(null)
    internal val statementStatus = MutableStateFlow("")
    internal val reading = MutableStateFlow(false)

    internal fun loadStatement(uri: Uri) {
        if (reading.value || uri.scheme != "content") return
        reading.value = true
        statementStatus.value = "正在核对交易时间和金额…"
        viewModelScope.launch {
            try {
                val result = withContext(Dispatchers.IO) {
                    val entries = requireNotNull(appContext.contentResolver.openInputStream(uri))
                        .use { StatementReader.read(it) }
                    Review(entries, repository.previewReceipts(entries))
                }
                if (result.changes.isEmpty()) {
                    statementStatus.value = "没有可唯一匹配的空缺记录。手写备注、重复和不确定的交易会跳过。"
                } else {
                    statementStatus.value = ""
                    review.value = result
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                statementStatus.value = "无法读取。请先解压，选择微信或支付宝的 CSV、XLSX 交易明细，文件不超过 8 MB。"
            } finally {
                reading.value = false
            }
        }
    }

    internal fun finishReview(selected: Set<Long>) {
        val batch = review.value ?: return
        review.value = null
        if (selected.isEmpty()) return
        reading.value = true
        statementStatus.value = "正在补全…"
        viewModelScope.launch {
            try {
                val approved = batch.changes.filter { it.before.id in selected }.toSet()
                val count = withContext(Dispatchers.IO) {
                    repository.supplementReceipts(batch.receipts, approved)
                }
                statementStatus.value = "已补全 " + count + " 笔，金额和账单总数不变。"
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                statementStatus.value = "补全中断。可重新选择文件，已补全的记录会跳过。"
            } finally {
                reading.value = false
            }
        }
    }

    // 清理结果提示（点完按钮后显示一次）
    private val _cleanupMessage = MutableStateFlow<String?>(null)
    val cleanupMessage: StateFlow<String?> = _cleanupMessage

    // 当前生效的「这类不记」关键词
    private val _ignoreWords = MutableStateFlow<Set<String>>(emptySet())
    val ignoreWords: StateFlow<Set<String>> = _ignoreWords

    init {
        _ignoreWords.value = IgnoreRules.all(appContext)
    }

    fun setKeepAlive(enabled: Boolean) {
        viewModelScope.launch {
            prefs.setKeepAliveEnabled(enabled)
            try {
                if (enabled) KeepAliveService.start(appContext) else KeepAliveService.stop(appContext)
            } catch (e: Exception) {
                prefs.setKeepAliveEnabled(!enabled)
                android.widget.Toast.makeText(appContext, "系统未能切换后台服务，请检查应用的后台权限",
                    android.widget.Toast.LENGTH_LONG).show()
            }
        }
    }

    // 关掉后要立刻不响：内存里的开关先改，再落盘
    fun setUiSoundEnabled(enabled: Boolean) {
        UiSound.setEnabled(enabled)
        viewModelScope.launch {
            soundPrefs.setEnabled(enabled)
        }
    }

    // 一键清理：同一笔钱被不同通道记了多条时，只留一条。手动记的账不会动。
    fun cleanupDuplicates() {
        viewModelScope.launch {
            val n = repository.cleanupDuplicates()
            _cleanupMessage.value = if (n > 0) "已清理 $n 条重复记录" else "没有找到重复记录"
        }
    }

    fun removeIgnoreWord(word: String) {
        IgnoreRules.remove(appContext, word)
        _ignoreWords.value = IgnoreRules.all(appContext)
    }

    fun clearIgnoreWords() {
        IgnoreRules.clear(appContext)
        _ignoreWords.value = emptySet()
    }
}

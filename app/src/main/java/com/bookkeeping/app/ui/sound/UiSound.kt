package com.bookkeeping.app.ui.sound

import android.content.Context
import android.media.AudioAttributes
import android.media.SoundPool
import com.bookkeeping.app.R
import java.util.Collections
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/**
 * 界面音效：标签切换 / 轻点 / 保存成功。
 *
 * - 用 SoundPool：短促提示音解码快，也不会占着 MediaPlayer。
 * - AudioAttributes 走 USAGE_MEDIA：音效音量跟着手机「媒体音量」走，调小手机声音它就跟着小，
 *   静音时完全不响（v1.19，用户要求音效和手机声音大小同步）。
 * - 开关默认开启，关掉之后一次都不会响。
 * - 任何一步失败（资源缺失、加载失败、底层异常）都静默跳过：音效永远不能影响主流程。
 */
object UiSound {

    /**
     * 提示音：
     * TAB = 切换标签，TAP = 轻点，SAVE = 保存成功，TICK = 金额数字变化，BREAK = 删除时碎裂，
     * OPEN / CLOSE = 面板打开 / 关闭，NOTIFY = 有新账目进来，SUCCESS = 操作完成，WARN = 预算超支。
     */
    enum class Kind { TAB, TAP, SAVE, TICK, BREAK, OPEN, CLOSE, NOTIFY, SUCCESS, WARN }

    private const val MAX_STREAMS = 6
    private const val VOLUME = 1.0f

    private val lock = Any()

    @Volatile
    private var pool: SoundPool? = null

    /** 每种音效在 SoundPool 里拿到的 soundId（load 成功才有值） */
    private val soundIds = HashMap<Kind, Int>()

    /** 已经加载完成、可以播的 soundId */
    private val loadedIds: MutableSet<Int> = Collections.synchronizedSet(HashSet())

    /** 总开关：默认开启。 */
    @Volatile
    private var enabled: Boolean = true

    /** 开关是不是已经从存储里读出来了。 */
    @Volatile
    private var enabledLoaded: Boolean = false

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    /**
     * 预热：App 启动时调一次，提前建好 SoundPool、提前读出开关，
     * 第一次点击就不会因为还在加载而丢声音。
     */
    fun init(context: Context) {
        val app = context.applicationContext
        ensurePool(app)
        scope.launch {
            val on = try {
                UiSoundPreferences(app).enabledBlocking()
            } catch (t: Throwable) {
                true
            }
            enabled = on
            enabledLoaded = true
        }
    }

    /**
     * 播一个提示音。
     * 开关关着、声音还没加载好、底层出错，都直接跳过，不抛异常。
     */
    fun play(context: Context, kind: Kind) {
        try {
            if (!isEnabled(context)) return
            val sp = ensurePool(context.applicationContext) ?: return
            val id = synchronized(lock) { soundIds[kind] } ?: return
            if (!loadedIds.contains(id)) return
            sp.play(id, VOLUME, VOLUME, 1, 0, 1.0f)
        } catch (t: Throwable) {
            // 音效出问题也不能让界面出问题
        }
    }

    /** 设置页改开关时调用：内存里立刻生效，下一次播放就按新状态走。 */
    fun setEnabled(on: Boolean) {
        enabled = on
        enabledLoaded = true
    }

    /** 开关状态：默认开启，读不到就保持默认值。 */
    private fun isEnabled(context: Context): Boolean {
        if (enabledLoaded) return enabled
        // App 刚启动就被点了一下、开关还没异步读回来：这里同步读一次，
        // 保证「关了就是完全不响」。
        val on = try {
            UiSoundPreferences(context.applicationContext).enabledBlocking()
        } catch (t: Throwable) {
            enabled
        }
        enabled = on
        enabledLoaded = true
        return on
    }

    /** 懒加载 SoundPool。拿不到就返回 null，调用方直接不播。 */
    private fun ensurePool(context: Context): SoundPool? {
        pool?.let { return it }
        synchronized(lock) {
            pool?.let { return it }
            return try {
                val attributes = AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                    .build()
                val sp = SoundPool.Builder()
                    .setMaxStreams(MAX_STREAMS)
                    .setAudioAttributes(attributes)
                    .build()
                sp.setOnLoadCompleteListener { _, sampleId, status ->
                    if (status == 0) loadedIds.add(sampleId) else loadedIds.remove(sampleId)
                }
                for (kind in Kind.entries) {
                    val resId = when (kind) {
                        Kind.TAB -> R.raw.ui_tab
                        Kind.TAP -> R.raw.ui_tap
                        Kind.SAVE -> R.raw.ui_save
                        Kind.TICK -> R.raw.ui_tick
                        Kind.BREAK -> R.raw.ui_break
                        Kind.OPEN -> R.raw.ui_open
                        Kind.CLOSE -> R.raw.ui_close
                        Kind.NOTIFY -> R.raw.ui_notify
                        Kind.SUCCESS -> R.raw.ui_success
                        Kind.WARN -> R.raw.ui_warn
                    }
                    val soundId = try {
                        sp.load(context, resId, 1)
                    } catch (t: Throwable) {
                        0
                    }
                    if (soundId != 0) soundIds[kind] = soundId
                }
                pool = sp
                sp
            } catch (t: Throwable) {
                null
            }
        }
    }
}

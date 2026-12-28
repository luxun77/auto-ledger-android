package com.bookkeeping.app.notification

import android.content.ContentUris
import android.content.Context
import android.content.Intent
import android.os.Build
import android.provider.MediaStore
import androidx.core.content.FileProvider
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * 无障碍诊断日志。
 *
 * v13：改成写进 App 自己的私有目录（别的 App 读不到），分享时用 FileProvider 只授权给用户选中的那个应用。
 * 之前写在手机「下载」目录：每写一行先按文件名查一次，查不到就新建一个文件。
 * 结果系统一旦给文件改过名（比如装过旧版本），就永远查不到，点分享只会提示「还没有日志」。
 * 旧版本留在「下载」目录里的日志，会在第一次写日志时按文件名前缀找回来拼在前面。
 *
 * v14（安全加固）：
 * - 分享出去的是脱敏副本：微信号、卡尾号、6 位以上数字（订单号 / 长卡号 / 手机号）、4–5 位孤立数字（验证码）打码，
 *   聊天页的 OCR 原文整段省略；解析出来的金额、金额候选这些结构化字段原样保留，排查抓账问题够用。
 * - 本机日志保留原文（方便排查），只存在 App 私有目录；清单里 allowBackup=false，不会被云备份带走。
 * - 新增 clear()：设置页一键清空。清空后写一行标记，避免下次写日志时又把「下载」目录里的旧日志找回来。
 */
object DiagnosticLog {

    const val FILE_NAME = "自动记账-诊断日志.txt"
    private const val SHARE_FILE_NAME = "自动记账-诊断日志-脱敏.txt"
    private const val DIR_NAME = "diag"
    private const val MAX_BYTES = 2_000_000L
    private const val LEGACY_PREFIX = "自动记账-诊断日志"
    private const val LEGACY_MAX_FILES = 400
    private const val LEGACY_MAX_BYTES = 2_000_000L

    // 占位符：先把这些结构化字段换掉，脱敏完再换回来，免得「amount=1290」被当成验证码打码
    private const val PH = "\u0001"
    private val KEEP_FIELDS = listOf(
        Regex("""amount=\d+"""),
        Regex("""金额=\d+"""),
        Regex("""候选=\[[^\]]*\]"""),
        Regex("""errorCode=\d+"""),
    )

    private fun file(context: Context): File = File(File(context.filesDir, DIR_NAME), FILE_NAME)

    @Synchronized
    fun append(context: Context, line: String) {
        runCatching {
            val f = file(context)
            if (!f.exists() || f.length() == 0L) {
                f.parentFile?.mkdirs()
                migrateLegacy(context, f)
            }
            if (f.exists() && f.length() > MAX_BYTES) f.writeText("")
            // 每行带时间：隔夜、跨天的问题只能靠它定位。以前日志没有时间，一到新的一天就查不清。
            val stamp = SimpleDateFormat("MM-dd HH:mm:ss", Locale.CHINA).format(Date())
            f.appendText("[" + stamp + "] " + line + "\n")
        }
    }

    /** 清空日志。写一行标记，保证下次写日志时不会把「下载」目录里的旧日志再找回来。 */
    @Synchronized
    fun clear(context: Context) {
        runCatching {
            val f = file(context)
            f.parentFile?.mkdirs()
            val stamp = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.CHINA).format(Date())
            f.writeText("—— 日志已清空 $stamp ——\n")
        }
    }

    /** 分享日志。返回 false 表示还没有日志。分享出去的是脱敏副本，本机原文不动。 */
    fun share(context: Context): Boolean {
        val f = file(context)
        if (!f.exists() || f.length() == 0L) {
            runCatching {
                f.parentFile?.mkdirs()
                migrateLegacy(context, f)
            }
        }
        if (!f.exists() || f.length() == 0L) return false

        val shared = runCatching {
            val out = File(f.parentFile, SHARE_FILE_NAME)
            out.writeText(sanitizeForShare(f.readText()))
            out
        }.getOrNull() ?: return false

        val uri = runCatching {
            FileProvider.getUriForFile(context, context.packageName + ".fileprovider", shared)
        }.getOrNull() ?: return false

        val intent = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_STREAM, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        runCatching {
            context.startActivity(Intent.createChooser(intent, "分享诊断日志").apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            })
        }
        return true
    }

    /**
     * 分享前脱敏：只影响分享出去的那份，本机日志不动。
     * 人名、聊天文字没法自动打码，所以聊天页的 OCR 原文整段省略。
     */
    fun sanitizeForShare(text: String): String {
        val kept = mutableListOf<String>()
        // 兼容旧版的诊断文件，分享时删除通知、短信、页面原文和商户字段。
        var s = text.replace(Regex("""(?m)(NOTIF pkg=\S+|SMS from=)[^\n]*(?:\n(?!\[\d{2}-\d{2} )[^\n]*)*"""), "$1 [原文已省略]")
            .replace(Regex("""(?m)(OCR自检|文本=|merchant=).*$"""), "$1[已省略]")
        KEEP_FIELDS.forEach { re ->
            s = re.replace(s) { m ->
                kept.add(m.value)
                PH + (kept.size - 1) + PH
            }
        }
        s = Regex("""微信号\s*[:：]?\s*\S+""").replace(s, "微信号:***")
        s = Regex("""尾号\s*[为是]?\s*\d{4}""").replace(s, "尾号****")
        s = Regex("""\d{6,}""").replace(s, "***")
        s = Regex("""(?<![\d.,¥￥])(\d{4,5})(?![\d.,元块年])""").replace(s) { m ->
            if (s.startsWith("from=", m.range.first - 5)) m.value else "***"
        }
        // 聊天页的 OCR 原文整段省略：那一行里的金额、候选、命中词都还在，够排查
        s = Regex("""(OCR\[CHAT_PAGE\][^\n]*?)文本=.*""").replace(s) { m ->
            m.groupValues[1] + "文本=[聊天页原文已省略]"
        }
        s = Regex(PH + """(\d+)""" + PH).replace(s) { m -> kept[m.groupValues[1].toInt()] }
        return s
    }

    /** 把旧版本留在「下载」目录里的日志按文件名前缀找回来，拼到私有日志前面。 */
    private fun migrateLegacy(context: Context, target: File) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return
        runCatching {
            val resolver = context.contentResolver
            val collection = MediaStore.Downloads.EXTERNAL_CONTENT_URI
            val projection = arrayOf(MediaStore.Downloads._ID)
            val selection = "${MediaStore.Downloads.DISPLAY_NAME} LIKE ?"
            val args = arrayOf("$LEGACY_PREFIX%")
            var total = 0L
            var count = 0
            resolver.query(
                collection,
                projection,
                selection,
                args,
                "${MediaStore.Downloads.DATE_ADDED} ASC",
            )?.use { c ->
                while (c.moveToNext() && count < LEGACY_MAX_FILES && total < LEGACY_MAX_BYTES) {
                    val uri = ContentUris.withAppendedId(collection, c.getLong(0))
                    val bytes = runCatching {
                        resolver.openInputStream(uri)?.use { it.readBytes() }
                    }.getOrNull()
                    if (bytes == null || bytes.isEmpty()) continue
                    val text = String(bytes, Charsets.UTF_8)
                    target.appendText(text)
                    if (!text.endsWith("\n")) target.appendText("\n")
                    total += bytes.size
                    count++
                }
            }
            if (count > 0) {
                target.appendText("—— 以上是从「下载」目录找回的历史日志（共 $count 个文件）——\n")
            }
        }
    }
}

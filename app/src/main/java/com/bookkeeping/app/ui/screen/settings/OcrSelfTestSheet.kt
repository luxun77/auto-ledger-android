package com.bookkeeping.app.ui.screen.settings

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.graphics.BitmapFactory
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.bookkeeping.app.notification.CategoryClassifier
import com.bookkeeping.app.notification.ocr.OcrTextParser
import com.bookkeeping.app.notification.ocr.ScreenshotOcr
import com.bookkeeping.app.ui.theme.IosColor
import com.bookkeeping.app.ui.theme.IosPrimaryButton
import com.bookkeeping.app.ui.theme.IosShape
import com.bookkeeping.app.ui.theme.IosSheet
import com.bookkeeping.app.ui.theme.IosText
import com.bookkeeping.app.ui.theme.IosTextButton
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private class SelfTestResult(
    val full: String,
    val top: String,
    val bandBlock: String,
    val bandLine: String,
    val inverted: String,
    val small: String,
    val tiny: String,
) {
    val merged: String get() = if (top.isBlank()) full else full + "\n" + top

    fun verdict(): String = when {
        OcrTextParser.hasPasswordHint(merged) -> "支付密码页（抓账时不会取金额）"
        OcrTextParser.looksLikeOwnApp(merged) -> "本应用自己的界面（抓账时整张作废）"
        else -> "正常页面"
    }

    fun merchantPreview(): String {
        if (OcrTextParser.hasPasswordHint(merged) || OcrTextParser.looksLikeOwnApp(merged) ||
            !OcrTextParser.hasPaidHint(merged)) return "没有检测到可用的付款成功信息"
        val merchant = OcrTextParser.extractMerchant(merged)
        if (merchant.isBlank()) return "没有识别到明确的商家"
        return merchant + " · " + CategoryClassifier.classify(merchant).displayName
    }

    fun summary(): String = buildString {
        appendLine("【OCR 自检】判定=" + verdict())
        appendLine("整页 金额候选=" + OcrTextParser.extractAmounts(full, true))
        appendLine("整页+上半页 金额候选=" + OcrTextParser.extractAmounts(merged, true))
        appendLine("金额带·整块 金额候选=" + OcrTextParser.extractAmounts(bandBlock, true))
        appendLine("金额带·单行 金额候选=" + OcrTextParser.extractAmounts(bandLine, true))
        appendLine("反色 金额候选=" + OcrTextParser.extractAmounts(inverted, true))
        appendLine("缩小600 金额候选=" + OcrTextParser.extractAmounts(small, true))
        appendLine("缩小450 金额候选=" + OcrTextParser.extractAmounts(tiny, true))
        appendLine("[整页] " + oneLine(full))
        appendLine("[上半页] " + oneLine(top))
        appendLine("[金额带·整块] " + oneLine(bandBlock))
        appendLine("[金额带·单行] " + oneLine(bandLine))
        appendLine("[反色] " + oneLine(inverted))
        appendLine("[缩小600] " + oneLine(small))
        appendLine("[缩小450] " + oneLine(tiny))
    }

    private fun oneLine(s: String): String = s.replace("\n", " ").trim().ifEmpty { "（空）" }
}

/**
 * OCR 自检：选一张截图，按抓账时完全一样的流程识别一遍，把每一遍读到的文字和金额都摆出来。
 *
 * 这是把「识别准不准」从猜变成看得见的东西：哪一遍读到了金额、哪一遍没读到，一眼就能看到。
 * 图片只在本机内存里处理，不保存、不上传；结果可以一键复制成文字。
 */
@Composable
fun OcrSelfTestSheet(onDismiss: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var running by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var result by remember { mutableStateOf<SelfTestResult?>(null) }

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        running = true
        error = null
        result = null
        scope.launch {
            val outcome = withContext(Dispatchers.Default) {
                runCatching {
                    val bitmap = context.contentResolver.openInputStream(uri).use { stream ->
                        BitmapFactory.decodeStream(stream)
                    } ?: throw IllegalStateException("读不到这张图")
                    try {
                        if (!ScreenshotOcr.ensureInit(context)) throw IllegalStateException("OCR 初始化失败")
                        val page = ScreenshotOcr.recognizePage(bitmap, extras = true, withInvert = true)
                        val r = SelfTestResult(
                            page.full, page.top, page.bandBlock, page.bandLine,
                            page.inverted, page.small, page.tiny,
                        )
                        r
                    } finally {
                        bitmap.recycle()
                    }
                }
            }
            running = false
            outcome.fold(
                onSuccess = { result = it },
                onFailure = { error = it.message ?: "识别出错" },
            )
        }
    }

    IosSheet(title = "OCR 自检", onDismiss = onDismiss) { close ->
        Text(
            text = "选一张微信转账详情、红包详情或支付成功的截图，这里按抓账时完全一样的流程识别一遍，" +
                "把每一遍读到的文字和金额都摆出来。图片只在本机内存里处理，不保存、不上传；" +
                "可预览商家备注和分类。自检不会新增账单，也不会把原文写入日志。",
            style = IosText.footnote,
            color = IosColor.secondaryLabel,
            modifier = Modifier.padding(bottom = 12.dp),
        )
        IosPrimaryButton(
            text = if (running) "识别中…" else "选一张截图",
            onClick = { if (!running) picker.launch("image/*") },
            modifier = Modifier.fillMaxWidth(),
        )
        val err = error
        if (err != null) {
            Text(
                text = err,
                style = IosText.footnote,
                color = IosColor.redText,
                modifier = Modifier.padding(top = 12.dp),
            )
        }
        val r = result
        if (r != null) {
            Column(modifier = Modifier.padding(top = 14.dp)) {
                ResultBlock("判定", r.verdict())
                ResultBlock("商家备注与分类预览", r.merchantPreview())
                ResultBlock("整页 · 金额候选", OcrTextParser.extractAmounts(r.full, true).toString())
                ResultBlock("整页 + 上半页 · 金额候选", OcrTextParser.extractAmounts(r.merged, true).toString())
                ResultBlock("金额带（整块）· 金额候选", OcrTextParser.extractAmounts(r.bandBlock, true).toString())
                ResultBlock("金额带（单行）· 金额候选", OcrTextParser.extractAmounts(r.bandLine, true).toString())
                ResultBlock("整页读到的文字", r.full)
                ResultBlock("上半页读到的文字", r.top)
                ResultBlock("金额带（整块）读到的文字", r.bandBlock)
                ResultBlock("金额带（单行）读到的文字", r.bandLine)
                ResultBlock("反色 · 金额候选", OcrTextParser.extractAmounts(r.inverted, true).toString())
                ResultBlock("整页缩小到 600 · 金额候选", OcrTextParser.extractAmounts(r.small, true).toString())
                ResultBlock("整页缩小到 450 · 金额候选", OcrTextParser.extractAmounts(r.tiny, true).toString())
                ResultBlock("反色读到的文字", r.inverted)
                ResultBlock("整页缩小到 600 读到的文字", r.small)
                ResultBlock("整页缩小到 450 读到的文字", r.tiny)
                IosTextButton(
                    text = "复制结果",
                    onClick = {
                        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                        cm.setPrimaryClip(ClipData.newPlainText("OCR 自检", r.summary()))
                        Toast.makeText(context, "已复制，可以直接粘贴给我", Toast.LENGTH_SHORT).show()
                    },
                    modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
                )
            }
        }
        IosTextButton(
            text = "关闭",
            onClick = { close { onDismiss() } },
            modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
        )
    }
}

@Composable
private fun ResultBlock(label: String, body: String) {
    Column(modifier = Modifier.padding(bottom = 10.dp)) {
        Text(text = label, style = IosText.caption, color = IosColor.secondaryLabel)
        Text(
            text = body.ifBlank { "（空）" },
            style = IosText.footnote,
            color = IosColor.label,
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 4.dp)
                .clip(IosShape.small)
                .background(IosColor.fill)
                .padding(horizontal = 10.dp, vertical = 8.dp),
        )
    }
}

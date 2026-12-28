package com.bookkeeping.app.notification.ocr

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.Paint
import com.googlecode.tesseract.android.TessBaseAPI
import java.io.File

/**
 * 离线 OCR：把截屏里的文字识别出来。
 *
 * 用 Tesseract + 中文模型，完全在本机跑，不需要网络，也不依赖 Google Play 服务。
 * 模型文件放在 assets/tessdata，首次使用时复制到应用私有目录。
 *
 * 一张截图会识别好几遍（[recognizePage]）：
 *   1. 整页缩小 —— 小字（时间、说明）读得准
 *   2. 上半页放大 —— 中等大小的字
 *   3. 金额带放大 +「整块文字」模式 —— 微信转账详情 / 红包详情 / 支付成功页的大号金额
 *   4. 金额带放大 +「单行」模式 —— 金额那一行只有数字和符号时最稳
 * 每一遍的结果都留着：抓账用哪一遍由调用方决定，「OCR 自检」会把每一遍都显示出来。
 */
object ScreenshotOcr {

    private const val LANG = "chi_sim"

    // 状态栏（时钟、电量、网速）占屏幕高度的比例，识别前先裁掉，免得「9.90 KB/s」被当成金额
    private const val STATUS_BAR_RATIO = 0.07
    private const val OCR_WIDTH = 900
    private const val OCR_WIDTH_TOP = 1400
    private const val OCR_WIDTH_BAND = 1200
    private const val OCR_WIDTH_SMALL = 600
    private const val OCR_WIDTH_TINY = 450

    // 金额带：占去掉状态栏之后的高度的比例。大号金额都在这一条里
    private const val BAND_TOP = 0.12
    private const val BAND_BOTTOM = 0.50

    // Tesseract 的页面分割模式（PSM）：3=自动，6=整块文字，7=单行
    private const val PSM_AUTO = 3
    private const val PSM_SINGLE_BLOCK = 6
    private const val PSM_SINGLE_LINE = 7

    /** 一张截图的几遍识别结果。 */
    class PageText(
        val full: String,
        val top: String,
        val bandBlock: String = "",
        val bandLine: String = "",
        val inverted: String = "",
        val small: String = "",
        val tiny: String = "",
    ) {
        /** 和以前一样：整页 + 上半页。 */
        val merged: String get() = if (top.isBlank()) full else full + "\n" + top
    }

    private val lock = Any()
    private var tess: TessBaseAPI? = null

    /** 首次调用时初始化。失败返回 false。 */
    fun ensureInit(context: Context): Boolean = synchronized(lock) {
        if (tess != null) return true
        runCatching {
            val dir = File(context.filesDir, "tess")
            val tessdata = File(dir, "tessdata")
            if (!tessdata.exists()) tessdata.mkdirs()
            val model = File(tessdata, "$LANG.traineddata")
            if (!model.exists()) {
                context.assets.open("tessdata/$LANG.traineddata").use { input ->
                    model.outputStream().use { out -> input.copyTo(out) }
                }
            }
            val api = TessBaseAPI()
            if (!api.init(dir.absolutePath, LANG)) return@runCatching false
            tess = api
            true
        }.getOrDefault(false)
    }

    /** 识别一张图里的文字（自动模式）。识别失败返回空串。 */
    fun recognize(bitmap: Bitmap): String = recognize(bitmap, PSM_AUTO)

    private fun recognize(bitmap: Bitmap, psm: Int): String = synchronized(lock) {
        val api = tess ?: return ""
        runCatching {
            api.setPageSegMode(psm)
            api.setImage(bitmap)
            api.getUTF8Text().orEmpty()
        }.getOrDefault("")
    }

    /**
     * 按抓账时完全一样的流程识别一张截图。
     *
     * withInvert=true 时多识别一遍「反色」（红包页是白字红底，识别器读不出来）。
     * extras=true 时再多识别几遍（金额带、整页缩小到 600 / 450），只有「OCR 自检」会开：
     * 模拟器实测放大只会把大号数字认错（8.88 → 58.85），缩小反而更稳，
     * 抓账默认不开，避免凭空多出几个金额来源。
     */
    fun recognizePage(bitmap: Bitmap, extras: Boolean = false, withInvert: Boolean = false): PageText {
        val statusBar = (bitmap.height * STATUS_BAR_RATIO).toInt().coerceIn(0, bitmap.height / 4)
        val body = if (statusBar > 0) {
            Bitmap.createBitmap(bitmap, 0, statusBar, bitmap.width, bitmap.height - statusBar)
        } else {
            bitmap
        }
        try {
            val full = recognizeScaled(body, OCR_WIDTH, PSM_AUTO)
            // 上半页放大：只用来补文字（小字读得更全），不参与金额判断——
            // 实测放大只会把大号数字认错（红包 8.88 被读成 58.85）
            val topHeight = (body.height * 0.5).toInt().coerceIn(1, body.height)
            val top = cropRecognize(body, 0, topHeight, OCR_WIDTH_TOP, PSM_AUTO)
            val inverted = if (withInvert) recognizeInverted(body) else ""
            // 整页那一遍没读到金额，才再缩小识别一遍：实测缩小到 600 比放大更稳。
            // 这一遍只用来补金额，不参与文字判断。
            val small = if (extras || OcrTextParser.extractAmounts(full, allowBare = true).isEmpty()) {
                recognizeScaled(body, OCR_WIDTH_SMALL, PSM_AUTO)
            } else {
                ""
            }
            if (!extras) return PageText(full, top, inverted = inverted, small = small)
            val tiny = recognizeScaled(body, OCR_WIDTH_TINY, PSM_AUTO)
            val bandFrom = (body.height * BAND_TOP).toInt().coerceIn(0, body.height - 1)
            val bandTo = (body.height * BAND_BOTTOM).toInt().coerceIn(bandFrom + 1, body.height)
            return PageText(
                full = full,
                top = top,
                bandBlock = cropRecognize(body, bandFrom, bandTo, OCR_WIDTH_BAND, PSM_SINGLE_BLOCK),
                bandLine = cropRecognize(body, bandFrom, bandTo, OCR_WIDTH_BAND, PSM_SINGLE_LINE),
                inverted = inverted,
                small = small,
                tiny = tiny,
            )
        } finally {
            if (body !== bitmap) body.recycle()
        }
    }

    /** 反色后再识别一遍：白字彩底（红包卡片）反色后就变成深字浅底。 */
    private fun recognizeInverted(body: Bitmap): String {
        val out = Bitmap.createBitmap(body.width, body.height, Bitmap.Config.ARGB_8888)
        try {
            val paint = Paint()
            paint.colorFilter = ColorMatrixColorFilter(
                ColorMatrix(
                    floatArrayOf(
                        -1f, 0f, 0f, 0f, 255f,
                        0f, -1f, 0f, 0f, 255f,
                        0f, 0f, -1f, 0f, 255f,
                        0f, 0f, 0f, 1f, 0f,
                    ),
                ),
            )
            Canvas(out).drawBitmap(body, 0f, 0f, paint)
            return recognizeScaled(out, OCR_WIDTH, PSM_AUTO)
        } finally {
            out.recycle()
        }
    }

    private fun cropRecognize(body: Bitmap, from: Int, to: Int, width: Int, psm: Int): String {
        val crop = Bitmap.createBitmap(body, 0, from, body.width, (to - from).coerceAtLeast(1))
        return try {
            recognizeScaled(crop, width, psm)
        } finally {
            crop.recycle()
        }
    }

    private fun recognizeScaled(src: Bitmap, width: Int, psm: Int): String {
        val height = (width.toDouble() * src.height / src.width).toInt().coerceAtLeast(1)
        val out = Bitmap.createScaledBitmap(src, width, height, true)
        return try {
            recognize(out, psm)
        } finally {
            if (out !== src) out.recycle()
        }
    }
}

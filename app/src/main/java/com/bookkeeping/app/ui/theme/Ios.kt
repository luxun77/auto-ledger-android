package com.bookkeeping.app.ui.theme

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.Easing
import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.ui.semantics.disabled
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.toggleableState
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.bookkeeping.app.ui.sound.UiSound
import kotlin.math.roundToInt
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

/**
 * 方案 A · iOS 原生感 的设计令牌。
 *
 * 配色、圆角、字阶、动效曲线全部写死在这里，不跟随系统动态取色：
 * 用户选的就是这套蓝白灰，浅色/深色各一套。
 */

/** 配色。全部是 @Composable getter，浅色/深色跟着系统自动切。 */
object IosColor {
    private val isDark: Boolean @Composable get() = isSystemInDarkTheme()

    /** 主色：iOS 蓝（大色块、图标用；小字请用 blueText） */
    val blue: Color @Composable get() = IosBlue

    /** 文字蓝：标签、链接、状态文字。比 blue 深一档，小字才达得到 4.5:1 */
    val blueText: Color @Composable get() = if (isDark) IosBlueTextDark else IosBlueTextLight

    /** 收入金额文字 */
    val incomeText: Color @Composable get() = if (isDark) IosGreen else IosIncomeTextLight

    /** 投资金额文字 */
    val investmentText: Color @Composable get() = if (isDark) IosSky else IosInvestmentTextLight

    /** 提醒 / 待处理文字 */
    val warnText: Color @Composable get() = if (isDark) IosOrange else IosWarnTextLight

    /** 超支 / 错误文字 */
    val redText: Color @Composable get() = if (isDark) IosRedDark else IosRedTextLight

    /** 主按钮底色（配白字） */
    val blueButton: Color @Composable get() = IosButtonBlue

    /** 浅蓝底：禁用态按钮、选中底色 */
    val blueTint: Color @Composable get() = if (isDark) IosBlueTintDark else IosBlueTintLight

    // 图标块底色：两种模式都用深一档，保证白色图标对比度 ≥ 4.5:1。
    // （上面的 *Text 在深色模式会取回亮色，拿来做图标块底色会看不清。）
    val tileBlue: Color @Composable get() = IosButtonBlue
    val tileGreen: Color @Composable get() = IosIncomeTextLight
    val tileSky: Color @Composable get() = IosInvestmentTextLight
    val tileOrange: Color @Composable get() = IosWarnTextLight
    val tileRed: Color @Composable get() = IosRedTextLight

    /** 收入 */
    val income: Color @Composable get() = IosGreen

    /** 投资 */
    val investment: Color @Composable get() = IosSky

    /** 待处理 / 提醒 */
    val warn: Color @Composable get() = IosOrange

    /** 超支 / 错误 */
    val red: Color @Composable get() = if (isDark) IosRedDark else IosRed

    /** 页面底色（iOS grouped background） */
    val background: Color @Composable get() = if (isDark) IosBackgroundDark else IosBackgroundLight

    /** 卡片白 */
    val card: Color @Composable get() = if (isDark) IosCardDark else IosCardLight

    /** 次级填充：chip、输入框、进度条轨道 */
    val fill: Color @Composable get() = if (isDark) IosFillDark else IosFillLight

    /** 分隔线 */
    val separator: Color @Composable get() = if (isDark) IosSeparatorDark else IosSeparatorLight

    /** 主文字 */
    val label: Color @Composable get() = if (isDark) IosLabelDark else IosLabelLight

    /** 次要文字 */
    val secondaryLabel: Color @Composable get() = if (isDark) IosSecondaryDark else IosSecondaryLight

    /** 分类图标圆形底色的透明度：深色模式底色太暗看不出来，给高一点 */
    val tileAlpha: Float @Composable get() = if (isDark) 0.26f else 0.14f

    /** iOS 开关「开」的颜色：系统绿 */
    val switchOn: Color @Composable get() = IosSwitchGreen

    /** 三级文字：占位、禁用 */
    val tertiaryLabel: Color @Composable get() = if (isDark) IosTertiaryDarkText else IosTertiaryLight

    /** 图表轨道 */
    val track: Color @Composable get() = if (isDark) IosTrackDark else IosTrackLight

    /** 底部标签栏底色 */
    val tabBar: Color @Composable get() = if (isDark) IosTabBarDark else IosTabBarLight
}

/** 页面切换优先响应轻触，位移和透明度随系统动画倍率变化。 */
object IosMotion {
    val ease: Easing = CubicBezierEasing(0.22f, 0.72f, 0.18f, 1f)
    const val durationMs = 300
    const val fastMs = 160
    const val staggerMs = 22

    fun <T> spec(delayMillis: Int = 0, durationMillis: Int = durationMs): FiniteAnimationSpec<T> =
        tween(durationMillis = durationMillis, delayMillis = delayMillis, easing = ease)
}

/** 圆角：卡片 20dp，小卡片 14dp，胶囊 50%。 */
object IosShape {
    val card: Shape = RoundedCornerShape(21.dp)
    val small: Shape = RoundedCornerShape(14.dp)
    val pill: Shape = RoundedCornerShape(percent = 50)
    val sheet: Shape = RoundedCornerShape(topStart = 30.dp, topEnd = 30.dp)
}

/** 字阶：标题 30，正文 17，辅助 13/12。金额统一等宽数字（tnum），右对齐不跳位。 */
object IosText {
    val largeTitle = TextStyle(
        fontSize = 30.sp,
        lineHeight = 38.sp,
        fontWeight = FontWeight.Bold,
        letterSpacing = (-0.6).sp,
    )
    val title2 = TextStyle(fontSize = 22.sp, lineHeight = 28.sp, fontWeight = FontWeight.SemiBold)
    val headline = TextStyle(fontSize = 17.sp, lineHeight = 22.sp, fontWeight = FontWeight.SemiBold)
    val body = TextStyle(fontSize = 16.sp, lineHeight = 22.sp)
    val callout = TextStyle(fontSize = 16.sp, lineHeight = 21.sp)
    val subhead = TextStyle(fontSize = 15.sp, lineHeight = 21.sp, fontWeight = FontWeight.Medium)
    val footnote = TextStyle(fontSize = 13.sp, lineHeight = 18.sp)
    val caption = TextStyle(fontSize = 12.sp, lineHeight = 16.sp)
    val amount = TextStyle(
        fontSize = 17.sp,
        lineHeight = 22.sp,
        fontWeight = FontWeight.SemiBold,
        fontFeatureSettings = "tnum",
    )
    val heroAmount = TextStyle(
        fontSize = 38.sp,
        lineHeight = 42.sp,
        fontWeight = FontWeight.Bold,
        letterSpacing = (-1.1).sp,
        fontFeatureSettings = "tnum",
    )
}

/**
 * 按压时缩到 98.5%，松手回弹。iOS 列表没有水波纹，靠这个缩放给反馈。
 *
 * 缩放只作用在它后面的修饰符上：想让整块（含背景）一起缩放，就把它写在
 * clip / background 之前，例如 `Modifier.fillMaxWidth().iosClickable { }.clip(shape).background(...)`。
 */
@Composable
fun Modifier.iosClickable(
    interactionSource: MutableInteractionSource = remember { MutableInteractionSource() },
    pressedScale: Float = 0.985f,
    onClick: () -> Unit,
): Modifier {
    val pressed by interactionSource.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (pressed) pressedScale else 1f,
        animationSpec = if (pressed) IosMotion.spec(durationMillis = 90) else spring(0.8f, 570f),
        label = "iosPress",
    )
    return this
        .graphicsLayer { scaleX = scale; scaleY = scale }
        .clickable(interactionSource = interactionSource, indication = null, onClick = onClick)
}

/** 白卡 + 20dp 圆角 + 一层很淡的阴影：iOS grouped list 的基本单元。 */
@Composable
fun IosCard(
    modifier: Modifier = Modifier,
    shape: Shape = IosShape.card,
    contentPadding: PaddingValues = PaddingValues(16.dp),
    content: @Composable ColumnScope.() -> Unit,
) {
    Column(
        modifier = modifier
            .shadow(1.dp, shape, clip = false, ambientColor = Color(0x17314367), spotColor = Color(0x25314367))
            .clip(shape)
            .background(IosColor.card)
            .padding(contentPadding),
        content = content,
    )
}

/** 分组小标题：iOS 设置页那种灰色小字。 */
@Composable
fun IosSectionHeader(text: String, modifier: Modifier = Modifier) {
    Text(
        text = text,
        style = IosText.headline,
        color = IosColor.label,
        modifier = modifier.padding(start = 18.dp, top = 22.dp, bottom = 9.dp),
    )
}

/** iOS 分段控件：灰底轨道 + 白色选中块。 */
@Composable
fun IosSegmented(
    options: List<String>,
    selectedIndex: Int,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    if (options.isEmpty()) return
    val position by animateFloatAsState(
        selectedIndex.coerceIn(options.indices).toFloat(), spring(0.88f, 630f), label = "segmentThumb",
    )
    BoxWithConstraints(
        modifier = modifier.clip(IosShape.pill).background(IosColor.fill).padding(3.dp),
    ) {
        val cell = maxWidth / options.size
        Box(
            Modifier.offset { IntOffset((cell.toPx() * position).roundToInt(), 0) }
                .width(cell).height(36.dp)
                .shadow(2.dp, IosShape.pill).background(IosColor.card, IosShape.pill)
        )
        Row(Modifier.fillMaxWidth()) {
            options.forEachIndexed { index, label ->
                val active = index == selectedIndex
                val tint by animateColorAsState(
                    if (active) IosColor.label else IosColor.secondaryLabel,
                    IosMotion.spec(durationMillis = 160), label = "segmentInk",
                )
                Box(
                    Modifier.weight(1f).height(36.dp).semantics { selected = active; role = Role.Tab }
                        .iosClickable {
                            if (!active) {
                                UiSound.play(context, UiSound.Kind.TAP)
                                onSelect(index)
                            }
                        },
                    contentAlignment = Alignment.Center,
                ) {
                    Text(label, style = IosText.subhead, color = tint, maxLines = 1)
                }
            }
        }
    }
}

/** 保留列表项的实测高度，只在首次显示时淡入。快速滚动时不等待错峰。 */
@Composable
fun IosEnter(
    index: Int,
    modifier: Modifier = Modifier,
    visible: Boolean = true,
    content: @Composable () -> Unit,
) {
    if (!visible) return
    var played by rememberSaveable { mutableStateOf(false) }
    val progress = remember { Animatable(if (played || index > 5) 1f else 0f) }
    LaunchedEffect(Unit) {
        if (!played) {
            played = true
            if (progress.value < 1f) progress.animateTo(1f, IosMotion.spec(
                delayMillis = index.coerceIn(0, 4) * IosMotion.staggerMs, durationMillis = 235,
            ))
        }
    }
    Box(modifier.graphicsLayer {
        alpha = progress.value
        translationY = 7.dp.toPx() * (1f - progress.value)
    }) { content() }
}

/** 状态点只在状态变更时动一次，静止页面不持续重绘。 */
@Composable
fun IosPulseDot(color: Color, size: Dp = 8.dp) {
    val tint by animateColorAsState(color, IosMotion.spec(), label = "status")
    Box(Modifier.size(size).background(tint, CircleShape))
}

/** 主操作按钮：整条宽、14dp 圆角、蓝底白字；不可用时灰底灰字。 */
@Composable
fun IosPrimaryButton(
    text: String,
    enabled: Boolean = true,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier = modifier
            .height(48.dp)
            .clip(IosShape.small)
            .background(if (enabled) IosColor.blueButton else IosColor.blueTint)
            .then(
                if (enabled) Modifier.iosClickable(pressedScale = 0.97f, onClick = onClick)
                else Modifier
            ),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = text,
            style = IosText.headline,
            color = if (enabled) Color.White else IosColor.blueText,
        )
    }
}

/** 分类胶囊：选中蓝底白字，未选中灰底深字。可带一个 16dp 的前导图标；高约 38dp，够手指点。 */
@Composable
fun IosPill(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    leadingIcon: ImageVector? = null,
    modifier: Modifier = Modifier,
) {
    val active = selected
    val fill by animateColorAsState(if (active) IosColor.blueButton else IosColor.card,
        IosMotion.spec(durationMillis = 180), label = "chipFill")
    val tint by animateColorAsState(if (active) Color.White else IosColor.label,
        IosMotion.spec(durationMillis = 180), label = "chipInk")
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp, Alignment.CenterHorizontally),
        modifier = modifier
            .semantics { this.selected = active }
            .iosClickable(pressedScale = 0.94f, onClick = onClick)
            .background(fill, IosShape.pill)
            .heightIn(min = 38.dp).padding(horizontal = 13.dp, vertical = 8.dp),
    ) {
        if (leadingIcon != null) {
            Icon(leadingIcon, contentDescription = null, tint = tint, modifier = Modifier.size(16.dp))
        }
        Text(label, style = IosText.footnote.copy(fontWeight = FontWeight.Medium), color = tint, maxLines = 1)
    }
}

/** 文字按钮：iOS 那种蓝色文字，没有边框、没有水波纹，按压时轻微缩放。 */
@Composable
fun IosTextButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    color: Color = IosColor.blueText,
) {
    Box(
        modifier = modifier
            .then(if (enabled) Modifier.iosClickable(pressedScale = 0.96f, onClick = onClick) else Modifier)
            .heightIn(min = 44.dp)
            // 按钮自带一圈留白：两个文字按钮并排时不会贴在一起，也更好点
            .padding(horizontal = 12.dp, vertical = 8.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = text,
            style = IosText.body,
            color = if (enabled) color else IosColor.tertiaryLabel,
        )
    }
}

/** iOS 勾选：选中是蓝底白勾，未选中是灰底空圆。点按区域比看到的圆大一圈，好点。 */
@Composable
fun IosCheck(checked: Boolean, onCheckedChange: (Boolean) -> Unit) {
    Box(
        modifier = Modifier
            .size(36.dp)
            .iosClickable(pressedScale = 0.9f) { onCheckedChange(!checked) }
            .semantics { role = Role.Checkbox },
        contentAlignment = Alignment.Center,
    ) {
        Box(
            modifier = Modifier
                .size(22.dp)
                .clip(RoundedCornerShape(6.dp))
                .background(if (checked) IosColor.blueButton else IosColor.fill),
            contentAlignment = Alignment.Center,
        ) {
            if (checked) {
                Icon(
                    imageVector = Icons.Default.Check,
                    contentDescription = null,
                    tint = Color.White,
                    modifier = Modifier.size(14.dp),
                )
            }
        }
    }
}

/** 输入框：灰底圆角、无描边、无浮动标签，用占位文字代替标签。 */
@Composable
fun IosField(
    value: String,
    onValueChange: (String) -> Unit,
    placeholder: String,
    modifier: Modifier = Modifier,
) {
    BasicTextField(
        value = value,
        onValueChange = onValueChange,
        singleLine = true,
        textStyle = IosText.body.copy(color = IosColor.label),
        cursorBrush = SolidColor(IosColor.blue),
        modifier = modifier
            .fillMaxWidth()
            .clip(IosShape.small)
            .background(IosColor.fill)
            .padding(horizontal = 14.dp, vertical = 12.dp),
        decorationBox = { innerTextField ->
            Box(contentAlignment = Alignment.CenterStart) {
                if (value.isEmpty()) {
                    Text(
                        text = placeholder,
                        style = IosText.body,
                        color = IosColor.tertiaryLabel,
                    )
                }
                innerTextField()
            }
        },
    )
}

private val editableAmount = Regex("""[0-9]*(?:\.[0-9]{0,2})?""")

/** 保留编辑中的空值和末尾小数点。拒绝多余小数、分隔符或负号，避免产生不同的金额。 */
internal fun editableYuan(input: String): String? = input.trim()
    .replace('。', '.').replace('．', '.').replace(',', '.').replace('，', '.')
    .takeIf { it.length <= 12 && editableAmount.matches(it) }

/** 金额输入带 ¥ 前缀，可使用小数键盘。 */
@Composable
fun IosAmountField(
    value: String,
    onValueChange: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier.fillMaxWidth(),
        verticalAlignment = Alignment.Bottom,
        horizontalArrangement = Arrangement.Center,
    ) {
        Text(
            text = "¥",
            style = IosText.title2.copy(fontSize = 24.sp),
            color = IosColor.label.copy(alpha = 0.5f),
            modifier = Modifier.padding(bottom = 6.dp, end = 2.dp),
        )
        BasicTextField(
            value = value,
            onValueChange = { input ->
                editableYuan(input)?.let(onValueChange)
            },
            singleLine = true,
            textStyle = IosText.heroAmount.copy(color = IosColor.label),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
            cursorBrush = SolidColor(IosColor.blue),
            modifier = Modifier.width(220.dp),
            decorationBox = { innerTextField ->
                Box(contentAlignment = Alignment.CenterStart) {
                    if (value.isEmpty()) {
                        Text(
                            text = "0.00",
                            style = IosText.heroAmount,
                            color = IosColor.tertiaryLabel,
                        )
                    }
                    innerTextField()
                }
            },
        )
    }
}

/**
 * iOS 底部面板：圆角顶边 + 拖拽条 + 居中标题，内容整体可滚动。
 *
 * 内容里用 close { ... } 关闭：面板先滑下去，再执行括号里的动作（保存 / 取消），
 * 和 iOS 一样，不是瞬间消失。连点两下也只会执行一次。
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun IosSheet(
    title: String,
    onDismiss: () -> Unit,
    heading: (@Composable () -> Unit)? = null,
    saveEnabled: Boolean = true,
    onSave: ((close: (() -> Unit) -> Unit) -> Unit)? = null,
    content: @Composable ColumnScope.(close: (() -> Unit) -> Unit) -> Unit,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val scope = rememberCoroutineScope()
    var closing by remember { mutableStateOf(false) }

    // 先滑下去再执行动作；closing 标志保证动作只执行一次（连点两下也不会重复保存）。
    // 动作无条件执行：下滑动画被打断时也不能把「保存」吞掉。
    val close: (() -> Unit) -> Unit = { action ->
        if (!closing) {
            closing = true
            scope.launch {
                try {
                    sheetState.hide()
                } catch (e: CancellationException) {
                    throw e
                } catch (t: Throwable) {
                    // 下滑动画出意外也不能吞掉动作：下面的 invokeOnCompletion 照样执行
                }
            }.invokeOnCompletion { action() }
        }
    }

    ModalBottomSheet(
        // 点遮罩、下滑、返回键都走同一条关闭路径，面板都是滑下去而不是瞬间消失
        onDismissRequest = { close { onDismiss() } },
        sheetState = sheetState,
        containerColor = if (heading == null) IosColor.card else IosColor.background,
        shape = IosShape.sheet,
        // 不要库自带的状态栏留白（短面板顶部会多出一条空白），改成下面自己限制面板高度
        contentWindowInsets = { WindowInsets(0, 0, 0, 0) },
        // 拖拽条放进下面的内容里，面板高度才算得准
        dragHandle = null,
    ) {
        BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
            val density = LocalDensity.current
            val statusInset = WindowInsets.statusBars
            val statusTop = with(density) { statusInset.getTop(density).toDp() }
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    // 面板再高也只到状态栏下面：标题永远不会被状态栏挡住
                    .heightIn(max = (maxHeight - statusTop).coerceAtLeast(120.dp))
                    // 键盘和导航栏留白放在滚动区外面：键盘弹出时可视区直接缩小，输入框不会被挡住
                    .windowInsetsPadding(WindowInsets.ime.union(WindowInsets.navigationBars)),
            ) {
                Box(
                    modifier = Modifier
                        .align(Alignment.CenterHorizontally)
                        .padding(top = 10.dp, bottom = 4.dp)
                        .width(38.dp)
                        .height(5.dp)
                        .clip(RoundedCornerShape(3.dp))
                        .background(IosColor.separator),
                )
                if (heading != null) heading() else Text(
                    title, style = IosText.headline, color = IosColor.label, textAlign = TextAlign.Center,
                    modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp),
                )
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f, fill = false)
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = 18.dp)
                        .padding(bottom = if (onSave == null) 24.dp else 4.dp),
                ) {
                    content(close)
                }
                // 按钮独立于滚动区，键盘弹起后停留在键盘上方。
                if (onSave != null) {
                    val enabled = saveEnabled && !closing
                    val background by animateColorAsState(
                        if (enabled) IosColor.blueButton else IosColor.blueTint,
                        IosMotion.spec(durationMillis = 160), label = "saveFill",
                    )
                    Row(
                        Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 12.dp),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        IosTextButton(
                            "取消", { close(onDismiss) }, enabled = !closing, color = IosColor.label,
                            modifier = Modifier.height(52.dp).width(84.dp)
                                .background(if (heading == null) IosColor.fill else IosColor.card, IosShape.pill),
                        )
                        val ink = if (enabled) Color.White else IosColor.blueText.copy(alpha = 0.72f)
                        Row(
                            Modifier.weight(1f).height(52.dp)
                                .semantics { role = Role.Button; if (!enabled) disabled() }
                                .then(if (enabled) Modifier.iosClickable { onSave(close) } else Modifier)
                                .background(background, IosShape.pill),
                            horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Icon(Icons.Filled.Check, null, tint = ink, modifier = Modifier.size(21.dp))
                            Text("保存", style = IosText.headline, color = ink)
                        }
                    }
                }
            }
        }
    }
}

/**
 * iOS 开关：51×31 的全圆角轨道，开是系统绿、关是灰色，白色圆拇指带一点阴影。
 * 点一下就切，滑动 220ms；按下去整个开关缩一下，和 App 里其他按钮手感一致。
 */
@Composable
fun IosSwitch(
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
) {
    val progress by animateFloatAsState(
        targetValue = if (checked) 1f else 0f,
        animationSpec = IosMotion.spec(durationMillis = 220),
        label = "iosSwitch",
    )
    val density = LocalDensity.current
    val travelPx = with(density) { 20.dp.toPx() }
    Box(
        modifier = modifier
            .size(51.dp, 31.dp)
            .iosClickable(pressedScale = 0.96f) { onCheckedChange(!checked) }
            .semantics { role = Role.Switch; toggleableState = ToggleableState(checked) }
            .clip(IosShape.pill)
            .background(if (checked) IosColor.switchOn else IosColor.track),
        contentAlignment = Alignment.CenterStart,
    ) {
        Box(
            modifier = Modifier
                .padding(start = 2.dp)
                .offset { IntOffset((travelPx * progress).roundToInt(), 0) }
                .size(27.dp)
                .shadow(2.dp, CircleShape, clip = false)
                .clip(CircleShape)
                .background(Color.White),
        )
    }
}

/**
 * 空态：圆形灰底图标 + 一行标题 + 一段说明。「这里还没有东西」的地方都用它，看起来是一家的。
 */
@Composable
fun IosEmptyHint(
    icon: ImageVector,
    title: String,
    body: String? = null,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 24.dp, vertical = 22.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(
            modifier = Modifier
                .size(48.dp)
                .clip(CircleShape)
                .background(IosColor.fill),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = IosColor.tertiaryLabel,
                modifier = Modifier.size(24.dp),
            )
        }
        Text(
            text = title,
            style = IosText.subhead,
            color = IosColor.label,
            modifier = Modifier.padding(top = 12.dp),
        )
        if (body != null) {
            Text(
                text = body,
                style = IosText.footnote,
                color = IosColor.secondaryLabel,
                textAlign = TextAlign.Center,
                modifier = Modifier.padding(top = 4.dp),
            )
        }
    }
}

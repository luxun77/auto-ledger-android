package com.bookkeeping.app.ui.navigation

import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.filled.AccountBalanceWallet
import androidx.compose.material.icons.filled.PieChart
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.scale
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.navigation.NavDestination.Companion.hierarchy
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.bookkeeping.app.ui.screen.budget.BudgetScreen
import com.bookkeeping.app.ui.screen.settings.SettingsScreen
import com.bookkeeping.app.ui.screen.stats.StatsScreen
import com.bookkeeping.app.ui.screen.transactions.TransactionListScreen
import com.bookkeeping.app.ui.sound.UiSound
import com.bookkeeping.app.ui.theme.IosColor
import com.bookkeeping.app.ui.theme.IosMotion
import com.bookkeeping.app.ui.theme.IosShape
import com.bookkeeping.app.ui.theme.IosText
import kotlin.math.roundToInt

// 根 NavHost：底部标签切换（方案 A 的 iOS 风格标签栏）
@Composable
fun RootNavigation() {
    val navController = rememberNavController()
    val navBackStackEntry by navController.currentBackStackEntryAsState()
    val currentDestination = navBackStackEntry?.destination
    val context = LocalContext.current

    Scaffold(
        containerColor = IosColor.background,
        // 顶部状态栏留白统一由下面的 NavHost 处理（statusBarsPadding），
        // 这里关掉 Scaffold 自带的系统栏内边距，避免页面里再加一次变成双份
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        bottomBar = {
            IosTabBar(
                items = BottomNavItem.ALL,
                isSelected = { item ->
                    currentDestination?.hierarchy?.any { it.route == item.route } == true
                },
                onSelect = { item ->
                    // 只有真的换了标签才出声，重复点当前标签不响
                    val already = currentDestination?.hierarchy?.any { it.route == item.route } == true
                    if (already) return@IosTabBar
                    UiSound.play(context, UiSound.Kind.TAB)
                    navController.navigate(item.route) {
                        popUpTo(navController.graph.findStartDestination().id) { saveState = true }
                        launchSingleTop = true
                        restoreState = true
                    }
                },
            )
        },
    ) { innerPadding ->
        NavHost(
            navController = navController,
            startDestination = BottomNavItem.Transactions.route,
            modifier = Modifier.padding(innerPadding).statusBarsPadding(),
            // 标签页仅作短距离横移。方向根据所选标签确定，避免整页缩放。
            enterTransition = {
                tabEnter(tabDirection(initialState.destination.route, targetState.destination.route))
            },
            exitTransition = {
                tabExit(tabDirection(initialState.destination.route, targetState.destination.route))
            },
            popEnterTransition = { tabEnter(-1) },
            popExitTransition = { tabExit(-1) },
        ) {
            composable(BottomNavItem.Transactions.route) { TransactionListScreen() }
            composable(BottomNavItem.Stats.route) { StatsScreen() }
            composable(BottomNavItem.Budget.route) { BudgetScreen() }
            composable(BottomNavItem.Settings.route) { SettingsScreen() }
        }
    }
}

private fun tabIndexOf(route: String?): Int =
    BottomNavItem.ALL.indexOfFirst { it.route == route }.let { if (it < 0) 0 else it }

// 往右边的标签切是 +1，往左边切是 -1
private fun tabDirection(from: String?, to: String?): Int =
    if (tabIndexOf(to) >= tabIndexOf(from)) 1 else -1

private fun tabEnter(direction: Int): EnterTransition =
    fadeIn(IosMotion.spec(durationMillis = 185)) +
        slideInHorizontally(IosMotion.spec(durationMillis = 265)) { full -> direction * full / 14 }

private fun tabExit(direction: Int): ExitTransition =
    fadeOut(IosMotion.spec(durationMillis = 125)) +
        slideOutHorizontally(IosMotion.spec(durationMillis = 175)) { full -> -direction * full / 20 }

@Composable
private fun IosTabBar(
    items: List<BottomNavItem>,
    isSelected: (BottomNavItem) -> Boolean,
    onSelect: (BottomNavItem) -> Unit,
) {
    val activeIndex = items.indexOfFirst(isSelected).coerceAtLeast(0)
    val index by animateFloatAsState(
        activeIndex.toFloat(), spring(dampingRatio = 0.83f, stiffness = 500f), label = "tabSelection",
    )
    BoxWithConstraints(
        Modifier.navigationBarsPadding().padding(horizontal = 14.dp, vertical = 7.dp)
            .fillMaxWidth()
            .shadow(7.dp, IosShape.pill, ambientColor = Color(0x3425436C), spotColor = Color(0x30223E67))
            .background(IosColor.tabBar, IosShape.pill)
            .border(1.dp, Color.White.copy(alpha = 0.20f), IosShape.pill)
            .padding(5.dp),
    ) {
        val width = maxWidth / items.size
        Box(
            Modifier.offset { IntOffset((width.toPx() * index).roundToInt(), 0) }
                .width(width).height(51.dp).background(IosColor.blueTint, IosShape.pill)
        )
        Row(Modifier.fillMaxWidth().selectableGroup()) {
            items.forEachIndexed { i, item ->
                val selected = activeIndex == i
                val tint by animateColorAsState(
                    if (selected) IosColor.blueText else IosColor.secondaryLabel,
                    IosMotion.spec(durationMillis = 165), label = "tabColor",
                )
                val scale by animateFloatAsState(
                    if (selected) 1.06f else 0.96f,
                    spring(dampingRatio = 0.62f, stiffness = 520f), label = "tabIcon",
                )
                Column(
                    Modifier.weight(1f).height(51.dp)
                        .selectable(selected, interactionSource = remember { MutableInteractionSource() },
                            indication = null, role = Role.Tab, onClick = { onSelect(item) }),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center,
                ) {
                    Icon(item.icon, null, tint = tint, modifier = Modifier.size(23.dp)
                        .graphicsLayer { scaleX = scale; scaleY = scale })
                    Text(item.label, style = IosText.caption, color = tint,
                        modifier = Modifier.padding(top = 2.dp), maxLines = 1)
                }
            }
        }
    }
}

private sealed class BottomNavItem(val route: String, val label: String, val icon: ImageVector) {
    data object Transactions : BottomNavItem("transactions", "账单", Icons.AutoMirrored.Filled.List)
    data object Stats : BottomNavItem("stats", "统计", Icons.Filled.PieChart)
    data object Budget : BottomNavItem("budget", "预算", Icons.Filled.AccountBalanceWallet)
    data object Settings : BottomNavItem("settings", "设置", Icons.Filled.Settings)

    companion object {
        val ALL = listOf(Transactions, Stats, Budget, Settings)
    }
}

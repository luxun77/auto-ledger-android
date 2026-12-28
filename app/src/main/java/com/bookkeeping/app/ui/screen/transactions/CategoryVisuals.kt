package com.bookkeeping.app.ui.screen.transactions

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Bolt
import androidx.compose.material.icons.filled.Category
import androidx.compose.material.icons.filled.DirectionsBus
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.LocalHospital
import androidx.compose.material.icons.filled.Movie
import androidx.compose.material.icons.filled.Payments
import androidx.compose.material.icons.filled.Restaurant
import androidx.compose.material.icons.filled.LocalCafe
import androidx.compose.material.icons.filled.School
import androidx.compose.material.icons.filled.ShoppingBag
import androidx.compose.material.icons.automirrored.filled.ShowChart
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import com.bookkeeping.app.data.local.entity.TransactionCategory

/**
 * 每个分类的图标和主色。列表里用圆形底色 + 图标代替纯文字，扫一眼就能分清。
 */
data class CategoryVisual(val icon: ImageVector, val color: Color)

fun categoryVisual(category: TransactionCategory): CategoryVisual = when (category) {
    TransactionCategory.FOOD -> CategoryVisual(Icons.Filled.Restaurant, Color(0xFFEE8237))
    TransactionCategory.SNACK_DRINK -> CategoryVisual(Icons.Filled.LocalCafe, Color(0xFFAD618E))
    TransactionCategory.TRANSPORT -> CategoryVisual(Icons.Filled.DirectionsBus, Color(0xFF3B82F6))
    TransactionCategory.SHOPPING -> CategoryVisual(Icons.Filled.ShoppingBag, Color(0xFF875CE4))
    TransactionCategory.ENTERTAINMENT -> CategoryVisual(Icons.Filled.Movie, Color(0xFFE94E78))
    TransactionCategory.HOUSING -> CategoryVisual(Icons.Filled.Home, Color(0xFF14B8A6))
    TransactionCategory.UTILITIES -> CategoryVisual(Icons.Filled.Bolt, Color(0xFFF59E0B))
    TransactionCategory.HEALTH -> CategoryVisual(Icons.Filled.LocalHospital, Color(0xFFEF4444))
    TransactionCategory.EDUCATION -> CategoryVisual(Icons.Filled.School, Color(0xFF6366F1))
    TransactionCategory.SALARY -> CategoryVisual(Icons.Filled.Payments, Color(0xFF22C55E))
    TransactionCategory.TRANSFER -> CategoryVisual(Icons.AutoMirrored.Filled.Send, Color(0xFF64748B))
    TransactionCategory.INVESTMENT -> CategoryVisual(Icons.AutoMirrored.Filled.ShowChart, Color(0xFF0EA5E9))
    TransactionCategory.OTHER -> CategoryVisual(Icons.Filled.Category, Color(0xFF78716C))
}

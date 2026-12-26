package com.example.snapledger.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import kotlin.math.abs
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

private val customCategoryPalette = listOf(
    Color(0xFF0EA5E9),
    Color(0xFF14B8A6),
    Color(0xFFF97316),
    Color(0xFFEC4899),
    Color(0xFF8B5CF6),
    Color(0xFF6366F1),
    Color(0xFF22C55E),
    Color(0xFFEAB308)
)

fun categoryAccentColor(category: String): Color = when {
    category == "餐饮" -> Color(0xFFEF4444)
    category == "交通" -> Color(0xFF3B82F6)
    category == "住房" -> Color(0xFFF59E0B)
    category == "购物" -> Color(0xFF10B981)
    category == "娱乐" -> Color(0xFF8B5CF6)
    category == "通讯" -> Color(0xFF06B6D4)
    category == "医疗" -> Color(0xFFF43F5E)
    category == "教育" -> Color(0xFF6366F1)
    category == "投资" -> Color(0xFF16A34A)
    category == "工资" -> Color(0xFF10B981)
    category == "奖金" -> Color(0xFFF59E0B)
    category == "副业" -> Color(0xFF06B6D4)
    category == "其它收入" -> Color(0xFF10B981)
    category.contains("宠物") || category.contains("猫") || category.contains("狗") -> Color(0xFFF97316)
    category.contains("健身") || category.contains("运动") -> Color(0xFF0EA5E9)
    category.contains("奶茶") || category.contains("咖啡") || category.contains("茶") -> Color(0xFFD97706)
    category.contains("育儿") || category.contains("宝宝") || category.contains("母婴") -> Color(0xFFEC4899)
    category.contains("护肤") || category.contains("美容") || category.contains("理发") -> Color(0xFFA855F7)
    category.contains("旅行") || category.contains("旅游") -> Color(0xFF06B6D4)
    category.contains("数码") || category.contains("电子") -> Color(0xFF475569)
    category.contains("人情") || category.contains("礼物") || category.contains("红包") -> Color(0xFFEF4444)
    else -> customCategoryPalette[abs(category.hashCode()) % customCategoryPalette.size]
}

private fun categoryIcon(category: String, merchant: String): ImageVector = when {
    category == "餐饮" -> if (merchant.contains("咖啡") || merchant.contains("库迪") || merchant.contains("茶") || merchant.contains("瑞幸") || merchant.contains("星巴克")) {
        AppIcons.LocalCafe
    } else {
        AppIcons.Restaurant
    }
    category == "交通" -> AppIcons.DirectionsCar
    category == "住房" -> AppIcons.Home
    category == "购物" -> AppIcons.ShoppingBag
    category == "娱乐" -> AppIcons.SportsEsports
    category == "通讯" -> AppIcons.Smartphone
    category == "医疗" -> AppIcons.MedicalServices
    category == "教育" -> AppIcons.School
    category == "投资" -> AppIcons.TrendingUp
    category == "工资" -> AppIcons.Payments
    category == "奖金" -> AppIcons.CardGiftcard
    category == "副业" -> AppIcons.Work
    category == "其它收入" -> AppIcons.AccountBalanceWallet
    category.contains("宠物") || category.contains("猫") || category.contains("狗") -> AppIcons.Pets
    category.contains("健身") || category.contains("运动") -> AppIcons.FitnessCenter
    category.contains("奶茶") || category.contains("咖啡") || category.contains("茶") -> AppIcons.LocalCafe
    category.contains("育儿") || category.contains("宝宝") || category.contains("母婴") -> AppIcons.ChildCare
    category.contains("护肤") || category.contains("美容") || category.contains("理发") -> AppIcons.Spa
    category.contains("旅行") || category.contains("旅游") -> AppIcons.Flight
    category.contains("数码") || category.contains("电子") -> AppIcons.Devices
    category.contains("人情") || category.contains("礼物") || category.contains("红包") -> AppIcons.CardGiftcard
    else -> AppIcons.Label
}

@Composable
fun CategoryIconBadge(
    category: String,
    merchant: String = "",
    size: Dp = 36.dp,
    modifier: Modifier = Modifier
) {
    val accent = categoryAccentColor(category)
    Box(
        modifier = modifier
            .size(size)
            .clip(CircleShape)
            .background(accent.copy(alpha = 0.11f)),
        contentAlignment = Alignment.Center
    ) {
        Icon(
            imageVector = categoryIcon(category, merchant),
            contentDescription = category,
            tint = accent,
            modifier = Modifier.size(size * 0.54f)
        )
    }
}

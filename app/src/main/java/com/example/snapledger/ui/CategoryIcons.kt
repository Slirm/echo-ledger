package com.example.snapledger.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.VectorGroup
import androidx.compose.ui.graphics.vector.VectorPath
import androidx.compose.ui.graphics.vector.toPath
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.abs

data class CategoryVisualStyle(
    val bgTopLeft: Color,
    val bgBottomRight: Color,
    val primary: Color,
    val secondary: Color
)

private val customCategoryStyles = listOf(
    CategoryVisualStyle(Color(0xFFF0F9FF), Color(0x8C7DD3FC), Color(0xFF0369A1), Color(0xFF38BDF8)),
    CategoryVisualStyle(Color(0xFFF0FDFA), Color(0x8C5EEAD4), Color(0xFF0F766E), Color(0xFF2DD4BF)),
    CategoryVisualStyle(Color(0xFFFFF7ED), Color(0x8CFDBA74), Color(0xFFC2410C), Color(0xFFFB923C)),
    CategoryVisualStyle(Color(0xFFFDF2F8), Color(0x8CF9A8D4), Color(0xFFBE185D), Color(0xFFF472B6)),
    CategoryVisualStyle(Color(0xFFF5F3FF), Color(0x8CC4B5FD), Color(0xFF6D28D9), Color(0xFFA78BFA)),
    CategoryVisualStyle(Color(0xFFEEF2FF), Color(0x8CA5B4FC), Color(0xFF4338CA), Color(0xFF818CF8)),
    CategoryVisualStyle(Color(0xFFF0FDF4), Color(0x8C86EFAC), Color(0xFF15803D), Color(0xFF4ADE80)),
    CategoryVisualStyle(Color(0xFFFEFCE8), Color(0x8CFDE047), Color(0xFFA16207), Color(0xFFFACC15))
)

fun categoryVisualStyle(category: String): CategoryVisualStyle = when {
    category == "餐饮" -> CategoryVisualStyle(
        bgTopLeft = Color(0xFFFFF1F2),
        bgBottomRight = Color(0x8CFECDD3),
        primary = Color(0xFFE11D48),
        secondary = Color(0xFFFB7185)
    )
    category == "饮料" || category.contains("奶茶") || category.contains("咖啡") || category.contains("茶") || category.contains("饮") -> CategoryVisualStyle(
        bgTopLeft = Color(0xFFFFFBEB),
        bgBottomRight = Color(0x8CFDE68A),
        primary = Color(0xFFB45309),
        secondary = Color(0xFFF59E0B)
    )
    category == "交通" -> CategoryVisualStyle(
        bgTopLeft = Color(0xFFEFF6FF),
        bgBottomRight = Color(0x8CBFDBFE),
        primary = Color(0xFF1D4ED8),
        secondary = Color(0xFF60A5FA)
    )
    category == "住房" -> CategoryVisualStyle(
        bgTopLeft = Color(0xFFFFF7ED),
        bgBottomRight = Color(0x8CFED7AA),
        primary = Color(0xFFD97706),
        secondary = Color(0xFFFBBF24)
    )
    category == "购物" -> CategoryVisualStyle(
        bgTopLeft = Color(0xFFECFDF5),
        bgBottomRight = Color(0x8CA7F3D0),
        primary = Color(0xFF047857),
        secondary = Color(0xFF10B981)
    )
    category == "娱乐" -> CategoryVisualStyle(
        bgTopLeft = Color(0xFFF5F3FF),
        bgBottomRight = Color(0x8CDDD6FE),
        primary = Color(0xFF6D28D9),
        secondary = Color(0xFFA78BFA)
    )
    category == "通讯" -> CategoryVisualStyle(
        bgTopLeft = Color(0xFFECFEFF),
        bgBottomRight = Color(0x8CA5F3FC),
        primary = Color(0xFF0E7490),
        secondary = Color(0xFF22D3EE)
    )
    category == "医疗" -> CategoryVisualStyle(
        bgTopLeft = Color(0xFFFFF1F2),
        bgBottomRight = Color(0x8CFECDD3),
        primary = Color(0xFFBE123C),
        secondary = Color(0xFFFB7185)
    )
    category == "教育" -> CategoryVisualStyle(
        bgTopLeft = Color(0xFFEEF2FF),
        bgBottomRight = Color(0x8CC7D2FE),
        primary = Color(0xFF4338CA),
        secondary = Color(0xFF818CF8)
    )
    category == "投资" -> CategoryVisualStyle(
        bgTopLeft = Color(0xFFF0FDF4),
        bgBottomRight = Color(0x8CBBF7D0),
        primary = Color(0xFF15803D),
        secondary = Color(0xFF4ADE80)
    )
    category == "工资" || category == "其它收入" -> CategoryVisualStyle(
        bgTopLeft = Color(0xFFECFDF5),
        bgBottomRight = Color(0x8CA7F3D0),
        primary = Color(0xFF059669),
        secondary = Color(0xFF34D399)
    )
    category == "奖金" -> CategoryVisualStyle(
        bgTopLeft = Color(0xFFFFFBEB),
        bgBottomRight = Color(0x8CFDE68A),
        primary = Color(0xFFD97706),
        secondary = Color(0xFFFBBF24)
    )
    category == "副业" -> CategoryVisualStyle(
        bgTopLeft = Color(0xFFECFEFF),
        bgBottomRight = Color(0x8CA5F3FC),
        primary = Color(0xFF0891B2),
        secondary = Color(0xFF22D3EE)
    )
    category.contains("宠物") || category.contains("猫") || category.contains("狗") -> CategoryVisualStyle(
        bgTopLeft = Color(0xFFFFF7ED),
        bgBottomRight = Color(0x8CFED7AA),
        primary = Color(0xFFEA580C),
        secondary = Color(0xFFFB923C)
    )
    category.contains("健身") || category.contains("运动") -> CategoryVisualStyle(
        bgTopLeft = Color(0xFFF0F9FF),
        bgBottomRight = Color(0x8CBAE6FD),
        primary = Color(0xFF0284C7),
        secondary = Color(0xFF38BDF8)
    )
    category.contains("育儿") || category.contains("宝宝") || category.contains("母婴") -> CategoryVisualStyle(
        bgTopLeft = Color(0xFFFDF2F8),
        bgBottomRight = Color(0x8CFBCFE8),
        primary = Color(0xFFDB2777),
        secondary = Color(0xFFF472B6)
    )
    category.contains("护肤") || category.contains("美容") || category.contains("理发") -> CategoryVisualStyle(
        bgTopLeft = Color(0xFFFAF5FF),
        bgBottomRight = Color(0x8CE9D5FF),
        primary = Color(0xFF9333EA),
        secondary = Color(0xFFC084FC)
    )
    category.contains("旅行") || category.contains("旅游") -> CategoryVisualStyle(
        bgTopLeft = Color(0xFFECFEFF),
        bgBottomRight = Color(0x8CA5F3FC),
        primary = Color(0xFF0891B2),
        secondary = Color(0xFF38BDF8)
    )
    category.contains("数码") || category.contains("电子") -> CategoryVisualStyle(
        bgTopLeft = Color(0xFFF1F5F9),
        bgBottomRight = Color(0x8CCBD5E1),
        primary = Color(0xFF334155),
        secondary = Color(0xFF64748B)
    )
    category.contains("人情") || category.contains("礼物") || category.contains("红包") -> CategoryVisualStyle(
        bgTopLeft = Color(0xFFFFF1F2),
        bgBottomRight = Color(0x8CFECDD3),
        primary = Color(0xFFE11D48),
        secondary = Color(0xFFFB7185)
    )
    else -> customCategoryStyles[abs(category.hashCode()) % customCategoryStyles.size]
}

fun categoryAccentColor(category: String): Color = categoryVisualStyle(category).primary

fun categoryIcon(category: String, merchant: String = ""): ImageVector = when {
    category == "饮料" -> SolarCategoryIcons.Beverage
    category == "餐饮" -> if (merchant.contains("咖啡") || merchant.contains("库迪") || merchant.contains("茶") || merchant.contains("瑞幸") || merchant.contains("星巴克") || merchant.contains("luckin", ignoreCase = true)) {
        SolarCategoryIcons.Beverage
    } else {
        SolarCategoryIcons.Dining
    }
    category == "交通" -> SolarCategoryIcons.Transit
    category == "住房" -> SolarCategoryIcons.Home
    category == "购物" -> SolarCategoryIcons.Shopping
    category == "娱乐" -> SolarCategoryIcons.Gaming
    category == "通讯" -> SolarCategoryIcons.Phone
    category == "医疗" -> SolarCategoryIcons.Medical
    category == "教育" -> SolarCategoryIcons.Education
    category == "投资" -> SolarCategoryIcons.Invest
    category == "工资" -> SolarCategoryIcons.Salary
    category == "奖金" -> SolarCategoryIcons.Bonus
    category == "副业" -> SolarCategoryIcons.SideJob
    category == "其它收入" -> SolarCategoryIcons.Wallet
    category.contains("宠物") || category.contains("猫") || category.contains("狗") -> SolarCategoryIcons.Pets
    category.contains("健身") || category.contains("运动") -> SolarCategoryIcons.Fitness
    category.contains("奶茶") || category.contains("咖啡") || category.contains("茶") || category.contains("饮") -> SolarCategoryIcons.Beverage
    category.contains("育儿") || category.contains("宝宝") || category.contains("母婴") -> SolarCategoryIcons.Baby
    category.contains("护肤") || category.contains("美容") || category.contains("理发") -> SolarCategoryIcons.Beauty
    category.contains("旅行") || category.contains("旅游") -> SolarCategoryIcons.Travel
    category.contains("数码") || category.contains("电子") -> SolarCategoryIcons.Digital
    category.contains("人情") || category.contains("礼物") || category.contains("红包") -> SolarCategoryIcons.Bonus
    else -> SolarCategoryIcons.Other
}

private data class ParsedVectorLayer(
    val path: Path,
    val isSecondary: Boolean
)

private fun extractDuotoneLayers(vector: ImageVector): List<ParsedVectorLayer> {
    val result = mutableListOf<ParsedVectorLayer>()
    fun walk(group: VectorGroup) {
        for (i in 0 until group.size) {
            when (val node = group[i]) {
                is VectorPath -> {
                    val p = node.pathData.toPath().apply { fillType = node.pathFillType }
                    result.add(ParsedVectorLayer(p, isSecondary = node.fillAlpha < 0.9f))
                }
                is VectorGroup -> walk(node)
            }
        }
    }
    walk(vector.root)
    return result
}

@Composable
private fun DuotoneVectorIcon(
    vector: ImageVector,
    primary: Color,
    secondary: Color,
    modifier: Modifier = Modifier
) {
    val layers = remember(vector) { extractDuotoneLayers(vector) }
    Canvas(modifier = modifier) {
        val vw = vector.viewportWidth.takeIf { it > 0f } ?: 24f
        val vh = vector.viewportHeight.takeIf { it > 0f } ?: 24f
        val scale = minOf(size.width / vw, size.height / vh)
        val dx = (size.width - vw * scale) / 2f
        val dy = (size.height - vh * scale) / 2f
        withTransform({
            translate(left = dx, top = dy)
            scale(scaleX = scale, scaleY = scale, pivot = androidx.compose.ui.geometry.Offset.Zero)
        }) {
            for (layer in layers) {
                drawPath(
                    path = layer.path,
                    color = if (layer.isSecondary) secondary.copy(alpha = 0.80f) else primary
                )
            }
        }
    }
}

@Composable
fun CategoryIconBadge(
    category: String,
    merchant: String = "",
    size: Dp = 36.dp,
    modifier: Modifier = Modifier
) {
    val style = categoryVisualStyle(category)
    val shape = RoundedCornerShape(size * 0.34f)
    val glassBrush = Brush.linearGradient(
        colors = listOf(style.bgTopLeft, style.bgBottomRight)
    )
    val highlightRim = Brush.linearGradient(
        colors = listOf(
            Color.White.copy(alpha = 0.92f),
            Color.White.copy(alpha = 0.25f)
        )
    )
    Box(
        modifier = modifier
            .size(size)
            .shadow(
                elevation = 2.5.dp,
                shape = shape,
                ambientColor = style.primary.copy(alpha = 0.14f),
                spotColor = style.primary.copy(alpha = 0.20f)
            )
            .clip(shape)
            .background(glassBrush)
            .border(1.dp, highlightRim, shape),
        contentAlignment = Alignment.Center
    ) {
        DuotoneVectorIcon(
            vector = categoryIcon(category, merchant),
            primary = style.primary,
            secondary = style.secondary,
            modifier = Modifier.size(size * 0.56f)
        )
    }
}

@Composable
fun CategorySelectorGrid(
    categories: List<String>,
    selectedCategory: String,
    onSelect: (String) -> Unit,
    badgeSize: Dp = 38.dp,
    ringSize: Dp = 46.dp,
    rowSpacing: Dp = 14.dp,
    modifier: Modifier = Modifier
) {
    val ringShape = RoundedCornerShape(ringSize * 0.35f)
    Column(
        modifier = modifier,
        verticalArrangement = Arrangement.spacedBy(rowSpacing)
    ) {
        for (rowCats in categories.chunked(5)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceEvenly
            ) {
                for (cat in rowCats) {
                    val selected = selectedCategory == cat
                    val accent = categoryAccentColor(cat)
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(12.dp))
                            .clickable { onSelect(cat) }
                            .padding(vertical = 4.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(5.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(ringSize)
                                .clip(ringShape)
                                .then(
                                    if (selected) {
                                        Modifier
                                            .background(accent.copy(alpha = 0.08f))
                                            .border(1.8.dp, accent.copy(alpha = 0.42f), ringShape)
                                    } else Modifier
                                ),
                            contentAlignment = Alignment.Center
                        ) {
                            CategoryIconBadge(category = cat, size = badgeSize)
                        }
                        Text(
                            text = cat,
                            style = MaterialTheme.typography.labelSmall.copy(fontSize = 11.5.sp),
                            fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal,
                            color = if (selected) accent else EmeraldTokens.TextSecondary
                        )
                    }
                }
                repeat((5 - rowCats.size).coerceAtLeast(0)) {
                    Spacer(Modifier.weight(1f))
                }
            }
        }
    }
}

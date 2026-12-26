package com.example.snapledger.ui

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.PathBuilder
import androidx.compose.ui.graphics.vector.path
import androidx.compose.ui.unit.dp

/**
 * 本地精简图标库（仅保留项目当前实际用到的 33 个 Material Rounded 矢量图标）。
 *
 * 已移除体量庞大的 `androidx.compose.material:material-icons-extended` 整包依赖以显著加快编译与 R8 打包速度。
 *
 * 以后如需新增图标，可按以下任一方式直接获取：
 * 1. 访问 Google 官方 Material Symbols（https://fonts.google.com/icons，风格选 Rounded），
 *    直接下载 Android Vector XML 放进 `app/src/main/res/drawable/` 后通过 `painterResource` 使用；
 * 2. 或在 `app/build.gradle.kts` 临时加回 `androidx.compose.material:material-icons-extended`，
 *    从本地 Gradle 缓存的 `material-icons-extended-*-sources.jar` 中复制对应图标的 `materialPath` 代码粘贴到本文件后再移除依赖。
 */
object AppIcons {

    private inline fun roundedIcon(
        name: String,
        autoMirror: Boolean = false,
        block: ImageVector.Builder.() -> ImageVector.Builder
    ): ImageVector = ImageVector.Builder(
        name = name,
        defaultWidth = 24.dp,
        defaultHeight = 24.dp,
        viewportWidth = 24f,
        viewportHeight = 24f,
        autoMirror = autoMirror
    ).block().build()

    private inline fun ImageVector.Builder.materialPath(
        fillAlpha: Float = 1f,
        strokeAlpha: Float = 1f,
        pathFillType: PathFillType = PathFillType.NonZero,
        pathBuilder: PathBuilder.() -> Unit
    ): ImageVector.Builder = path(
        fill = SolidColor(Color.Black),
        fillAlpha = fillAlpha,
        stroke = null,
        strokeAlpha = strokeAlpha,
        strokeLineWidth = 1f,
        strokeLineCap = StrokeCap.Butt,
        strokeLineJoin = StrokeJoin.Bevel,
        strokeLineMiter = 1f,
        pathFillType = pathFillType,
        pathBuilder = pathBuilder
    )

    val ArrowBack: ImageVector by lazy {
        roundedIcon("ArrowBack", autoMirror = true) {
        materialPath {
        moveTo(19.0f, 11.0f)
        horizontalLineTo(7.83f)
        lineToRelative(4.88f, -4.88f)
        curveToRelative(0.39f, -0.39f, 0.39f, -1.03f, 0.0f, -1.42f)
        curveToRelative(-0.39f, -0.39f, -1.02f, -0.39f, -1.41f, 0.0f)
        lineToRelative(-6.59f, 6.59f)
        curveToRelative(-0.39f, 0.39f, -0.39f, 1.02f, 0.0f, 1.41f)
        lineToRelative(6.59f, 6.59f)
        curveToRelative(0.39f, 0.39f, 1.02f, 0.39f, 1.41f, 0.0f)
        curveToRelative(0.39f, -0.39f, 0.39f, -1.02f, 0.0f, -1.41f)
        lineTo(7.83f, 13.0f)
        horizontalLineTo(19.0f)
        curveToRelative(0.55f, 0.0f, 1.0f, -0.45f, 1.0f, -1.0f)
        reflectiveCurveToRelative(-0.45f, -1.0f, -1.0f, -1.0f)
        close()
        }
        }
    }

    val MenuBook: ImageVector by lazy {
        roundedIcon("MenuBook", autoMirror = true) {
        materialPath {
        moveTo(17.5f, 4.5f)
        curveToRelative(-1.95f, 0.0f, -4.05f, 0.4f, -5.5f, 1.5f)
        curveToRelative(-1.45f, -1.1f, -3.55f, -1.5f, -5.5f, -1.5f)
        curveToRelative(-1.45f, 0.0f, -2.99f, 0.22f, -4.28f, 0.79f)
        curveTo(1.49f, 5.62f, 1.0f, 6.33f, 1.0f, 7.14f)
        lineToRelative(0.0f, 11.28f)
        curveToRelative(0.0f, 1.3f, 1.22f, 2.26f, 2.48f, 1.94f)
        curveTo(4.46f, 20.11f, 5.5f, 20.0f, 6.5f, 20.0f)
        curveToRelative(1.56f, 0.0f, 3.22f, 0.26f, 4.56f, 0.92f)
        curveToRelative(0.6f, 0.3f, 1.28f, 0.3f, 1.87f, 0.0f)
        curveToRelative(1.34f, -0.67f, 3.0f, -0.92f, 4.56f, -0.92f)
        curveToRelative(1.0f, 0.0f, 2.04f, 0.11f, 3.02f, 0.36f)
        curveToRelative(1.26f, 0.33f, 2.48f, -0.63f, 2.48f, -1.94f)
        lineToRelative(0.0f, -11.28f)
        curveToRelative(0.0f, -0.81f, -0.49f, -1.52f, -1.22f, -1.85f)
        curveTo(20.49f, 4.72f, 18.95f, 4.5f, 17.5f, 4.5f)
        close()
        moveTo(21.0f, 17.23f)
        curveToRelative(0.0f, 0.63f, -0.58f, 1.09f, -1.2f, 0.98f)
        curveToRelative(-0.75f, -0.14f, -1.53f, -0.2f, -2.3f, -0.2f)
        curveToRelative(-1.7f, 0.0f, -4.15f, 0.65f, -5.5f, 1.5f)
        verticalLineTo(8.0f)
        curveToRelative(1.35f, -0.85f, 3.8f, -1.5f, 5.5f, -1.5f)
        curveToRelative(0.92f, 0.0f, 1.83f, 0.09f, 2.7f, 0.28f)
        curveToRelative(0.46f, 0.1f, 0.8f, 0.51f, 0.8f, 0.98f)
        verticalLineTo(17.23f)
        close()
        }
        materialPath {
        moveTo(13.98f, 11.01f)
        curveToRelative(-0.32f, 0.0f, -0.61f, -0.2f, -0.71f, -0.52f)
        curveToRelative(-0.13f, -0.39f, 0.09f, -0.82f, 0.48f, -0.94f)
        curveToRelative(1.54f, -0.5f, 3.53f, -0.66f, 5.36f, -0.45f)
        curveToRelative(0.41f, 0.05f, 0.71f, 0.42f, 0.66f, 0.83f)
        curveToRelative(-0.05f, 0.41f, -0.42f, 0.71f, -0.83f, 0.66f)
        curveToRelative(-1.62f, -0.19f, -3.39f, -0.04f, -4.73f, 0.39f)
        curveTo(14.13f, 10.99f, 14.05f, 11.01f, 13.98f, 11.01f)
        close()
        }
        materialPath {
        moveTo(13.98f, 13.67f)
        curveToRelative(-0.32f, 0.0f, -0.61f, -0.2f, -0.71f, -0.52f)
        curveToRelative(-0.13f, -0.39f, 0.09f, -0.82f, 0.48f, -0.94f)
        curveToRelative(1.53f, -0.5f, 3.53f, -0.66f, 5.36f, -0.45f)
        curveToRelative(0.41f, 0.05f, 0.71f, 0.42f, 0.66f, 0.83f)
        curveToRelative(-0.05f, 0.41f, -0.42f, 0.71f, -0.83f, 0.66f)
        curveToRelative(-1.62f, -0.19f, -3.39f, -0.04f, -4.73f, 0.39f)
        curveTo(14.13f, 13.66f, 14.05f, 13.67f, 13.98f, 13.67f)
        close()
        }
        materialPath {
        moveTo(13.98f, 16.33f)
        curveToRelative(-0.32f, 0.0f, -0.61f, -0.2f, -0.71f, -0.52f)
        curveToRelative(-0.13f, -0.39f, 0.09f, -0.82f, 0.48f, -0.94f)
        curveToRelative(1.53f, -0.5f, 3.53f, -0.66f, 5.36f, -0.45f)
        curveToRelative(0.41f, 0.05f, 0.71f, 0.42f, 0.66f, 0.83f)
        curveToRelative(-0.05f, 0.41f, -0.42f, 0.7f, -0.83f, 0.66f)
        curveToRelative(-1.62f, -0.19f, -3.39f, -0.04f, -4.73f, 0.39f)
        curveTo(14.13f, 16.32f, 14.05f, 16.33f, 13.98f, 16.33f)
        close()
        }
        }
    }

    val ReceiptLong: ImageVector by lazy {
        roundedIcon("ReceiptLong", autoMirror = true) {
        materialPath {
        moveTo(14.0f, 9.0f)
        horizontalLineToRelative(-4.0f)
        curveTo(9.45f, 9.0f, 9.0f, 8.55f, 9.0f, 8.0f)
        verticalLineToRelative(0.0f)
        curveToRelative(0.0f, -0.55f, 0.45f, -1.0f, 1.0f, -1.0f)
        horizontalLineToRelative(4.0f)
        curveToRelative(0.55f, 0.0f, 1.0f, 0.45f, 1.0f, 1.0f)
        verticalLineToRelative(0.0f)
        curveTo(15.0f, 8.55f, 14.55f, 9.0f, 14.0f, 9.0f)
        close()
        }
        materialPath {
        moveTo(14.0f, 12.0f)
        horizontalLineToRelative(-4.0f)
        curveToRelative(-0.55f, 0.0f, -1.0f, -0.45f, -1.0f, -1.0f)
        verticalLineToRelative(0.0f)
        curveToRelative(0.0f, -0.55f, 0.45f, -1.0f, 1.0f, -1.0f)
        horizontalLineToRelative(4.0f)
        curveToRelative(0.55f, 0.0f, 1.0f, 0.45f, 1.0f, 1.0f)
        verticalLineToRelative(0.0f)
        curveTo(15.0f, 11.55f, 14.55f, 12.0f, 14.0f, 12.0f)
        close()
        }
        materialPath {
        moveTo(19.5f, 3.5f)
        lineTo(18.0f, 2.0f)
        lineToRelative(-1.5f, 1.5f)
        lineTo(15.0f, 2.0f)
        lineToRelative(-1.5f, 1.5f)
        lineTo(12.0f, 2.0f)
        lineToRelative(-1.5f, 1.5f)
        lineTo(9.0f, 2.0f)
        lineTo(7.5f, 3.5f)
        lineTo(6.0f, 2.0f)
        verticalLineToRelative(14.0f)
        horizontalLineTo(4.0f)
        curveToRelative(-0.55f, 0.0f, -1.0f, 0.45f, -1.0f, 1.0f)
        verticalLineToRelative(2.0f)
        curveToRelative(0.0f, 1.66f, 1.34f, 3.0f, 3.0f, 3.0f)
        horizontalLineToRelative(12.0f)
        curveToRelative(1.66f, 0.0f, 3.0f, -1.34f, 3.0f, -3.0f)
        verticalLineTo(2.0f)
        lineTo(19.5f, 3.5f)
        close()
        moveTo(15.0f, 20.0f)
        horizontalLineTo(6.0f)
        curveToRelative(-0.55f, 0.0f, -1.0f, -0.45f, -1.0f, -1.0f)
        verticalLineToRelative(-1.0f)
        horizontalLineToRelative(3.0f)
        horizontalLineToRelative(4.0f)
        horizontalLineToRelative(3.0f)
        verticalLineTo(20.0f)
        close()
        moveTo(19.0f, 19.0f)
        curveToRelative(0.0f, 0.55f, -0.45f, 1.0f, -1.0f, 1.0f)
        reflectiveCurveToRelative(-1.0f, -0.45f, -1.0f, -1.0f)
        verticalLineToRelative(-2.0f)
        curveToRelative(0.0f, -0.55f, -0.45f, -1.0f, -1.0f, -1.0f)
        horizontalLineToRelative(-2.0f)
        horizontalLineToRelative(-2.0f)
        horizontalLineTo(8.0f)
        verticalLineTo(5.0f)
        horizontalLineToRelative(11.0f)
        verticalLineTo(19.0f)
        close()
        }
        materialPath {
        moveTo(17.0f, 8.0f)
        moveToRelative(-1.0f, 0.0f)
        arcToRelative(1.0f, 1.0f, 0.0f, true, true, 2.0f, 0.0f)
        arcToRelative(1.0f, 1.0f, 0.0f, true, true, -2.0f, 0.0f)
        }
        materialPath {
        moveTo(17.0f, 11.0f)
        moveToRelative(-1.0f, 0.0f)
        arcToRelative(1.0f, 1.0f, 0.0f, true, true, 2.0f, 0.0f)
        arcToRelative(1.0f, 1.0f, 0.0f, true, true, -2.0f, 0.0f)
        }
        }
    }

    val TrendingUp: ImageVector by lazy {
        roundedIcon("TrendingUp", autoMirror = true) {
        materialPath {
        moveTo(16.85f, 6.85f)
        lineToRelative(1.44f, 1.44f)
        lineToRelative(-4.88f, 4.88f)
        lineToRelative(-3.29f, -3.29f)
        curveToRelative(-0.39f, -0.39f, -1.02f, -0.39f, -1.41f, 0.0f)
        lineToRelative(-6.0f, 6.01f)
        curveToRelative(-0.39f, 0.39f, -0.39f, 1.02f, 0.0f, 1.41f)
        curveToRelative(0.39f, 0.39f, 1.02f, 0.39f, 1.41f, 0.0f)
        lineTo(9.41f, 12.0f)
        lineToRelative(3.29f, 3.29f)
        curveToRelative(0.39f, 0.39f, 1.02f, 0.39f, 1.41f, 0.0f)
        lineToRelative(5.59f, -5.58f)
        lineToRelative(1.44f, 1.44f)
        curveToRelative(0.31f, 0.31f, 0.85f, 0.09f, 0.85f, -0.35f)
        verticalLineTo(6.5f)
        curveToRelative(0.01f, -0.28f, -0.21f, -0.5f, -0.49f, -0.5f)
        horizontalLineToRelative(-4.29f)
        curveToRelative(-0.45f, 0.0f, -0.67f, 0.54f, -0.36f, 0.85f)
        close()
        }
        }
    }

    val AccountBalanceWallet: ImageVector by lazy {
        roundedIcon("AccountBalanceWallet") {
        materialPath {
        moveTo(10.0f, 16.0f)
        lineTo(10.0f, 8.0f)
        curveToRelative(0.0f, -1.1f, 0.89f, -2.0f, 2.0f, -2.0f)
        horizontalLineToRelative(9.0f)
        lineTo(21.0f, 5.0f)
        curveToRelative(0.0f, -1.1f, -0.9f, -2.0f, -2.0f, -2.0f)
        lineTo(5.0f, 3.0f)
        curveToRelative(-1.11f, 0.0f, -2.0f, 0.9f, -2.0f, 2.0f)
        verticalLineToRelative(14.0f)
        curveToRelative(0.0f, 1.1f, 0.89f, 2.0f, 2.0f, 2.0f)
        horizontalLineToRelative(14.0f)
        curveToRelative(1.1f, 0.0f, 2.0f, -0.9f, 2.0f, -2.0f)
        verticalLineToRelative(-1.0f)
        horizontalLineToRelative(-9.0f)
        curveToRelative(-1.11f, 0.0f, -2.0f, -0.9f, -2.0f, -2.0f)
        close()
        moveTo(13.0f, 8.0f)
        curveToRelative(-0.55f, 0.0f, -1.0f, 0.45f, -1.0f, 1.0f)
        verticalLineToRelative(6.0f)
        curveToRelative(0.0f, 0.55f, 0.45f, 1.0f, 1.0f, 1.0f)
        horizontalLineToRelative(9.0f)
        lineTo(22.0f, 8.0f)
        horizontalLineToRelative(-9.0f)
        close()
        moveTo(16.0f, 13.5f)
        curveToRelative(-0.83f, 0.0f, -1.5f, -0.67f, -1.5f, -1.5f)
        reflectiveCurveToRelative(0.67f, -1.5f, 1.5f, -1.5f)
        reflectiveCurveToRelative(1.5f, 0.67f, 1.5f, 1.5f)
        reflectiveCurveToRelative(-0.67f, 1.5f, -1.5f, 1.5f)
        close()
        }
        }
    }

    val Add: ImageVector by lazy {
        roundedIcon("Add") {
        materialPath {
        moveTo(18.0f, 13.0f)
        horizontalLineToRelative(-5.0f)
        verticalLineToRelative(5.0f)
        curveToRelative(0.0f, 0.55f, -0.45f, 1.0f, -1.0f, 1.0f)
        reflectiveCurveToRelative(-1.0f, -0.45f, -1.0f, -1.0f)
        verticalLineToRelative(-5.0f)
        horizontalLineTo(6.0f)
        curveToRelative(-0.55f, 0.0f, -1.0f, -0.45f, -1.0f, -1.0f)
        reflectiveCurveToRelative(0.45f, -1.0f, 1.0f, -1.0f)
        horizontalLineToRelative(5.0f)
        verticalLineTo(6.0f)
        curveToRelative(0.0f, -0.55f, 0.45f, -1.0f, 1.0f, -1.0f)
        reflectiveCurveToRelative(1.0f, 0.45f, 1.0f, 1.0f)
        verticalLineToRelative(5.0f)
        horizontalLineToRelative(5.0f)
        curveToRelative(0.55f, 0.0f, 1.0f, 0.45f, 1.0f, 1.0f)
        reflectiveCurveToRelative(-0.45f, 1.0f, -1.0f, 1.0f)
        close()
        }
        }
    }

    val CalendarToday: ImageVector by lazy {
        roundedIcon("CalendarToday") {
        materialPath {
        moveTo(20.0f, 3.0f)
        horizontalLineToRelative(-1.0f)
        lineTo(19.0f, 2.0f)
        curveToRelative(0.0f, -0.55f, -0.45f, -1.0f, -1.0f, -1.0f)
        reflectiveCurveToRelative(-1.0f, 0.45f, -1.0f, 1.0f)
        verticalLineToRelative(1.0f)
        lineTo(7.0f, 3.0f)
        lineTo(7.0f, 2.0f)
        curveToRelative(0.0f, -0.55f, -0.45f, -1.0f, -1.0f, -1.0f)
        reflectiveCurveToRelative(-1.0f, 0.45f, -1.0f, 1.0f)
        verticalLineToRelative(1.0f)
        lineTo(4.0f, 3.0f)
        curveToRelative(-1.1f, 0.0f, -2.0f, 0.9f, -2.0f, 2.0f)
        verticalLineToRelative(16.0f)
        curveToRelative(0.0f, 1.1f, 0.9f, 2.0f, 2.0f, 2.0f)
        horizontalLineToRelative(16.0f)
        curveToRelative(1.1f, 0.0f, 2.0f, -0.9f, 2.0f, -2.0f)
        lineTo(22.0f, 5.0f)
        curveToRelative(0.0f, -1.1f, -0.9f, -2.0f, -2.0f, -2.0f)
        close()
        moveTo(19.0f, 21.0f)
        lineTo(5.0f, 21.0f)
        curveToRelative(-0.55f, 0.0f, -1.0f, -0.45f, -1.0f, -1.0f)
        lineTo(4.0f, 8.0f)
        horizontalLineToRelative(16.0f)
        verticalLineToRelative(12.0f)
        curveToRelative(0.0f, 0.55f, -0.45f, 1.0f, -1.0f, 1.0f)
        close()
        }
        }
    }

    val CardGiftcard: ImageVector by lazy {
        roundedIcon("CardGiftcard") {
        materialPath {
        moveTo(20.0f, 6.0f)
        horizontalLineToRelative(-2.18f)
        curveToRelative(0.11f, -0.31f, 0.18f, -0.65f, 0.18f, -1.0f)
        curveToRelative(0.0f, -1.66f, -1.34f, -3.0f, -3.0f, -3.0f)
        curveToRelative(-1.05f, 0.0f, -1.96f, 0.54f, -2.5f, 1.35f)
        lineToRelative(-0.5f, 0.67f)
        lineToRelative(-0.5f, -0.68f)
        curveTo(10.96f, 2.54f, 10.05f, 2.0f, 9.0f, 2.0f)
        curveTo(7.34f, 2.0f, 6.0f, 3.34f, 6.0f, 5.0f)
        curveToRelative(0.0f, 0.35f, 0.07f, 0.69f, 0.18f, 1.0f)
        lineTo(4.0f, 6.0f)
        curveToRelative(-1.11f, 0.0f, -1.99f, 0.89f, -1.99f, 2.0f)
        lineTo(2.0f, 19.0f)
        curveToRelative(0.0f, 1.11f, 0.89f, 2.0f, 2.0f, 2.0f)
        horizontalLineToRelative(16.0f)
        curveToRelative(1.11f, 0.0f, 2.0f, -0.89f, 2.0f, -2.0f)
        lineTo(22.0f, 8.0f)
        curveToRelative(0.0f, -1.11f, -0.89f, -2.0f, -2.0f, -2.0f)
        close()
        moveTo(15.0f, 4.0f)
        curveToRelative(0.55f, 0.0f, 1.0f, 0.45f, 1.0f, 1.0f)
        reflectiveCurveToRelative(-0.45f, 1.0f, -1.0f, 1.0f)
        reflectiveCurveToRelative(-1.0f, -0.45f, -1.0f, -1.0f)
        reflectiveCurveToRelative(0.45f, -1.0f, 1.0f, -1.0f)
        close()
        moveTo(9.0f, 4.0f)
        curveToRelative(0.55f, 0.0f, 1.0f, 0.45f, 1.0f, 1.0f)
        reflectiveCurveToRelative(-0.45f, 1.0f, -1.0f, 1.0f)
        reflectiveCurveToRelative(-1.0f, -0.45f, -1.0f, -1.0f)
        reflectiveCurveToRelative(0.45f, -1.0f, 1.0f, -1.0f)
        close()
        moveTo(20.0f, 19.0f)
        lineTo(4.0f, 19.0f)
        verticalLineToRelative(-2.0f)
        horizontalLineToRelative(16.0f)
        verticalLineToRelative(2.0f)
        close()
        moveTo(20.0f, 14.0f)
        lineTo(4.0f, 14.0f)
        lineTo(4.0f, 9.0f)
        curveToRelative(0.0f, -0.55f, 0.45f, -1.0f, 1.0f, -1.0f)
        horizontalLineToRelative(4.08f)
        lineTo(7.6f, 10.02f)
        curveToRelative(-0.33f, 0.45f, -0.23f, 1.08f, 0.22f, 1.4f)
        curveToRelative(0.44f, 0.32f, 1.07f, 0.22f, 1.39f, -0.22f)
        lineTo(12.0f, 7.4f)
        lineToRelative(2.79f, 3.8f)
        curveToRelative(0.32f, 0.44f, 0.95f, 0.54f, 1.39f, 0.22f)
        curveToRelative(0.45f, -0.32f, 0.55f, -0.95f, 0.22f, -1.4f)
        lineTo(14.92f, 8.0f)
        lineTo(19.0f, 8.0f)
        curveToRelative(0.55f, 0.0f, 1.0f, 0.45f, 1.0f, 1.0f)
        verticalLineToRelative(5.0f)
        close()
        }
        }
    }

    val ChildCare: ImageVector by lazy {
        roundedIcon("ChildCare") {
        materialPath {
        moveTo(14.5f, 10.5f)
        moveToRelative(-1.25f, 0.0f)
        arcToRelative(1.25f, 1.25f, 0.0f, true, true, 2.5f, 0.0f)
        arcToRelative(1.25f, 1.25f, 0.0f, true, true, -2.5f, 0.0f)
        }
        materialPath {
        moveTo(9.5f, 10.5f)
        moveToRelative(-1.25f, 0.0f)
        arcToRelative(1.25f, 1.25f, 0.0f, true, true, 2.5f, 0.0f)
        arcToRelative(1.25f, 1.25f, 0.0f, true, true, -2.5f, 0.0f)
        }
        materialPath {
        moveTo(16.1f, 14.0f)
        lineTo(7.9f, 14.0f)
        curveToRelative(-0.19f, 0.0f, -0.32f, 0.2f, -0.23f, 0.37f)
        curveTo(8.5f, 15.94f, 10.13f, 17.0f, 12.0f, 17.0f)
        reflectiveCurveToRelative(3.5f, -1.06f, 4.33f, -2.63f)
        curveToRelative(0.08f, -0.17f, -0.05f, -0.37f, -0.23f, -0.37f)
        close()
        moveTo(22.94f, 11.34f)
        curveToRelative(-0.25f, -1.51f, -1.36f, -2.74f, -2.81f, -3.17f)
        curveToRelative(-0.53f, -1.12f, -1.28f, -2.1f, -2.19f, -2.91f)
        curveTo(16.36f, 3.85f, 14.28f, 3.0f, 12.0f, 3.0f)
        reflectiveCurveToRelative(-4.36f, 0.85f, -5.94f, 2.26f)
        curveToRelative(-0.92f, 0.81f, -1.67f, 1.8f, -2.19f, 2.91f)
        curveToRelative(-1.45f, 0.43f, -2.56f, 1.65f, -2.81f, 3.17f)
        curveToRelative(-0.04f, 0.21f, -0.06f, 0.43f, -0.06f, 0.66f)
        curveToRelative(0.0f, 0.23f, 0.02f, 0.45f, 0.06f, 0.66f)
        curveToRelative(0.25f, 1.51f, 1.36f, 2.74f, 2.81f, 3.17f)
        curveToRelative(0.52f, 1.11f, 1.27f, 2.09f, 2.17f, 2.89f)
        curveTo(7.62f, 20.14f, 9.71f, 21.0f, 12.0f, 21.0f)
        reflectiveCurveToRelative(4.38f, -0.86f, 5.97f, -2.28f)
        curveToRelative(0.9f, -0.8f, 1.65f, -1.79f, 2.17f, -2.89f)
        curveToRelative(1.44f, -0.43f, 2.55f, -1.65f, 2.8f, -3.17f)
        curveToRelative(0.04f, -0.21f, 0.06f, -0.43f, 0.06f, -0.66f)
        curveToRelative(0.0f, -0.23f, -0.02f, -0.45f, -0.06f, -0.66f)
        close()
        moveTo(19.0f, 14.0f)
        curveToRelative(-0.1f, 0.0f, -0.19f, -0.02f, -0.29f, -0.03f)
        curveToRelative(-0.2f, 0.67f, -0.49f, 1.29f, -0.86f, 1.86f)
        curveTo(16.6f, 17.74f, 14.45f, 19.0f, 12.0f, 19.0f)
        reflectiveCurveToRelative(-4.6f, -1.26f, -5.85f, -3.17f)
        curveToRelative(-0.37f, -0.57f, -0.66f, -1.19f, -0.86f, -1.86f)
        curveToRelative(-0.1f, 0.01f, -0.19f, 0.03f, -0.29f, 0.03f)
        curveToRelative(-1.1f, 0.0f, -2.0f, -0.9f, -2.0f, -2.0f)
        reflectiveCurveToRelative(0.9f, -2.0f, 2.0f, -2.0f)
        curveToRelative(0.1f, 0.0f, 0.19f, 0.02f, 0.29f, 0.03f)
        curveToRelative(0.2f, -0.67f, 0.49f, -1.29f, 0.86f, -1.86f)
        curveTo(7.4f, 6.26f, 9.55f, 5.0f, 12.0f, 5.0f)
        reflectiveCurveToRelative(4.6f, 1.26f, 5.85f, 3.17f)
        curveToRelative(0.37f, 0.57f, 0.66f, 1.19f, 0.86f, 1.86f)
        curveToRelative(0.1f, -0.01f, 0.19f, -0.03f, 0.29f, -0.03f)
        curveToRelative(1.1f, 0.0f, 2.0f, 0.9f, 2.0f, 2.0f)
        reflectiveCurveToRelative(-0.9f, 2.0f, -2.0f, 2.0f)
        close()
        }
        }
    }

    val Close: ImageVector by lazy {
        roundedIcon("Close") {
        materialPath {
        moveTo(18.3f, 5.71f)
        curveToRelative(-0.39f, -0.39f, -1.02f, -0.39f, -1.41f, 0.0f)
        lineTo(12.0f, 10.59f)
        lineTo(7.11f, 5.7f)
        curveToRelative(-0.39f, -0.39f, -1.02f, -0.39f, -1.41f, 0.0f)
        curveToRelative(-0.39f, 0.39f, -0.39f, 1.02f, 0.0f, 1.41f)
        lineTo(10.59f, 12.0f)
        lineTo(5.7f, 16.89f)
        curveToRelative(-0.39f, 0.39f, -0.39f, 1.02f, 0.0f, 1.41f)
        curveToRelative(0.39f, 0.39f, 1.02f, 0.39f, 1.41f, 0.0f)
        lineTo(12.0f, 13.41f)
        lineToRelative(4.89f, 4.89f)
        curveToRelative(0.39f, 0.39f, 1.02f, 0.39f, 1.41f, 0.0f)
        curveToRelative(0.39f, -0.39f, 0.39f, -1.02f, 0.0f, -1.41f)
        lineTo(13.41f, 12.0f)
        lineToRelative(4.89f, -4.89f)
        curveToRelative(0.38f, -0.38f, 0.38f, -1.02f, 0.0f, -1.4f)
        close()
        }
        }
    }

    val DeleteOutline: ImageVector by lazy {
        roundedIcon("DeleteOutline") {
        materialPath {
        moveTo(6.0f, 19.0f)
        curveToRelative(0.0f, 1.1f, 0.9f, 2.0f, 2.0f, 2.0f)
        horizontalLineToRelative(8.0f)
        curveToRelative(1.1f, 0.0f, 2.0f, -0.9f, 2.0f, -2.0f)
        lineTo(18.0f, 9.0f)
        curveToRelative(0.0f, -1.1f, -0.9f, -2.0f, -2.0f, -2.0f)
        lineTo(8.0f, 7.0f)
        curveToRelative(-1.1f, 0.0f, -2.0f, 0.9f, -2.0f, 2.0f)
        verticalLineToRelative(10.0f)
        close()
        moveTo(9.0f, 9.0f)
        horizontalLineToRelative(6.0f)
        curveToRelative(0.55f, 0.0f, 1.0f, 0.45f, 1.0f, 1.0f)
        verticalLineToRelative(8.0f)
        curveToRelative(0.0f, 0.55f, -0.45f, 1.0f, -1.0f, 1.0f)
        lineTo(9.0f, 19.0f)
        curveToRelative(-0.55f, 0.0f, -1.0f, -0.45f, -1.0f, -1.0f)
        verticalLineToRelative(-8.0f)
        curveToRelative(0.0f, -0.55f, 0.45f, -1.0f, 1.0f, -1.0f)
        close()
        moveTo(15.5f, 4.0f)
        lineToRelative(-0.71f, -0.71f)
        curveToRelative(-0.18f, -0.18f, -0.44f, -0.29f, -0.7f, -0.29f)
        lineTo(9.91f, 3.0f)
        curveToRelative(-0.26f, 0.0f, -0.52f, 0.11f, -0.7f, 0.29f)
        lineTo(8.5f, 4.0f)
        lineTo(6.0f, 4.0f)
        curveToRelative(-0.55f, 0.0f, -1.0f, 0.45f, -1.0f, 1.0f)
        reflectiveCurveToRelative(0.45f, 1.0f, 1.0f, 1.0f)
        horizontalLineToRelative(12.0f)
        curveToRelative(0.55f, 0.0f, 1.0f, -0.45f, 1.0f, -1.0f)
        reflectiveCurveToRelative(-0.45f, -1.0f, -1.0f, -1.0f)
        horizontalLineToRelative(-2.5f)
        close()
        }
        }
    }

    val Devices: ImageVector by lazy {
        roundedIcon("Devices") {
        materialPath {
        moveTo(4.0f, 7.0f)
        curveToRelative(0.0f, -0.55f, 0.45f, -1.0f, 1.0f, -1.0f)
        horizontalLineToRelative(16.0f)
        curveToRelative(0.55f, 0.0f, 1.0f, -0.45f, 1.0f, -1.0f)
        reflectiveCurveToRelative(-0.45f, -1.0f, -1.0f, -1.0f)
        lineTo(4.0f, 4.0f)
        curveToRelative(-1.1f, 0.0f, -2.0f, 0.9f, -2.0f, 2.0f)
        verticalLineToRelative(11.0f)
        horizontalLineToRelative(-0.5f)
        curveToRelative(-0.83f, 0.0f, -1.5f, 0.67f, -1.5f, 1.5f)
        reflectiveCurveTo(0.67f, 20.0f, 1.5f, 20.0f)
        lineTo(14.0f, 20.0f)
        verticalLineToRelative(-3.0f)
        lineTo(4.0f, 17.0f)
        lineTo(4.0f, 7.0f)
        close()
        moveTo(23.0f, 8.0f)
        horizontalLineToRelative(-6.0f)
        curveToRelative(-0.55f, 0.0f, -1.0f, 0.45f, -1.0f, 1.0f)
        verticalLineToRelative(10.0f)
        curveToRelative(0.0f, 0.55f, 0.45f, 1.0f, 1.0f, 1.0f)
        horizontalLineToRelative(6.0f)
        curveToRelative(0.55f, 0.0f, 1.0f, -0.45f, 1.0f, -1.0f)
        lineTo(24.0f, 9.0f)
        curveToRelative(0.0f, -0.55f, -0.45f, -1.0f, -1.0f, -1.0f)
        close()
        moveTo(22.0f, 17.0f)
        horizontalLineToRelative(-4.0f)
        verticalLineToRelative(-7.0f)
        horizontalLineToRelative(4.0f)
        verticalLineToRelative(7.0f)
        close()
        }
        }
    }

    val DirectionsCar: ImageVector by lazy {
        roundedIcon("DirectionsCar") {
        materialPath {
        moveTo(18.92f, 6.01f)
        curveTo(18.72f, 5.42f, 18.16f, 5.0f, 17.5f, 5.0f)
        horizontalLineToRelative(-11.0f)
        curveToRelative(-0.66f, 0.0f, -1.21f, 0.42f, -1.42f, 1.01f)
        lineToRelative(-1.97f, 5.67f)
        curveToRelative(-0.07f, 0.21f, -0.11f, 0.43f, -0.11f, 0.66f)
        verticalLineToRelative(7.16f)
        curveToRelative(0.0f, 0.83f, 0.67f, 1.5f, 1.5f, 1.5f)
        reflectiveCurveTo(6.0f, 20.33f, 6.0f, 19.5f)
        lineTo(6.0f, 19.0f)
        horizontalLineToRelative(12.0f)
        verticalLineToRelative(0.5f)
        curveToRelative(0.0f, 0.82f, 0.67f, 1.5f, 1.5f, 1.5f)
        curveToRelative(0.82f, 0.0f, 1.5f, -0.67f, 1.5f, -1.5f)
        verticalLineToRelative(-7.16f)
        curveToRelative(0.0f, -0.22f, -0.04f, -0.45f, -0.11f, -0.66f)
        lineToRelative(-1.97f, -5.67f)
        close()
        moveTo(6.5f, 16.0f)
        curveToRelative(-0.83f, 0.0f, -1.5f, -0.67f, -1.5f, -1.5f)
        reflectiveCurveTo(5.67f, 13.0f, 6.5f, 13.0f)
        reflectiveCurveToRelative(1.5f, 0.67f, 1.5f, 1.5f)
        reflectiveCurveTo(7.33f, 16.0f, 6.5f, 16.0f)
        close()
        moveTo(17.5f, 16.0f)
        curveToRelative(-0.83f, 0.0f, -1.5f, -0.67f, -1.5f, -1.5f)
        reflectiveCurveToRelative(0.67f, -1.5f, 1.5f, -1.5f)
        reflectiveCurveToRelative(1.5f, 0.67f, 1.5f, 1.5f)
        reflectiveCurveToRelative(-0.67f, 1.5f, -1.5f, 1.5f)
        close()
        moveTo(5.0f, 11.0f)
        lineToRelative(1.27f, -3.82f)
        curveToRelative(0.14f, -0.4f, 0.52f, -0.68f, 0.95f, -0.68f)
        horizontalLineToRelative(9.56f)
        curveToRelative(0.43f, 0.0f, 0.81f, 0.28f, 0.95f, 0.68f)
        lineTo(19.0f, 11.0f)
        lineTo(5.0f, 11.0f)
        close()
        }
        }
    }

    val Edit: ImageVector by lazy {
        roundedIcon("Edit") {
        materialPath {
        moveTo(3.0f, 17.46f)
        verticalLineToRelative(3.04f)
        curveToRelative(0.0f, 0.28f, 0.22f, 0.5f, 0.5f, 0.5f)
        horizontalLineToRelative(3.04f)
        curveToRelative(0.13f, 0.0f, 0.26f, -0.05f, 0.35f, -0.15f)
        lineTo(17.81f, 9.94f)
        lineToRelative(-3.75f, -3.75f)
        lineTo(3.15f, 17.1f)
        curveToRelative(-0.1f, 0.1f, -0.15f, 0.22f, -0.15f, 0.36f)
        close()
        moveTo(20.71f, 7.04f)
        curveToRelative(0.39f, -0.39f, 0.39f, -1.02f, 0.0f, -1.41f)
        lineToRelative(-2.34f, -2.34f)
        curveToRelative(-0.39f, -0.39f, -1.02f, -0.39f, -1.41f, 0.0f)
        lineToRelative(-1.83f, 1.83f)
        lineToRelative(3.75f, 3.75f)
        lineToRelative(1.83f, -1.83f)
        close()
        }
        }
    }

    val FitnessCenter: ImageVector by lazy {
        roundedIcon("FitnessCenter") {
        materialPath {
        moveTo(20.57f, 14.86f)
        lineToRelative(0.72f, -0.72f)
        curveToRelative(0.39f, -0.39f, 0.39f, -1.02f, 0.0f, -1.41f)
        lineToRelative(-0.02f, -0.02f)
        curveToRelative(-0.39f, -0.39f, -1.02f, -0.39f, -1.41f, 0.0f)
        lineTo(17.0f, 15.57f)
        lineTo(8.43f, 7.0f)
        lineToRelative(2.86f, -2.86f)
        curveToRelative(0.39f, -0.39f, 0.39f, -1.02f, 0.0f, -1.41f)
        lineToRelative(-0.02f, -0.02f)
        curveToRelative(-0.39f, -0.39f, -1.02f, -0.39f, -1.41f, 0.0f)
        lineToRelative(-0.72f, 0.72f)
        lineToRelative(-0.72f, -0.72f)
        curveToRelative(-0.39f, -0.39f, -1.03f, -0.39f, -1.42f, 0.0f)
        lineTo(5.57f, 4.14f)
        lineToRelative(-0.72f, -0.72f)
        curveToRelative(-0.39f, -0.39f, -1.04f, -0.39f, -1.43f, 0.0f)
        curveToRelative(-0.39f, 0.39f, -0.39f, 1.04f, 0.0f, 1.43f)
        lineToRelative(0.72f, 0.72f)
        lineTo(2.71f, 7.0f)
        curveToRelative(-0.39f, 0.39f, -0.39f, 1.02f, 0.0f, 1.41f)
        lineToRelative(0.72f, 0.72f)
        lineToRelative(-0.72f, 0.73f)
        curveToRelative(-0.39f, 0.39f, -0.39f, 1.02f, 0.0f, 1.41f)
        lineToRelative(0.02f, 0.02f)
        curveToRelative(0.39f, 0.39f, 1.02f, 0.39f, 1.41f, 0.0f)
        lineTo(7.0f, 8.43f)
        lineTo(15.57f, 17.0f)
        lineToRelative(-2.86f, 2.86f)
        curveToRelative(-0.39f, 0.39f, -0.39f, 1.02f, 0.0f, 1.41f)
        lineToRelative(0.02f, 0.02f)
        curveToRelative(0.39f, 0.39f, 1.02f, 0.39f, 1.41f, 0.0f)
        lineToRelative(0.72f, -0.72f)
        lineToRelative(0.72f, 0.72f)
        curveToRelative(0.39f, 0.39f, 1.02f, 0.39f, 1.41f, 0.0f)
        lineToRelative(1.43f, -1.43f)
        lineToRelative(0.72f, 0.72f)
        curveToRelative(0.39f, 0.39f, 1.04f, 0.39f, 1.43f, 0.0f)
        curveToRelative(0.39f, -0.39f, 0.39f, -1.04f, 0.0f, -1.43f)
        lineToRelative(-0.72f, -0.72f)
        lineTo(21.29f, 17.0f)
        curveToRelative(0.39f, -0.39f, 0.39f, -1.02f, 0.0f, -1.41f)
        lineToRelative(-0.72f, -0.73f)
        close()
        }
        }
    }

    val Flight: ImageVector by lazy {
        roundedIcon("Flight") {
        materialPath {
        moveTo(21.0f, 14.58f)
        curveToRelative(0.0f, -0.36f, -0.19f, -0.69f, -0.49f, -0.89f)
        lineTo(13.0f, 9.0f)
        verticalLineTo(3.5f)
        curveToRelative(0.0f, -0.83f, -0.67f, -1.5f, -1.5f, -1.5f)
        reflectiveCurveTo(10.0f, 2.67f, 10.0f, 3.5f)
        verticalLineTo(9.0f)
        lineToRelative(-7.51f, 4.69f)
        curveToRelative(-0.3f, 0.19f, -0.49f, 0.53f, -0.49f, 0.89f)
        curveToRelative(0.0f, 0.7f, 0.68f, 1.21f, 1.36f, 1.0f)
        lineTo(10.0f, 13.5f)
        verticalLineTo(19.0f)
        lineToRelative(-1.8f, 1.35f)
        curveToRelative(-0.13f, 0.09f, -0.2f, 0.24f, -0.2f, 0.4f)
        verticalLineToRelative(0.59f)
        curveToRelative(0.0f, 0.33f, 0.32f, 0.57f, 0.64f, 0.48f)
        lineTo(11.5f, 21.0f)
        lineToRelative(2.86f, 0.82f)
        curveToRelative(0.32f, 0.09f, 0.64f, -0.15f, 0.64f, -0.48f)
        verticalLineToRelative(-0.59f)
        curveToRelative(0.0f, -0.16f, -0.07f, -0.31f, -0.2f, -0.4f)
        lineTo(13.0f, 19.0f)
        verticalLineToRelative(-5.5f)
        lineToRelative(6.64f, 2.08f)
        curveToRelative(0.68f, 0.21f, 1.36f, -0.3f, 1.36f, -1.0f)
        close()
        }
        }
    }

    val Home: ImageVector by lazy {
        roundedIcon("Home") {
        materialPath {
        moveTo(10.0f, 19.0f)
        verticalLineToRelative(-5.0f)
        horizontalLineToRelative(4.0f)
        verticalLineToRelative(5.0f)
        curveToRelative(0.0f, 0.55f, 0.45f, 1.0f, 1.0f, 1.0f)
        horizontalLineToRelative(3.0f)
        curveToRelative(0.55f, 0.0f, 1.0f, -0.45f, 1.0f, -1.0f)
        verticalLineToRelative(-7.0f)
        horizontalLineToRelative(1.7f)
        curveToRelative(0.46f, 0.0f, 0.68f, -0.57f, 0.33f, -0.87f)
        lineTo(12.67f, 3.6f)
        curveToRelative(-0.38f, -0.34f, -0.96f, -0.34f, -1.34f, 0.0f)
        lineToRelative(-8.36f, 7.53f)
        curveToRelative(-0.34f, 0.3f, -0.13f, 0.87f, 0.33f, 0.87f)
        horizontalLineTo(5.0f)
        verticalLineToRelative(7.0f)
        curveToRelative(0.0f, 0.55f, 0.45f, 1.0f, 1.0f, 1.0f)
        horizontalLineToRelative(3.0f)
        curveToRelative(0.55f, 0.0f, 1.0f, -0.45f, 1.0f, -1.0f)
        close()
        }
        }
    }

    val KeyboardArrowUp: ImageVector by lazy {
        roundedIcon("KeyboardArrowUp") {
        materialPath {
        moveTo(8.12f, 14.71f)
        lineTo(12.0f, 10.83f)
        lineToRelative(3.88f, 3.88f)
        curveToRelative(0.39f, 0.39f, 1.02f, 0.39f, 1.41f, 0.0f)
        curveToRelative(0.39f, -0.39f, 0.39f, -1.02f, 0.0f, -1.41f)
        lineTo(12.7f, 8.71f)
        curveToRelative(-0.39f, -0.39f, -1.02f, -0.39f, -1.41f, 0.0f)
        lineTo(6.7f, 13.3f)
        curveToRelative(-0.39f, 0.39f, -0.39f, 1.02f, 0.0f, 1.41f)
        curveToRelative(0.39f, 0.38f, 1.03f, 0.39f, 1.42f, 0.0f)
        close()
        }
        }
    }

    val Label: ImageVector by lazy {
        roundedIcon("Label", autoMirror = true) {
        materialPath {
        moveTo(17.63f, 5.84f)
        curveTo(17.27f, 5.33f, 16.67f, 5.0f, 16.0f, 5.0f)
        lineTo(5.0f, 5.01f)
        curveTo(3.9f, 5.01f, 3.0f, 5.9f, 3.0f, 7.0f)
        verticalLineToRelative(10.0f)
        curveToRelative(0.0f, 1.1f, 0.9f, 1.99f, 2.0f, 1.99f)
        lineTo(16.0f, 19.0f)
        curveToRelative(0.67f, 0.0f, 1.27f, -0.33f, 1.63f, -0.84f)
        lineToRelative(3.96f, -5.58f)
        curveToRelative(0.25f, -0.35f, 0.25f, -0.81f, 0.0f, -1.16f)
        lineToRelative(-3.96f, -5.58f)
        close()
        }
        }
    }

    val LocalCafe: ImageVector by lazy {
        roundedIcon("LocalCafe") {
        materialPath {
        moveTo(20.0f, 3.0f)
        lineTo(6.0f, 3.0f)
        curveToRelative(-1.1f, 0.0f, -2.0f, 0.9f, -2.0f, 2.0f)
        verticalLineToRelative(8.0f)
        curveToRelative(0.0f, 2.21f, 1.79f, 4.0f, 4.0f, 4.0f)
        horizontalLineToRelative(6.0f)
        curveToRelative(2.21f, 0.0f, 4.0f, -1.79f, 4.0f, -4.0f)
        verticalLineToRelative(-3.0f)
        horizontalLineToRelative(2.0f)
        curveToRelative(1.1f, 0.0f, 2.0f, -0.9f, 2.0f, -2.0f)
        lineTo(22.0f, 5.0f)
        curveToRelative(0.0f, -1.1f, -0.9f, -2.0f, -2.0f, -2.0f)
        close()
        moveTo(20.0f, 8.0f)
        horizontalLineToRelative(-2.0f)
        lineTo(18.0f, 5.0f)
        horizontalLineToRelative(2.0f)
        verticalLineToRelative(3.0f)
        close()
        moveTo(3.0f, 21.0f)
        horizontalLineToRelative(16.0f)
        curveToRelative(0.55f, 0.0f, 1.0f, -0.45f, 1.0f, -1.0f)
        reflectiveCurveToRelative(-0.45f, -1.0f, -1.0f, -1.0f)
        lineTo(3.0f, 19.0f)
        curveToRelative(-0.55f, 0.0f, -1.0f, 0.45f, -1.0f, 1.0f)
        reflectiveCurveToRelative(0.45f, 1.0f, 1.0f, 1.0f)
        close()
        }
        }
    }

    val MedicalServices: ImageVector by lazy {
        roundedIcon("MedicalServices") {
        materialPath {
        moveTo(20.0f, 6.0f)
        horizontalLineToRelative(-4.0f)
        verticalLineTo(4.0f)
        curveToRelative(0.0f, -1.1f, -0.9f, -2.0f, -2.0f, -2.0f)
        horizontalLineToRelative(-4.0f)
        curveTo(8.9f, 2.0f, 8.0f, 2.9f, 8.0f, 4.0f)
        verticalLineToRelative(2.0f)
        horizontalLineTo(4.0f)
        curveTo(2.9f, 6.0f, 2.0f, 6.9f, 2.0f, 8.0f)
        verticalLineToRelative(12.0f)
        curveToRelative(0.0f, 1.1f, 0.9f, 2.0f, 2.0f, 2.0f)
        horizontalLineToRelative(16.0f)
        curveToRelative(1.1f, 0.0f, 2.0f, -0.9f, 2.0f, -2.0f)
        verticalLineTo(8.0f)
        curveTo(22.0f, 6.9f, 21.1f, 6.0f, 20.0f, 6.0f)
        close()
        moveTo(10.0f, 4.0f)
        horizontalLineToRelative(4.0f)
        verticalLineToRelative(2.0f)
        horizontalLineToRelative(-4.0f)
        verticalLineTo(4.0f)
        close()
        moveTo(15.0f, 15.0f)
        horizontalLineToRelative(-2.0f)
        verticalLineToRelative(2.0f)
        curveToRelative(0.0f, 0.55f, -0.45f, 1.0f, -1.0f, 1.0f)
        reflectiveCurveToRelative(-1.0f, -0.45f, -1.0f, -1.0f)
        verticalLineToRelative(-2.0f)
        horizontalLineTo(9.0f)
        curveToRelative(-0.55f, 0.0f, -1.0f, -0.45f, -1.0f, -1.0f)
        curveToRelative(0.0f, -0.55f, 0.45f, -1.0f, 1.0f, -1.0f)
        horizontalLineToRelative(2.0f)
        verticalLineToRelative(-2.0f)
        curveToRelative(0.0f, -0.55f, 0.45f, -1.0f, 1.0f, -1.0f)
        reflectiveCurveToRelative(1.0f, 0.45f, 1.0f, 1.0f)
        verticalLineToRelative(2.0f)
        horizontalLineToRelative(2.0f)
        curveToRelative(0.55f, 0.0f, 1.0f, 0.45f, 1.0f, 1.0f)
        curveTo(16.0f, 14.55f, 15.55f, 15.0f, 15.0f, 15.0f)
        close()
        }
        }
    }

    val Payments: ImageVector by lazy {
        roundedIcon("Payments") {
        materialPath {
        moveTo(23.0f, 8.0f)
        verticalLineToRelative(10.0f)
        curveToRelative(0.0f, 1.1f, -0.9f, 2.0f, -2.0f, 2.0f)
        horizontalLineTo(5.0f)
        curveToRelative(-0.55f, 0.0f, -1.0f, -0.45f, -1.0f, -1.0f)
        curveToRelative(0.0f, -0.55f, 0.45f, -1.0f, 1.0f, -1.0f)
        horizontalLineToRelative(16.0f)
        verticalLineTo(8.0f)
        curveToRelative(0.0f, -0.55f, 0.45f, -1.0f, 1.0f, -1.0f)
        reflectiveCurveTo(23.0f, 7.45f, 23.0f, 8.0f)
        close()
        moveTo(4.0f, 16.0f)
        curveToRelative(-1.66f, 0.0f, -3.0f, -1.34f, -3.0f, -3.0f)
        verticalLineTo(7.0f)
        curveToRelative(0.0f, -1.66f, 1.34f, -3.0f, 3.0f, -3.0f)
        horizontalLineToRelative(12.0f)
        curveToRelative(1.66f, 0.0f, 3.0f, 1.34f, 3.0f, 3.0f)
        verticalLineToRelative(7.0f)
        curveToRelative(0.0f, 1.1f, -0.9f, 2.0f, -2.0f, 2.0f)
        horizontalLineTo(4.0f)
        close()
        moveTo(7.0f, 10.0f)
        curveToRelative(0.0f, 1.66f, 1.34f, 3.0f, 3.0f, 3.0f)
        reflectiveCurveToRelative(3.0f, -1.34f, 3.0f, -3.0f)
        reflectiveCurveToRelative(-1.34f, -3.0f, -3.0f, -3.0f)
        reflectiveCurveTo(7.0f, 8.34f, 7.0f, 10.0f)
        close()
        }
        }
    }

    val PersonOutline: ImageVector by lazy {
        roundedIcon("PersonOutline") {
        materialPath {
        moveTo(12.0f, 5.9f)
        curveToRelative(1.16f, 0.0f, 2.1f, 0.94f, 2.1f, 2.1f)
        reflectiveCurveToRelative(-0.94f, 2.1f, -2.1f, 2.1f)
        reflectiveCurveTo(9.9f, 9.16f, 9.9f, 8.0f)
        reflectiveCurveToRelative(0.94f, -2.1f, 2.1f, -2.1f)
        moveToRelative(0.0f, 9.0f)
        curveToRelative(2.97f, 0.0f, 6.1f, 1.46f, 6.1f, 2.1f)
        verticalLineToRelative(1.1f)
        lineTo(5.9f, 18.1f)
        lineTo(5.9f, 17.0f)
        curveToRelative(0.0f, -0.64f, 3.13f, -2.1f, 6.1f, -2.1f)
        moveTo(12.0f, 4.0f)
        curveTo(9.79f, 4.0f, 8.0f, 5.79f, 8.0f, 8.0f)
        reflectiveCurveToRelative(1.79f, 4.0f, 4.0f, 4.0f)
        reflectiveCurveToRelative(4.0f, -1.79f, 4.0f, -4.0f)
        reflectiveCurveToRelative(-1.79f, -4.0f, -4.0f, -4.0f)
        close()
        moveTo(12.0f, 13.0f)
        curveToRelative(-2.67f, 0.0f, -8.0f, 1.34f, -8.0f, 4.0f)
        verticalLineToRelative(2.0f)
        curveToRelative(0.0f, 0.55f, 0.45f, 1.0f, 1.0f, 1.0f)
        horizontalLineToRelative(14.0f)
        curveToRelative(0.55f, 0.0f, 1.0f, -0.45f, 1.0f, -1.0f)
        verticalLineToRelative(-2.0f)
        curveToRelative(0.0f, -2.66f, -5.33f, -4.0f, -8.0f, -4.0f)
        close()
        }
        }
    }

    val Pets: ImageVector by lazy {
        roundedIcon("Pets") {
        materialPath {
        moveTo(4.5f, 9.5f)
        moveToRelative(-2.5f, 0.0f)
        arcToRelative(2.5f, 2.5f, 0.0f, true, true, 5.0f, 0.0f)
        arcToRelative(2.5f, 2.5f, 0.0f, true, true, -5.0f, 0.0f)
        }
        materialPath {
        moveTo(9.0f, 5.5f)
        moveToRelative(-2.5f, 0.0f)
        arcToRelative(2.5f, 2.5f, 0.0f, true, true, 5.0f, 0.0f)
        arcToRelative(2.5f, 2.5f, 0.0f, true, true, -5.0f, 0.0f)
        }
        materialPath {
        moveTo(15.0f, 5.5f)
        moveToRelative(-2.5f, 0.0f)
        arcToRelative(2.5f, 2.5f, 0.0f, true, true, 5.0f, 0.0f)
        arcToRelative(2.5f, 2.5f, 0.0f, true, true, -5.0f, 0.0f)
        }
        materialPath {
        moveTo(19.5f, 9.5f)
        moveToRelative(-2.5f, 0.0f)
        arcToRelative(2.5f, 2.5f, 0.0f, true, true, 5.0f, 0.0f)
        arcToRelative(2.5f, 2.5f, 0.0f, true, true, -5.0f, 0.0f)
        }
        materialPath {
        moveTo(17.34f, 14.86f)
        curveToRelative(-0.87f, -1.02f, -1.6f, -1.89f, -2.48f, -2.91f)
        curveToRelative(-0.46f, -0.54f, -1.05f, -1.08f, -1.75f, -1.32f)
        curveToRelative(-0.11f, -0.04f, -0.22f, -0.07f, -0.33f, -0.09f)
        curveToRelative(-0.25f, -0.04f, -0.52f, -0.04f, -0.78f, -0.04f)
        reflectiveCurveToRelative(-0.53f, 0.0f, -0.79f, 0.05f)
        curveToRelative(-0.11f, 0.02f, -0.22f, 0.05f, -0.33f, 0.09f)
        curveToRelative(-0.7f, 0.24f, -1.28f, 0.78f, -1.75f, 1.32f)
        curveToRelative(-0.87f, 1.02f, -1.6f, 1.89f, -2.48f, 2.91f)
        curveToRelative(-1.31f, 1.31f, -2.92f, 2.76f, -2.62f, 4.79f)
        curveToRelative(0.29f, 1.02f, 1.02f, 2.03f, 2.33f, 2.32f)
        curveToRelative(0.73f, 0.15f, 3.06f, -0.44f, 5.54f, -0.44f)
        horizontalLineToRelative(0.18f)
        curveToRelative(2.48f, 0.0f, 4.81f, 0.58f, 5.54f, 0.44f)
        curveToRelative(1.31f, -0.29f, 2.04f, -1.31f, 2.33f, -2.32f)
        curveToRelative(0.31f, -2.04f, -1.3f, -3.49f, -2.61f, -4.8f)
        close()
        }
        }
    }

    val PieChart: ImageVector by lazy {
        roundedIcon("PieChart") {
        materialPath {
        moveTo(11.0f, 3.18f)
        verticalLineToRelative(17.64f)
        curveToRelative(0.0f, 0.64f, -0.59f, 1.12f, -1.21f, 0.98f)
        curveTo(5.32f, 20.8f, 2.0f, 16.79f, 2.0f, 12.0f)
        reflectiveCurveToRelative(3.32f, -8.8f, 7.79f, -9.8f)
        curveToRelative(0.62f, -0.14f, 1.21f, 0.34f, 1.21f, 0.98f)
        close()
        moveTo(13.03f, 3.18f)
        verticalLineToRelative(6.81f)
        curveToRelative(0.0f, 0.55f, 0.45f, 1.0f, 1.0f, 1.0f)
        horizontalLineToRelative(6.79f)
        curveToRelative(0.64f, 0.0f, 1.12f, -0.59f, 0.98f, -1.22f)
        curveToRelative(-0.85f, -3.76f, -3.8f, -6.72f, -7.55f, -7.57f)
        curveToRelative(-0.63f, -0.14f, -1.22f, 0.34f, -1.22f, 0.98f)
        close()
        moveTo(13.03f, 14.01f)
        verticalLineToRelative(6.81f)
        curveToRelative(0.0f, 0.64f, 0.59f, 1.12f, 1.22f, 0.98f)
        curveToRelative(3.76f, -0.85f, 6.71f, -3.82f, 7.56f, -7.58f)
        curveToRelative(0.14f, -0.62f, -0.35f, -1.22f, -0.98f, -1.22f)
        horizontalLineToRelative(-6.79f)
        curveToRelative(-0.56f, 0.01f, -1.01f, 0.46f, -1.01f, 1.01f)
        close()
        }
        }
    }

    val Restaurant: ImageVector by lazy {
        roundedIcon("Restaurant") {
        materialPath {
        moveTo(16.0f, 6.0f)
        verticalLineToRelative(6.0f)
        curveToRelative(0.0f, 1.1f, 0.9f, 2.0f, 2.0f, 2.0f)
        horizontalLineToRelative(1.0f)
        verticalLineToRelative(7.0f)
        curveToRelative(0.0f, 0.55f, 0.45f, 1.0f, 1.0f, 1.0f)
        reflectiveCurveToRelative(1.0f, -0.45f, 1.0f, -1.0f)
        lineTo(21.0f, 3.13f)
        curveToRelative(0.0f, -0.65f, -0.61f, -1.13f, -1.24f, -0.98f)
        curveTo(17.6f, 2.68f, 16.0f, 4.51f, 16.0f, 6.0f)
        close()
        moveTo(11.0f, 9.0f)
        lineTo(9.0f, 9.0f)
        lineTo(9.0f, 3.0f)
        curveToRelative(0.0f, -0.55f, -0.45f, -1.0f, -1.0f, -1.0f)
        reflectiveCurveToRelative(-1.0f, 0.45f, -1.0f, 1.0f)
        verticalLineToRelative(6.0f)
        lineTo(5.0f, 9.0f)
        lineTo(5.0f, 3.0f)
        curveToRelative(0.0f, -0.55f, -0.45f, -1.0f, -1.0f, -1.0f)
        reflectiveCurveToRelative(-1.0f, 0.45f, -1.0f, 1.0f)
        verticalLineToRelative(6.0f)
        curveToRelative(0.0f, 2.21f, 1.79f, 4.0f, 4.0f, 4.0f)
        verticalLineToRelative(8.0f)
        curveToRelative(0.0f, 0.55f, 0.45f, 1.0f, 1.0f, 1.0f)
        reflectiveCurveToRelative(1.0f, -0.45f, 1.0f, -1.0f)
        verticalLineToRelative(-8.0f)
        curveToRelative(2.21f, 0.0f, 4.0f, -1.79f, 4.0f, -4.0f)
        lineTo(13.0f, 3.0f)
        curveToRelative(0.0f, -0.55f, -0.45f, -1.0f, -1.0f, -1.0f)
        reflectiveCurveToRelative(-1.0f, 0.45f, -1.0f, 1.0f)
        verticalLineToRelative(6.0f)
        close()
        }
        }
    }

    val School: ImageVector by lazy {
        roundedIcon("School") {
        materialPath {
        moveTo(5.0f, 13.18f)
        verticalLineToRelative(2.81f)
        curveToRelative(0.0f, 0.73f, 0.4f, 1.41f, 1.04f, 1.76f)
        lineToRelative(5.0f, 2.73f)
        curveToRelative(0.6f, 0.33f, 1.32f, 0.33f, 1.92f, 0.0f)
        lineToRelative(5.0f, -2.73f)
        curveToRelative(0.64f, -0.35f, 1.04f, -1.03f, 1.04f, -1.76f)
        verticalLineToRelative(-2.81f)
        lineToRelative(-6.04f, 3.3f)
        curveToRelative(-0.6f, 0.33f, -1.32f, 0.33f, -1.92f, 0.0f)
        lineTo(5.0f, 13.18f)
        close()
        moveTo(11.04f, 3.52f)
        lineToRelative(-8.43f, 4.6f)
        curveToRelative(-0.69f, 0.38f, -0.69f, 1.38f, 0.0f, 1.76f)
        lineToRelative(8.43f, 4.6f)
        curveToRelative(0.6f, 0.33f, 1.32f, 0.33f, 1.92f, 0.0f)
        lineTo(21.0f, 10.09f)
        lineTo(21.0f, 16.0f)
        curveToRelative(0.0f, 0.55f, 0.45f, 1.0f, 1.0f, 1.0f)
        reflectiveCurveToRelative(1.0f, -0.45f, 1.0f, -1.0f)
        lineTo(23.0f, 9.59f)
        curveToRelative(0.0f, -0.37f, -0.2f, -0.7f, -0.52f, -0.88f)
        lineToRelative(-9.52f, -5.19f)
        curveToRelative(-0.6f, -0.32f, -1.32f, -0.32f, -1.92f, 0.0f)
        close()
        }
        }
    }

    val Search: ImageVector by lazy {
        roundedIcon("Search") {
        materialPath {
        moveTo(15.5f, 14.0f)
        horizontalLineToRelative(-0.79f)
        lineToRelative(-0.28f, -0.27f)
        curveToRelative(1.2f, -1.4f, 1.82f, -3.31f, 1.48f, -5.34f)
        curveToRelative(-0.47f, -2.78f, -2.79f, -5.0f, -5.59f, -5.34f)
        curveToRelative(-4.23f, -0.52f, -7.79f, 3.04f, -7.27f, 7.27f)
        curveToRelative(0.34f, 2.8f, 2.56f, 5.12f, 5.34f, 5.59f)
        curveToRelative(2.03f, 0.34f, 3.94f, -0.28f, 5.34f, -1.48f)
        lineToRelative(0.27f, 0.28f)
        verticalLineToRelative(0.79f)
        lineToRelative(4.25f, 4.25f)
        curveToRelative(0.41f, 0.41f, 1.08f, 0.41f, 1.49f, 0.0f)
        curveToRelative(0.41f, -0.41f, 0.41f, -1.08f, 0.0f, -1.49f)
        lineTo(15.5f, 14.0f)
        close()
        moveTo(9.5f, 14.0f)
        curveTo(7.01f, 14.0f, 5.0f, 11.99f, 5.0f, 9.5f)
        reflectiveCurveTo(7.01f, 5.0f, 9.5f, 5.0f)
        reflectiveCurveTo(14.0f, 7.01f, 14.0f, 9.5f)
        reflectiveCurveTo(11.99f, 14.0f, 9.5f, 14.0f)
        close()
        }
        }
    }

    val ShoppingBag: ImageVector by lazy {
        roundedIcon("ShoppingBag") {
        materialPath {
        moveTo(18.0f, 6.0f)
        horizontalLineToRelative(-2.0f)
        curveToRelative(0.0f, -2.21f, -1.79f, -4.0f, -4.0f, -4.0f)
        reflectiveCurveTo(8.0f, 3.79f, 8.0f, 6.0f)
        horizontalLineTo(6.0f)
        curveTo(4.9f, 6.0f, 4.0f, 6.9f, 4.0f, 8.0f)
        verticalLineToRelative(12.0f)
        curveToRelative(0.0f, 1.1f, 0.9f, 2.0f, 2.0f, 2.0f)
        horizontalLineToRelative(12.0f)
        curveToRelative(1.1f, 0.0f, 2.0f, -0.9f, 2.0f, -2.0f)
        verticalLineTo(8.0f)
        curveTo(20.0f, 6.9f, 19.1f, 6.0f, 18.0f, 6.0f)
        close()
        moveTo(10.0f, 10.0f)
        curveToRelative(0.0f, 0.55f, -0.45f, 1.0f, -1.0f, 1.0f)
        reflectiveCurveToRelative(-1.0f, -0.45f, -1.0f, -1.0f)
        verticalLineTo(8.0f)
        horizontalLineToRelative(2.0f)
        verticalLineTo(10.0f)
        close()
        moveTo(12.0f, 4.0f)
        curveToRelative(1.1f, 0.0f, 2.0f, 0.9f, 2.0f, 2.0f)
        horizontalLineToRelative(-4.0f)
        curveTo(10.0f, 4.9f, 10.9f, 4.0f, 12.0f, 4.0f)
        close()
        moveTo(16.0f, 10.0f)
        curveToRelative(0.0f, 0.55f, -0.45f, 1.0f, -1.0f, 1.0f)
        reflectiveCurveToRelative(-1.0f, -0.45f, -1.0f, -1.0f)
        verticalLineTo(8.0f)
        horizontalLineToRelative(2.0f)
        verticalLineTo(10.0f)
        close()
        }
        }
    }

    val Smartphone: ImageVector by lazy {
        roundedIcon("Smartphone") {
        materialPath {
        moveTo(17.0f, 1.01f)
        lineTo(7.0f, 1.0f)
        curveToRelative(-1.1f, 0.0f, -2.0f, 0.9f, -2.0f, 2.0f)
        verticalLineToRelative(18.0f)
        curveToRelative(0.0f, 1.1f, 0.9f, 2.0f, 2.0f, 2.0f)
        horizontalLineToRelative(10.0f)
        curveToRelative(1.1f, 0.0f, 2.0f, -0.9f, 2.0f, -2.0f)
        verticalLineTo(3.0f)
        curveToRelative(0.0f, -1.1f, -0.9f, -1.99f, -2.0f, -1.99f)
        close()
        moveTo(17.0f, 19.0f)
        horizontalLineTo(7.0f)
        verticalLineTo(5.0f)
        horizontalLineToRelative(10.0f)
        verticalLineToRelative(14.0f)
        close()
        }
        }
    }

    val Spa: ImageVector by lazy {
        roundedIcon("Spa") {
        materialPath {
        moveTo(15.49f, 9.63f)
        curveToRelative(-0.16f, -2.42f, -1.03f, -4.79f, -2.64f, -6.76f)
        curveToRelative(-0.41f, -0.5f, -1.16f, -0.5f, -1.57f, 0.0f)
        curveToRelative(-1.65f, 1.98f, -2.57f, 4.35f, -2.77f, 6.76f)
        curveToRelative(1.28f, 0.68f, 2.46f, 1.56f, 3.49f, 2.63f)
        curveToRelative(1.03f, -1.06f, 2.21f, -1.94f, 3.49f, -2.63f)
        close()
        moveTo(8.99f, 12.28f)
        curveToRelative(-0.14f, -0.1f, -0.3f, -0.19f, -0.45f, -0.29f)
        curveToRelative(0.15f, 0.11f, 0.31f, 0.19f, 0.45f, 0.29f)
        close()
        moveTo(15.41f, 12.03f)
        curveToRelative(-0.13f, 0.09f, -0.27f, 0.16f, -0.4f, 0.26f)
        curveToRelative(0.13f, -0.1f, 0.27f, -0.17f, 0.4f, -0.26f)
        close()
        moveTo(12.0f, 15.45f)
        curveToRelative(-1.95f, -2.97f, -5.14f, -5.03f, -8.83f, -5.39f)
        curveToRelative(-0.64f, -0.06f, -1.17f, 0.47f, -1.11f, 1.11f)
        curveToRelative(0.45f, 4.8f, 3.65f, 8.78f, 7.98f, 10.33f)
        curveToRelative(0.63f, 0.23f, 1.29f, 0.4f, 1.97f, 0.51f)
        curveToRelative(0.68f, -0.12f, 1.33f, -0.29f, 1.97f, -0.51f)
        curveToRelative(4.33f, -1.55f, 7.53f, -5.52f, 7.98f, -10.33f)
        curveToRelative(0.06f, -0.64f, -0.48f, -1.17f, -1.11f, -1.11f)
        curveToRelative(-3.71f, 0.36f, -6.9f, 2.42f, -8.85f, 5.39f)
        close()
        }
        }
    }

    val SportsEsports: ImageVector by lazy {
        roundedIcon("SportsEsports") {
        materialPath {
        moveTo(21.58f, 16.09f)
        lineToRelative(-1.09f, -7.66f)
        curveTo(20.21f, 6.46f, 18.52f, 5.0f, 16.53f, 5.0f)
        horizontalLineTo(7.47f)
        curveTo(5.48f, 5.0f, 3.79f, 6.46f, 3.51f, 8.43f)
        lineToRelative(-1.09f, 7.66f)
        curveTo(2.2f, 17.63f, 3.39f, 19.0f, 4.94f, 19.0f)
        horizontalLineToRelative(0.0f)
        curveToRelative(0.68f, 0.0f, 1.32f, -0.27f, 1.8f, -0.75f)
        lineTo(9.0f, 16.0f)
        horizontalLineToRelative(6.0f)
        lineToRelative(2.25f, 2.25f)
        curveToRelative(0.48f, 0.48f, 1.13f, 0.75f, 1.8f, 0.75f)
        horizontalLineToRelative(0.0f)
        curveTo(20.61f, 19.0f, 21.8f, 17.63f, 21.58f, 16.09f)
        close()
        moveTo(11.0f, 11.0f)
        horizontalLineTo(9.0f)
        verticalLineToRelative(2.0f)
        horizontalLineTo(8.0f)
        verticalLineToRelative(-2.0f)
        horizontalLineTo(6.0f)
        verticalLineToRelative(-1.0f)
        horizontalLineToRelative(2.0f)
        verticalLineTo(8.0f)
        horizontalLineToRelative(1.0f)
        verticalLineToRelative(2.0f)
        horizontalLineToRelative(2.0f)
        verticalLineTo(11.0f)
        close()
        moveTo(15.0f, 10.0f)
        curveToRelative(-0.55f, 0.0f, -1.0f, -0.45f, -1.0f, -1.0f)
        curveToRelative(0.0f, -0.55f, 0.45f, -1.0f, 1.0f, -1.0f)
        reflectiveCurveToRelative(1.0f, 0.45f, 1.0f, 1.0f)
        curveTo(16.0f, 9.55f, 15.55f, 10.0f, 15.0f, 10.0f)
        close()
        moveTo(17.0f, 13.0f)
        curveToRelative(-0.55f, 0.0f, -1.0f, -0.45f, -1.0f, -1.0f)
        curveToRelative(0.0f, -0.55f, 0.45f, -1.0f, 1.0f, -1.0f)
        reflectiveCurveToRelative(1.0f, 0.45f, 1.0f, 1.0f)
        curveTo(18.0f, 12.55f, 17.55f, 13.0f, 17.0f, 13.0f)
        close()
        }
        }
    }

    val Work: ImageVector by lazy {
        roundedIcon("Work") {
        materialPath {
        moveTo(20.0f, 6.0f)
        horizontalLineToRelative(-4.0f)
        lineTo(16.0f, 4.0f)
        curveToRelative(0.0f, -1.11f, -0.89f, -2.0f, -2.0f, -2.0f)
        horizontalLineToRelative(-4.0f)
        curveToRelative(-1.11f, 0.0f, -2.0f, 0.89f, -2.0f, 2.0f)
        verticalLineToRelative(2.0f)
        lineTo(4.0f, 6.0f)
        curveToRelative(-1.11f, 0.0f, -1.99f, 0.89f, -1.99f, 2.0f)
        lineTo(2.0f, 19.0f)
        curveToRelative(0.0f, 1.11f, 0.89f, 2.0f, 2.0f, 2.0f)
        horizontalLineToRelative(16.0f)
        curveToRelative(1.11f, 0.0f, 2.0f, -0.89f, 2.0f, -2.0f)
        lineTo(22.0f, 8.0f)
        curveToRelative(0.0f, -1.11f, -0.89f, -2.0f, -2.0f, -2.0f)
        close()
        moveTo(14.0f, 6.0f)
        horizontalLineToRelative(-4.0f)
        lineTo(10.0f, 4.0f)
        horizontalLineToRelative(4.0f)
        verticalLineToRelative(2.0f)
        close()
        }
        }
    }

}

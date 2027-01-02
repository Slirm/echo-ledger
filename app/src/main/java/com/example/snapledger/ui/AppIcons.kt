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
 * 鏈湴绮剧畝鍥炬爣搴擄紙浠呬繚鐣欓」鐩綋鍓嶅疄闄呯敤鍒扮殑 33 涓?Material Rounded 鐭㈤噺鍥炬爣锛夈€?
 *
 * 宸茬Щ闄や綋閲忓簽澶х殑 `androidx.compose.material:material-icons-extended` 鏁村寘渚濊禆浠ユ樉钁楀姞蹇紪璇戜笌 R8 鎵撳寘閫熷害銆?
 *
 * 浠ュ悗濡傞渶鏂板鍥炬爣锛屽彲鎸変互涓嬩换涓€鏂瑰紡鐩存帴鑾峰彇锛?
 * 1. 璁块棶 Google 瀹樻柟 Material Symbols锛坔ttps://fonts.google.com/icons锛岄鏍奸€?Rounded锛夛紝
 *    鐩存帴涓嬭浇 Android Vector XML 鏀捐繘 `app/src/main/res/drawable/` 鍚庨€氳繃 `painterResource` 浣跨敤锛?
 * 2. 鎴栧湪 `app/build.gradle.kts` 涓存椂鍔犲洖 `androidx.compose.material:material-icons-extended`锛?
 *    浠庢湰鍦?Gradle 缂撳瓨鐨?`material-icons-extended-*-sources.jar` 涓鍒跺搴斿浘鏍囩殑 `materialPath` 浠ｇ爜绮樿创鍒版湰鏂囦欢鍚庡啀绉婚櫎渚濊禆銆?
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

    val Visibility: ImageVector by lazy {
        roundedIcon("Visibility") {
            path(
                fill = null,
                stroke = SolidColor(Color.Black),
                strokeLineWidth = 1.9f,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round
            ) {
                moveTo(2.5f, 12.0f)
                curveTo(4.8f, 7.8f, 8.2f, 5.8f, 12.0f, 5.8f)
                curveTo(15.8f, 5.8f, 19.2f, 7.8f, 21.5f, 12.0f)
                curveTo(19.2f, 16.2f, 15.8f, 18.2f, 12.0f, 18.2f)
                curveTo(8.2f, 18.2f, 4.8f, 16.2f, 2.5f, 12.0f)
                close()
                moveTo(12.0f, 9.2f)
                arcTo(2.8f, 2.8f, 0.0f, true, true, 11.99f, 9.2f)
                close()
            }
        }
    }

    val VisibilityOff: ImageVector by lazy {
        roundedIcon("VisibilityOff") {
            path(
                fill = null,
                stroke = SolidColor(Color.Black),
                strokeLineWidth = 1.9f,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round
            ) {
                // Closed eyelid downward curve
                moveTo(3.0f, 10.2f)
                curveTo(5.4f, 14.0f, 8.4f, 15.6f, 12.0f, 15.6f)
                curveTo(15.6f, 15.6f, 18.6f, 14.0f, 21.0f, 10.2f)
                // Three subtle lashes
                moveTo(12.0f, 15.6f)
                lineTo(12.0f, 18.8f)
                moveTo(7.1f, 14.3f)
                lineTo(5.4f, 17.0f)
                moveTo(16.9f, 14.3f)
                lineTo(18.6f, 17.0f)
            }
        }
    }

}

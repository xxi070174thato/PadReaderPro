package com.padreader.core.renderer

import androidx.compose.animation.core.SpringSpec
import androidx.compose.animation.core.spring
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * Apple Human Interface Guidelines, adapted to Compose on a tablet.
 *
 * Principles carried over from the HIG:
 * - Clarity: type hierarchy and spacing do the work, not boxes and borders.
 * - Deference: chrome recedes so the book is the interface; toolbars float
 *   as translucent materials over the page instead of taking layout space.
 * - Depth: grouped backgrounds, cards and sheets sit on distinct layers,
 *   separated by hairlines and soft shadows rather than heavy outlines.
 * - Direct manipulation + spring motion: controls follow the finger and
 *   settle with a lightly damped spring, never a linear tween.
 * - Minimum 44pt touch targets, 8pt spacing grid, readable line length.
 */
data class ApplePalette(
    val tint: Color,
    val label: Color,
    val secondaryLabel: Color,
    val tertiaryLabel: Color,
    val groupedBackground: Color,
    val card: Color,
    val separator: Color,
    val fill: Color,
    val chrome: Color
)

fun applePalette(dark: Boolean): ApplePalette = if (!dark) {
    ApplePalette(
        tint = Color(0xFF007AFF),
        label = Color(0xFF000000),
        secondaryLabel = Color(0x993C3C43),
        tertiaryLabel = Color(0x4D3C3C43),
        groupedBackground = Color(0xFFF2F2F7),
        card = Color(0xFFFFFFFF),
        separator = Color(0x493C3C43),
        fill = Color(0x1F787880),
        chrome = Color(0xE6FFFFFF)
    )
} else {
    ApplePalette(
        tint = Color(0xFF0A84FF),
        label = Color(0xFFFFFFFF),
        secondaryLabel = Color(0x99EBEBF5),
        tertiaryLabel = Color(0x4DEBEBF5),
        groupedBackground = Color(0xFF000000),
        card = Color(0xFF1C1C1E),
        separator = Color(0x99545458),
        fill = Color(0x3D787880),
        chrome = Color(0xE61C1C1E)
    )
}

/** HIG type scale (iPad): Large Title / Title / Headline / Body / Footnote. */
object AppleType {
    val largeTitle = TextStyle(
        fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.Bold,
        fontSize = 34.sp, lineHeight = 41.sp, letterSpacing = (-0.4).sp
    )
    val title1 = TextStyle(
        fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.Bold,
        fontSize = 28.sp, lineHeight = 34.sp, letterSpacing = (-0.3).sp
    )
    val title2 = TextStyle(
        fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.Bold,
        fontSize = 22.sp, lineHeight = 28.sp, letterSpacing = (-0.2).sp
    )
    val title3 = TextStyle(
        fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.SemiBold,
        fontSize = 20.sp, lineHeight = 25.sp
    )
    val headline = TextStyle(
        fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.SemiBold,
        fontSize = 17.sp, lineHeight = 22.sp
    )
    val body = TextStyle(
        fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.Normal,
        fontSize = 17.sp, lineHeight = 22.sp
    )
    val callout = TextStyle(
        fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.Normal,
        fontSize = 16.sp, lineHeight = 21.sp
    )
    val subheadline = TextStyle(
        fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.Normal,
        fontSize = 15.sp, lineHeight = 20.sp
    )
    val footnote = TextStyle(
        fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.Normal,
        fontSize = 13.sp, lineHeight = 18.sp
    )
    val caption = TextStyle(
        fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.Normal,
        fontSize = 12.sp, lineHeight = 16.sp
    )
    val captionSemibold = TextStyle(
        fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.SemiBold,
        fontSize = 12.sp, lineHeight = 16.sp
    )
}

object AppleLayout {
    /** Tablet screen margin. HIG: content is inset, never edge-to-edge text. */
    val screenMargin = 24.dp
    val sectionSpacing = 28.dp
    val cardRadius = RoundedCornerShape(16.dp)
    val sheetRadius = RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp)
    val chromeRadius = RoundedCornerShape(20.dp)
    val controlRadius = RoundedCornerShape(10.dp)
    val coverRadius = RoundedCornerShape(8.dp)
    /** HIG minimum touch target. */
    val minTouchTarget = 44.dp
    /** Comfortable reading measure on a 12.4" tablet. */
    val readableMaxWidth = 680.dp
}

/** Lightly damped springs — the HIG feel for sheets, chrome and page turns. */
object AppleMotion {
    val chrome: SpringSpec<Float> = spring(dampingRatio = 0.86f, stiffness = 420f)
    val chromeOffset: SpringSpec<IntOffset> = spring(dampingRatio = 0.86f, stiffness = 420f)
    val page: SpringSpec<Float> = spring(dampingRatio = 0.92f, stiffness = 320f)
    val press: SpringSpec<Float> = spring(dampingRatio = 0.72f, stiffness = 620f)
    val settle: SpringSpec<Float> = spring(dampingRatio = 0.88f, stiffness = 380f)
}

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
        tint = Color(0xFF1A1A1A),
        label = Color(0xFF1A1A1A),
        secondaryLabel = Color(0xFF8A8A8A),
        tertiaryLabel = Color(0xFFBDBDBD),
        groupedBackground = Color(0xFFFAFAF8),
        card = Color(0xFFFFFFFF),
        separator = Color(0xFFEEEEEE),
        fill = Color(0xFFF3F3F1),
        chrome = Color(0xF2FFFFFF)
    )
} else {
    ApplePalette(
        tint = Color(0xFFFFFFFF),
        label = Color(0xFFF5F5F5),
        secondaryLabel = Color(0xFF9A9A9A),
        tertiaryLabel = Color(0xFF6E6E6E),
        groupedBackground = Color(0xFF111111),
        card = Color(0xFF1A1A1A),
        separator = Color(0xFF2A2A2A),
        fill = Color(0xFF222222),
        chrome = Color(0xF21A1A1A)
    )
}

/** HIG type scale (iPad): Large Title / Title / Headline / Body / Footnote. */
object AppleType {
    val largeTitle = TextStyle(
        fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.Bold,
        fontSize = 30.sp, lineHeight = 36.sp, letterSpacing = (-0.4).sp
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
    val screenMargin = 32.dp
    val sectionSpacing = 28.dp
    val cardRadius = RoundedCornerShape(12.dp)
    val sheetRadius = RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp)
    val chromeRadius = RoundedCornerShape(16.dp)
    val controlRadius = RoundedCornerShape(10.dp)
    val coverRadius = RoundedCornerShape(6.dp)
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

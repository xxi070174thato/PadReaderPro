package com.padreader.core.renderer

import androidx.compose.ui.graphics.Color

enum class BackgroundPreset(
    val displayName: String,
    val bgColor: Color,
    val textColor: Color,
    val shaderMode: Int
) {
    PURE_WHITE("白", Color(0xFFFFFFFF), Color(0xFF1A1A1A), 0),
    WARM_PAPER("纸黄", Color(0xFFF5ECD8), Color(0xFF2B241B), 1),
    EYE_GREEN("护眼", Color(0xFFDCEAD7), Color(0xFF1E2B1E), 1),
    DARK_NIGHT("夜晚", Color(0xFF000000), Color(0xFFE5E5EA), 2),
    SOFT_GRAY("深灰", Color(0xFF2C2C2E), Color(0xFFE5E5EA), 2),
    CREAM("奶油", Color(0xFFFFF8E7), Color(0xFF33302A), 1),
    MIST_BLUE("雾蓝", Color(0xFFE3EDF7), Color(0xFF1F2A36), 1),
    SAKURA("樱粉", Color(0xFFFBE9EC), Color(0xFF36262A), 1),
    MINT("薄荷", Color(0xFFE2F2E9), Color(0xFF20302A), 1),
    LAVENDER("薰衣草", Color(0xFFECE7F7), Color(0xFF2C2738), 1),
    SEPIA_DARK("深棕", Color(0xFF3B2F2A), Color(0xFFE8DCC8), 2),
    CUSTOM("自定义", Color(0xFFF0EDE5), Color(0xFF202020), 1)
}

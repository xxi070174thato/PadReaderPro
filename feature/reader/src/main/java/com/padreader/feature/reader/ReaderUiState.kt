package com.padreader.feature.reader

import com.padreader.core.reflow.ReadingMode
import com.padreader.core.reflow.ReflowTypographyConfig
import com.padreader.core.renderer.BackgroundPreset
import com.padreader.core.renderer.PageTurnMode

/**
 * Reader UI state, separated from the composable so state transitions
 * can be reasoned about (and tested) without the view.
 */
data class ReaderUiState(
    val currentPage: Int = 0,
    val readingMode: ReadingMode = ReadingMode.ORIGINAL,
    val typography: ReflowTypographyConfig = ReflowTypographyConfig(),
    val background: BackgroundPreset = BackgroundPreset.PURE_WHITE,
    val pageTurnMode: PageTurnMode = PageTurnMode.CURL_3D,
    val chromeVisible: Boolean = true,
    val isConverting: Boolean = false,
    val convertProgress: String = ""
)

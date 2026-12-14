package com.padreader.feature.reader

import android.view.KeyEvent
import android.view.MotionEvent

data class StylusMappingConfig(
    val enabled: Boolean = true,
    val primaryNextKeyCode: Int = KeyEvent.KEYCODE_PAGE_DOWN,
    val secondaryPrevKeyCode: Int = KeyEvent.KEYCODE_PAGE_UP
)

class StylusPageController(
    private val configProvider: () -> StylusMappingConfig,
    private val onPrevPage: () -> Unit,
    private val onNextPage: () -> Unit
) {
    private var lastTriggerMs = 0L
    private var prevButtonState = 0

    fun handleKeyEvent(event: KeyEvent): Boolean {
        if (event.action != KeyEvent.ACTION_DOWN) return false
        val cfg = configProvider()
        if (!cfg.enabled) return false
        return when (event.keyCode) {
            cfg.primaryNextKeyCode, KeyEvent.KEYCODE_STYLUS_BUTTON_PRIMARY, KeyEvent.KEYCODE_PAGE_DOWN, KeyEvent.KEYCODE_STYLUS_BUTTON_TERTIARY -> {
                triggerWithDebounce(onNextPage); true
            }
            cfg.secondaryPrevKeyCode, KeyEvent.KEYCODE_STYLUS_BUTTON_SECONDARY, KeyEvent.KEYCODE_PAGE_UP -> {
                triggerWithDebounce(onPrevPage); true
            }
            else -> false
        }
    }

    fun handleMotionEvent(event: MotionEvent): Boolean {
        val cfg = configProvider()
        if (!cfg.enabled) return false
        val state = event.buttonState
        val primaryPressed = (state and MotionEvent.BUTTON_STYLUS_PRIMARY) != 0 && (prevButtonState and MotionEvent.BUTTON_STYLUS_PRIMARY) == 0
        val secondaryPressed = (state and MotionEvent.BUTTON_STYLUS_SECONDARY) != 0 && (prevButtonState and MotionEvent.BUTTON_STYLUS_SECONDARY) == 0
        prevButtonState = state
        return when {
            primaryPressed -> { triggerWithDebounce(onNextPage); true }
            secondaryPressed -> { triggerWithDebounce(onPrevPage); true }
            else -> false
        }
    }

    private fun triggerWithDebounce(action: () -> Unit) {
        val now = System.currentTimeMillis()
        if (now - lastTriggerMs >= 260L) {
            lastTriggerMs = now
            action()
        }
    }
}

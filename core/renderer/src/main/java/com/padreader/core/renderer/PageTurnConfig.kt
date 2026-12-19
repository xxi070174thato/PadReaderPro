package com.padreader.core.renderer

/**
 * Page-turn motion, aligned with the HarmonyOS build: the skeuomorphic
 * curl was deleted (it could freeze mid-page and block reading). A turn
 * is an instant page change plus an optional short (~200ms) fade/slide
 * that never gates the next command.
 */
enum class PageTurnMode(val label: String) {
    FADE("极简淡入"),
    NONE("无动画")
}

package dev.keycode.app.ui.components

import androidx.compose.runtime.mutableStateOf

/**
 * Signals when the conversation list is being dragged or flung.
 *
 * Embedded WebView cards run their own compositor, so page animation would otherwise
 * compete with message scrolling for the same frame budget. A single chat surface is
 * visible at a time, which makes a process-wide signal sufficient here.
 */
internal object ChatScrollingBus {
    val isScrolling = mutableStateOf(false)
}

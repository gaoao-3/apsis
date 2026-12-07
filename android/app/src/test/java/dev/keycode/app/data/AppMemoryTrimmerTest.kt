package dev.keycode.app.data

import android.content.ComponentCallbacks2
import org.junit.Assert.assertEquals
import org.junit.Test

@Suppress("DEPRECATION")
class AppMemoryTrimmerTest {

    @Test
    fun classifyTrimActionMapsAndroidLevelsAccurately() {
        assertEquals(MemoryTrimAction.NONE, AppMemoryTrimmer.classifyTrimAction(ComponentCallbacks2.TRIM_MEMORY_RUNNING_MODERATE))
        assertEquals(MemoryTrimAction.BACKGROUND_IDLE, AppMemoryTrimmer.classifyTrimAction(ComponentCallbacks2.TRIM_MEMORY_UI_HIDDEN))
        assertEquals(MemoryTrimAction.BACKGROUND_IDLE, AppMemoryTrimmer.classifyTrimAction(ComponentCallbacks2.TRIM_MEMORY_BACKGROUND))
        assertEquals(MemoryTrimAction.MODERATE, AppMemoryTrimmer.classifyTrimAction(ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW))
        assertEquals(MemoryTrimAction.MODERATE, AppMemoryTrimmer.classifyTrimAction(ComponentCallbacks2.TRIM_MEMORY_MODERATE))
        assertEquals(MemoryTrimAction.AGGRESSIVE, AppMemoryTrimmer.classifyTrimAction(ComponentCallbacks2.TRIM_MEMORY_RUNNING_CRITICAL))
        assertEquals(MemoryTrimAction.AGGRESSIVE, AppMemoryTrimmer.classifyTrimAction(ComponentCallbacks2.TRIM_MEMORY_COMPLETE))
    }

    @Test
    fun dispatchTrimInvokesRegisteredListenersAndRespectsUnregister() {
        val seen = mutableListOf<MemoryTrimAction>()
        val key = "test-trimmer-unit"
        AppMemoryTrimmer.register(key) { action ->
            seen.add(action)
            2
        }
        try {
            val r1 = AppMemoryTrimmer.dispatchTrim(ComponentCallbacks2.TRIM_MEMORY_UI_HIDDEN)
            assertEquals(MemoryTrimAction.BACKGROUND_IDLE, r1.action)
            assertEquals(listOf(MemoryTrimAction.BACKGROUND_IDLE), seen)

            AppMemoryTrimmer.unregister(key)
            seen.clear()
            AppMemoryTrimmer.dispatchTrim(ComponentCallbacks2.TRIM_MEMORY_COMPLETE)
            assertEquals(emptyList<MemoryTrimAction>(), seen)
        } finally {
            AppMemoryTrimmer.unregister(key)
        }
    }
}

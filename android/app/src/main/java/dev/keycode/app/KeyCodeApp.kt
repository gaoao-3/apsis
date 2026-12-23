package dev.keycode.app

import android.app.Application
import android.content.ComponentCallbacks2
import dev.keycode.app.data.AppMemoryTrimmer
import dev.keycode.app.data.KeyCodeStore
import dev.keycode.app.service.NotificationHelper
import dev.keycode.app.ui.components.DiagramRenderer
import dev.keycode.app.ui.components.EmbeddedWebWarmer

class KeyCodeApp : Application() {
    lateinit var store: KeyCodeStore
        private set

    override fun onCreate() {
        super.onCreate()
        NotificationHelper.ensureChannels(this)
        store = KeyCodeStore(this)
        dev.keycode.app.ui.theme.ThemePackRepository.warmUpAsync(this)
        store.fluidCloud.ensureChannel()

        // 注册全局隐藏 WebView / 位图缓存 / 离屏纹理回收钩子
        AppMemoryTrimmer.register("embedded-web-warmer") { action ->
            EmbeddedWebWarmer.trimForMemory(action)
        }
        AppMemoryTrimmer.register("diagram-renderer") { action ->
            DiagramRenderer.trimMemory(action)
        }
    }

    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        AppMemoryTrimmer.dispatchTrim(level)
    }

    @Suppress("DEPRECATION")
    @Deprecated("Deprecated in Java")
    override fun onLowMemory() {
        super.onLowMemory()
        AppMemoryTrimmer.dispatchTrim(ComponentCallbacks2.TRIM_MEMORY_COMPLETE)
    }
}

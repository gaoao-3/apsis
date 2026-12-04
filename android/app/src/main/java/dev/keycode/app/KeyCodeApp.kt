package dev.keycode.app

import android.app.Application
import dev.keycode.app.data.KeyCodeStore
import dev.keycode.app.service.NotificationHelper

class KeyCodeApp : Application() {
    lateinit var store: KeyCodeStore
        private set

    override fun onCreate() {
        super.onCreate()
        NotificationHelper.ensureChannels(this)
        store = KeyCodeStore(this)
        store.fluidCloud.ensureChannel()
    }
}

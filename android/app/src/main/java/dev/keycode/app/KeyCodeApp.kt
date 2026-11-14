package dev.keycode.app

import android.app.Application
import dev.keycode.app.data.KeyCodeStore

class KeyCodeApp : Application() {
    lateinit var store: KeyCodeStore
        private set

    override fun onCreate() {
        super.onCreate()
        store = KeyCodeStore(this)
    }
}

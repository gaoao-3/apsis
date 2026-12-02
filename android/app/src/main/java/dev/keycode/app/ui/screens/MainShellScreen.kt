package dev.keycode.app.ui.screens

import androidx.compose.animation.Crossfade
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import dev.keycode.app.data.KeyCodeStore
import dev.keycode.app.ui.components.EditorialBottomBar
import dev.keycode.app.ui.components.RootTab
import dev.keycode.app.ui.theme.LocalKeyCodePalette
import dev.keycode.app.ui.theme.MotionTokens

@Composable
fun MainShellScreen(
    store: KeyCodeStore,
    onOpenThread: (String) -> Unit,
    onOpenBrowser: () -> Unit,
    onOpenWorkspace: (String) -> Unit,
    onOpenSettingsSubPage: (String) -> Unit,
    onNavigateToWorktrees: () -> Unit,
) {
    val state by store.state.collectAsState()
    val palette = LocalKeyCodePalette.current
    var selectedTab by rememberSaveable { mutableStateOf(RootTab.SESSIONS) }

    val attentionCount = remember(state.threads) {
        state.threads.count { it.status == "waiting" }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(palette.canvas),
    ) {
        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth(),
        ) {
            Crossfade(
                targetState = selectedTab,
                animationSpec = MotionTokens.FadeTween,
                label = "root-tab-crossfade",
            ) { tab ->
                when (tab) {
                    RootTab.SESSIONS -> {
                        HomeScreen(
                            store = store,
                            onOpenThread = onOpenThread,
                            onOpenBrowser = onOpenBrowser,
                            onOpenSettings = { selectedTab = RootTab.SETTINGS },
                            onOpenWorkspace = onOpenWorkspace,
                            embeddedInShell = true,
                        )
                    }
                    RootTab.HOST -> {
                        HostRootScreen(
                            store = store,
                            onOpenThread = onOpenThread,
                        )
                    }
                    RootTab.SETTINGS -> {
                        SettingsRootScreen(
                            store = store,
                            onOpenAppearance = { onOpenSettingsSubPage("appearance") },
                            onOpenChat = { onOpenSettingsSubPage("chat") },
                            onOpenChannels = { onOpenSettingsSubPage("channels") },
                            onOpenNotifications = { onOpenSettingsSubPage("notifications") },
                            onNavigateToWorktrees = onNavigateToWorktrees,
                        )
                    }
                }
            }
        }

        EditorialBottomBar(
            selectedTab = selectedTab,
            onSelectTab = { selectedTab = it },
            attentionCount = attentionCount,
            connectionState = state.connectionState,
        )
    }
}

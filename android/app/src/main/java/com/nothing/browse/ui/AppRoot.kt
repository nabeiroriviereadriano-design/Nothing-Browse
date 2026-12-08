package com.nothing.browse.ui

import android.app.Activity
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.nothing.browse.app
import com.nothing.browse.ui.components.ToastHost
import com.nothing.browse.ui.screens.BookmarksScreen
import com.nothing.browse.ui.screens.BrowserScreen
import com.nothing.browse.ui.screens.ContextMenuHost
import com.nothing.browse.ui.screens.DownloadSheet
import com.nothing.browse.ui.screens.DownloadsScreen
import com.nothing.browse.ui.screens.ExtensionPopupHost
import com.nothing.browse.ui.screens.ExtensionsScreen
import com.nothing.browse.ui.screens.HistoryScreen
import com.nothing.browse.ui.screens.MenuSheet
import com.nothing.browse.ui.screens.PromptHost
import com.nothing.browse.ui.screens.SettingsScreen
import com.nothing.browse.ui.screens.TabsScreen
import com.nothing.browse.ui.screens.UpdateDialog
import com.nothing.browse.ui.screens.UrlEditor
import com.nothing.browse.ui.theme.Nb

@Composable
fun AppRoot() {
    val c = Nb.c
    val tm = app.tabs
    val activity = LocalContext.current as? Activity

    Box(Modifier.fillMaxSize().background(c.bg)) {
        // Le navigateur reste toujours composé : la page garde son état sous les autres écrans.
        BrowserScreen()

        AnimatedVisibility(Nav.editingUrl, enter = fadeIn(), exit = fadeOut()) { UrlEditor(tm.current) }

        val screen = Nav.screen
        AnimatedVisibility(
            visible = screen != Screen.BROWSER,
            enter = fadeIn() + slideInHorizontally { it / 6 },
            exit = fadeOut() + slideOutHorizontally { it / 6 },
        ) {
            Box(Modifier.fillMaxSize().background(c.bg)) {
                when (screen) {
                    Screen.TABS -> TabsScreen()
                    Screen.DOWNLOADS -> DownloadsScreen()
                    Screen.EXTENSIONS -> ExtensionsScreen()
                    Screen.BOOKMARKS -> BookmarksScreen()
                    Screen.HISTORY -> HistoryScreen()
                    Screen.SETTINGS -> SettingsScreen()
                    Screen.BROWSER -> {}
                }
            }
        }

        if (Nav.menuOpen) MenuSheet(tm.current)
        Nav.analysis?.let { DownloadSheet(it) }
        ContextMenuHost()
        ExtensionPopupHost()
        PromptHost()
        UpdateDialog()

        ToastHost(Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(bottom = 84.dp))
    }

    BackHandler {
        val tab = tm.current
        when {
            app.prompts.contextMenu != null -> app.prompts.contextMenu = null
            Nav.analysis != null -> Nav.closeDownload()
            Nav.menuOpen -> Nav.menuOpen = false
            Nav.editingUrl -> Nav.editingUrl = false
            Nav.findOpen -> { Nav.findOpen = false; tab?.session?.finder?.clear() }
            Nav.screen != Screen.BROWSER -> Nav.screen = Screen.BROWSER
            tab != null && tm.back(tab) -> {}
            else -> activity?.moveTaskToBack(true)
        }
    }
}

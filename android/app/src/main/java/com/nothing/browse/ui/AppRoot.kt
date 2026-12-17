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
import androidx.compose.runtime.key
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
import com.nothing.browse.ui.screens.GalleryScreen
import com.nothing.browse.ui.screens.GalleryViewer
import com.nothing.browse.ui.screens.HistoryScreen
import com.nothing.browse.ui.screens.MenuSheet
import com.nothing.browse.ui.screens.PromptHost
import com.nothing.browse.ui.screens.SecretActions
import com.nothing.browse.ui.screens.SecretLockScreen
import com.nothing.browse.ui.screens.SecretSettingsSheet
import com.nothing.browse.ui.screens.SecretSetupScreen
import com.nothing.browse.ui.screens.SettingsScreen
import com.nothing.browse.ui.screens.TabsScreen
import com.nothing.browse.ui.screens.UpdateDialog
import com.nothing.browse.ui.screens.UrlEditor
import com.nothing.browse.ui.screens.BackupScreen
import com.nothing.browse.ui.screens.PasswordsScreen
import com.nothing.browse.ui.screens.ToolsSheet
import com.nothing.browse.ui.screens.TranslateSheet
import com.nothing.browse.ui.screens.TranslationModelsSheet
import com.nothing.browse.ui.theme.Nb

@Composable
fun AppRoot() {
    val c = Nb.c
    val tm = app.tabs
    val activity = LocalContext.current as? Activity

    Box(Modifier.fillMaxSize().background(c.bg)) {
        // Le navigateur reste toujours composé : la page garde son état sous les autres écrans.
        BrowserScreen()
        // Petite fenêtre (image dans l'image) : la page seule, sans barres ni panneaux.
        if (Nav.pip) return@Box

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
                    Screen.GALLERY -> GalleryScreen()
                    Screen.EXTENSIONS -> ExtensionsScreen()
                    Screen.BOOKMARKS -> BookmarksScreen()
                    Screen.HISTORY -> HistoryScreen()
                    Screen.SETTINGS -> SettingsScreen()
                    Screen.PASSWORDS -> PasswordsScreen()
                    Screen.BACKUP -> BackupScreen()
                    Screen.BROWSER -> {}
                }
            }
        }

        val vault = app.vault
        val locked = vault.showLock || (tm.secretMode && !vault.unlocked)
        // Rien de l'espace secret ne doit apparaître par-dessus l'écran de verrouillage.
        if (!locked && !vault.showSetup) {
            // Nouvelle ouverture = nouvelle visionneuse (position de départ respectée).
            Nav.viewer?.let { v -> key(v) { GalleryViewer(v) } }
            Nav.toolsFor?.let { id -> app.library.byId(id)?.let { ToolsSheet(it) } ?: run { Nav.toolsFor = null } }
            Nav.translateFor?.let { id -> tm.byId(id)?.let { TranslateSheet(it) } ?: run { Nav.translateFor = null } }
            if (Nav.translationModels) TranslationModelsSheet()
            if (Nav.menuOpen) MenuSheet(tm.current)
            Nav.analysis?.let { DownloadSheet(it) }
            ContextMenuHost()
            ExtensionPopupHost()
            PromptHost()
            if (vault.showSettings && tm.secretMode) SecretSettingsSheet()
        }
        if (!locked && !vault.showSetup) UpdateDialog()
        if (vault.showSetup) SecretSetupScreen()
        else if (locked) SecretLockScreen()

        ToastHost(Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(bottom = 84.dp))
    }

    BackHandler {
        val tab = tm.current
        val vault = app.vault
        when {
            vault.showSetup -> vault.showSetup = false
            vault.showLock && !tm.secretMode -> SecretActions.cancelLock()
            tm.secretMode && !vault.unlocked -> activity?.moveTaskToBack(true)
            app.prompts.contextMenu != null -> app.prompts.contextMenu = null
            Nav.analysis != null -> Nav.closeDownload()
            Nav.toolsFor != null -> Nav.toolsFor = null
            Nav.translateFor != null -> Nav.translateFor = null
            Nav.translationModels -> Nav.translationModels = false
            Nav.viewer != null -> Nav.viewer = null
            Nav.screen == Screen.GALLERY && Nav.gallerySelection.isNotEmpty() -> Nav.gallerySelection.clear()
            Nav.menuOpen -> Nav.menuOpen = false
            Nav.editingUrl -> Nav.editingUrl = false
            Nav.findOpen -> { Nav.findOpen = false; tab?.session?.finder?.clear() }
            Nav.screen == Screen.PASSWORDS && !tm.secretMode -> Nav.screen = Screen.SETTINGS
            Nav.screen == Screen.BACKUP && !Nav.backupFromSecret -> Nav.screen = Screen.SETTINGS
            Nav.screen != Screen.BROWSER -> Nav.screen = Screen.BROWSER
            tab != null && tm.back(tab) -> {}
            else -> activity?.moveTaskToBack(true)
        }
    }
}

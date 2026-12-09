package com.nothing.browse.ui

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.nothing.browse.app
import com.nothing.browse.browser.Tab
import com.nothing.browse.download.Analysis

enum class Screen { BROWSER, TABS, DOWNLOADS, EXTENSIONS, BOOKMARKS, HISTORY, SETTINGS }

/** État d'interface global (écran affiché, panneaux ouverts). */
object Nav {
    var screen by mutableStateOf(Screen.BROWSER)
    var editingUrl by mutableStateOf(false)
    var menuOpen by mutableStateOf(false)
    var findOpen by mutableStateOf(false)
    var analysis by mutableStateOf<Analysis?>(null)
    var tabsPrivate by mutableStateOf(false)

    fun open(s: Screen) {
        menuOpen = false
        editingUrl = false
        screen = s
    }

    /** Ouvre la fenêtre « Télécharger la vidéo » pour l'onglet. */
    fun openDownload(tab: Tab, focusUrl: String? = null) {
        menuOpen = false
        analysis?.dispose()
        val a = Analysis(app, tab.url, tab.title, tab.private, tab.media.toList(), focusUrl, tab.secret, tab.cookieStore)
        analysis = a
        a.start()
    }

    /** Analyse une adresse sans l'ouvrir (lien d'une miniature, lien partagé). */
    fun openDownloadForUrl(url: String, private: Boolean) {
        menuOpen = false
        analysis?.dispose()
        val a = Analysis(app, url, "", private, emptyList(), secret = app.tabs.secretMode, cookieStore = app.tabs.current?.cookieStore)
        analysis = a
        a.start()
    }

    fun closeDownload() {
        analysis?.dispose()
        analysis = null
    }
}

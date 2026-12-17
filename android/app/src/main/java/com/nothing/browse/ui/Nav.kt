package com.nothing.browse.ui

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.nothing.browse.app
import com.nothing.browse.browser.Tab
import com.nothing.browse.download.Analysis
import com.nothing.browse.download.MediaItem

enum class Screen { BROWSER, TABS, DOWNLOADS, GALLERY, EXTENSIONS, BOOKMARKS, HISTORY, SETTINGS, PASSWORDS, BACKUP }

/** Visionneuse plein écran : liste d'éléments de la galerie et position de départ. */
data class ViewerState(val ids: List<Long>, val start: Int)

/** État d'interface global (écran affiché, panneaux ouverts). */
object Nav {
    var screen by mutableStateOf(Screen.BROWSER)
    var editingUrl by mutableStateOf(false)
    var menuOpen by mutableStateOf(false)
    var findOpen by mutableStateOf(false)
    var analysis by mutableStateOf<Analysis?>(null)
    var tabsPrivate by mutableStateOf(false)
    var viewer by mutableStateOf<ViewerState?>(null)
    /** Appli affichée en petite fenêtre (image dans l'image) : la page seule. */
    var pip by mutableStateOf(false)
    /** Fenêtre « Traduire » ouverte pour cet onglet. */
    var translateFor by mutableStateOf<Long?>(null)
    /** Gestion des langues de traduction téléchargées. */
    var translationModels by mutableStateOf(false)
    /** Écran Sauvegarde ouvert depuis les réglages de l'espace secret. */
    var backupFromSecret by mutableStateOf(false)
    /** Outils vidéo ouverts pour cet élément de la galerie. */
    var toolsFor by mutableStateOf<Long?>(null)
    /** Sélection multiple dans la galerie. */
    val gallerySelection = mutableStateListOf<Long>()

    fun openViewer(item: MediaItem, list: List<MediaItem>) {
        val ids = list.map { it.id }.ifEmpty { listOf(item.id) }
        viewer = ViewerState(ids, ids.indexOf(item.id).coerceAtLeast(0))
    }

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

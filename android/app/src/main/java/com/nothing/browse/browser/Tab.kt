package com.nothing.browse.browser

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.ImageBitmap
import org.mozilla.geckoview.GeckoSession
import org.mozilla.geckoview.WebExtension

const val HOME_URL = "about:home"

/** Flux vidéo repéré sur la page par l'extension intégrée (requêtes réseau + balises <video>). */
data class DetectedMedia(
    val url: String,
    val kind: String, // hls | dash | file
    val mime: String,
    val size: Long,
    val frameUrl: String,
    val time: Long,
)

class Tab(val id: Long, val private: Boolean, initialUrl: String, val secret: Boolean = false) {
    var session by mutableStateOf<GeckoSession?>(null)
    var url by mutableStateOf(initialUrl)
    var title by mutableStateOf("")
    var progress by mutableIntStateOf(0)
    var loading by mutableStateOf(false)
    var canGoBack by mutableStateOf(false)
    var canGoForward by mutableStateOf(false)
    var secure by mutableStateOf(true)
    var desktop by mutableStateOf(false)
    var fullscreen by mutableStateOf(false)
    var thumbnail by mutableStateOf<ImageBitmap?>(null)
    /** Page d'accueil Nothing affichée à la place du contenu web. */
    var showHome by mutableStateOf(initialUrl == HOME_URL)
    /** L'onglet a démarré sur l'accueil : « retour » depuis la 1re page y revient. */
    var homeBelow = initialUrl == HOME_URL
    var parentId: Long? = null
    var lastUsed = System.currentTimeMillis()
    /** Historique de navigation sérialisé par GeckoView (restauration après redémarrage). */
    var sessionState: String? = null
    /** Magasin de cookies de l'onglet vu par les extensions (conteneur de l'espace secret). */
    var cookieStore: String? = null

    /** Une vidéo de la page est en lecture (signalé par le script de la page). */
    var videoPlaying by mutableStateOf(false)
    /** Dimensions de la vidéo en lecture (format de la fenêtre image dans l'image). */
    var videoW = 0
    var videoH = 0
    /** Canal vers le script de la page (image dans l'image, etc.). */
    var contentPort: WebExtension.Port? = null

    /** Traduction de la page (langue détectée, langue demandée, état). */
    var pageLang by mutableStateOf<String?>(null)
    var translatedTo by mutableStateOf<String?>(null)
    var translating by mutableStateOf(false)
    var translateError by mutableStateOf<String?>(null)

    val media = mutableStateListOf<DetectedMedia>()
    /** Boutons d'extensions propres à cet onglet (badges uBlock, etc.). */
    val extActions = mutableStateMapOf<String, WebExtension.Action>()

    val displayTitle: String
        get() = when {
            showHome -> "Accueil"
            title.isNotBlank() -> title
            else -> hostOf(url).ifBlank { url }
        }
}

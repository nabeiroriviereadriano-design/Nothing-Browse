package com.nothing.browse.browser

import android.app.Activity
import android.net.Uri
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import java.util.concurrent.atomic.AtomicLong

private val ids = AtomicLong(1)

data class ChoiceItem(
    val id: String,
    val label: String,
    val selected: Boolean,
    val disabled: Boolean,
    val separator: Boolean,
    val group: Boolean,
    val depth: Int,
)

/** Fenêtres demandées par les pages, les extensions ou l'app ; affichées une par une. */
sealed class UiPrompt {
    val id: Long = ids.getAndIncrement()
    /** Appelé si la page retire elle-même la demande (navigation, timeout…). */
    var onCancelled: (() -> Unit)? = null

    class Alert(val title: String, val message: String, val onDone: () -> Unit) : UiPrompt()

    class Confirm(
        val title: String,
        val message: String,
        val positive: String,
        val negative: String?,
        val destructive: Boolean = false,
        val onResult: (Boolean?) -> Unit,
    ) : UiPrompt()

    class TextInput(
        val title: String,
        val message: String,
        val default: String,
        val onResult: (String?) -> Unit,
    ) : UiPrompt()

    class Auth(
        val title: String,
        val message: String,
        val username: String,
        val onlyPassword: Boolean,
        val onResult: (Pair<String, String>?) -> Unit,
    ) : UiPrompt()

    class Choice(
        val title: String,
        val message: String,
        val multiple: Boolean,
        val items: List<ChoiceItem>,
        val onResult: (List<String>?) -> Unit,
    ) : UiPrompt()

    class ColorPick(val default: String?, val onResult: (String?) -> Unit) : UiPrompt()

    /** « Enregistrer le mot de passe ? » ; résultat : identifiant retenu, ou null. */
    class LoginSave(
        val host: String,
        val username: String,
        val password: String,
        val update: Boolean,
        val onResult: (action: LoginAction, username: String) -> Unit,
    ) : UiPrompt()

    /** Choix du compte à utiliser sur un formulaire de connexion. */
    class LoginSelect(
        val host: String,
        val choices: List<Pair<String, String>>, // (identifiant, détail)
        val onResult: (Int?) -> Unit,
    ) : UiPrompt()

    class ExtensionInstall(
        val name: String,
        val version: String,
        val permissions: List<String>,
        val origins: List<String>,
        val update: Boolean,
        val onResult: (allow: Boolean, allowPrivate: Boolean) -> Unit,
    ) : UiPrompt()
}

enum class LoginAction { SAVE, NEVER, LATER }

data class ContextMenuData(
    val tabId: Long,
    val private: Boolean,
    val secret: Boolean,
    val pageUrl: String,
    val linkUrl: String?,
    val linkText: String?,
    val srcUrl: String?,
    val type: Int,
    val title: String?,
)

class PromptBridge {
    val queue = mutableStateListOf<UiPrompt>()
    var contextMenu by mutableStateOf<ContextMenuData?>(null)
    var toast by mutableStateOf<String?>(null)
        private set
    private var toastSeq = 0L
    var toastId by mutableStateOf(0L)
        private set

    fun show(p: UiPrompt) { queue += p }
    fun done(p: UiPrompt) { queue.remove(p) }
    fun cancel(p: UiPrompt) {
        if (queue.remove(p)) p.onCancelled?.invoke()
    }

    fun toast(msg: String) {
        toast = msg
        toastId = ++toastSeq
    }

    fun clearToast(id: Long) { if (id == toastId) toast = null }
}

/** Liens vers l'activité visible (sélecteur de fichiers, permissions Android, plein écran). */
object ActivityBridge {
    var activity: Activity? = null
    var pickFiles: ((mimeTypes: Array<String>, multiple: Boolean, cb: (List<Uri>?) -> Unit) -> Unit)? = null
    var requestPermissions: ((perms: Array<String>, cb: (Boolean) -> Unit) -> Unit)? = null
    var onFullscreen: ((Boolean) -> Unit)? = null
    /** Passe en image dans l'image ; false si impossible. */
    var enterPip: (() -> Boolean)? = null
}

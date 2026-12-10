package com.nothing.browse

import android.app.SearchManager
import android.content.Intent
import android.content.pm.ActivityInfo
import android.net.Uri
import android.os.Bundle
import android.view.WindowManager
import androidx.fragment.app.FragmentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.platform.LocalView
import com.nothing.browse.data.ThemeMode
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import com.nothing.browse.browser.ActivityBridge
import com.nothing.browse.browser.toUrl
import com.nothing.browse.ui.AppRoot
import com.nothing.browse.ui.Nav
import com.nothing.browse.ui.Screen
import com.nothing.browse.ui.theme.NothingTheme
import kotlinx.coroutines.launch

class MainActivity : FragmentActivity() {

    private var pendingFiles: ((List<Uri>?) -> Unit)? = null
    private val pickOne = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        pendingFiles?.invoke(uri?.let { listOf(it) }); pendingFiles = null
    }
    private val pickMany = registerForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        pendingFiles?.invoke(uris); pendingFiles = null
    }
    private var pendingPerms: ((Boolean) -> Unit)? = null
    private val perms = registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { res ->
        pendingPerms?.invoke(res.values.all { it }); pendingPerms = null
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        bindBridge()
        handleIntent(intent)
        setContent {
            val s by app.prefs.settings.collectAsState()
            val tab = app.tabs.current
            val secret = app.tabs.secretMode || app.vault.showLock || app.vault.showSetup
            val private = tab?.private == true || secret
            // Captures d'écran bloquées dans l'espace secret (toujours) et les onglets privés (réglable).
            LaunchedEffect(private, secret, s.securePrivate, TestHooks.allowScreens) {
                val allow = BuildConfig.DEBUG && TestHooks.allowScreens
                if (!allow && (secret || (private && s.securePrivate))) window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
                else window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
            }
            // Icônes de la barre d'état lisibles sur fond noir comme sur fond clair.
            val dark = private || when (s.theme) {
                ThemeMode.DARK -> true
                ThemeMode.LIGHT -> false
                ThemeMode.SYSTEM -> isSystemInDarkTheme()
            }
            val view = LocalView.current
            SideEffect {
                WindowCompat.getInsetsController(window, view).apply {
                    isAppearanceLightStatusBars = !dark
                    isAppearanceLightNavigationBars = !dark
                }
            }
            NothingTheme(s, forceDark = private) { AppRoot() }
        }
        // (pas en version de test : la CI compare une version « dev » aux releases)
        if (savedInstanceState == null && !BuildConfig.DEBUG && app.prefs.settings.value.autoUpdateCheck && !updateChecked) {
            updateChecked = true
            app.scope.launch { app.updater.check(silent = true) }
        }
    }

    private fun bindBridge() {
        ActivityBridge.activity = this
        ActivityBridge.pickFiles = { mimes, multiple, cb ->
            pendingFiles = cb
            try {
                if (multiple) pickMany.launch(mimes) else pickOne.launch(mimes)
            } catch (e: Exception) {
                pendingFiles = null; cb(null)
            }
        }
        ActivityBridge.requestPermissions = { p, cb ->
            pendingPerms = cb
            try { perms.launch(p) } catch (e: Exception) { pendingPerms = null; cb(false) }
        }
        ActivityBridge.onFullscreen = { on -> setFullscreen(on) }
    }

    private fun setFullscreen(on: Boolean) {
        val c = WindowCompat.getInsetsController(window, window.decorView)
        if (on) {
            c.hide(WindowInsetsCompat.Type.systemBars())
            c.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_FULL_SENSOR
            window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        } else {
            c.show(WindowInsetsCompat.Type.systemBars())
            requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
            window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleIntent(intent)
    }

    private fun handleIntent(intent: Intent?) {
        intent ?: return
        if (TestHooks.handle(intent)) { setIntent(Intent(this, MainActivity::class.java)); return }
        val tabs = app.tabs
        // Un lien venant d'une autre appli ne doit jamais s'ouvrir dans l'espace secret.
        if (tabs.secretMode && intent.action in setOf(Intent.ACTION_VIEW, Intent.ACTION_SEND, Intent.ACTION_WEB_SEARCH)) {
            com.nothing.browse.ui.screens.SecretActions.leave()
        }
        when (intent.action) {
            Intent.ACTION_VIEW -> {
                val url = intent.dataString ?: return
                if (url.startsWith("http://") || url.startsWith("https://")) {
                    tabs.newTab(url); Nav.open(Screen.BROWSER)
                }
            }
            Intent.ACTION_SEND -> {
                val text = intent.getStringExtra(Intent.EXTRA_TEXT) ?: return
                val link = Regex("https?://\\S+").find(text)?.value
                tabs.newTab(link ?: toUrl(text, app.prefs.engine)); Nav.open(Screen.BROWSER)
            }
            Intent.ACTION_WEB_SEARCH -> {
                val q = intent.getStringExtra(SearchManager.QUERY) ?: return
                tabs.newTab(toUrl(q, app.prefs.engine)); Nav.open(Screen.BROWSER)
            }
            ACTION_DOWNLOADS -> Nav.open(Screen.DOWNLOADS)
        }
        // Évite de rejouer l'intent après rotation / retour.
        setIntent(Intent(this, MainActivity::class.java))
    }

    override fun onStart() {
        super.onStart()
        // Délai de verrouillage automatique dépassé pendant l'absence.
        if (app.vault.onForeground()) app.tabs.onSecretLocked()
    }

    override fun onStop() {
        super.onStop()
        app.vault.onBackground()
        if (!app.vault.unlocked) app.tabs.onSecretLocked()
    }

    override fun onResume() {
        super.onResume()
        bindBridge()
        if (!(app.tabs.secretMode && !app.vault.unlocked)) app.tabs.current?.session?.setActive(true)
    }

    override fun onPause() {
        super.onPause()
        app.tabs.persistNow()
    }

    override fun onDestroy() {
        if (ActivityBridge.activity === this) {
            ActivityBridge.activity = null
            ActivityBridge.pickFiles = null
            ActivityBridge.requestPermissions = null
            ActivityBridge.onFullscreen = null
        }
        super.onDestroy()
    }

    companion object {
        const val ACTION_DOWNLOADS = "com.nothing.browse.DOWNLOADS"
        private var updateChecked = false
    }
}

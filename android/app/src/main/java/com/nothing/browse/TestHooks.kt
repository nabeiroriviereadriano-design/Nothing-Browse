package com.nothing.browse

import android.content.Intent
import android.util.Log
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.nothing.browse.data.LockType
import com.nothing.browse.download.Ytdlp
import com.nothing.browse.ui.screens.SecretActions
import com.nothing.browse.ui.Nav
import com.nothing.browse.ui.Screen
import kotlinx.coroutines.launch

/**
 * Commandes de test (version debug uniquement), utilisées par la CI sur émulateur :
 *   am start … --es nb_test_analyze URL    → fenêtre de choix de qualité
 *   am start … --es nb_test_download URL   → télécharge la plus petite qualité
 *   am start … --es nb_test_screen NOM     → ouvre un écran
 */
object TestHooks {
    private const val TAG = "NBTest"
    /** Accepte automatiquement l'installation d'extension (tests uniquement). */
    @Volatile var autoAcceptInstall = false
    /** Autorise les captures d'écran de l'espace secret (tests uniquement). */
    var allowScreens by mutableStateOf(false)

    fun handle(intent: Intent): Boolean {
        if (!BuildConfig.DEBUG) return false
        intent.getStringExtra("nb_test_analyze")?.let { url ->
            Log.i(TAG, "analyze $url")
            Nav.screen = Screen.BROWSER
            Nav.openDownloadForUrl(url, false)
            return true
        }
        intent.getStringExtra("nb_test_download")?.let { url ->
            Log.i(TAG, "download $url")
            Nav.closeDownload()
            app.scope.launch {
                try {
                    val info = app.ytdlp.analyze(url, null, null)
                    val opt = info.options.filter { it.height != null && it.key != "best" }.minByOrNull { it.height!! }
                        ?: info.options.first()
                    Log.i(TAG, "options=${info.options.map { it.label }} -> ${opt.label}")
                    app.downloads.enqueueMedia(info, opt, url, false, emptyList(), secret = app.tabs.secretMode)
                } catch (e: Throwable) {
                    Log.e(TAG, "analyse impossible", e)
                    app.prompts.toast("Test : " + Ytdlp.readableError(e))
                }
                Nav.open(Screen.DOWNLOADS)
            }
            return true
        }
        if (intent.hasExtra("nb_test_sheet")) {
            Nav.screen = Screen.BROWSER
            app.tabs.current?.let { t ->
                Log.i(TAG, "sheet ${t.url} media=${t.media.map { it.kind + " " + it.url }}")
                Nav.openDownload(t)
            }
            return true
        }
        intent.getStringExtra("nb_test_install")?.let { url ->
            autoAcceptInstall = true
            app.extensions.install(url)
            Nav.open(Screen.EXTENSIONS)
            return true
        }
        if (intent.hasExtra("nb_test_nosecure")) { allowScreens = true; return true }
        intent.getStringExtra("nb_test_download_file")?.let { url ->
            app.downloads.downloadLink(url, null, false, app.tabs.secretMode)
            return true
        }
        if (intent.hasExtra("nb_test_view")) {
            val list = app.library.visible(app.tabs.secretMode, null)
            val idx = intent.getStringExtra("nb_test_view")?.toIntOrNull() ?: 0
            list.getOrNull(idx)?.let { Nav.open(Screen.GALLERY); Nav.openViewer(it, list) }
            Log.i(TAG, "gallery=${list.map { it.kind.name + " " + it.title + " phone=" + it.inPhoneGallery }}")
            return true
        }
        if (intent.hasExtra("nb_test_to_phone")) {
            app.scope.launch {
                val item = app.library.visible(app.tabs.secretMode, null).firstOrNull { it.kind == com.nothing.browse.download.MediaKind.VIDEO }
                val m = if (item != null) app.library.toPhoneGallery(item) else "aucune vidéo"
                Log.i(TAG, "to_phone: $m"); app.prompts.toast(m)
            }
            return true
        }
        if (intent.hasExtra("nb_test_close_viewer")) { Nav.viewer = null; return true }
        intent.getStringExtra("nb_test_secret_setup")?.let { pin ->
            app.vault.setup(LockType.PIN, pin, false)
            SecretActions.onUnlocked()
            return true
        }
        intent.getStringExtra("nb_test_secret_url")?.let { url ->
            if (app.tabs.secretMode && app.vault.unlocked) app.tabs.newTab(url, secret = true)
            return true
        }
        if (intent.hasExtra("nb_test_secret_lock")) { SecretActions.lockNow(); return true }
        if (intent.hasExtra("nb_test_secret_leave")) { SecretActions.leave(); return true }
        intent.getStringExtra("nb_test_secret_unlock")?.let { pin ->
            val ok = app.vault.check(pin)
            Log.i(TAG, "unlock $pin -> $ok (fails=${app.vault.failures()})")
            if (ok) SecretActions.onUnlocked()
            return true
        }
        if (intent.hasExtra("nb_test_menu")) {
            Nav.screen = Screen.BROWSER
            Nav.menuOpen = true
            return true
        }
        if (intent.hasExtra("nb_test_update")) {
            app.scope.launch { val m = app.ytdlp.update(); Log.i(TAG, "update: $m"); app.prompts.toast(m) }
            return true
        }
        intent.getStringExtra("nb_test_pref")?.let { kv ->
            val (k, v) = kv.split("=", limit = 2).let { it[0] to it.getOrElse(1) { "" }.toBoolean() }
            app.prefs.update {
                when (k) {
                    "backgroundPlay" -> it.copy(backgroundPlay = v)
                    "pipAuto" -> it.copy(pipAuto = v)
                    "toolbarTop" -> it.copy(toolbarTop = v)
                    "swipeTabs" -> it.copy(swipeTabs = v)
                    "pullToRefresh" -> it.copy(pullToRefresh = v)
                    else -> it
                }
            }
            com.nothing.browse.browser.MediaHub.refresh()
            Log.i(TAG, "pref $k=$v")
            return true
        }
        if (intent.hasExtra("nb_test_media")) {
            app.tabs.current?.let { app.extensions.sendToTab(it, org.json.JSONObject().put("type", "probe")) }
            val m = com.nothing.browse.browser.MediaHub.current
            Log.i(TAG, "media: " + (m?.let { "tab=${it.tab.url} playing=${it.playing} pos=${"%.1f".format(it.positionNow())} dur=${it.duration} video=${it.tab.videoPlaying} ${it.tab.videoW}x${it.tab.videoH} pip=${com.nothing.browse.browser.MediaHub.pipCandidate() != null}" } ?: "aucun"))
            return true
        }
        if (intent.hasExtra("nb_test_media_play")) { com.nothing.browse.browser.MediaHub.play(); return true }
        if (intent.hasExtra("nb_test_media_stop")) { com.nothing.browse.browser.MediaHub.stopAll(); return true }
        if (intent.hasExtra("nb_test_pip")) {
            val ok = com.nothing.browse.browser.ActivityBridge.enterPip?.invoke()
            Log.i(TAG, "pip: $ok")
            return true
        }
        intent.getStringExtra("nb_test_translate")?.let { to ->
            val t = app.tabs.current ?: return true
            app.scope.launch {
                com.nothing.browse.browser.Translations.load()
                Log.i(TAG, "translate: supported=${com.nothing.browse.browser.Translations.supported} page=${t.pageLang}")
                com.nothing.browse.browser.Translations.translate(t, t.pageLang?.substringBefore('-') ?: "en", to)
                repeat(40) {
                    kotlinx.coroutines.delay(3000)
                    if (!t.translating) {
                        Log.i(TAG, "translate: done to=${t.translatedTo} error=${t.translateError}")
                        return@launch
                    }
                }
                Log.i(TAG, "translate: toujours en cours to=${t.translatedTo}")
            }
            return true
        }
        intent.getStringExtra("nb_test_tool")?.let { what ->
            val item = app.library.visible(app.tabs.secretMode, com.nothing.browse.download.MediaKind.VIDEO).firstOrNull()
            if (item == null) { Log.i(TAG, "tool: aucune vidéo"); return true }
            when (what) {
                "audio" -> app.tools.extractAudio(item)
                "trim" -> app.tools.trim(item, 1000, 6000, precise = false)
                "trim_precise" -> app.tools.trim(item, 1000, 6000, precise = true)
                else -> app.tools.compress(item, what.toIntOrNull() ?: 360, app.tools.probe(item))
            }
            app.scope.launch {
                val job = app.tools.jobs.first()
                while (job.status == com.nothing.browse.download.ToolStatus.RUNNING) kotlinx.coroutines.delay(1000)
                val res = app.library.byId(job.resultId)
                Log.i(TAG, "tool $what: ${job.status} ${job.error ?: ""} -> ${res?.title} ${res?.mime} ${res?.size}")
            }
            return true
        }
        intent.getStringExtra("nb_test_download_sub")?.let { arg ->
            val (url, lang) = arg.split(",", limit = 2).let { it[0] to it.getOrElse(1) { "en" } }
            app.scope.launch {
                try {
                    val info = app.ytdlp.analyze(url, null, null)
                    Log.i(TAG, "subs=${info.subtitles.map { it.lang + (if (it.auto) "*" else "") }}")
                    val opt = info.options.filter { it.height != null && it.key != "best" }.minByOrNull { it.height!! } ?: info.options.first()
                    val sub = info.subtitles.firstOrNull { it.lang == lang } ?: info.subtitles.firstOrNull()
                    app.downloads.enqueueMedia(info, opt, url, false, emptyList(), sub = sub)
                } catch (e: Throwable) {
                    Log.e(TAG, "sous-titres", e)
                }
            }
            return true
        }
        intent.getStringExtra("nb_test_login_add")?.let { arg ->
            val p = arg.split(",")
            val now = System.currentTimeMillis()
            app.logins.normal.add(com.nothing.browse.data.LoginItem(java.util.UUID.randomUUID().toString(), p[0], null, null, p.getOrElse(1) { "" }, p.getOrElse(2) { "" }, now, now, 0))
            Log.i(TAG, "logins=${app.logins.normal.items.size}")
            return true
        }
        if (intent.hasExtra("nb_test_logins")) {
            app.logins.normal.ensureLoaded()
            Log.i(TAG, "logins=${app.logins.normal.items.map { it.host + ":" + it.username }}")
            return true
        }
        if (intent.hasExtra("nb_test_login_clear")) {
            app.logins.normal.ensureLoaded()
            app.logins.normal.items.toList().forEach { app.logins.normal.remove(it) }
            Log.i(TAG, "logins effacés")
            return true
        }
        intent.getStringExtra("nb_test_backup")?.let { pass ->
            val f = java.io.File(app.getExternalFilesDir(null), "test.nbbackup")
            app.scope.launch {
                val parts = setOf("bookmarks", "settings", "extensions", "passwords", "tabs", "gallery")
                val m = app.backup.export(android.net.Uri.fromFile(f), pass, parts)
                Log.i(TAG, "backup: $m size=${f.length()}")
            }
            return true
        }
        intent.getStringExtra("nb_test_restore")?.let { pass ->
            val f = java.io.File(app.getExternalFilesDir(null), "test.nbbackup")
            app.scope.launch {
                val u = android.net.Uri.fromFile(f)
                val s = runCatching { app.backup.inspect(u, pass) }
                Log.i(TAG, "inspect: ${s.getOrNull() ?: s.exceptionOrNull()?.message}")
                if (s.isSuccess) Log.i(TAG, "restore: " + app.backup.restore(u, pass, s.getOrThrow().parts))
            }
            return true
        }
        if (intent.hasExtra("nb_test_tabs")) {
            val list = app.tabs.visible(false)
            Log.i(TAG, "tabs: ${list.indexOf(app.tabs.current) + 1}/${list.size} ${app.tabs.current?.url}")
            return true
        }
        intent.getStringExtra("nb_test_screen")?.let { name ->
            Nav.closeDownload()
            Nav.open(Screen.entries.firstOrNull { it.name.equals(name, true) } ?: Screen.BROWSER)
            return true
        }
        return false
    }
}

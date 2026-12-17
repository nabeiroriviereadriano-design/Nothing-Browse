package com.nothing.browse.data

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

enum class ThemeMode { SYSTEM, DARK, LIGHT }

data class SearchEngine(val id: String, val name: String, val template: String)

val SEARCH_ENGINES = listOf(
    SearchEngine("google", "Google", "https://www.google.com/search?q=%s"),
    SearchEngine("duckduckgo", "DuckDuckGo", "https://duckduckgo.com/?q=%s"),
    SearchEngine("qwant", "Qwant", "https://www.qwant.com/?q=%s"),
    SearchEngine("startpage", "Startpage", "https://www.startpage.com/do/search?q=%s"),
    SearchEngine("bing", "Bing", "https://www.bing.com/search?q=%s"),
    SearchEngine("ecosia", "Ecosia", "https://www.ecosia.org/search?q=%s"),
    SearchEngine("brave", "Brave Search", "https://search.brave.com/search?q=%s"),
)

/** Qualité proposée par défaut dans la fenêtre de téléchargement. */
enum class DefaultQuality(val label: String, val height: Int?) {
    ASK("Demander à chaque fois", null),
    BEST("Meilleure disponible", null),
    Q2160("2160p (4K)", 2160),
    Q1080("1080p", 1080),
    Q720("720p", 720),
    Q480("480p", 480),
    AUDIO("Audio seul (MP3)", null),
}

data class Settings(
    val searchEngine: String = "google",
    val theme: ThemeMode = ThemeMode.DARK,
    val redAccent: Boolean = true,
    val javascript: Boolean = true,
    val blockPopups: Boolean = true,
    val trackingProtection: Int = 1, // 0 aucune, 1 standard, 2 stricte
    val desktopDefault: Boolean = false,
    val restoreTabs: Boolean = true,
    val securePrivate: Boolean = true,
    val askFileDownload: Boolean = true,
    val defaultQuality: DefaultQuality = DefaultQuality.ASK,
    val preferH264: Boolean = true,
    val useBrowserCookies: Boolean = true,
    val ytdlpNightly: Boolean = false,
    val ytdlpAutoUpdate: Boolean = true,
    val concurrentDownloads: Int = 2,
    val autoUpdateCheck: Boolean = true,
    val showMediaBadge: Boolean = true,
    /** Copier aussi chaque téléchargement dans la galerie du téléphone (espace normal). */
    val autoPhoneGallery: Boolean = false,
)

class Prefs(context: Context) {
    private val sp = context.getSharedPreferences("settings", Context.MODE_PRIVATE)
    private val _settings = MutableStateFlow(load())
    val settings: StateFlow<Settings> = _settings.asStateFlow()

    val engine: SearchEngine
        get() = SEARCH_ENGINES.firstOrNull { it.id == _settings.value.searchEngine } ?: SEARCH_ENGINES[0]

    fun update(block: (Settings) -> Settings) {
        val s = block(_settings.value)
        _settings.value = s
        save(s)
    }

    var lastYtdlpUpdate: Long
        get() = sp.getLong("last_ytdlp_update", 0L)
        set(v) = sp.edit().putLong("last_ytdlp_update", v).apply()

    var ytdlpVersion: String?
        get() = sp.getString("ytdlp_version", null)
        set(v) = sp.edit().putString("ytdlp_version", v).apply()

    var libraryMigrated: Boolean
        get() = sp.getBoolean("library_migrated", false)
        set(v) = sp.edit().putBoolean("library_migrated", v).apply()

    var firstRunDone: Boolean
        get() = sp.getBoolean("first_run_done", false)
        set(v) = sp.edit().putBoolean("first_run_done", v).apply()

    private fun load(): Settings {
        val d = Settings()
        return Settings(
            searchEngine = sp.getString("searchEngine", d.searchEngine) ?: d.searchEngine,
            theme = runCatching { ThemeMode.valueOf(sp.getString("theme", d.theme.name)!!) }.getOrDefault(d.theme),
            redAccent = sp.getBoolean("redAccent", d.redAccent),
            javascript = sp.getBoolean("javascript", d.javascript),
            blockPopups = sp.getBoolean("blockPopups", d.blockPopups),
            trackingProtection = sp.getInt("trackingProtection", d.trackingProtection),
            desktopDefault = sp.getBoolean("desktopDefault", d.desktopDefault),
            restoreTabs = sp.getBoolean("restoreTabs", d.restoreTabs),
            securePrivate = sp.getBoolean("securePrivate", d.securePrivate),
            askFileDownload = sp.getBoolean("askFileDownload", d.askFileDownload),
            defaultQuality = runCatching { DefaultQuality.valueOf(sp.getString("defaultQuality", d.defaultQuality.name)!!) }
                .getOrDefault(d.defaultQuality),
            preferH264 = sp.getBoolean("preferH264", d.preferH264),
            useBrowserCookies = sp.getBoolean("useBrowserCookies", d.useBrowserCookies),
            ytdlpNightly = sp.getBoolean("ytdlpNightly", d.ytdlpNightly),
            ytdlpAutoUpdate = sp.getBoolean("ytdlpAutoUpdate", d.ytdlpAutoUpdate),
            concurrentDownloads = sp.getInt("concurrentDownloads", d.concurrentDownloads),
            autoUpdateCheck = sp.getBoolean("autoUpdateCheck", d.autoUpdateCheck),
            showMediaBadge = sp.getBoolean("showMediaBadge", d.showMediaBadge),
            autoPhoneGallery = sp.getBoolean("autoPhoneGallery", d.autoPhoneGallery),
        )
    }

    private fun save(s: Settings) {
        sp.edit()
            .putString("searchEngine", s.searchEngine)
            .putString("theme", s.theme.name)
            .putBoolean("redAccent", s.redAccent)
            .putBoolean("javascript", s.javascript)
            .putBoolean("blockPopups", s.blockPopups)
            .putInt("trackingProtection", s.trackingProtection)
            .putBoolean("desktopDefault", s.desktopDefault)
            .putBoolean("restoreTabs", s.restoreTabs)
            .putBoolean("securePrivate", s.securePrivate)
            .putBoolean("askFileDownload", s.askFileDownload)
            .putString("defaultQuality", s.defaultQuality.name)
            .putBoolean("preferH264", s.preferH264)
            .putBoolean("useBrowserCookies", s.useBrowserCookies)
            .putBoolean("ytdlpNightly", s.ytdlpNightly)
            .putBoolean("ytdlpAutoUpdate", s.ytdlpAutoUpdate)
            .putInt("concurrentDownloads", s.concurrentDownloads)
            .putBoolean("autoUpdateCheck", s.autoUpdateCheck)
            .putBoolean("showMediaBadge", s.showMediaBadge)
            .putBoolean("autoPhoneGallery", s.autoPhoneGallery)
            .apply()
    }
}

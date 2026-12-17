package com.nothing.browse.browser

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.suspendCancellableCoroutine
import org.mozilla.geckoview.GeckoResult
import org.mozilla.geckoview.GeckoSession
import org.mozilla.geckoview.TranslationsController.Language
import org.mozilla.geckoview.TranslationsController.RuntimeTranslation
import org.mozilla.geckoview.TranslationsController.SessionTranslation
import org.mozilla.geckoview.TranslationsController.TranslationsException
import java.util.Locale
import kotlin.coroutines.resume

/** Langue téléchargée (ou non) pour la traduction hors ligne. */
data class TranslationModel(val code: String, val name: String, val downloaded: Boolean, val size: Long)

/**
 * Traduction des pages par le moteur de Firefox : les modèles de langue sont téléchargés une
 * fois, puis tout est traduit sur le téléphone (rien n'est envoyé à un service en ligne).
 */
object Translations {
    /** Moteur utilisable sur ce téléphone (null : pas encore vérifié). */
    var supported by mutableStateOf<Boolean?>(null)
        private set
    var fromLangs by mutableStateOf<List<Language>>(emptyList())
        private set
    var toLangs by mutableStateOf<List<Language>>(emptyList())
        private set

    val userLang: String get() = Locale.getDefault().language.ifBlank { "fr" }

    fun attach(tab: Tab, session: GeckoSession) {
        session.translationsSessionDelegate = object : SessionTranslation.Delegate {
            override fun onTranslationStateChange(session: GeckoSession, state: SessionTranslation.TranslationState?) {
                state ?: return
                state.detectedLanguages?.docLangTag?.let { tab.pageLang = it }
                val pair = state.requestedTranslationPair
                tab.translatedTo = pair?.toLanguage
                tab.translating = pair != null && !state.hasVisibleChange && state.error == null
                tab.translateError = state.error?.let { "La traduction a échoué" }
            }
        }
    }

    /** Nouvelle page : plus rien n'est traduit. */
    fun reset(tab: Tab) {
        tab.pageLang = null
        tab.translatedTo = null
        tab.translating = false
        tab.translateError = null
    }

    private fun base(tag: String?) = tag?.substringBefore('-')?.lowercase()

    /** Page dans une autre langue que celle du téléphone. */
    fun shouldOffer(tab: Tab): Boolean {
        val lang = base(tab.pageLang) ?: return false
        return supported == true && lang != base(userLang) && lang != "und"
    }

    private suspend fun <T> GeckoResult<T>.await(): T? = suspendCancellableCoroutine { c ->
        accept({ v -> if (c.isActive) c.resume(v) }, { if (c.isActive) c.resume(null) })
    }

    /** Vérifie le moteur et charge les langues proposées. */
    suspend fun load() {
        if (supported == null) supported = runCatching { RuntimeTranslation.isTranslationsEngineSupported().await() }.getOrNull() ?: false
        if (supported != true || fromLangs.isNotEmpty()) return
        val support = runCatching { RuntimeTranslation.listSupportedLanguages().await() }.getOrNull() ?: return
        fromLangs = support.fromLanguages.orEmpty().sortedBy { nameOf(it).lowercase() }
        toLangs = support.toLanguages.orEmpty().sortedBy { nameOf(it).lowercase() }
    }

    fun nameOf(l: Language): String = l.localizedDisplayName?.ifBlank { null }
        ?: Locale.forLanguageTag(l.code).getDisplayLanguage(Locale.FRENCH).replaceFirstChar { it.uppercase() }.ifBlank { l.code }

    fun nameOf(code: String?): String {
        code ?: return "?"
        (fromLangs + toLangs).firstOrNull { it.code == code }?.let { return nameOf(it) }
        return Locale.forLanguageTag(code).getDisplayLanguage(Locale.FRENCH).replaceFirstChar { it.uppercase() }.ifBlank { code }
    }

    /** Taille des modèles à télécharger pour cette paire (0 : déjà là). */
    suspend fun downloadSize(from: String, to: String): Long? =
        runCatching { RuntimeTranslation.checkPairDownloadSize(from, to).await() }.getOrNull()

    fun translate(tab: Tab, from: String, to: String) {
        val st = tab.session?.sessionTranslation ?: run { tab.translateError = "Page pas encore prête"; return }
        tab.translating = true
        tab.translateError = null
        val opts = SessionTranslation.TranslationOptions.Builder().downloadModel(true).build()
        st.translate(from, to, opts).accept({ }, { e ->
            tab.translating = false
            tab.translateError = describe(e)
        })
    }

    fun restore(tab: Tab) {
        val st = tab.session?.sessionTranslation ?: return
        st.restoreOriginalPage().accept({ tab.translatedTo = null; tab.translating = false }, { e -> tab.translateError = describe(e) })
    }

    // ---- Langues téléchargées ----

    suspend fun models(): List<TranslationModel> {
        val list = runCatching { RuntimeTranslation.listModelDownloadStates().await() }.getOrNull().orEmpty()
        return list.mapNotNull { m ->
            val l = m.language ?: return@mapNotNull null
            TranslationModel(l.code, nameOf(l), m.isDownloaded, m.size)
        }.sortedWith(compareByDescending<TranslationModel> { it.downloaded }.thenBy { it.name.lowercase() })
    }

    suspend fun manage(code: String?, download: Boolean): Boolean {
        val b = RuntimeTranslation.ModelManagementOptions.Builder()
            .operation(if (download) RuntimeTranslation.DOWNLOAD else RuntimeTranslation.DELETE)
        if (code == null) b.operationLevel(RuntimeTranslation.ALL)
        else b.operationLevel(RuntimeTranslation.LANGUAGE).languageToManage(code)
        return suspendCancellableCoroutine { c ->
            runCatching {
                RuntimeTranslation.manageLanguageModel(b.build()).accept({ if (c.isActive) c.resume(true) }, { if (c.isActive) c.resume(false) })
            }.onFailure { if (c.isActive) c.resume(false) }
        }
    }

    private fun describe(e: Throwable?): String = when ((e as? TranslationsException)?.code) {
        TranslationsException.ERROR_ENGINE_NOT_SUPPORTED -> "Traduction impossible sur ce téléphone"
        TranslationsException.ERROR_LANGUAGE_NOT_SUPPORTED -> "Langue non prise en charge"
        TranslationsException.ERROR_MODEL_COULD_NOT_DOWNLOAD,
        TranslationsException.ERROR_MODEL_DOWNLOAD_REQUIRED -> "Téléchargement de la langue impossible (connexion ?)"
        TranslationsException.ERROR_COULD_NOT_RESTORE -> "Impossible d'afficher l'original : rechargez la page"
        else -> "La traduction a échoué"
    }
}

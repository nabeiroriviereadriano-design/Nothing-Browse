package com.nothing.browse.browser

import android.app.DatePickerDialog
import android.app.TimePickerDialog
import android.content.Intent
import com.nothing.browse.NothingBrowseApp
import org.mozilla.geckoview.AllowOrDeny
import org.mozilla.geckoview.Autocomplete
import org.mozilla.geckoview.GeckoResult
import org.mozilla.geckoview.GeckoSession
import org.mozilla.geckoview.GeckoSession.PromptDelegate
import org.mozilla.geckoview.GeckoSession.PromptDelegate.AlertPrompt
import org.mozilla.geckoview.GeckoSession.PromptDelegate.AuthPrompt
import org.mozilla.geckoview.GeckoSession.PromptDelegate.BasePrompt
import org.mozilla.geckoview.GeckoSession.PromptDelegate.BeforeUnloadPrompt
import org.mozilla.geckoview.GeckoSession.PromptDelegate.ButtonPrompt
import org.mozilla.geckoview.GeckoSession.PromptDelegate.ChoicePrompt
import org.mozilla.geckoview.GeckoSession.PromptDelegate.ColorPrompt
import org.mozilla.geckoview.GeckoSession.PromptDelegate.DateTimePrompt
import org.mozilla.geckoview.GeckoSession.PromptDelegate.FilePrompt
import org.mozilla.geckoview.GeckoSession.PromptDelegate.FolderUploadPrompt
import org.mozilla.geckoview.GeckoSession.PromptDelegate.PopupPrompt
import org.mozilla.geckoview.GeckoSession.PromptDelegate.PromptResponse
import org.mozilla.geckoview.GeckoSession.PromptDelegate.RedirectPrompt
import org.mozilla.geckoview.GeckoSession.PromptDelegate.RepostConfirmPrompt
import org.mozilla.geckoview.GeckoSession.PromptDelegate.SharePrompt
import org.mozilla.geckoview.GeckoSession.PromptDelegate.TextPrompt
import java.util.Calendar
import java.util.Locale

/** Boîtes de dialogue JavaScript, listes <select>, envoi de fichiers, etc. */
class GeckoPrompts(private val app: NothingBrowseApp, private val tab: Tab?) : PromptDelegate {
    private val bridge get() = app.prompts
    private fun origin() = hostOf(tab?.url).ifBlank { "Cette page" }

    /** Affiche [ui] et le retire si la page annule elle-même la demande. */
    private fun present(prompt: BasePrompt, ui: UiPrompt) {
        prompt.setDelegate(object : PromptDelegate.PromptInstanceDelegate {
            override fun onPromptDismiss(prompt: BasePrompt) { bridge.done(ui) }
        })
        bridge.show(ui)
    }

    override fun onAlertPrompt(session: GeckoSession, prompt: AlertPrompt): GeckoResult<PromptResponse>? {
        val r = GeckoResult<PromptResponse>()
        present(prompt, UiPrompt.Alert(prompt.title?.ifBlank { null } ?: origin(), prompt.message.orEmpty()) {
            r.complete(prompt.dismiss())
        })
        return r
    }

    override fun onButtonPrompt(session: GeckoSession, prompt: ButtonPrompt): GeckoResult<PromptResponse>? {
        val r = GeckoResult<PromptResponse>()
        present(prompt, UiPrompt.Confirm(prompt.title?.ifBlank { null } ?: origin(), prompt.message.orEmpty(), "OK", "Annuler") { ok ->
            r.complete(
                when (ok) {
                    true -> prompt.confirm(ButtonPrompt.Type.POSITIVE)
                    false -> prompt.confirm(ButtonPrompt.Type.NEGATIVE)
                    null -> prompt.dismiss()
                }
            )
        })
        return r
    }

    override fun onTextPrompt(session: GeckoSession, prompt: TextPrompt): GeckoResult<PromptResponse>? {
        val r = GeckoResult<PromptResponse>()
        present(prompt, UiPrompt.TextInput(prompt.title?.ifBlank { null } ?: origin(), prompt.message.orEmpty(), prompt.defaultValue.orEmpty()) { text ->
            r.complete(if (text != null) prompt.confirm(text) else prompt.dismiss())
        })
        return r
    }

    override fun onAuthPrompt(session: GeckoSession, prompt: AuthPrompt): GeckoResult<PromptResponse>? {
        val r = GeckoResult<PromptResponse>()
        val onlyPw = prompt.authOptions.flags and AuthPrompt.AuthOptions.Flags.ONLY_PASSWORD != 0
        present(
            prompt,
            UiPrompt.Auth(
                prompt.title?.ifBlank { null } ?: "Identification requise",
                prompt.message.orEmpty(),
                prompt.authOptions.username.orEmpty(),
                onlyPw,
            ) { res ->
                r.complete(
                    when {
                        res == null -> prompt.dismiss()
                        onlyPw -> prompt.confirm(res.second)
                        else -> prompt.confirm(res.first, res.second)
                    }
                )
            }
        )
        return r
    }

    override fun onChoicePrompt(session: GeckoSession, prompt: ChoicePrompt): GeckoResult<PromptResponse>? {
        val r = GeckoResult<PromptResponse>()
        val items = ArrayList<ChoiceItem>()
        fun flatten(list: Array<ChoicePrompt.Choice>, depth: Int) {
            for (c in list) {
                val sub = c.items
                items += ChoiceItem(c.id, c.label, c.selected, c.disabled, c.separator, sub != null, depth)
                if (sub != null) flatten(sub, depth + 1)
            }
        }
        flatten(prompt.choices, 0)
        val multiple = prompt.type == ChoicePrompt.Type.MULTIPLE
        present(prompt, UiPrompt.Choice(prompt.title.orEmpty(), prompt.message.orEmpty(), multiple, items) { ids ->
            r.complete(
                when {
                    ids == null -> prompt.dismiss()
                    multiple -> prompt.confirm(ids.toTypedArray())
                    ids.isEmpty() -> prompt.dismiss()
                    else -> prompt.confirm(ids.first())
                }
            )
        })
        return r
    }

    override fun onColorPrompt(session: GeckoSession, prompt: ColorPrompt): GeckoResult<PromptResponse>? {
        val r = GeckoResult<PromptResponse>()
        present(prompt, UiPrompt.ColorPick(prompt.defaultValue) { c ->
            r.complete(if (c != null) prompt.confirm(c) else prompt.dismiss())
        })
        return r
    }

    override fun onDateTimePrompt(session: GeckoSession, prompt: DateTimePrompt): GeckoResult<PromptResponse>? {
        val act = ActivityBridge.activity ?: return GeckoResult.fromValue(prompt.dismiss())
        val r = GeckoResult<PromptResponse>()
        val cal = Calendar.getInstance()
        val def = prompt.defaultValue.orEmpty()
        Regex("(\\d{4})-(\\d{2})(?:-(\\d{2}))?").find(def)?.let { m ->
            cal.set(Calendar.YEAR, m.groupValues[1].toInt())
            cal.set(Calendar.MONTH, m.groupValues[2].toInt() - 1)
            m.groupValues[3].toIntOrNull()?.let { cal.set(Calendar.DAY_OF_MONTH, it) }
        }
        Regex("(\\d{2}):(\\d{2})").find(def)?.let { m ->
            cal.set(Calendar.HOUR_OF_DAY, m.groupValues[1].toInt())
            cal.set(Calendar.MINUTE, m.groupValues[2].toInt())
        }
        var done = false
        fun finish(v: String?) {
            if (done) return
            done = true
            r.complete(if (v != null) prompt.confirm(v) else prompt.dismiss())
        }
        fun pickTime(datePart: String?) {
            TimePickerDialog(act, { _, h, min ->
                val t = String.format(Locale.ROOT, "%02d:%02d", h, min)
                finish(if (datePart != null) "${datePart}T$t" else t)
            }, cal.get(Calendar.HOUR_OF_DAY), cal.get(Calendar.MINUTE), true).apply {
                setOnCancelListener { finish(null) }
            }.show()
        }
        when (prompt.type) {
            DateTimePrompt.Type.TIME -> pickTime(null)
            else -> DatePickerDialog(act, { _, y, mo, d ->
                val c2 = Calendar.getInstance().apply { set(y, mo, d) }
                when (prompt.type) {
                    DateTimePrompt.Type.MONTH -> finish(String.format(Locale.ROOT, "%04d-%02d", y, mo + 1))
                    DateTimePrompt.Type.WEEK -> {
                        c2.minimalDaysInFirstWeek = 4
                        c2.firstDayOfWeek = Calendar.MONDAY
                        finish(String.format(Locale.ROOT, "%04d-W%02d", y, c2.get(Calendar.WEEK_OF_YEAR)))
                    }
                    DateTimePrompt.Type.DATETIME_LOCAL -> {
                        done = false
                        pickTime(String.format(Locale.ROOT, "%04d-%02d-%02d", y, mo + 1, d))
                    }
                    else -> finish(String.format(Locale.ROOT, "%04d-%02d-%02d", y, mo + 1, d))
                }
            }, cal.get(Calendar.YEAR), cal.get(Calendar.MONTH), cal.get(Calendar.DAY_OF_MONTH)).apply {
                setOnCancelListener { finish(null) }
            }.show()
        }
        return r
    }

    override fun onFilePrompt(session: GeckoSession, prompt: FilePrompt): GeckoResult<PromptResponse>? {
        val pick = ActivityBridge.pickFiles ?: return GeckoResult.fromValue(prompt.dismiss())
        val ctx = ActivityBridge.activity ?: return GeckoResult.fromValue(prompt.dismiss())
        val r = GeckoResult<PromptResponse>()
        val mimes = prompt.mimeTypes?.filter { it.isNotBlank() }?.map { m ->
            // « .pdf » → type MIME ; « image/* » reste tel quel.
            if (m.startsWith(".")) android.webkit.MimeTypeMap.getSingleton().getMimeTypeFromExtension(m.drop(1)) ?: "*/*" else m
        }?.toTypedArray()?.takeIf { it.isNotEmpty() } ?: arrayOf("*/*")
        val multiple = prompt.type == FilePrompt.Type.MULTIPLE
        pick(mimes, multiple) { uris ->
            r.complete(
                when {
                    uris.isNullOrEmpty() -> prompt.dismiss()
                    multiple -> prompt.confirm(ctx, uris.toTypedArray())
                    else -> prompt.confirm(ctx, uris[0])
                }
            )
        }
        return r
    }

    override fun onPopupPrompt(session: GeckoSession, prompt: PopupPrompt): GeckoResult<PromptResponse>? {
        if (app.prefs.settings.value.blockPopups) {
            bridge.toast("Pop-up bloquée")
            return GeckoResult.fromValue(prompt.confirm(AllowOrDeny.DENY))
        }
        return GeckoResult.fromValue(prompt.confirm(AllowOrDeny.ALLOW))
    }

    override fun onBeforeUnloadPrompt(session: GeckoSession, prompt: BeforeUnloadPrompt): GeckoResult<PromptResponse>? {
        val r = GeckoResult<PromptResponse>()
        present(prompt, UiPrompt.Confirm("Quitter la page ?", "Les modifications non enregistrées seront perdues.", "Quitter", "Rester") { ok ->
            r.complete(prompt.confirm(if (ok == true) AllowOrDeny.ALLOW else AllowOrDeny.DENY))
        })
        return r
    }

    override fun onRepostConfirmPrompt(session: GeckoSession, prompt: RepostConfirmPrompt): GeckoResult<PromptResponse>? {
        val r = GeckoResult<PromptResponse>()
        present(prompt, UiPrompt.Confirm("Renvoyer le formulaire ?", "Les informations déjà envoyées seront renvoyées.", "Renvoyer", "Annuler") { ok ->
            r.complete(prompt.confirm(if (ok == true) AllowOrDeny.ALLOW else AllowOrDeny.DENY))
        })
        return r
    }

    override fun onRedirectPrompt(session: GeckoSession, prompt: RedirectPrompt): GeckoResult<PromptResponse>? {
        val r = GeckoResult<PromptResponse>()
        present(prompt, UiPrompt.Confirm("Ouvrir ce lien ?", prompt.targetUri.orEmpty(), "Ouvrir", "Annuler") { ok ->
            r.complete(prompt.confirm(if (ok == true) AllowOrDeny.ALLOW else AllowOrDeny.DENY))
        })
        return r
    }

    override fun onFolderUploadPrompt(session: GeckoSession, prompt: FolderUploadPrompt): GeckoResult<PromptResponse>? {
        val r = GeckoResult<PromptResponse>()
        present(prompt, UiPrompt.Confirm("Envoyer le dossier ?", "Tous les fichiers de « ${prompt.directoryName.orEmpty()} » seront envoyés au site.", "Envoyer", "Annuler") { ok ->
            r.complete(prompt.confirm(if (ok == true) AllowOrDeny.ALLOW else AllowOrDeny.DENY))
        })
        return r
    }

    override fun onLoginSave(
        session: GeckoSession,
        request: PromptDelegate.AutocompleteRequest<Autocomplete.LoginSaveOption>,
    ): GeckoResult<PromptResponse>? {
        val opt = request.options.firstOrNull() ?: return GeckoResult.fromValue(request.dismiss())
        val e = opt.value
        val t = tab
        if (t == null || t.private || !app.prefs.settings.value.savePasswords) return GeckoResult.fromValue(request.dismiss())
        val vault = app.logins.vault(t.secret)
        val host = hostOf(e.origin).ifBlank { e.origin }
        if (vault.isNever(host)) return GeckoResult.fromValue(request.dismiss())
        val existing = vault.find(e.origin, e.username)
        if (existing != null && existing.password == e.password) return GeckoResult.fromValue(request.dismiss())
        val r = GeckoResult<PromptResponse>()
        present(request, UiPrompt.LoginSave(host, e.username, e.password, update = existing != null) { action, user ->
            when (action) {
                LoginAction.SAVE -> {
                    val entry = Autocomplete.LoginEntry.Builder().guid(existing?.guid ?: e.guid).origin(e.origin)
                        .formActionOrigin(e.formActionOrigin).httpRealm(e.httpRealm).username(user).password(e.password).build()
                    app.logins.saveFromPrompt(entry, t.secret)
                    bridge.toast("Mot de passe enregistré")
                    r.complete(request.confirm(Autocomplete.LoginSaveOption(entry)))
                }
                LoginAction.NEVER -> { vault.setNever(host, true); r.complete(request.dismiss()) }
                LoginAction.LATER -> r.complete(request.dismiss())
            }
        })
        return r
    }

    override fun onLoginSelect(
        session: GeckoSession,
        request: PromptDelegate.AutocompleteRequest<Autocomplete.LoginSelectOption>,
    ): GeckoResult<PromptResponse>? {
        val opts = request.options
        if (com.nothing.browse.BuildConfig.DEBUG) android.util.Log.i("NBTest", "choix du compte : ${opts.size} proposé(s)")
        if (opts.isEmpty()) return GeckoResult.fromValue(request.dismiss())
        val r = GeckoResult<PromptResponse>()
        val host = hostOf(opts[0].value.origin).ifBlank { origin() }
        val choices = opts.map { o ->
            val generated = o.hint and Autocomplete.SelectOption.Hint.GENERATED != 0
            if (generated) "Mot de passe fort suggéré" to "Créé par Nothing Browse, enregistré si vous l'utilisez"
            else o.value.username.ifBlank { "(sans identifiant)" } to "•".repeat(o.value.password.length.coerceIn(6, 12))
        }
        present(request, UiPrompt.LoginSelect(host, choices) { i ->
            r.complete(if (i == null) request.dismiss() else request.confirm(opts[i]))
        })
        return r
    }

    override fun onSharePrompt(session: GeckoSession, prompt: SharePrompt): GeckoResult<PromptResponse>? {
        val act = ActivityBridge.activity ?: return GeckoResult.fromValue(prompt.confirm(SharePrompt.Result.FAILURE))
        val text = listOfNotNull(prompt.text, prompt.uri).joinToString("\n")
        val i = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text)
        prompt.title?.let { i.putExtra(Intent.EXTRA_SUBJECT, it) }
        return try {
            act.startActivity(Intent.createChooser(i, "Partager"))
            GeckoResult.fromValue(prompt.confirm(SharePrompt.Result.SUCCESS))
        } catch (e: Exception) {
            GeckoResult.fromValue(prompt.confirm(SharePrompt.Result.FAILURE))
        }
    }
}

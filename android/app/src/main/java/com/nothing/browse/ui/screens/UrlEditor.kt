package com.nothing.browse.ui.screens

import android.content.ClipboardManager
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.nothing.browse.app
import com.nothing.browse.browser.Tab
import com.nothing.browse.browser.isWebUrl
import com.nothing.browse.ui.Nav
import com.nothing.browse.ui.components.NbIconButton
import com.nothing.browse.ui.components.NbIcons
import com.nothing.browse.ui.components.SectionLabel
import com.nothing.browse.ui.theme.Nb

private data class Suggestion(val icon: ImageVector, val title: String, val sub: String?, val value: String, val insertable: Boolean)

/** Saisie d'adresse / recherche avec suggestions (favoris, historique, presse-papiers). */
@Composable
fun UrlEditor(tab: Tab?) {
    val c = Nb.c
    val ctx = LocalContext.current
    val initial = if (tab != null && !tab.showHome && isWebUrl(tab.url)) tab.url else ""
    var value by remember { mutableStateOf(TextFieldValue(initial, TextRange(0, initial.length))) }
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { focus.requestFocus() }
    val clip = remember {
        runCatching {
            val cm = ctx.getSystemService(ClipboardManager::class.java)
            cm.primaryClip?.getItemAt(0)?.text?.toString()?.trim()?.takeIf { isWebUrl(it) && it.length < 2000 }
        }.getOrNull()
    }

    fun go(input: String) {
        Nav.editingUrl = false
        if (input.isBlank()) return
        val t = tab ?: app.tabs.newTab()
        app.tabs.load(t, input)
    }

    val q = value.text
    val engine = app.prefs.engine
    val suggestions = remember(q) {
        buildList {
            if (q.isNotBlank()) add(Suggestion(NbIcons.Search, q, "Rechercher avec ${engine.name}", q, false))
            app.activeBookmarks.search(q).forEach { add(Suggestion(NbIcons.Bookmark, it.title.ifBlank { it.url }, it.url, it.url, true)) }
            app.activeHistory.search(q, 10).forEach { h ->
                if (none { it.value == h.url }) add(Suggestion(NbIcons.History, h.title.ifBlank { h.url }, h.url, h.url, true))
            }
        }
    }

    Column(Modifier.fillMaxSize().background(c.bg).statusBarsPadding().imePadding()) {
        Row(Modifier.fillMaxWidth().padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
            NbIconButton(NbIcons.Back, "Fermer") { Nav.editingUrl = false }
            Row(
                Modifier.weight(1f).height(48.dp).clip(RoundedCornerShape(50)).background(c.surface)
                    .border(1.dp, c.accent, RoundedCornerShape(50)).padding(start = 16.dp, end = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                BasicTextField(
                    value = value,
                    onValueChange = { value = it },
                    singleLine = true,
                    textStyle = TextStyle(color = c.text, fontSize = 16.sp),
                    cursorBrush = SolidColor(c.accent),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, imeAction = ImeAction.Go, autoCorrectEnabled = false),
                    keyboardActions = KeyboardActions(onGo = { go(value.text) }),
                    modifier = Modifier.weight(1f).focusRequester(focus),
                    decorationBox = { inner ->
                        Box(contentAlignment = Alignment.CenterStart) {
                            if (value.text.isEmpty()) Text("Rechercher ou saisir une adresse", color = c.textFaint, fontSize = 16.sp)
                            inner()
                        }
                    },
                )
                if (value.text.isNotEmpty()) NbIconButton(NbIcons.Close, "Effacer", size = 40.dp, tint = c.textDim) {
                    value = TextFieldValue("")
                }
            }
        }
        LazyColumn(Modifier.fillMaxSize()) {
            if (clip != null && q.isBlank()) {
                item { SectionLabel("Presse-papiers") }
                item { SuggestionRow(Suggestion(NbIcons.Copy, "Ouvrir le lien copié", clip, clip, false), onClick = { go(clip) }, onInsert = null) }
            }
            if (tab != null && !tab.showHome && q == initial && initial.isNotEmpty()) {
                item { SectionLabel("Page actuelle") }
                item {
                    SuggestionRow(Suggestion(NbIcons.Copy, "Copier l'adresse", tab.url, tab.url, false), onClick = {
                        val cm = ctx.getSystemService(ClipboardManager::class.java)
                        cm.setPrimaryClip(android.content.ClipData.newPlainText("URL", tab.url))
                        app.prompts.toast("Adresse copiée")
                        Nav.editingUrl = false
                    }, onInsert = null)
                }
            }
            if (q != initial && suggestions.isNotEmpty()) {
                item { SectionLabel("Suggestions") }
                suggestions.forEach { s ->
                    item {
                        SuggestionRow(s, onClick = { go(s.value) }, onInsert = if (s.insertable) ({
                            value = TextFieldValue(s.value, TextRange(s.value.length))
                        }) else null)
                    }
                }
            }
        }
    }
}

@Composable
private fun SuggestionRow(s: Suggestion, onClick: () -> Unit, onInsert: (() -> Unit)?) {
    val c = Nb.c
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).padding(start = 20.dp, end = 8.dp, top = 6.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(s.icon, null, tint = c.textDim, modifier = Modifier.size(20.dp))
        Spacer(Modifier.width(16.dp))
        Column(Modifier.weight(1f).padding(vertical = 6.dp)) {
            Text(s.title, color = c.text, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (s.sub != null) Text(s.sub, color = c.textDim, style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        if (onInsert != null) NbIconButton(NbIcons.ArrowUpLeft, "Compléter", tint = c.textDim, size = 40.dp, onClick = onInsert)
    }
}

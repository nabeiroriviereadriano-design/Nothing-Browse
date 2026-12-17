package com.nothing.browse.ui.screens

import android.content.Intent
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.nothing.browse.app
import com.nothing.browse.browser.Tab
import com.nothing.browse.ui.Nav
import com.nothing.browse.ui.Screen
import com.nothing.browse.ui.components.NbIcons
import com.nothing.browse.ui.theme.Nb

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MenuSheet(tab: Tab?) {
    val c = Nb.c
    val ctx = LocalContext.current
    val tm = app.tabs
    val web = tab != null && !tab.showHome
    val state = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ModalBottomSheet(
        onDismissRequest = { Nav.menuOpen = false },
        sheetState = state,
        containerColor = c.surface,
        contentColor = c.text,
    ) {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).navigationBarsPadding().padding(bottom = 12.dp)) {
            // Actions rapides sur la page
            Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp), horizontalArrangement = Arrangement.SpaceEvenly) {
                QuickAction(NbIcons.Forward, "Suivant", enabled = tab?.canGoForward == true) { tab?.session?.goForward(); Nav.menuOpen = false }
                QuickAction(NbIcons.Reload, "Recharger", enabled = web) { tab?.session?.reload(); Nav.menuOpen = false }
                val marks = app.bookmarksFor(tab?.secret ?: tm.secretMode)
                val marked = tab != null && marks.isBookmarked(tab.url)
                QuickAction(if (marked) NbIcons.BookmarkOn else NbIcons.Bookmark, if (marked) "Favori" else "Ajouter", enabled = web, accent = marked) {
                    tab?.let {
                        marks.toggle(it.url, it.title)
                        app.prompts.toast(if (marks.isBookmarked(it.url)) "Ajouté aux favoris" else "Retiré des favoris")
                    }
                }
                QuickAction(NbIcons.Share, "Partager", enabled = web) {
                    tab?.let {
                        val i = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, it.url)
                            .putExtra(Intent.EXTRA_SUBJECT, it.title)
                        ctx.startActivity(Intent.createChooser(i, "Partager"))
                    }
                    Nav.menuOpen = false
                }
                QuickAction(NbIcons.Download, "Vidéo", enabled = web, accent = tab?.media?.isNotEmpty() == true) {
                    tab?.let { Nav.openDownload(it) }
                }
            }
            Spacer(Modifier.height(10.dp))
            HorizontalDivider(color = c.line)

            // Extensions : boutons (badges uBlock, etc.)
            val exts = app.extensions.installed.filter { it.metaData.enabled }
            if (exts.isNotEmpty()) {
                Text(
                    "EXTENSIONS", color = c.textDim, style = MaterialTheme.typography.labelSmall,
                    modifier = Modifier.padding(start = 20.dp, top = 14.dp, bottom = 6.dp),
                )
                exts.forEach { ext ->
                    val action = app.extensions.actionFor(ext, tab)
                    val icon = app.extensions.icons[ext.id]
                    Row(
                        Modifier.fillMaxWidth().clickable {
                            Nav.menuOpen = false
                            app.extensions.click(ext, tab)
                        }.padding(horizontal = 20.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        if (icon != null) Image(icon.asImageBitmap(), null, Modifier.size(24.dp))
                        else Icon(NbIcons.Extension, null, tint = c.textDim, modifier = Modifier.size(24.dp))
                        Spacer(Modifier.width(16.dp))
                        Text(
                            action?.title?.ifBlank { null } ?: ext.metaData.name ?: ext.id,
                            color = c.text, style = MaterialTheme.typography.bodyLarge,
                            maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f),
                        )
                        val badge = action?.badgeText
                        if (!badge.isNullOrBlank()) {
                            Box(
                                Modifier.clip(RoundedCornerShape(50))
                                    .background(action?.badgeBackgroundColor?.let { Color(it) } ?: c.accent)
                                    .padding(horizontal = 8.dp, vertical = 2.dp),
                            ) {
                                Text(badge, color = action?.badgeTextColor?.let { Color(it) } ?: Color.White, fontSize = 11.sp)
                            }
                        }
                    }
                }
                HorizontalDivider(color = c.line, modifier = Modifier.padding(top = 8.dp))
            }

            if (tm.secretMode) {
                MenuRow(NbIcons.Lock, "Verrouiller l'espace secret") { SecretActions.lockNow() }
                MenuRow(NbIcons.Exit, "Quitter l'espace secret") { SecretActions.leave() }
                MenuRow(NbIcons.Vault, "Réglages de l'espace secret") { Nav.menuOpen = false; app.vault.showSettings = true }
                HorizontalDivider(color = c.line, modifier = Modifier.padding(vertical = 4.dp))
            }
            MenuRow(NbIcons.Plus, "Nouvel onglet") { Nav.menuOpen = false; tm.newTab(); Nav.editingUrl = true }
            if (!tm.secretMode) {
                MenuRow(NbIcons.Private, "Nouvel onglet privé") { Nav.menuOpen = false; tm.newTab(private = true); Nav.editingUrl = true }
                if (!app.vault.hideEntry) MenuRow(NbIcons.Vault, "Espace secret", if (app.vault.configured) null else "nouveau") {
                    SecretActions.requestEnter()
                }
            }
            MenuRow(NbIcons.Bookmark, "Favoris") { Nav.open(Screen.BOOKMARKS) }
            MenuRow(NbIcons.History, "Historique") { Nav.open(Screen.HISTORY) }
            val active = app.downloads.jobs.count { it.active && it.secret == tm.secretMode }
            MenuRow(NbIcons.Download, "Téléchargements", if (active > 0) "$active en cours" else null) { Nav.open(Screen.DOWNLOADS) }
            MenuRow(NbIcons.Gallery, "Galerie") { Nav.open(Screen.GALLERY) }
            MenuRow(NbIcons.Extension, "Extensions") { Nav.open(Screen.EXTENSIONS) }
            MenuRow(NbIcons.Key, "Mots de passe") { Nav.open(Screen.PASSWORDS) }
            if (web) {
                MenuRow(NbIcons.Search, "Rechercher dans la page") { Nav.menuOpen = false; Nav.findOpen = true }
                MenuRow(NbIcons.Translate, "Traduire la page", tab!!.translatedTo?.let { "traduite" }) {
                    Nav.menuOpen = false; Nav.translateFor = tab.id
                }
                if (com.nothing.browse.browser.MediaHub.pipCandidate()?.tab === tab) MenuRow(NbIcons.Pip, "Image dans l'image") {
                    Nav.menuOpen = false
                    if (com.nothing.browse.browser.ActivityBridge.enterPip?.invoke() != true) app.prompts.toast("Image dans l'image indisponible")
                }
                MenuRow(NbIcons.Desktop, if (tab!!.desktop) "Version mobile du site" else "Version ordinateur du site") {
                    Nav.menuOpen = false; tm.setDesktop(tab, !tab.desktop)
                }
                MenuRow(NbIcons.Home, "Ajouter à l'accueil") {
                    Nav.menuOpen = false
                    val bm = app.bookmarksFor(tab.secret)
                    val existing = bm.items.firstOrNull { it.url == tab.url }
                    if (existing == null) bm.toggle(tab.url, tab.title)
                    bm.items.firstOrNull { it.url == tab.url }?.let { bm.setPinned(it, true) }
                    app.prompts.toast("Raccourci ajouté à l'accueil")
                }
            }
            MenuRow(NbIcons.Settings, "Paramètres") { Nav.open(Screen.SETTINGS) }
        }
    }
}

@Composable
private fun QuickAction(icon: ImageVector, label: String, enabled: Boolean = true, accent: Boolean = false, onClick: () -> Unit) {
    val c = Nb.c
    Column(
        Modifier.width(64.dp).clip(RoundedCornerShape(14.dp)).clickable(enabled = enabled, onClick = onClick).padding(vertical = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(
            Modifier.size(46.dp).clip(CircleShape).background(if (accent) c.accent else c.surfaceHigh),
            contentAlignment = Alignment.Center,
        ) {
            Icon(icon, label, tint = if (!enabled) c.textFaint else if (accent) Color.White else c.text, modifier = Modifier.size(22.dp))
        }
        Spacer(Modifier.height(6.dp))
        Text(label, color = if (enabled) c.textDim else c.textFaint, style = MaterialTheme.typography.labelMedium, maxLines = 1)
    }
}

@Composable
private fun MenuRow(icon: ImageVector, title: String, sub: String? = null, onClick: () -> Unit) {
    val c = Nb.c
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 20.dp, vertical = 13.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, null, tint = c.textDim, modifier = Modifier.size(22.dp))
        Spacer(Modifier.width(18.dp))
        Text(title, color = c.text, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
        if (sub != null) Text(sub, color = c.accent, style = MaterialTheme.typography.bodySmall)
    }
}

package com.nothing.browse.ui.screens

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.nothing.browse.app
import com.nothing.browse.ui.Nav
import com.nothing.browse.ui.Screen
import com.nothing.browse.ui.components.EmptyState
import com.nothing.browse.ui.components.NbIcons
import com.nothing.browse.ui.components.OutlinePill
import com.nothing.browse.ui.components.ScreenHeader
import com.nothing.browse.ui.components.SectionLabel
import com.nothing.browse.ui.theme.Nb
import org.mozilla.geckoview.WebExtension

private data class Recommended(val id: String, val name: String, val desc: String, val slug: String)

private val RECOMMENDED = listOf(
    Recommended("uBlock0@raymondhill.net", "uBlock Origin", "Bloque pubs, pisteurs et pop-ups", "ublock-origin"),
    Recommended("addon@darkreader.org", "Dark Reader", "Mode sombre sur tous les sites", "darkreader"),
    Recommended("sponsorBlocker@ajay.app", "SponsorBlock", "Saute les sponsors des vidéos YouTube", "sponsorblock"),
    Recommended("{446900e4-71c2-419f-a6a7-df9c091e268b}", "Bitwarden", "Gestionnaire de mots de passe", "bitwarden-password-manager"),
    Recommended("idcac-pub@guus.ninja", "I still don't care about cookies", "Ferme les bandeaux de cookies", "istilldontcareaboutcookies"),
)

/** Extensions Firefox : installation directe depuis addons.mozilla.org, sans compte. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ExtensionsScreen() {
    val c = Nb.c
    val em = app.extensions
    var menuFor by remember { mutableStateOf<WebExtension?>(null) }
    val pickXpi = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) em.installFromFile(uri)
    }
    fun browse(url: String, desktop: Boolean) {
        val t = app.tabs.newTab(url)
        if (desktop) app.tabs.setDesktop(t, true)
        Nav.screen = Screen.BROWSER
    }

    Column(Modifier.fillMaxSize()) {
        ScreenHeader("Extensions", onBack = { Nav.screen = Screen.BROWSER })
        LazyColumn(Modifier.fillMaxSize().navigationBarsPadding()) {
            item {
                Column(
                    Modifier.fillMaxWidth().padding(16.dp).clip(RoundedCornerShape(22.dp)).background(c.surface)
                        .border(1.dp, c.line, RoundedCornerShape(22.dp)).padding(18.dp),
                ) {
                    Text("Ajouter des extensions", color = c.text, style = MaterialTheme.typography.titleMedium)
                    Spacer(Modifier.height(4.dp))
                    Text(
                        "Catalogue officiel de Firefox, sans compte : touchez « Ajouter à Firefox » sur la page de l'extension.",
                        color = c.textDim, style = MaterialTheme.typography.bodyMedium,
                    )
                    Spacer(Modifier.height(14.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinePill("Catalogue", accent = true) { browse("https://addons.mozilla.org/fr/android/", false) }
                        OutlinePill("Tout le catalogue") { browse("https://addons.mozilla.org/fr/firefox/extensions/", true) }
                    }
                    Spacer(Modifier.height(8.dp))
                    OutlinePill("Fichier .xpi") { pickXpi.launch(arrayOf("application/x-xpinstall", "application/zip", "application/octet-stream", "*/*")) }
                    Spacer(Modifier.height(10.dp))
                    Text(
                        "« Tout le catalogue » ouvre la version ordinateur : la plupart des extensions y fonctionnent aussi.",
                        color = c.textFaint, style = MaterialTheme.typography.bodySmall,
                    )
                }
            }

            item { SectionLabel("Installées · ${em.installed.size}") }
            if (em.installed.isEmpty()) item { EmptyState("AUCUNE", "Aucune extension installée.") }
            items(em.installed, key = { it.id }) { ext -> ExtRow(ext) { menuFor = ext } }

            val missing = RECOMMENDED.filter { r -> em.installed.none { it.id == r.id } }
            if (missing.isNotEmpty()) {
                item { SectionLabel("Suggestions") }
                items(missing, key = { it.id }) { r ->
                    Row(
                        Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Box(Modifier.size(40.dp).clip(RoundedCornerShape(12.dp)).background(c.surfaceHigh), contentAlignment = Alignment.Center) {
                            Icon(NbIcons.Extension, null, tint = c.textDim, modifier = Modifier.size(20.dp))
                        }
                        Spacer(Modifier.width(14.dp))
                        Column(Modifier.weight(1f)) {
                            Text(r.name, color = c.text, style = MaterialTheme.typography.bodyLarge)
                            Text(r.desc, color = c.textDim, style = MaterialTheme.typography.bodySmall)
                        }
                        OutlinePill("Installer") {
                            em.install("https://addons.mozilla.org/firefox/downloads/latest/${r.slug}/latest.xpi")
                        }
                    }
                }
            }
            item { Spacer(Modifier.height(24.dp)) }
        }
    }

    menuFor?.let { ext ->
        val close = { menuFor = null }
        ModalBottomSheet(onDismissRequest = close, containerColor = c.surface,
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
            Column(Modifier.fillMaxWidth().navigationBarsPadding().padding(bottom = 10.dp)) {
                Text(ext.metaData.name ?: ext.id, color = c.text, style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.padding(horizontal = 20.dp))
                Text(
                    listOfNotNull("Version ${ext.metaData.version}", ext.metaData.creatorName).joinToString(" · "),
                    color = c.textDim, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp),
                )
                ext.metaData.description?.let {
                    Text(it, color = c.textDim, style = MaterialTheme.typography.bodyMedium, maxLines = 4,
                        overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp))
                }
                HorizontalDivider(color = c.line, modifier = Modifier.padding(vertical = 8.dp))
                if (!ext.metaData.optionsPageUrl.isNullOrBlank()) SheetRow(NbIcons.Settings, "Réglages de l'extension") {
                    close(); em.openOptions(ext); Nav.screen = Screen.BROWSER
                }
                SheetRow(NbIcons.Private, if (ext.metaData.allowedInPrivateBrowsing) "Désactiver en navigation privée" else "Autoriser en navigation privée") {
                    close(); em.setPrivate(ext, !ext.metaData.allowedInPrivateBrowsing)
                }
                SheetRow(NbIcons.Update, "Rechercher une mise à jour") { close(); em.update(ext) }
                ext.metaData.amoListingUrl?.let { url ->
                    SheetRow(NbIcons.Globe, "Page sur addons.mozilla.org") { close(); app.tabs.newTab(url); Nav.screen = Screen.BROWSER }
                }
                SheetRow(NbIcons.Trash, "Supprimer", danger = true) { close(); em.uninstall(ext) }
            }
        }
    }
}

@Composable
private fun ExtRow(ext: WebExtension, onMore: () -> Unit) {
    val c = Nb.c
    val em = app.extensions
    val icon = em.icons[ext.id]
    val enabled = ext.metaData.enabled
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onMore).padding(horizontal = 20.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(40.dp).clip(RoundedCornerShape(12.dp)).background(c.surfaceHigh), contentAlignment = Alignment.Center) {
            if (icon != null) Image(icon.asImageBitmap(), null, Modifier.size(26.dp))
            else Icon(NbIcons.Extension, null, tint = c.textDim, modifier = Modifier.size(20.dp))
        }
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text(ext.metaData.name ?: ext.id, color = if (enabled) c.text else c.textDim, style = MaterialTheme.typography.bodyLarge,
                maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(
                listOfNotNull(
                    ext.metaData.version,
                    if (ext.metaData.allowedInPrivateBrowsing) "privé autorisé" else null,
                    if (!enabled && ext.metaData.disabledFlags != 0) "désactivée" else null,
                ).joinToString(" · "),
                color = c.textDim, style = MaterialTheme.typography.bodySmall,
            )
        }
        Switch(
            enabled, { em.setEnabled(ext, it) },
            colors = SwitchDefaults.colors(
                checkedThumbColor = Color.White, checkedTrackColor = c.accent,
                uncheckedThumbColor = c.textDim, uncheckedTrackColor = c.surfaceHigh, uncheckedBorderColor = c.line,
            ),
        )
    }
}

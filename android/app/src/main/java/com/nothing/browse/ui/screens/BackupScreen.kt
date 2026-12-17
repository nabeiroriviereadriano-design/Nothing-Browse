package com.nothing.browse.ui.screens

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.nothing.browse.app
import com.nothing.browse.data.BackupCrypto
import com.nothing.browse.data.BackupManager
import com.nothing.browse.data.BackupSummary
import com.nothing.browse.download.formatBytes
import com.nothing.browse.ui.Nav
import com.nothing.browse.ui.Screen
import com.nothing.browse.ui.components.DotProgress
import com.nothing.browse.ui.components.OutlinePill
import com.nothing.browse.ui.components.ScreenHeader
import com.nothing.browse.ui.components.SectionLabel
import com.nothing.browse.ui.theme.Nb
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private val PART_LABELS = linkedMapOf(
    BackupManager.BOOKMARKS to "Favoris et historique",
    BackupManager.SETTINGS to "Réglages",
    BackupManager.EXTENSIONS to "Extensions (réinstallées depuis addons.mozilla.org)",
    BackupManager.PASSWORDS to "Mots de passe",
    BackupManager.TABS to "Onglets ouverts",
    BackupManager.GALLERY to "Photos et vidéos de la galerie",
    BackupManager.SECRET to "Espace secret (code, onglets, favoris, mots de passe)",
)

/** Sauvegarde chiffrée sans compte : créer un fichier protégé par mot de passe, ou le restaurer. */
@Composable
fun BackupScreen() {
    val c = Nb.c
    val bm = app.backup
    val scope = rememberCoroutineScope()
    val secretMode = app.tabs.secretMode && app.vault.unlocked
    val parts = remember {
        mutableStateListOf(BackupManager.BOOKMARKS, BackupManager.SETTINGS, BackupManager.EXTENSIONS, BackupManager.PASSWORDS, BackupManager.TABS)
            .apply { if (secretMode) add(BackupManager.SECRET) }
    }
    var pass by remember { mutableStateOf("") }
    var pass2 by remember { mutableStateOf("") }
    var restoreUri by remember { mutableStateOf<Uri?>(null) }
    var summary by remember { mutableStateOf<Pair<Uri, Pair<String, BackupSummary>>?>(null) }
    val gallerySize by produceState(0L, secretMode) {
        value = withContext(Dispatchers.IO) { bm.gallerySize(false) + if (secretMode) bm.gallerySize(true) else 0L }
    }

    val create = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/octet-stream")) { uri ->
        if (uri != null) scope.launch {
            val msg = bm.export(uri, pass, parts.toSet())
            app.prompts.toast(msg)
            if (msg.startsWith("Sauvegarde enregistrée")) { pass = ""; pass2 = "" }
        }
    }
    val open = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri -> if (uri != null) restoreUri = uri }

    Column(Modifier.fillMaxSize()) {
        ScreenHeader("Sauvegarde", onBack = { Nav.screen = if (Nav.backupFromSecret) Screen.BROWSER else Screen.SETTINGS })
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).navigationBarsPadding().padding(bottom = 24.dp)) {
            Text(
                "Un seul fichier chiffré, protégé par votre mot de passe, sans compte. Gardez-le où vous voulez " +
                    "(téléphone, clé USB, cloud) : sans le mot de passe, il est illisible. Mot de passe oublié = sauvegarde perdue.",
                color = c.textDim, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(horizontal = 20.dp, vertical = 6.dp),
            )
            if (bm.running) {
                Column(Modifier.padding(20.dp)) {
                    DotProgress(bm.progress, dotSize = 5.dp)
                    Spacer(Modifier.height(8.dp))
                    Text(bm.status.ifBlank { "En cours…" }, color = c.textDim, style = MaterialTheme.typography.bodySmall)
                    Text("Gardez l'appli ouverte jusqu'à la fin.", color = c.textFaint, style = MaterialTheme.typography.bodySmall)
                }
            }

            SectionLabel("Créer une sauvegarde")
            PART_LABELS.forEach { (key, label) ->
                if (key == BackupManager.SECRET && !secretMode) return@forEach
                val sub = if (key == BackupManager.GALLERY) formatBytes(gallerySize).takeIf { gallerySize > 0 } else null
                CheckLine(label + (sub?.let { " · $it" } ?: ""), key in parts) { on -> if (on) parts.add(key) else parts.remove(key) }
            }
            if (!secretMode && app.vault.configured && !app.vault.hideEntry) Text(
                "Pour inclure l'espace secret, ouvrez la sauvegarde depuis ses réglages.",
                color = c.textFaint, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(horizontal = 20.dp),
            )
            Column(Modifier.padding(horizontal = 20.dp, vertical = 8.dp)) {
                NbField(pass, { pass = it }, "Mot de passe de la sauvegarde", password = true)
                Spacer(Modifier.height(8.dp))
                NbField(pass2, { pass2 = it }, "Confirmer le mot de passe", password = true)
                val problem = when {
                    pass.isEmpty() -> null
                    pass.length < 6 -> "Au moins 6 caractères"
                    pass2.isNotEmpty() && pass != pass2 -> "Les deux mots de passe sont différents"
                    else -> null
                }
                problem?.let { Text(it, color = c.danger, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(top = 6.dp)) }
                Spacer(Modifier.height(12.dp))
                val ok = pass.length >= 6 && pass == pass2 && parts.isNotEmpty() && !bm.running
                OutlinePill("Enregistrer la sauvegarde…", accent = ok) {
                    if (ok) runCatching { create.launch(bm.defaultName(app)) }.onFailure { app.prompts.toast("Aucune appli de fichiers disponible") }
                    else if (parts.isEmpty()) app.prompts.toast("Choisissez au moins un élément")
                    else app.prompts.toast("Choisissez un mot de passe (6 caractères min.) et confirmez-le")
                }
            }

            SectionLabel("Restaurer")
            Text(
                "Ajoute le contenu d'une sauvegarde à ce téléphone (rien n'est effacé). Fonctionne aussi après une réinstallation " +
                    "ou sur un autre téléphone.",
                color = c.textDim, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(horizontal = 20.dp),
            )
            Row(Modifier.padding(20.dp)) {
                OutlinePill("Choisir un fichier de sauvegarde…") {
                    if (!bm.running) runCatching { open.launch(arrayOf("*/*")) }.onFailure { app.prompts.toast("Aucune appli de fichiers disponible") }
                }
            }
        }
    }

    restoreUri?.let { uri ->
        var p by remember(uri) { mutableStateOf("") }
        var error by remember(uri) { mutableStateOf<String?>(null) }
        var busy by remember(uri) { mutableStateOf(false) }
        NbDialog(
            "Mot de passe de la sauvegarde", "",
            confirm = (if (busy) "Vérification…" else "Ouvrir") to {
                if (!busy && p.isNotEmpty()) {
                    busy = true
                    scope.launch {
                        try {
                            val s = bm.inspect(uri, p)
                            summary = uri to (p to s)
                            restoreUri = null
                        } catch (e: BackupCrypto.WrongPassword) {
                            error = "Mot de passe incorrect"
                        } catch (e: Exception) {
                            error = e.message ?: "Fichier illisible"
                        }
                        busy = false
                    }
                }
            },
            dismiss = "Annuler" to { restoreUri = null },
            onDismiss = { restoreUri = null },
        ) {
            NbField(p, { p = it; error = null }, "Mot de passe", password = true)
            error?.let { Text(it, color = c.danger, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(top = 6.dp)) }
        }
    }

    summary?.let { (uri, data) ->
        val (password, s) = data
        val available = PART_LABELS.keys.filter { it in s.parts }
        val chosen = remember(uri) { mutableStateListOf<String>().apply { addAll(available) } }
        NbDialog(
            "Restaurer cette sauvegarde ?",
            "Créée le " + SimpleDateFormat("d MMMM yyyy 'à' HH:mm", Locale.FRANCE).format(Date(s.created)) +
                (if (s.version.isNotBlank()) " (version ${s.version})" else "") + ".",
            confirm = "Restaurer" to {
                summary = null
                scope.launch { app.prompts.toast(bm.restore(uri, password, chosen.toSet())) }
            },
            dismiss = "Annuler" to { summary = null },
            onDismiss = { summary = null },
        ) {
            available.forEach { key ->
                val label = PART_LABELS[key] + if (key == BackupManager.GALLERY) " (${s.galleryCount})" else ""
                CheckLine(label, key in chosen, padded = false) { on -> if (on) chosen.add(key) else chosen.remove(key) }
            }
            if (BackupManager.SECRET in available && app.vault.configured) Text(
                "Un espace secret existe déjà ici : son code est gardé, le contenu de la sauvegarde y est ajouté.",
                color = c.textDim, style = MaterialTheme.typography.bodySmall,
            )
        }
    }
}

@Composable
private fun CheckLine(label: String, on: Boolean, padded: Boolean = true, onChange: (Boolean) -> Unit) {
    val c = Nb.c
    Row(
        Modifier.fillMaxWidth().clickable { onChange(!on) }.padding(horizontal = if (padded) 12.dp else 0.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Checkbox(on, onChange, colors = CheckboxDefaults.colors(checkedColor = c.accent, uncheckedColor = c.textDim))
        Text(label, color = c.text, style = MaterialTheme.typography.bodyMedium)
    }
}

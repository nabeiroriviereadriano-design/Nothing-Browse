package com.nothing.browse.ui.screens

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.nothing.browse.app
import com.nothing.browse.browser.ChoiceItem
import com.nothing.browse.browser.ContextMenuData
import com.nothing.browse.browser.LoginAction
import com.nothing.browse.browser.UiPrompt
import com.nothing.browse.download.formatBytes
import com.nothing.browse.ui.Nav
import com.nothing.browse.ui.components.DotMatrixText
import com.nothing.browse.ui.components.DotProgress
import com.nothing.browse.ui.components.NbIcons
import com.nothing.browse.ui.theme.Nb
import com.nothing.browse.update.UpdateState
import kotlinx.coroutines.launch
import org.mozilla.geckoview.GeckoSession
import org.mozilla.geckoview.GeckoView

// ---------------------------------------------------------------- Menu contextuel

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ContextMenuHost() {
    val data = app.prompts.contextMenu ?: return
    val c = Nb.c
    val ctx = LocalContext.current
    val tm = app.tabs
    val close = { app.prompts.contextMenu = null }
    fun copy(text: String) {
        ctx.getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("URL", text))
        app.prompts.toast("Copié")
    }
    val parent = tm.byId(data.tabId)
    ModalBottomSheet(
        onDismissRequest = close,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = c.surface,
    ) {
        Column(Modifier.fillMaxWidth().navigationBarsPadding().padding(bottom = 10.dp)) {
            Text(
                data.title?.ifBlank { null } ?: data.linkText?.ifBlank { null } ?: (data.linkUrl ?: data.srcUrl).orEmpty(),
                color = c.text, style = MaterialTheme.typography.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(horizontal = 20.dp),
            )
            Text(
                (data.linkUrl ?: data.srcUrl).orEmpty(), color = c.textDim, style = MaterialTheme.typography.bodySmall,
                maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp),
            )
            HorizontalDivider(color = c.line, modifier = Modifier.padding(vertical = 8.dp))
            val link = data.linkUrl
            val src = data.srcUrl
            val isVideo = data.type == GeckoSession.ContentDelegate.ContextElement.TYPE_VIDEO ||
                data.type == GeckoSession.ContentDelegate.ContextElement.TYPE_AUDIO
            if (isVideo && parent != null) {
                CtxRow(NbIcons.Download, "Télécharger cette vidéo (choisir la qualité)", accent = true) {
                    close(); Nav.openDownload(parent, src)
                }
            }
            if (link != null) {
                CtxRow(NbIcons.Plus, "Ouvrir dans un nouvel onglet") { close(); tm.newTab(link, private = data.private, select = false, parent = parent); app.prompts.toast("Ouvert en arrière-plan") }
                if (!data.secret) CtxRow(NbIcons.Private, "Ouvrir dans un onglet privé") { close(); tm.newTab(link, private = true) }
                CtxRow(NbIcons.Video, "Télécharger la vidéo de ce lien") {
                    close()
                    Nav.openDownloadForUrl(link, data.private)
                }
                CtxRow(NbIcons.Download, "Télécharger le fichier du lien") { close(); app.downloads.downloadLink(link, data.pageUrl, data.private, data.secret) }
                CtxRow(NbIcons.Copy, "Copier le lien") { close(); copy(link) }
                CtxRow(NbIcons.Share, "Partager le lien") {
                    close()
                    ctx.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, link), "Partager"))
                }
            }
            if (src != null && src.startsWith("http")) {
                if (data.type == GeckoSession.ContentDelegate.ContextElement.TYPE_IMAGE) {
                    CtxRow(NbIcons.OpenNew, "Ouvrir l'image") { close(); tm.newTab(src, private = data.private, parent = parent) }
                    CtxRow(NbIcons.Download, "Télécharger l'image") { close(); app.downloads.downloadLink(src, data.pageUrl, data.private, data.secret) }
                }
                CtxRow(NbIcons.Copy, if (isVideo) "Copier l'adresse de la vidéo" else "Copier l'adresse de l'image") { close(); copy(src) }
            }
        }
    }
}

@Composable
private fun CtxRow(icon: ImageVector, text: String, accent: Boolean = false, onClick: () -> Unit) {
    val c = Nb.c
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 20.dp, vertical = 13.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, null, tint = if (accent) c.accent else c.textDim, modifier = Modifier.size(22.dp))
        Spacer(Modifier.width(18.dp))
        Text(text, color = if (accent) c.accent else c.text, style = MaterialTheme.typography.bodyLarge)
    }
}

// ---------------------------------------------------------------- Fenêtre d'une extension

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ExtensionPopupHost() {
    val popup = app.extensions.popup ?: return
    val c = Nb.c
    ModalBottomSheet(
        onDismissRequest = { app.extensions.closePopup() },
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = c.surface,
    ) {
        Column(Modifier.fillMaxWidth().navigationBarsPadding()) {
            Text(
                popup.extension.metaData.name ?: popup.extension.id, color = c.text,
                style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(horizontal = 20.dp, vertical = 6.dp),
            )
            AndroidView(
                factory = { ctx -> GeckoView(ctx).apply { setSession(popup.session) } },
                update = { v -> if (v.session !== popup.session) { v.releaseSession(); v.setSession(popup.session) } },
                onRelease = { v -> v.releaseSession() },
                modifier = Modifier.fillMaxWidth().height(520.dp),
            )
        }
    }
}

// ---------------------------------------------------------------- Boîtes de dialogue des pages

@Composable
fun PromptHost() {
    val p = app.prompts.queue.firstOrNull() ?: return
    val bridge = app.prompts
    val c = Nb.c
    when (p) {
        is UiPrompt.Alert -> NbDialog(p.title, p.message, confirm = "OK" to { bridge.done(p); p.onDone() }, onDismiss = { bridge.done(p); p.onDone() })

        is UiPrompt.Confirm -> NbDialog(
            p.title, p.message,
            confirm = p.positive to { bridge.done(p); p.onResult(true) },
            dismiss = p.negative?.let { it to { bridge.done(p); p.onResult(false) } },
            destructive = p.destructive,
            onDismiss = { bridge.done(p); p.onResult(null) },
        )

        is UiPrompt.TextInput -> {
            var text by remember(p.id) { mutableStateOf(p.default) }
            NbDialog(
                p.title, p.message,
                confirm = "OK" to { bridge.done(p); p.onResult(text) },
                dismiss = "Annuler" to { bridge.done(p); p.onResult(null) },
                onDismiss = { bridge.done(p); p.onResult(null) },
            ) { NbField(text, { text = it }, "") }
        }

        is UiPrompt.Auth -> {
            var user by remember(p.id) { mutableStateOf(p.username) }
            var pass by remember(p.id) { mutableStateOf("") }
            NbDialog(
                p.title, p.message,
                confirm = "Se connecter" to { bridge.done(p); p.onResult(user to pass) },
                dismiss = "Annuler" to { bridge.done(p); p.onResult(null) },
                onDismiss = { bridge.done(p); p.onResult(null) },
            ) {
                if (!p.onlyPassword) { NbField(user, { user = it }, "Identifiant"); Spacer(Modifier.height(8.dp)) }
                NbField(pass, { pass = it }, "Mot de passe", password = true)
            }
        }

        is UiPrompt.Choice -> ChoiceDialog(p)
        is UiPrompt.ColorPick -> ColorDialog(p)
        is UiPrompt.ExtensionInstall -> InstallDialog(p)
        is UiPrompt.LoginSave -> LoginSaveDialog(p)
        is UiPrompt.LoginSelect -> LoginSelectDialog(p)
    }
}

@Composable
private fun LoginSaveDialog(p: UiPrompt.LoginSave) {
    val c = Nb.c
    val bridge = app.prompts
    var user by remember(p.id) { mutableStateOf(p.username) }
    var show by remember(p.id) { mutableStateOf(false) }
    NbDialog(
        if (p.update) "Mettre à jour le mot de passe ?" else "Enregistrer le mot de passe ?",
        p.host + (if (app.tabs.secretMode) " · coffre de l'espace secret" else ""),
        confirm = (if (p.update) "Mettre à jour" else "Enregistrer") to { bridge.done(p); p.onResult(LoginAction.SAVE, user) },
        dismiss = "Plus tard" to { bridge.done(p); p.onResult(LoginAction.LATER, user) },
        onDismiss = { bridge.done(p); p.onResult(LoginAction.LATER, user) },
    ) {
        NbField(user, { user = it }, "Identifiant")
        Spacer(Modifier.height(10.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                if (show) p.password else "•".repeat(p.password.length.coerceIn(6, 16)),
                color = c.text, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f),
                maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
            Icon(
                if (show) NbIcons.EyeOff else NbIcons.Eye, if (show) "Masquer" else "Afficher", tint = c.textDim,
                modifier = Modifier.size(36.dp).clip(CircleShape).clickable { show = !show }.padding(7.dp),
            )
        }
        Spacer(Modifier.height(6.dp))
        if (!p.update) TextButton(onClick = { bridge.done(p); p.onResult(LoginAction.NEVER, user) }) {
            Text("Jamais pour ce site", color = c.textDim)
        }
    }
}

@Composable
private fun LoginSelectDialog(p: UiPrompt.LoginSelect) {
    val c = Nb.c
    val bridge = app.prompts
    NbDialog(
        "Se connecter à ${p.host}", "Compte à utiliser :",
        confirm = "Annuler" to { bridge.done(p); p.onResult(null) },
        onDismiss = { bridge.done(p); p.onResult(null) },
    ) {
        p.choices.forEachIndexed { i, (name, detail) ->
            Row(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).clickable { bridge.done(p); p.onResult(i) }
                    .padding(vertical = 10.dp, horizontal = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(NbIcons.Key, null, tint = c.accent, modifier = Modifier.size(20.dp))
                Spacer(Modifier.width(14.dp))
                Column(Modifier.weight(1f)) {
                    Text(name, color = c.text, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(detail, color = c.textDim, style = MaterialTheme.typography.bodySmall, maxLines = 1)
                }
            }
        }
    }
}

@Composable
fun NbDialog(
    title: String,
    message: String,
    confirm: Pair<String, () -> Unit>,
    dismiss: Pair<String, () -> Unit>? = null,
    destructive: Boolean = false,
    onDismiss: () -> Unit,
    body: (@Composable () -> Unit)? = null,
) {
    val c = Nb.c
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = c.surface,
        shape = RoundedCornerShape(26.dp),
        title = { Text(title, color = c.text, style = MaterialTheme.typography.titleLarge, maxLines = 3, overflow = TextOverflow.Ellipsis) },
        text = {
            Column(Modifier.heightIn(max = 420.dp).verticalScroll(rememberScrollState())) {
                if (message.isNotBlank()) Text(message, color = c.textDim, style = MaterialTheme.typography.bodyMedium)
                if (body != null) { Spacer(Modifier.height(12.dp)); body() }
            }
        },
        confirmButton = {
            TextButton(onClick = confirm.second) { Text(confirm.first, color = if (destructive) c.danger else c.accent) }
        },
        dismissButton = {
            if (dismiss != null) TextButton(onClick = dismiss.second) { Text(dismiss.first, color = c.textDim) }
        },
    )
}

@Composable
fun NbField(value: String, onChange: (String) -> Unit, label: String, password: Boolean = false) {
    val c = Nb.c
    val labelSlot: (@Composable () -> Unit)? = if (label.isNotEmpty()) { { Text(label) } } else null
    OutlinedTextField(
        value = value,
        onValueChange = onChange,
        singleLine = true,
        label = labelSlot,
        visualTransformation = if (password) PasswordVisualTransformation() else androidx.compose.ui.text.input.VisualTransformation.None,
        keyboardOptions = KeyboardOptions(keyboardType = if (password) KeyboardType.Password else KeyboardType.Text),
        colors = OutlinedTextFieldDefaults.colors(
            focusedBorderColor = c.accent, unfocusedBorderColor = c.line, cursorColor = c.accent,
            focusedTextColor = c.text, unfocusedTextColor = c.text, focusedLabelColor = c.accent, unfocusedLabelColor = c.textDim,
        ),
        modifier = Modifier.fillMaxWidth(),
    )
}

@Composable
private fun ChoiceDialog(p: UiPrompt.Choice) {
    val c = Nb.c
    val bridge = app.prompts
    val selected = remember(p.id) { mutableStateListOf<String>().apply { addAll(p.items.filter { it.selected && !it.group }.map { it.id }) } }
    AlertDialog(
        onDismissRequest = { bridge.done(p); p.onResult(null) },
        containerColor = c.surface,
        shape = RoundedCornerShape(26.dp),
        title = { if (p.title.isNotBlank()) Text(p.title, color = c.text) },
        text = {
            LazyColumn(Modifier.heightIn(max = 460.dp)) {
                items(p.items.size) { i ->
                    val item: ChoiceItem = p.items[i]
                    when {
                        item.separator -> HorizontalDivider(color = c.line, modifier = Modifier.padding(vertical = 6.dp))
                        item.group -> Text(
                            item.label.uppercase(), color = c.textDim, style = MaterialTheme.typography.labelSmall,
                            modifier = Modifier.padding(top = 10.dp, bottom = 4.dp),
                        )
                        else -> {
                            val on = item.id in selected
                            Row(
                                Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).clickable(enabled = !item.disabled) {
                                    if (p.multiple) { if (on) selected.remove(item.id) else selected.add(item.id) }
                                    else { bridge.done(p); p.onResult(listOf(item.id)) }
                                }.padding(start = (8 + item.depth * 12).dp, top = 11.dp, bottom = 11.dp, end = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Box(
                                    Modifier.size(10.dp).clip(CircleShape).background(if (on) c.accent else Color.Transparent)
                                        .border(1.dp, if (on) c.accent else c.line, CircleShape)
                                )
                                Spacer(Modifier.width(14.dp))
                                Text(item.label, color = if (item.disabled) c.textFaint else c.text, style = MaterialTheme.typography.bodyLarge)
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            if (p.multiple) TextButton(onClick = { bridge.done(p); p.onResult(selected.toList()) }) { Text("OK", color = c.accent) }
        },
        dismissButton = { TextButton(onClick = { bridge.done(p); p.onResult(null) }) { Text("Annuler", color = c.textDim) } },
    )
}

private val PALETTE = listOf(
    "#000000", "#ffffff", "#d71921", "#f2f2f0", "#9a9a98", "#5c5c5a", "#ff6b00", "#ffc400",
    "#2ecc71", "#00b8d4", "#2962ff", "#7c4dff", "#e91e63", "#795548", "#607d8b", "#1b1b1b",
)

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ColorDialog(p: UiPrompt.ColorPick) {
    val c = Nb.c
    val bridge = app.prompts
    val colors = (listOfNotNull(p.default?.lowercase()) + PALETTE).distinct()
    NbDialog(
        "Couleur", "",
        confirm = "Annuler" to { bridge.done(p); p.onResult(null) },
        onDismiss = { bridge.done(p); p.onResult(null) },
    ) {
        FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            colors.forEach { hex ->
                val col = runCatching { Color(android.graphics.Color.parseColor(hex)) }.getOrDefault(Color.Gray)
                Box(
                    Modifier.size(40.dp).clip(CircleShape).background(col)
                        .border(if (hex == p.default?.lowercase()) 2.dp else 1.dp, if (hex == p.default?.lowercase()) c.accent else c.line, CircleShape)
                        .clickable { bridge.done(p); p.onResult(hex) }
                )
            }
        }
    }
}

@Composable
private fun InstallDialog(p: UiPrompt.ExtensionInstall) {
    val c = Nb.c
    val bridge = app.prompts
    var allowPrivate by remember(p.id) { mutableStateOf(false) }
    NbDialog(
        "Ajouter « ${p.name} » ?",
        "Version ${p.version}. Cette extension pourra :",
        confirm = "Ajouter" to { bridge.done(p); p.onResult(true, allowPrivate) },
        dismiss = "Annuler" to { bridge.done(p); p.onResult(false, false) },
        onDismiss = { bridge.done(p); p.onResult(false, false) },
    ) {
        val lines = p.permissions + p.origins.take(6).map { "Accéder à $it" } +
            if (p.origins.size > 6) listOf("… et ${p.origins.size - 6} autres sites") else emptyList()
        if (lines.isEmpty()) Text("• Rien de particulier", color = c.text, style = MaterialTheme.typography.bodyMedium)
        lines.forEach { Text("• $it", color = c.text, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(vertical = 2.dp)) }
        Spacer(Modifier.height(10.dp))
        Row(Modifier.fillMaxWidth().clickable { allowPrivate = !allowPrivate }, verticalAlignment = Alignment.CenterVertically) {
            Checkbox(allowPrivate, { allowPrivate = it }, colors = CheckboxDefaults.colors(checkedColor = c.accent, uncheckedColor = c.textDim))
            Text("Autoriser dans les onglets privés", color = c.text, style = MaterialTheme.typography.bodyMedium)
        }
    }
}

// ---------------------------------------------------------------- Mise à jour de l'application

@Composable
fun UpdateDialog() {
    val up = app.updater
    val st by up.state.collectAsState()
    val scope = rememberCoroutineScope()
    val c = Nb.c
    val show = st is UpdateState.Available || st is UpdateState.Downloading || st is UpdateState.Ready ||
        st is UpdateState.Error || st is UpdateState.UpToDate
    if (!show) return
    AlertDialog(
        onDismissRequest = { up.dismiss() },
        containerColor = c.surface,
        shape = RoundedCornerShape(26.dp),
        title = {
            Column {
                DotMatrixText("MAJ", c.accent, dot = 3.dp)
                Spacer(Modifier.height(10.dp))
                Text(
                    when (val s = st) {
                        is UpdateState.Available -> "Version ${s.release.version} disponible"
                        is UpdateState.Downloading -> "Téléchargement…"
                        is UpdateState.Ready -> "Prête à installer"
                        is UpdateState.UpToDate -> "Vous êtes à jour"
                        is UpdateState.Error -> "Mise à jour impossible"
                        else -> ""
                    },
                    color = c.text,
                )
            }
        },
        text = {
            Column {
                Text("Version installée : ${up.currentVersion}", color = c.textDim, style = MaterialTheme.typography.bodySmall)
                Spacer(Modifier.height(10.dp))
                when (val s = st) {
                    is UpdateState.Available -> {
                        Text("Taille : ${formatBytes(s.release.apkSize)}", color = c.textDim, style = MaterialTheme.typography.bodySmall)
                        if (s.release.notes.isNotBlank()) {
                            Spacer(Modifier.height(10.dp))
                            Text(
                                s.release.notes, color = c.text, style = MaterialTheme.typography.bodyMedium,
                                modifier = Modifier.heightIn(max = 220.dp).verticalScroll(rememberScrollState()),
                            )
                        }
                    }
                    is UpdateState.Downloading -> {
                        val f = if (s.total > 0) s.done.toFloat() / s.total else 0f
                        BoxWithConstraints(Modifier.fillMaxWidth()) { DotProgress(f) }
                        Spacer(Modifier.height(8.dp))
                        Text("${formatBytes(s.done)} / ${formatBytes(s.total)}", color = c.textDim, style = MaterialTheme.typography.bodySmall)
                    }
                    is UpdateState.Ready -> Text(
                        if (up.canInstall()) "Android va vous demander de confirmer. Onglets, favoris et extensions sont conservés."
                        else "Autorisez d'abord Nothing Browse à installer des applications, puis revenez ici.",
                        color = c.text, style = MaterialTheme.typography.bodyMedium,
                    )
                    is UpdateState.Error -> Text(s.message, color = c.danger, style = MaterialTheme.typography.bodyMedium)
                    else -> {}
                }
            }
        },
        confirmButton = {
            when (val s = st) {
                is UpdateState.Available -> TextButton(onClick = { scope.launch { up.download(s.release) } }) { Text("Télécharger", color = c.accent) }
                is UpdateState.Ready -> TextButton(onClick = { if (up.canInstall()) up.install(s.apk) else up.openInstallPermission() }) {
                    Text(if (up.canInstall()) "Installer" else "Autoriser", color = c.accent)
                }
                is UpdateState.Downloading -> {}
                else -> TextButton(onClick = { up.dismiss() }) { Text("OK", color = c.text) }
            }
        },
        dismissButton = {
            if (st is UpdateState.Available || st is UpdateState.Ready) TextButton(onClick = { up.dismiss() }) { Text("Plus tard", color = c.textDim) }
        },
    )
}

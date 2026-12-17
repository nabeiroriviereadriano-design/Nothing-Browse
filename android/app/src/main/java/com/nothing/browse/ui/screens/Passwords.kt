package com.nothing.browse.ui.screens

import android.app.KeyguardManager
import android.content.ClipData
import android.content.ClipDescription
import android.content.ClipboardManager
import android.content.Context
import android.os.Build
import android.os.PersistableBundle
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricPrompt
import androidx.compose.foundation.clickable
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
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.fragment.app.FragmentActivity
import com.nothing.browse.app
import com.nothing.browse.data.LoginItem
import com.nothing.browse.ui.Nav
import com.nothing.browse.ui.Screen
import com.nothing.browse.ui.components.EmptyState
import com.nothing.browse.ui.components.NbIconButton
import com.nothing.browse.ui.components.NbIcons
import com.nothing.browse.ui.components.OutlinePill
import com.nothing.browse.ui.components.ScreenHeader
import com.nothing.browse.ui.components.SectionLabel
import com.nothing.browse.ui.components.SiteBadge
import com.nothing.browse.ui.components.ToggleRow
import com.nothing.browse.ui.theme.Nb
import java.util.UUID

/** Vérification d'identité par l'empreinte ou le code de verrouillage du téléphone. */
object DeviceAuth {
    fun isSecure(ctx: Context): Boolean =
        runCatching { ctx.getSystemService(KeyguardManager::class.java).isDeviceSecure }.getOrDefault(false)

    fun require(activity: FragmentActivity?, title: String, onOk: () -> Unit, onFail: () -> Unit = {}) {
        if (activity == null) { onFail(); return }
        if (!isSecure(activity)) { onOk(); return }
        val auth = BiometricManager.Authenticators.BIOMETRIC_WEAK or BiometricManager.Authenticators.DEVICE_CREDENTIAL
        val prompt = BiometricPrompt(
            activity, ContextCompat.getMainExecutor(activity),
            object : BiometricPrompt.AuthenticationCallback() {
                override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) = onOk()
                override fun onAuthenticationError(errorCode: Int, errString: CharSequence) = onFail()
            },
        )
        val info = BiometricPrompt.PromptInfo.Builder()
            .setTitle(title)
            .setSubtitle("Empreinte ou code du téléphone")
            .setAllowedAuthenticators(auth)
            .build()
        runCatching { prompt.authenticate(info) }.onFailure { onFail() }
    }

    fun copySecret(ctx: Context, label: String, text: String) {
        val clip = ClipData.newPlainText(label, text)
        if (Build.VERSION.SDK_INT >= 33) {
            clip.description.extras = PersistableBundle().apply { putBoolean(ClipDescription.EXTRA_IS_SENSITIVE, true) }
        }
        ctx.getSystemService(ClipboardManager::class.java).setPrimaryClip(clip)
    }
}

@Composable
fun PasswordsScreen() {
    val c = Nb.c
    val ctx = LocalContext.current
    val secret = app.tabs.secretMode
    val vault = app.logins.vault(secret)
    val s by app.prefs.settings.collectAsState()
    val secure = remember { DeviceAuth.isSecure(ctx) }
    // L'espace secret est déjà déverrouillé par son propre code.
    var unlocked by remember { mutableStateOf(secret || !secure) }
    var query by remember { mutableStateOf("") }
    var detail by remember { mutableStateOf<LoginItem?>(null) }
    var editing by remember { mutableStateOf<LoginItem?>(null) }
    var adding by remember { mutableStateOf(false) }
    fun auth() = DeviceAuth.require(ctx as? FragmentActivity, "Mots de passe", onOk = { unlocked = true })
    LaunchedEffect(Unit) { vault.ensureLoaded(); if (!unlocked) auth() }

    Column(Modifier.fillMaxSize()) {
        ScreenHeader("Mots de passe", onBack = { Nav.screen = if (secret) Screen.BROWSER else Screen.SETTINGS }) {
            if (unlocked) NbIconButton(NbIcons.Plus, "Ajouter", tint = c.textDim) { adding = true }
        }
        if (!unlocked) {
            Column(Modifier.fillMaxWidth().padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                EmptyState("VERROUILLE", "Confirmez votre identité pour voir les mots de passe enregistrés.")
                OutlinePill("Déverrouiller", accent = true) { auth() }
            }
            return@Column
        }
        LazyColumn(Modifier.fillMaxSize().navigationBarsPadding()) {
            item {
                ToggleRow(
                    "Proposer d'enregistrer", "Et remplir les formulaires de connexion automatiquement", s.savePasswords,
                ) { v -> app.prefs.update { it.copy(savePasswords = v) } }
            }
            item {
                Text(
                    (if (secret) "Coffre de l'espace secret, séparé de celui de l'espace normal. " else "") +
                        "Chiffrés sur le téléphone, jamais envoyés en ligne." +
                        if (!secure && !secret) " Activez un verrouillage d'écran pour les protéger par empreinte." else "",
                    color = if (!secure && !secret) c.accent else c.textDim, style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp),
                )
            }
            if (vault.items.size > 6) item {
                Column(Modifier.padding(horizontal = 20.dp, vertical = 6.dp)) { NbField(query, { query = it }, "Rechercher") }
            }
            val list = vault.items.filter {
                query.isBlank() || it.host.contains(query, true) || it.username.contains(query, true)
            }.sortedBy { it.host.lowercase() }
            if (list.isEmpty()) item {
                EmptyState("VIDE", if (query.isBlank()) "Les mots de passe enregistrés sur les sites apparaîtront ici." else "Aucun résultat.")
            }
            items(list, key = { it.guid }) { item ->
                Row(
                    Modifier.fillMaxWidth().clickable { detail = item }.padding(horizontal = 20.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    SiteBadge(item.origin, 40.dp)
                    Spacer(Modifier.width(14.dp))
                    Column(Modifier.weight(1f)) {
                        Text(item.host, color = c.text, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(item.username.ifBlank { "(sans identifiant)" }, color = c.textDim, style = MaterialTheme.typography.bodySmall, maxLines = 1)
                    }
                }
            }
            if (vault.never.isNotEmpty()) {
                item { SectionLabel("Jamais enregistrés") }
                items(vault.never.toList(), key = { "never-$it" }) { host ->
                    Row(Modifier.fillMaxWidth().padding(start = 20.dp, end = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(host, color = c.text, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
                        NbIconButton(NbIcons.Close, "Retirer", tint = c.textDim) { vault.setNever(host, false) }
                    }
                }
            }
        }
    }

    detail?.let { item -> LoginDetailSheet(item, onEdit = { detail = null; editing = item }, onClose = { detail = null }) }
    if (adding || editing != null) LoginEditDialog(editing) { result ->
        if (result != null) {
            val old = editing
            if (old != null) vault.update(old, result) else vault.add(result)
            app.prompts.toast("Enregistré")
        }
        adding = false; editing = null
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun LoginDetailSheet(item: LoginItem, onEdit: () -> Unit, onClose: () -> Unit) {
    val c = Nb.c
    val ctx = LocalContext.current
    var show by remember { mutableStateOf(false) }
    var askDelete by remember { mutableStateOf(false) }
    val vault = app.logins.vault(app.tabs.secretMode)
    ModalBottomSheet(onDismissRequest = onClose, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true), containerColor = c.surface) {
        Column(Modifier.fillMaxWidth().navigationBarsPadding().padding(bottom = 12.dp)) {
            Row(Modifier.padding(horizontal = 20.dp), verticalAlignment = Alignment.CenterVertically) {
                SiteBadge(item.origin, 44.dp)
                Spacer(Modifier.width(14.dp))
                Column {
                    Text(item.host, color = c.text, style = MaterialTheme.typography.titleMedium)
                    Text(item.origin, color = c.textDim, style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
            HorizontalDivider(color = c.line, modifier = Modifier.padding(vertical = 10.dp))
            FieldLine("Identifiant", item.username.ifBlank { "—" }) {
                DeviceAuth.copySecret(ctx, "Identifiant", item.username); app.prompts.toast("Identifiant copié")
            }
            Row(Modifier.fillMaxWidth().padding(start = 20.dp, end = 8.dp, top = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("Mot de passe", color = c.textDim, style = MaterialTheme.typography.labelSmall)
                    Text(if (show) item.password else "•".repeat(item.password.length.coerceIn(6, 16)), color = c.text, style = MaterialTheme.typography.bodyLarge)
                }
                NbIconButton(if (show) NbIcons.EyeOff else NbIcons.Eye, if (show) "Masquer" else "Afficher", tint = c.textDim) { show = !show }
                NbIconButton(NbIcons.Copy, "Copier", tint = c.textDim) {
                    DeviceAuth.copySecret(ctx, "Mot de passe", item.password); app.prompts.toast("Mot de passe copié")
                }
            }
            Spacer(Modifier.height(8.dp))
            SheetRow(NbIcons.Globe, "Ouvrir le site") {
                onClose(); app.tabs.newTab(item.origin, secret = app.tabs.secretMode); Nav.screen = Screen.BROWSER
            }
            SheetRow(NbIcons.Edit, "Modifier") { onEdit() }
            SheetRow(NbIcons.Trash, "Supprimer", danger = true) { askDelete = true }
        }
    }
    if (askDelete) NbDialog(
        "Supprimer ce mot de passe ?", "${item.host} · ${item.username}",
        confirm = "Supprimer" to { askDelete = false; vault.remove(item); onClose() },
        dismiss = "Annuler" to { askDelete = false },
        destructive = true,
        onDismiss = { askDelete = false },
    )
}

@Composable
private fun FieldLine(label: String, value: String, onCopy: () -> Unit) {
    val c = Nb.c
    Row(Modifier.fillMaxWidth().padding(start = 20.dp, end = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(label, color = c.textDim, style = MaterialTheme.typography.labelSmall)
            Text(value, color = c.text, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        NbIconButton(NbIcons.Copy, "Copier", tint = c.textDim) { onCopy() }
    }
}

@Composable
private fun LoginEditDialog(item: LoginItem?, onDone: (LoginItem?) -> Unit) {
    val c = Nb.c
    var site by remember { mutableStateOf(item?.origin ?: "https://") }
    var user by remember { mutableStateOf(item?.username ?: "") }
    var pass by remember { mutableStateOf(item?.password ?: "") }
    val origin = site.trim().let { if (it.startsWith("http://") || it.startsWith("https://")) it else "https://$it" }
        .let { u -> runCatching { android.net.Uri.parse(u) }.getOrNull()?.let { (it.scheme ?: "https") + "://" + (it.host ?: "") } ?: u }
    val valid = origin.length > 9 && pass.isNotEmpty()
    NbDialog(
        if (item == null) "Nouveau mot de passe" else "Modifier",
        "",
        confirm = "Enregistrer" to {
            if (valid) {
                val now = System.currentTimeMillis()
                onDone(
                    item?.copy(origin = origin, username = user, password = pass, lastUsed = now)
                        ?: LoginItem(UUID.randomUUID().toString(), origin, null, null, user, pass, now, now, 0)
                )
            } else app.prompts.toast("Site et mot de passe requis")
        },
        dismiss = "Annuler" to { onDone(null) },
        onDismiss = { onDone(null) },
    ) {
        NbField(site, { site = it }, "Site (adresse)")
        Spacer(Modifier.height(8.dp))
        NbField(user, { user = it }, "Identifiant")
        Spacer(Modifier.height(8.dp))
        NbField(pass, { pass = it }, "Mot de passe", password = true)
        if (!valid) Text("Site et mot de passe requis", color = c.textDim, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(top = 6.dp))
    }
}

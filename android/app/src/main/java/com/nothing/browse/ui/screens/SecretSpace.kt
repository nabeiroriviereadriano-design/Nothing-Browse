package com.nothing.browse.ui.screens

import androidx.biometric.BiometricManager
import androidx.biometric.BiometricPrompt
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
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.fragment.app.FragmentActivity
import com.nothing.browse.app
import com.nothing.browse.browser.SECRET_CONTEXT
import com.nothing.browse.data.LockType
import com.nothing.browse.ui.Nav
import com.nothing.browse.ui.Screen
import com.nothing.browse.ui.components.ChipRow
import com.nothing.browse.ui.components.DotMatrixText
import com.nothing.browse.ui.components.NbIconButton
import com.nothing.browse.ui.components.NbIcons
import com.nothing.browse.ui.components.OutlinePill
import com.nothing.browse.ui.components.SectionLabel
import com.nothing.browse.ui.components.SettingRow
import com.nothing.browse.ui.components.ToggleRow
import com.nothing.browse.ui.components.dotGrid
import com.nothing.browse.ui.theme.Nb
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Actions de l'espace secret (entrée, verrouillage, sortie, effacement). */
object SecretActions {
    fun requestEnter() {
        val v = app.vault
        Nav.menuOpen = false
        Nav.editingUrl = false
        when {
            !v.configured -> v.showSetup = true
            v.unlocked -> { app.tabs.enterSecret(); Nav.screen = Screen.BROWSER }
            else -> v.showLock = true
        }
    }

    fun onUnlocked() {
        app.vault.markUnlocked()
        if (app.tabs.secretMode) app.tabs.onSecretUnlocked() else app.tabs.enterSecret()
        Nav.screen = Screen.BROWSER
    }

    /** Verrouille sans quitter : l'écran de code recouvre l'espace secret. */
    fun lockNow() {
        Nav.menuOpen = false
        Nav.closeDownload()
        app.prompts.contextMenu = null
        app.extensions.closePopup()
        app.vault.lock()
        app.tabs.onSecretLocked()
    }

    /** Retour à l'espace normal ; l'espace secret est verrouillé. */
    fun leave() {
        Nav.menuOpen = false
        Nav.closeDownload()
        Nav.viewer = null
        Nav.gallerySelection.clear()
        app.vault.lock()
        app.vault.showLock = false
        app.tabs.exitSecret()
        Nav.screen = Screen.BROWSER
    }

    fun cancelLock() {
        app.vault.showLock = false
        if (app.tabs.secretMode) app.tabs.exitSecret()
        Nav.screen = Screen.BROWSER
    }

    /** Efface tout : onglets, cookies et données des sites, historique, favoris, téléchargements, code. */
    fun wipe() {
        Nav.closeDownload()
        Nav.viewer = null
        Nav.gallerySelection.clear()
        app.tabs.wipeSecret()
        runCatching { app.runtime.storageController.clearDataForSessionContext(SECRET_CONTEXT) }
        app.secretHistory.wipe()
        app.secretBookmarks.wipe()
        app.downloads.wipeSecret()
        app.logins.secret.wipe()
        app.vault.reset()
        app.vault.showLock = false
        app.vault.showSettings = false
        Nav.screen = Screen.BROWSER
        app.prompts.toast("Espace secret effacé")
    }

    fun biometricAvailable(ctx: android.content.Context): Boolean =
        BiometricManager.from(ctx).canAuthenticate(BiometricManager.Authenticators.BIOMETRIC_WEAK) == BiometricManager.BIOMETRIC_SUCCESS

    fun promptBiometric(activity: FragmentActivity, fallback: String, onOk: () -> Unit) {
        if (!biometricAvailable(activity)) return
        val prompt = BiometricPrompt(
            activity,
            ContextCompat.getMainExecutor(activity),
            object : BiometricPrompt.AuthenticationCallback() {
                override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) { onOk() }
            },
        )
        val info = BiometricPrompt.PromptInfo.Builder()
            .setTitle("Espace secret")
            .setSubtitle("Déverrouiller avec votre empreinte")
            .setNegativeButtonText(fallback)
            .setAllowedAuthenticators(BiometricManager.Authenticators.BIOMETRIC_WEAK)
            .build()
        runCatching { prompt.authenticate(info) }
    }
}

// ---------------------------------------------------------------- Écran de verrouillage

@Composable
fun SecretLockScreen() {
    val c = Nb.c
    val v = app.vault
    val ctx = LocalContext.current
    val activity = ctx as? FragmentActivity
    val scope = rememberCoroutineScope()
    val haptic = LocalHapticFeedback.current
    var code by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }
    var checking by remember { mutableStateOf(false) }
    var wait by remember { mutableLongStateOf(v.lockoutRemainingMs()) }
    var askWipe by remember { mutableStateOf(false) }
    val pin = v.lockType == LockType.PIN

    LaunchedEffect(wait > 0) {
        while (wait > 0) { delay(1000); wait = v.lockoutRemainingMs() }
        if (error?.startsWith("Réessayez") == true) error = null
    }
    fun bio() {
        if (activity != null && v.biometric) SecretActions.promptBiometric(activity, if (pin) "Utiliser le code" else "Utiliser le mot de passe") {
            v.biometricOk(); SecretActions.onUnlocked()
        }
    }
    LaunchedEffect(Unit) { bio() }

    fun submit() {
        if (checking || code.isEmpty()) return
        if (v.lockoutRemainingMs() > 0) { wait = v.lockoutRemainingMs(); return }
        checking = true
        val attempt = code
        scope.launch {
            val ok = withContext(Dispatchers.Default) { v.check(attempt) }
            checking = false
            if (ok) { SecretActions.onUnlocked(); return@launch }
            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
            code = ""
            wait = v.lockoutRemainingMs()
            val left = 5 - v.failures()
            error = when {
                wait > 0 -> "Trop d'essais."
                left in 1..2 -> if (pin) "Code incorrect · encore $left essai(s)" else "Mot de passe incorrect · encore $left essai(s)"
                else -> if (pin) "Code incorrect" else "Mot de passe incorrect"
            }
        }
    }

    Box(Modifier.fillMaxSize().background(Color.Black).dotGrid(Color(0xFF161616), 14.dp, 0.9.dp).clickable(enabled = false) {}) {
        Column(
            Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().imePadding().padding(horizontal = 28.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Spacer(Modifier.weight(0.6f))
            Icon(NbIcons.Vault, null, tint = c.accent, modifier = Modifier.size(34.dp))
            Spacer(Modifier.height(14.dp))
            DotMatrixText("SECRET", Color(0xFFF2F2F0), dot = 6.dp)
            Spacer(Modifier.height(12.dp))
            Text(
                if (pin) "Entrez votre code" else "Entrez votre mot de passe",
                color = Color(0xFF9A9A98), style = MaterialTheme.typography.bodyMedium,
            )
            Spacer(Modifier.height(22.dp))
            if (pin) {
                PinDots(code.length, v.pinLength.coerceAtLeast(4))
            } else {
                Box(Modifier.fillMaxWidth()) { NbField(code, { code = it; error = null }, "Mot de passe", password = true) }
                Spacer(Modifier.height(14.dp))
                OutlinePill(if (checking) "Vérification…" else "Déverrouiller", accent = true) { submit() }
            }
            Spacer(Modifier.height(14.dp))
            val msg = if (wait > 0) "Réessayez dans ${(wait + 999) / 1000} s" else error
            Text(msg ?: " ", color = c.accent, style = MaterialTheme.typography.bodySmall, textAlign = TextAlign.Center)
            Spacer(Modifier.weight(0.4f))
            if (pin) {
                PinPad(
                    enabled = wait <= 0 && !checking,
                    showBio = v.biometric && activity != null && SecretActions.biometricAvailable(ctx),
                    onDigit = { d ->
                        if (code.length < 8) {
                            code += d; error = null
                            if (v.pinLength > 0 && code.length == v.pinLength) submit()
                        }
                    },
                    onBack = { code = code.dropLast(1) },
                    onBio = { bio() },
                    onOk = if (v.pinLength == 0) ({ submit() }) else null,
                )
            } else if (v.biometric && activity != null) {
                NbIconButton(NbIcons.Fingerprint, "Empreinte", tint = Color(0xFFF2F2F0), size = 64.dp) { bio() }
            }
            Spacer(Modifier.height(18.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text(
                    "Annuler", color = Color(0xFFF2F2F0), style = MaterialTheme.typography.labelLarge,
                    modifier = Modifier.clip(CircleShape).clickable { SecretActions.cancelLock() }.padding(12.dp),
                )
                Text(
                    if (pin) "Code oublié ?" else "Mot de passe oublié ?", color = Color(0xFF5C5C5A), style = MaterialTheme.typography.labelLarge,
                    modifier = Modifier.clip(CircleShape).clickable { askWipe = true }.padding(12.dp),
                )
            }
            Spacer(Modifier.height(10.dp))
        }
    }
    if (askWipe) NbDialog(
        "Effacer l'espace secret ?",
        "Sans compte, le code ne peut pas être récupéré. Le seul moyen de réutiliser l'espace secret est de tout effacer : " +
            "onglets, connexions, historique, favoris et vidéos de l'espace secret. L'espace normal n'est pas touché.",
        confirm = "Tout effacer" to { askWipe = false; SecretActions.wipe() },
        dismiss = "Annuler" to { askWipe = false },
        destructive = true,
        onDismiss = { askWipe = false },
    )
}

@Composable
private fun PinDots(filled: Int, total: Int) {
    val c = Nb.c
    Row(horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.CenterVertically) {
        repeat(maxOf(total, filled)) { i ->
            Box(
                Modifier.size(14.dp).clip(CircleShape)
                    .background(if (i < filled) c.accent else Color.Transparent)
                    .border(1.5.dp, if (i < filled) c.accent else Color(0xFF5C5C5A), CircleShape)
            )
        }
    }
}

@Composable
private fun PinPad(
    enabled: Boolean,
    showBio: Boolean,
    onDigit: (Char) -> Unit,
    onBack: () -> Unit,
    onBio: () -> Unit,
    onOk: (() -> Unit)?,
) {
    val rows = listOf("123", "456", "789")
    Column(verticalArrangement = Arrangement.spacedBy(12.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        rows.forEach { r ->
            Row(horizontalArrangement = Arrangement.spacedBy(22.dp)) { r.forEach { d -> PadKey(d.toString(), enabled) { onDigit(d) } } }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(22.dp), verticalAlignment = Alignment.CenterVertically) {
            when {
                onOk != null -> PadKey("OK", enabled, small = true) { onOk() }
                showBio -> Box(Modifier.size(72.dp), contentAlignment = Alignment.Center) {
                    NbIconButton(NbIcons.Fingerprint, "Empreinte", tint = Color(0xFFF2F2F0), size = 64.dp, onClick = onBio)
                }
                else -> Spacer(Modifier.size(72.dp))
            }
            PadKey("0", enabled) { onDigit('0') }
            Box(Modifier.size(72.dp), contentAlignment = Alignment.Center) {
                NbIconButton(NbIcons.Backspace, "Effacer", tint = Color(0xFF9A9A98), size = 64.dp, onClick = onBack)
            }
        }
    }
}

@Composable
private fun PadKey(label: String, enabled: Boolean, small: Boolean = false, onClick: () -> Unit) {
    Box(
        Modifier.size(72.dp).clip(CircleShape).background(Color(0xFF111111))
            .border(1.dp, Color(0xFF2A2A2A), CircleShape).clickable(enabled = enabled, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            label, color = if (enabled) Color(0xFFF2F2F0) else Color(0xFF5C5C5A),
            fontFamily = FontFamily.Monospace, fontSize = if (small) 16.sp else 26.sp,
        )
    }
}

// ---------------------------------------------------------------- Création / changement du code

@Composable
fun SecretSetupScreen() {
    val c = Nb.c
    val v = app.vault
    val ctx = LocalContext.current
    val changing = v.configured
    var step by remember { mutableIntStateOf(0) }
    var type by remember { mutableStateOf(LockType.PIN) }
    var first by remember { mutableStateOf("") }
    var code by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }
    val bioOk = remember { SecretActions.biometricAvailable(ctx) }
    var useBio by remember { mutableStateOf(bioOk) }
    val scope = rememberCoroutineScope()
    val close = { v.showSetup = false }
    fun valid(s: String) = if (type == LockType.PIN) s.length in 4..8 else s.length >= 4

    Box(Modifier.fillMaxSize().background(Color.Black).clickable(enabled = false) {}) {
        Column(
            Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().imePadding().padding(horizontal = 26.dp)
                .verticalScroll(rememberScrollState()),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Row(Modifier.fillMaxWidth().padding(top = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                NbIconButton(NbIcons.Close, "Fermer", tint = Color(0xFFF2F2F0)) { close() }
            }
            Spacer(Modifier.height(18.dp))
            Icon(NbIcons.Vault, null, tint = c.accent, modifier = Modifier.size(34.dp))
            Spacer(Modifier.height(14.dp))
            DotMatrixText("SECRET", Color(0xFFF2F2F0), dot = 6.dp)
            Spacer(Modifier.height(20.dp))
            when (step) {
                0 -> {
                    Text(
                        if (changing) "Choisissez un nouveau verrou." else
                            "Un deuxième navigateur caché dans Nothing Browse, sans compte.",
                        color = Color(0xFFF2F2F0), style = MaterialTheme.typography.titleMedium, textAlign = TextAlign.Center,
                    )
                    if (!changing) {
                        Spacer(Modifier.height(14.dp))
                        listOf(
                            "Onglets, cookies et connexions séparés",
                            "Historique et favoris à part",
                            "Vidéos rangées hors de la galerie",
                            "Verrouillage automatique, captures d'écran bloquées",
                        ).forEach {
                            Text("· $it", color = Color(0xFF9A9A98), style = MaterialTheme.typography.bodyMedium,
                                modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp))
                        }
                    }
                    Spacer(Modifier.height(24.dp))
                    Text("Verrou", color = Color(0xFF9A9A98), style = MaterialTheme.typography.labelSmall)
                    Spacer(Modifier.height(10.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        OutlinePill("Code PIN", accent = type == LockType.PIN) { type = LockType.PIN }
                        OutlinePill("Mot de passe", accent = type == LockType.PASSWORD) { type = LockType.PASSWORD }
                    }
                    if (bioOk) {
                        Spacer(Modifier.height(10.dp))
                        Text("+ empreinte digitale en option", color = Color(0xFF5C5C5A), style = MaterialTheme.typography.bodySmall)
                    }
                    Spacer(Modifier.height(28.dp))
                    OutlinePill("Continuer", accent = true) { step = 1; code = ""; error = null }
                }
                1, 2 -> {
                    Text(
                        when {
                            step == 1 && type == LockType.PIN -> "Choisissez un code de 4 à 8 chiffres"
                            step == 1 -> "Choisissez un mot de passe (4 caractères minimum)"
                            type == LockType.PIN -> "Confirmez le code"
                            else -> "Confirmez le mot de passe"
                        },
                        color = Color(0xFFF2F2F0), style = MaterialTheme.typography.bodyLarge, textAlign = TextAlign.Center,
                    )
                    Spacer(Modifier.height(20.dp))
                    fun next() {
                        if (!valid(code)) { error = if (type == LockType.PIN) "4 à 8 chiffres" else "4 caractères minimum"; return }
                        if (step == 1) { first = code; code = ""; error = null; step = 2 }
                        else if (code != first) { error = "Les deux saisies sont différentes"; code = ""; first = ""; step = 1 }
                        else { error = null; step = 3 }
                    }
                    if (type == LockType.PIN) {
                        PinDots(code.length, maxOf(4, code.length))
                        Spacer(Modifier.height(12.dp))
                        Text(error ?: " ", color = c.accent, style = MaterialTheme.typography.bodySmall)
                        Spacer(Modifier.height(18.dp))
                        PinPad(
                            enabled = true, showBio = false,
                            onDigit = { d -> if (code.length < 8) { code += d; error = null } },
                            onBack = { code = code.dropLast(1) },
                            onBio = {},
                            onOk = { next() },
                        )
                    } else {
                        NbField(code, { code = it; error = null }, if (step == 1) "Mot de passe" else "Confirmation", password = true)
                        Spacer(Modifier.height(12.dp))
                        Text(error ?: " ", color = c.accent, style = MaterialTheme.typography.bodySmall)
                        Spacer(Modifier.height(12.dp))
                        OutlinePill("Suivant", accent = true) { next() }
                    }
                }
                else -> {
                    if (bioOk) {
                        Box(Modifier.fillMaxWidth().clip(CircleShape)) {
                            ToggleRow("Déverrouiller avec l'empreinte", "Le code reste demandé en secours", useBio) { useBio = it }
                        }
                        Spacer(Modifier.height(16.dp))
                    }
                    Text(
                        "Pas de compte, donc pas de récupération : si vous oubliez le " +
                            (if (type == LockType.PIN) "code" else "mot de passe") +
                            ", il faudra effacer l'espace secret.",
                        color = Color(0xFF9A9A98), style = MaterialTheme.typography.bodyMedium, textAlign = TextAlign.Center,
                    )
                    Spacer(Modifier.height(26.dp))
                    OutlinePill(if (changing) "Enregistrer" else "Créer l'espace secret", accent = true) {
                        val secret = first
                        scope.launch {
                            withContext(Dispatchers.Default) { v.setup(type, secret, useBio && bioOk) }
                            v.showSetup = false
                            if (changing) app.prompts.toast("Verrou modifié") else SecretActions.onUnlocked()
                        }
                    }
                }
            }
            Spacer(Modifier.height(30.dp))
        }
    }
}

// ---------------------------------------------------------------- Réglages de l'espace secret

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SecretSettingsSheet() {
    val c = Nb.c
    val v = app.vault
    val ctx = LocalContext.current
    var askWipe by remember { mutableStateOf(false) }
    ModalBottomSheet(
        onDismissRequest = { v.showSettings = false },
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = c.surface,
    ) {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).navigationBarsPadding().padding(bottom = 12.dp)) {
            Row(Modifier.padding(horizontal = 20.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(NbIcons.Vault, null, tint = c.accent, modifier = Modifier.size(22.dp))
                Spacer(Modifier.width(10.dp))
                DotMatrixText("SECRET", c.text, dot = 3.dp)
            }
            Spacer(Modifier.height(6.dp))
            SettingRow(
                if (v.lockType == LockType.PIN) "Changer le code" else "Changer le mot de passe",
                "Ou passer du code au mot de passe", NbIcons.Edit,
            ) { v.showSettings = false; v.showSetup = true }
            if (SecretActions.biometricAvailable(ctx)) {
                ToggleRow("Empreinte digitale", "Déverrouillage rapide", v.biometric) { v.changeBiometric(it) }
            }
            SectionLabel("Verrouillage automatique")
            ChipRow(
                listOf(0L to "Immédiat", 60_000L to "1 min", 300_000L to "5 min", 900_000L to "15 min"),
                v.autoLockMs,
            ) { v.setAutoLock(it) }
            Text(
                "Délai après avoir quitté l'appli ou éteint l'écran.",
                color = c.textDim, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(horizontal = 20.dp),
            )
            Spacer(Modifier.height(8.dp))
            ToggleRow(
                "Masquer l'entrée du menu",
                "Accès par appui long sur l'horloge de l'accueil",
                v.hideEntry,
            ) { v.changeHideEntry(it) }
            HorizontalDivider(color = c.line, modifier = Modifier.padding(vertical = 8.dp))
            SettingRow("Mots de passe", "Coffre propre à l'espace secret", NbIcons.Key) {
                v.showSettings = false
                Nav.screen = Screen.PASSWORDS
            }
            SettingRow("Sauvegarde chiffrée", "Espace secret compris, protégé par mot de passe", NbIcons.Archive) {
                v.showSettings = false
                Nav.backupFromSecret = true
                Nav.screen = Screen.BACKUP
            }
            HorizontalDivider(color = c.line, modifier = Modifier.padding(vertical = 8.dp))
            SettingRow("Effacer l'espace secret", "Onglets, connexions, historique, favoris, mots de passe, vidéos et code", NbIcons.Trash, danger = true) {
                askWipe = true
            }
        }
    }
    if (askWipe) NbDialog(
        "Effacer l'espace secret ?",
        "Tout ce qui est dans l'espace secret sera supprimé définitivement, vidéos comprises. L'espace normal n'est pas touché.",
        confirm = "Tout effacer" to { askWipe = false; SecretActions.wipe() },
        dismiss = "Annuler" to { askWipe = false },
        destructive = true,
        onDismiss = { askWipe = false },
    )
}

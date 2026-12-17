package com.nothing.browse.ui.screens

import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.nothing.browse.app
import com.nothing.browse.browser.Tab
import com.nothing.browse.browser.TranslationModel
import com.nothing.browse.browser.Translations
import com.nothing.browse.download.formatBytes
import com.nothing.browse.ui.Nav
import com.nothing.browse.ui.components.ChipRow
import com.nothing.browse.ui.components.DotMatrixText
import com.nothing.browse.ui.components.DotProgress
import com.nothing.browse.ui.components.NbIcons
import com.nothing.browse.ui.components.OutlinePill
import com.nothing.browse.ui.components.SectionLabel
import com.nothing.browse.ui.theme.Nb
import kotlinx.coroutines.launch

/** Fenêtre « Traduire la page ». */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TranslateSheet(tab: Tab) {
    val c = Nb.c
    LaunchedEffect(Unit) { Translations.load() }
    val supported = Translations.supported
    val detected = tab.pageLang?.substringBefore('-')
    var from by remember(tab.id) { mutableStateOf(detected ?: "en") }
    var to by remember(tab.id) { mutableStateOf(Translations.userLang) }
    LaunchedEffect(detected) { if (detected != null) from = detected }
    val size by produceState<Long?>(null, from, to, supported) {
        value = if (supported == true && from != to) Translations.downloadSize(from, to) else null
    }

    ModalBottomSheet(
        onDismissRequest = { Nav.translateFor = null },
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = c.surface,
    ) {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).navigationBarsPadding().padding(bottom = 16.dp)) {
            Row(Modifier.padding(horizontal = 20.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(NbIcons.Translate, null, tint = c.accent, modifier = Modifier.size(22.dp))
                Spacer(Modifier.width(10.dp))
                DotMatrixText("TRADUIRE", c.text, dot = 3.dp)
            }
            Text(
                "Traduction faite sur le téléphone : la page n'est envoyée à aucun service en ligne.",
                color = c.textDim, style = MaterialTheme.typography.bodySmall,
                modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp),
            )
            when {
                supported == null -> DotProgress(0.5f, Modifier.padding(20.dp), dotSize = 5.dp)
                supported == false -> Text(
                    "Le moteur de traduction ne fonctionne pas sur ce téléphone.",
                    color = c.danger, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(20.dp),
                )
                else -> {
                    val translated = tab.translatedTo
                    if (translated != null && !tab.translating) {
                        Text(
                            "Page traduite en ${Translations.nameOf(translated).lowercase()}.",
                            color = c.text, style = MaterialTheme.typography.bodyLarge,
                            modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp),
                        )
                        Row(Modifier.padding(horizontal = 20.dp, vertical = 8.dp)) {
                            OutlinePill("Afficher l'original") { Translations.restore(tab); Nav.translateFor = null }
                        }
                        SectionLabel("Traduire dans une autre langue")
                    }
                    SectionLabel("Langue de la page" + if (detected != null) " (détectée : ${Translations.nameOf(detected)})" else "")
                    ChipRow(Translations.fromLangs.map { it.code to Translations.nameOf(it) }, from) { from = it }
                    SectionLabel("Traduire en")
                    ChipRow(Translations.toLangs.map { it.code to Translations.nameOf(it) }, to) { to = it }
                    val s = size
                    if (s != null && s > 0) Text(
                        "Première fois : ${formatBytes(s)} à télécharger pour ces langues, gardés ensuite sur le téléphone.",
                        color = c.textDim, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(horizontal = 20.dp),
                    )
                    tab.translateError?.let {
                        Text(it, color = c.danger, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(horizontal = 20.dp, vertical = 6.dp))
                    }
                    Spacer(Modifier.height(12.dp))
                    if (tab.translating) {
                        Row(Modifier.padding(horizontal = 20.dp), verticalAlignment = Alignment.CenterVertically) {
                            DotProgress(0.6f, Modifier.width(110.dp), dotSize = 5.dp)
                            Spacer(Modifier.width(12.dp))
                            Text("Traduction en cours…", color = c.textDim, style = MaterialTheme.typography.bodyMedium)
                        }
                    } else Row(Modifier.padding(horizontal = 20.dp)) {
                        OutlinePill(if (from == to) "Choisissez deux langues différentes" else "Traduire", accent = from != to) {
                            if (from != to) Translations.translate(tab, from, to)
                        }
                    }
                }
            }
        }
    }
}

/** Langues de traduction gardées sur le téléphone (place occupée, suppression). */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TranslationModelsSheet() {
    val c = Nb.c
    val scope = rememberCoroutineScope()
    var models by remember { mutableStateOf<List<TranslationModel>?>(null) }
    var busy by remember { mutableStateOf<String?>(null) }
    suspend fun reload() { Translations.load(); models = Translations.models() }
    LaunchedEffect(Unit) { reload() }
    ModalBottomSheet(
        onDismissRequest = { Nav.translationModels = false },
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = c.surface,
    ) {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).navigationBarsPadding().padding(bottom = 16.dp)) {
            DotMatrixText("LANGUES", c.text, dot = 3.dp, modifier = Modifier.padding(horizontal = 20.dp))
            Text(
                "Téléchargées automatiquement à la première traduction. Touchez une langue pour la supprimer ou la télécharger.",
                color = c.textDim, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp),
            )
            val list = models
            when {
                Translations.supported == false -> Text("Traduction indisponible sur ce téléphone.", color = c.danger, modifier = Modifier.padding(20.dp))
                list == null -> DotProgress(0.5f, Modifier.padding(20.dp), dotSize = 5.dp)
                else -> {
                    val used = list.filter { it.downloaded }.sumOf { it.size }
                    if (used > 0) Text(
                        "Place utilisée : ${formatBytes(used)}", color = c.text, style = MaterialTheme.typography.bodyMedium,
                        modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp),
                    )
                    list.forEach { m ->
                        Row(
                            Modifier.fillMaxWidth().clickable(enabled = busy == null) {
                                busy = m.code
                                scope.launch {
                                    val ok = Translations.manage(m.code, download = !m.downloaded)
                                    app.prompts.toast(
                                        if (!ok) "Action impossible" else if (m.downloaded) "${m.name} supprimé" else "${m.name} téléchargé"
                                    )
                                    reload(); busy = null
                                }
                            }.padding(horizontal = 20.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(Modifier.weight(1f)) {
                                Text(m.name, color = c.text, style = MaterialTheme.typography.bodyLarge)
                                Text(
                                    (if (m.downloaded) "Sur le téléphone" else "Non téléchargée") + if (m.size > 0) " · " + formatBytes(m.size) else "",
                                    color = if (m.downloaded) c.accent else c.textDim, style = MaterialTheme.typography.bodySmall,
                                )
                            }
                            if (busy == m.code) DotProgress(0.5f, Modifier.width(60.dp), dotSize = 4.dp)
                            else Icon(if (m.downloaded) NbIcons.Trash else NbIcons.Download, null, tint = c.textDim, modifier = Modifier.size(20.dp))
                        }
                    }
                    if (used > 0) Row(Modifier.padding(20.dp)) {
                        OutlinePill("Tout supprimer") {
                            scope.launch { Translations.manage(null, download = false); reload(); app.prompts.toast("Langues supprimées") }
                        }
                    }
                }
            }
        }
    }
}

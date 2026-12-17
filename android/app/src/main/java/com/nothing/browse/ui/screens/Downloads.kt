package com.nothing.browse.ui.screens

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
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
import androidx.compose.foundation.rememberScrollState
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
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.nothing.browse.app
import com.nothing.browse.data.DefaultQuality
import com.nothing.browse.download.Analysis
import com.nothing.browse.download.DownloadJob
import com.nothing.browse.download.JobStatus
import com.nothing.browse.download.QualityOption
import com.nothing.browse.download.SourceState
import com.nothing.browse.download.SourceStatus
import com.nothing.browse.download.SubTrack
import com.nothing.browse.download.formatBytes
import com.nothing.browse.download.formatDuration
import com.nothing.browse.ui.Nav
import com.nothing.browse.ui.Screen
import com.nothing.browse.ui.components.DotMatrixText
import com.nothing.browse.ui.components.DotProgress
import com.nothing.browse.ui.components.EmptyState
import com.nothing.browse.ui.components.NbIconButton
import com.nothing.browse.ui.components.NbIcons
import com.nothing.browse.ui.components.ScreenHeader
import com.nothing.browse.ui.theme.Nb
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import java.net.HttpURLConnection
import java.net.URL

// ---------------------------------------------------------------- Fenêtre « Télécharger la vidéo »

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DownloadSheet(a: Analysis) {
    val c = Nb.c
    ModalBottomSheet(
        onDismissRequest = { Nav.closeDownload() },
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = c.surface,
    ) {
        Column(
            Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).navigationBarsPadding()
                .padding(start = 20.dp, end = 20.dp, bottom = 20.dp),
        ) {
            DotMatrixText("TELECHARGER", c.text, dot = 3.dp)
            Spacer(Modifier.height(6.dp))
            Text(
                a.pageTitle.ifBlank { a.pageUrl }, color = c.textDim, style = MaterialTheme.typography.bodySmall,
                maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.height(16.dp))

            val ok = a.sources.filter { it.status == SourceStatus.OK }
            val loading = a.sources.filter { it.status == SourceStatus.LOADING }
            val failed = a.sources.filter { it.status == SourceStatus.ERROR }

            if (loading.isNotEmpty()) AnalyzingRow(loading.size)

            ok.forEach { s -> SourceCard(a, s); Spacer(Modifier.height(14.dp)) }

            if (a.finished && ok.isEmpty()) {
                EmptyState("AUCUNE VIDEO", "")
                Text(
                    "Lancez la lecture de la vidéo sur la page, puis rouvrez cette fenêtre : les lecteurs ne chargent " +
                        "souvent la vidéo qu'au moment de la lecture.\n\nLes vidéos protégées par DRM (Netflix, Disney+, " +
                        "Prime Video, Canal+…) ne sont pas téléchargeables.",
                    color = c.textDim, style = MaterialTheme.typography.bodyMedium,
                )
            }
            if (failed.isNotEmpty() && (a.finished || ok.isNotEmpty())) {
                Spacer(Modifier.height(10.dp))
                failed.forEach { s ->
                    Text(
                        "${s.label} — ${s.error}", color = c.textFaint, style = MaterialTheme.typography.bodySmall,
                        maxLines = 3, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(vertical = 3.dp),
                    )
                }
            }
            if (ok.isNotEmpty()) {
                Spacer(Modifier.height(12.dp))
                Text(
                    "Les vidéos et sons arrivent dans la galerie de l'appli (menu ⋮ → Galerie).",
                    color = c.textFaint, style = MaterialTheme.typography.bodySmall,
                )
            }
        }
    }
}

@Composable
private fun AnalyzingRow(n: Int) {
    val c = Nb.c
    val dots by produceState(0) { while (true) { delay(350); value = (value + 1) % 4 } }
    Row(Modifier.fillMaxWidth().padding(vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
        DotProgress(((dots + 1) / 4f), Modifier.width(120.dp), dotSize = 6.dp)
        Spacer(Modifier.width(12.dp))
        Text(
            if (n > 1) "Analyse de $n sources…" else "Analyse de la page…",
            color = c.textDim, style = MaterialTheme.typography.bodyMedium,
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SourceCard(a: Analysis, s: SourceState) {
    val c = Nb.c
    val info = s.info ?: return
    val settings by app.prefs.settings.collectAsState()
    val preferred = preferredKey(settings.defaultQuality, info.options)
    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(c.bg)
            .border(1.dp, c.line, RoundedCornerShape(20.dp)).padding(14.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Thumbnail(info.thumbnail)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(info.title, color = c.text, style = MaterialTheme.typography.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Text(
                    listOf(info.extractor, formatDuration(info.duration), s.label.takeIf { !s.isPage })
                        .filter { !it.isNullOrBlank() }.joinToString(" · "),
                    color = c.textDim, style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
            }
        }
        if (info.isLive) {
            Spacer(Modifier.height(8.dp))
            Text("Direct en cours : l'enregistrement s'arrête quand vous annulez.", color = c.accent, style = MaterialTheme.typography.bodySmall)
        }
        var sub by remember(s) { mutableStateOf(defaultSub(info.subtitles)) }
        if (info.subtitles.isNotEmpty()) {
            Spacer(Modifier.height(12.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(NbIcons.Subtitles, null, tint = c.textDim, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(6.dp))
                Text("Sous-titres (intégrés à la vidéo)", color = c.textDim, style = MaterialTheme.typography.labelMedium)
            }
            Spacer(Modifier.height(6.dp))
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                SubChip("Aucun", sub == null) { sub = null }
                info.subtitles.forEach { t -> SubChip(t.label, sub == t) { sub = t } }
            }
        }
        Spacer(Modifier.height(12.dp))
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            info.options.forEach { o -> QualityChip(o, o.key == preferred) { pick(a, s, o, sub, info.subtitles.isNotEmpty()) } }
        }
    }
}

private fun subBase(lang: String) = lang.removeSuffix("-orig").substringBefore('-').lowercase()

/** Sous-titres choisis la dernière fois (même langue), s'ils existent pour cette vidéo. */
private fun defaultSub(list: List<SubTrack>): SubTrack? {
    val pref = app.prefs.subtitleLang.ifBlank { return null }
    return list.firstOrNull { !it.auto && subBase(it.lang) == pref } ?: list.firstOrNull { subBase(it.lang) == pref }
}

@Composable
private fun SubChip(label: String, on: Boolean, onClick: () -> Unit) {
    val c = Nb.c
    Box(
        Modifier.clip(RoundedCornerShape(50)).background(if (on) c.text else Color.Transparent)
            .border(1.dp, if (on) c.text else c.line, RoundedCornerShape(50))
            .clickable(onClick = onClick).padding(horizontal = 12.dp, vertical = 6.dp),
    ) { Text(label, color = if (on) c.bg else c.text, style = MaterialTheme.typography.labelMedium) }
}

private fun pick(a: Analysis, s: SourceState, o: QualityOption, sub: SubTrack?, hasSubs: Boolean) {
    if (hasSubs && !o.audioOnly) app.prefs.subtitleLang = sub?.let { subBase(it.lang) } ?: ""
    a.choose(s, o, sub)
    Nav.closeDownload()
}

private fun preferredKey(q: DefaultQuality, options: List<QualityOption>): String? = when (q) {
    DefaultQuality.ASK -> null
    DefaultQuality.BEST -> options.firstOrNull()?.key
    DefaultQuality.AUDIO -> "mp3"
    else -> options.filter { it.height != null && it.key != "best" && it.height <= q.height!! }.maxByOrNull { it.height!! }?.key
}

@Composable
private fun QualityChip(o: QualityOption, preferred: Boolean, onClick: () -> Unit) {
    val c = Nb.c
    Column(
        Modifier.clip(RoundedCornerShape(14.dp))
            .background(if (preferred) c.accent else c.surfaceHigh)
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 9.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(
                if (o.audioOnly) NbIcons.Music else NbIcons.Download, null,
                tint = if (preferred) Color.White else c.text, modifier = Modifier.size(15.dp),
            )
            Spacer(Modifier.width(6.dp))
            Text(o.label, color = if (preferred) Color.White else c.text, style = MaterialTheme.typography.labelLarge)
        }
        if (o.detail.isNotBlank()) Text(
            o.detail, color = if (preferred) Color.White.copy(alpha = 0.85f) else c.textDim,
            style = MaterialTheme.typography.bodySmall,
        )
    }
}

@Composable
private fun Thumbnail(url: String?) {
    val c = Nb.c
    val img by produceState<ImageBitmap?>(null, url) {
        value = if (url == null) null else withContext(Dispatchers.IO) {
            runCatching {
                val conn = URL(url).openConnection() as HttpURLConnection
                conn.connectTimeout = 8000; conn.readTimeout = 8000
                conn.inputStream.use { android.graphics.BitmapFactory.decodeStream(it) }?.asImageBitmap()
            }.getOrNull()
        }
    }
    Box(Modifier.size(width = 84.dp, height = 52.dp).clip(RoundedCornerShape(10.dp)).background(c.surfaceHigh), contentAlignment = Alignment.Center) {
        val b = img
        if (b != null) androidx.compose.foundation.Image(b, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
        else Icon(NbIcons.Video, null, tint = c.textFaint, modifier = Modifier.size(22.dp))
    }
}

// ---------------------------------------------------------------- Écran « Téléchargements »

@Composable
fun DownloadsScreen() {
    val c = Nb.c
    val dm = app.downloads
    var menuFor by remember { mutableStateOf<DownloadJob?>(null) }
    Column(Modifier.fillMaxSize()) {
        ScreenHeader("Telechargements", onBack = { Nav.screen = Screen.BROWSER }) {
            NbIconButton(NbIcons.Gallery, "Galerie", tint = c.textDim) { Nav.screen = Screen.GALLERY }
            if (dm.jobs.any { !it.active && it.secret == app.tabs.secretMode }) NbIconButton(NbIcons.Trash, "Effacer la liste", tint = c.textDim) {
                dm.clearFinished(app.tabs.secretMode)
            }
        }
        val secret = app.tabs.secretMode
        val list = dm.jobs.filter { it.secret == secret }
        if (list.isEmpty()) {
            EmptyState("RIEN ICI", if (secret) "Les vidéos de l'espace secret restent ici, hors de la galerie." else "Les vidéos et fichiers téléchargés apparaîtront ici.")
        } else LazyColumn(Modifier.fillMaxSize().navigationBarsPadding()) {
            items(list, key = { it.id }) { j -> JobRow(j, onLong = { menuFor = j }) }
        }
    }
    menuFor?.let { j -> JobMenu(j) { menuFor = null } }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun JobRow(j: DownloadJob, onLong: () -> Unit) {
    val c = Nb.c
    val ctx = LocalContext.current
    val dm = app.downloads
    Column(
        Modifier.fillMaxWidth().combinedClickable(
            onClick = {
                if (j.status == JobStatus.DONE) {
                    val item = app.library.byId(j.libraryId)
                    if (item != null) Nav.openViewer(item, listOf(item)) else openJob(ctx, j)
                }
            },
            onLongClick = onLong,
        ).padding(horizontal = 20.dp, vertical = 12.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier.size(42.dp).clip(RoundedCornerShape(12.dp)).background(c.surfaceHigh),
                contentAlignment = Alignment.Center,
            ) {
                val icon = when {
                    j.audioFormat != null || j.mime?.startsWith("audio") == true -> NbIcons.Music
                    j.kind == com.nothing.browse.download.JobKind.MEDIA || j.mime?.startsWith("video") == true -> NbIcons.Video
                    else -> NbIcons.File
                }
                Icon(icon, null, tint = if (j.status == JobStatus.FAILED) c.accent else c.text, modifier = Modifier.size(20.dp))
            }
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    if (j.private) "🔒 " + j.title else j.title, color = c.text, style = MaterialTheme.typography.bodyLarge,
                    maxLines = 2, overflow = TextOverflow.Ellipsis,
                )
                Text(statusLine(j), color = if (j.status == JobStatus.FAILED) c.accent else c.textDim,
                    style = MaterialTheme.typography.bodySmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
            when {
                j.active -> NbIconButton(NbIcons.Close, "Annuler", tint = c.textDim) { dm.cancel(j) }
                j.status == JobStatus.DONE -> NbIconButton(NbIcons.Share, "Partager", tint = c.textDim) { shareJob(ctx, j) }
                else -> NbIconButton(NbIcons.Reload, "Réessayer", tint = c.textDim) { dm.retry(j) }
            }
        }
        if (j.active) {
            Spacer(Modifier.height(8.dp))
            DotProgress(j.progress / 100f, Modifier.padding(start = 56.dp), dotSize = 5.dp)
        }
    }
}

private fun statusLine(j: DownloadJob): String {
    val parts = ArrayList<String>()
    if (j.quality.isNotBlank()) parts += j.quality
    when (j.status) {
        JobStatus.QUEUED -> parts += "En attente"
        JobStatus.RUNNING, JobStatus.SAVING -> {
            parts += j.phase
            if (j.progress > 0) parts += "%.0f %%".format(j.progress)
            if (j.speed.isNotBlank()) parts += j.speed
            if (j.eta > 0) parts += formatDuration(j.eta.toDouble())
        }
        JobStatus.DONE -> { if (j.size > 0) parts += formatBytes(j.size); parts += "Terminé" }
        JobStatus.FAILED -> parts += "Échec : " + (j.error ?: "erreur inconnue")
        JobStatus.CANCELLED -> parts += "Annulé"
    }
    return parts.joinToString(" · ")
}

private fun openJob(ctx: android.content.Context, j: DownloadJob) {
    val uri = j.uri ?: return
    val i = Intent(Intent.ACTION_VIEW).setDataAndType(Uri.parse(uri), j.mime ?: "*/*")
        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    try { ctx.startActivity(Intent.createChooser(i, "Ouvrir avec")) } catch (e: Exception) { app.prompts.toast("Aucune application pour ouvrir ce fichier") }
}

private fun shareJob(ctx: android.content.Context, j: DownloadJob) {
    val uri = j.uri ?: return
    val i = Intent(Intent.ACTION_SEND).setType(j.mime ?: "*/*").putExtra(Intent.EXTRA_STREAM, Uri.parse(uri))
        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    ctx.startActivity(Intent.createChooser(i, "Partager"))
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun JobMenu(j: DownloadJob, onClose: () -> Unit) {
    val c = Nb.c
    val ctx = LocalContext.current
    val dm = app.downloads
    ModalBottomSheet(onDismissRequest = onClose, containerColor = c.surface,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(Modifier.fillMaxWidth().navigationBarsPadding().padding(bottom = 10.dp)) {
            Text(j.title, color = c.text, style = MaterialTheme.typography.titleMedium, maxLines = 2,
                overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(horizontal = 20.dp))
            Text(j.fileName ?: j.sourceUrl, color = c.textDim, style = MaterialTheme.typography.bodySmall, maxLines = 1,
                overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp))
            HorizontalDivider(color = c.line, modifier = Modifier.padding(vertical = 8.dp))
            if (j.status == JobStatus.DONE) {
                SheetRow(NbIcons.OpenNew, "Ouvrir") { onClose(); openJob(ctx, j) }
                SheetRow(NbIcons.Share, "Partager") { onClose(); shareJob(ctx, j) }
                val item = app.library.byId(j.libraryId)
                if (item != null) SheetRow(NbIcons.Gallery, "Voir dans la galerie") { onClose(); Nav.openViewer(item, listOf(item)) }
                if ((item != null && !item.inPhoneGallery) || (item == null && j.secret)) {
                    SheetRow(NbIcons.Phone, "Mettre dans la galerie du téléphone") { onClose(); dm.toPhoneGallery(j) }
                }
            }
            if (!j.active && j.status != JobStatus.DONE) SheetRow(NbIcons.Reload, "Réessayer") { onClose(); dm.retry(j) }
            j.pageUrl?.let { page -> SheetRow(NbIcons.Globe, "Ouvrir la page d'origine") { onClose(); app.tabs.newTab(page, private = j.private, secret = j.secret && app.tabs.secretMode); Nav.screen = Screen.BROWSER } }
            SheetRow(NbIcons.Copy, "Copier le lien source") {
                onClose()
                ctx.getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("URL", j.pageUrl ?: j.sourceUrl))
                app.prompts.toast("Lien copié")
            }
            SheetRow(NbIcons.Close, "Retirer de la liste") { onClose(); dm.remove(j, deleteFile = false) }
            if (j.status == JobStatus.DONE) SheetRow(NbIcons.Trash, "Supprimer le fichier", danger = true) { onClose(); dm.remove(j, deleteFile = true) }
        }
    }
}

@Composable
fun SheetRow(icon: androidx.compose.ui.graphics.vector.ImageVector, text: String, danger: Boolean = false, onClick: () -> Unit) {
    val c = Nb.c
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 20.dp, vertical = 13.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, null, tint = if (danger) c.danger else c.textDim, modifier = Modifier.size(22.dp))
        Spacer(Modifier.width(18.dp))
        Text(text, color = if (danger) c.danger else c.text, style = MaterialTheme.typography.bodyLarge)
    }
}

package com.nothing.browse.ui.screens

import android.content.Intent
import android.net.Uri
import android.widget.VideoView
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentSize
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import com.nothing.browse.app
import com.nothing.browse.download.MediaItem
import com.nothing.browse.download.MediaKind
import com.nothing.browse.download.formatBytes
import com.nothing.browse.download.formatDuration
import com.nothing.browse.ui.Nav
import com.nothing.browse.ui.Screen
import com.nothing.browse.ui.ViewerState
import com.nothing.browse.ui.components.ChipRow
import com.nothing.browse.ui.components.EmptyState
import com.nothing.browse.ui.components.NbIconButton
import com.nothing.browse.ui.components.NbIcons
import com.nothing.browse.ui.components.ScreenHeader
import com.nothing.browse.ui.theme.Nb
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private fun shareItems(ctx: android.content.Context, items: List<MediaItem>) {
    val uris = ArrayList(items.mapNotNull { app.library.uriOf(it) })
    if (uris.isEmpty()) return
    val i = if (uris.size == 1) Intent(Intent.ACTION_SEND).putExtra(Intent.EXTRA_STREAM, uris[0])
    else Intent(Intent.ACTION_SEND_MULTIPLE).putParcelableArrayListExtra(Intent.EXTRA_STREAM, uris)
    val type = items.map { it.mime.substringBefore('/') }.distinct().singleOrNull()?.let { "$it/*" } ?: "*/*"
    i.setType(type).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    runCatching { ctx.startActivity(Intent.createChooser(i, "Partager")) }
}

private suspend fun toPhone(items: List<MediaItem>) {
    val todo = items.filter { !it.inPhoneGallery }
    if (todo.isEmpty()) { app.prompts.toast("Déjà dans la galerie du téléphone"); return }
    if (todo.size == 1) { app.prompts.toast(app.library.toPhoneGallery(todo[0])); return }
    var ok = 0
    todo.forEach { if (app.library.toPhoneGallery(it).startsWith("Ajouté")) ok++ }
    app.prompts.toast("$ok / ${todo.size} ajoutés à la galerie du téléphone")
}

// ---------------------------------------------------------------- Grille

@Composable
fun GalleryScreen() {
    val c = Nb.c
    val ctx = LocalContext.current
    val lib = app.library
    val secret = app.tabs.secretMode
    val scope = rememberCoroutineScope()
    var filter by remember { mutableStateOf<MediaKind?>(null) }
    var askDelete by remember { mutableStateOf(false) }
    val all = lib.visible(secret, null)
    val list = if (filter == null) all else all.filter { it.kind == filter }
    val sel = Nav.gallerySelection
    val selected = list.filter { it.id in sel }

    Column(Modifier.fillMaxSize()) {
        ScreenHeader(if (sel.isEmpty()) "Galerie" else "${sel.size} choisi" + if (sel.size > 1) "s" else "", onBack = {
            if (sel.isNotEmpty()) sel.clear() else Nav.screen = Screen.BROWSER
        }) {
            if (sel.isNotEmpty()) NbIconButton(NbIcons.Check, "Tout sélectionner", tint = c.textDim) {
                sel.clear(); sel.addAll(list.map { it.id })
            } else NbIconButton(NbIcons.Download, "Téléchargements", tint = c.textDim) { Nav.screen = Screen.DOWNLOADS }
        }
        fun count(k: MediaKind) = all.count { it.kind == k }
        ChipRow(
            listOf<Pair<MediaKind?, String>>(
                null to "Tout ${all.size}",
                MediaKind.PHOTO to "Photos ${count(MediaKind.PHOTO)}",
                MediaKind.VIDEO to "Vidéos ${count(MediaKind.VIDEO)}",
                MediaKind.AUDIO to "Audio ${count(MediaKind.AUDIO)}",
            ),
            filter,
        ) { filter = it }

        if (list.isEmpty()) {
            Box(Modifier.weight(1f)) {
                EmptyState(
                    "VIDE",
                    if (secret) "Les photos et vidéos téléchargées dans l'espace secret arrivent ici, hors de la galerie du téléphone."
                    else "Les photos, vidéos et sons téléchargés arrivent ici. Appui long pour en choisir plusieurs.",
                )
            }
        } else LazyVerticalGrid(
            columns = GridCells.Fixed(3),
            contentPadding = PaddingValues(start = 4.dp, end = 4.dp, bottom = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
            modifier = Modifier.weight(1f).fillMaxWidth(),
        ) {
            items(list, key = { it.id }) { item ->
                GalleryTile(item, item.id in sel, selecting = sel.isNotEmpty(), onClick = {
                    if (sel.isNotEmpty()) { if (item.id in sel) sel.remove(item.id) else sel.add(item.id) }
                    else Nav.openViewer(item, list)
                }, onLong = { if (item.id in sel) sel.remove(item.id) else sel.add(item.id) })
            }
        }

        if (selected.isNotEmpty()) {
            Row(
                Modifier.fillMaxWidth().background(c.surface).navigationBarsPadding().padding(vertical = 6.dp),
                horizontalArrangement = Arrangement.SpaceEvenly,
            ) {
                BarAction(NbIcons.Phone, "Galerie du tél") { scope.launch { toPhone(selected); sel.clear() } }
                BarAction(NbIcons.Share, "Partager") { shareItems(ctx, selected) }
                BarAction(NbIcons.Trash, "Supprimer", danger = true) { askDelete = true }
            }
        } else Spacer(Modifier.navigationBarsPadding())
    }

    if (askDelete) NbDialog(
        if (selected.size > 1) "Supprimer ${selected.size} éléments ?" else "Supprimer cet élément ?",
        "Ils seront supprimés de la galerie de l'appli. Les copies déjà mises dans la galerie du téléphone sont conservées.",
        confirm = "Supprimer" to {
            selected.forEach { lib.delete(it, everywhere = false) }
            sel.clear(); askDelete = false
        },
        dismiss = "Annuler" to { askDelete = false },
        destructive = true,
        onDismiss = { askDelete = false },
    )
}

@Composable
private fun BarAction(icon: ImageVector, label: String, danger: Boolean = false, onClick: () -> Unit) {
    val c = Nb.c
    Column(
        Modifier.clip(RoundedCornerShape(14.dp)).clickable(onClick = onClick).padding(horizontal = 14.dp, vertical = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Icon(icon, label, tint = if (danger) c.danger else c.text, modifier = Modifier.size(22.dp))
        Spacer(Modifier.height(4.dp))
        Text(label, color = if (danger) c.danger else c.textDim, style = MaterialTheme.typography.labelMedium)
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun GalleryTile(item: MediaItem, selected: Boolean, selecting: Boolean, onClick: () -> Unit, onLong: () -> Unit) {
    val c = Nb.c
    val lib = app.library
    val thumb by produceState(lib.cachedThumb(item), item.id) { if (value == null) value = lib.thumbnail(item) }
    Box(
        Modifier.aspectRatio(1f).clip(RoundedCornerShape(10.dp)).background(c.surfaceHigh)
            .then(if (selected) Modifier.border(2.dp, c.accent, RoundedCornerShape(10.dp)) else Modifier)
            .combinedClickable(onClick = onClick, onLongClick = onLong),
    ) {
        val t = thumb
        if (t != null) Image(t, item.title, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
        else Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Icon(
                when (item.kind) { MediaKind.AUDIO -> NbIcons.Music; MediaKind.VIDEO -> NbIcons.Video; MediaKind.PHOTO -> NbIcons.Gallery },
                null, tint = c.textFaint, modifier = Modifier.size(26.dp),
            )
        }
        if (item.kind == MediaKind.AUDIO) {
            Text(
                item.title, color = c.text, style = MaterialTheme.typography.labelMedium, maxLines = 2,
                overflow = TextOverflow.Ellipsis, modifier = Modifier.align(Alignment.BottomStart).padding(6.dp),
            )
        }
        if (item.kind == MediaKind.VIDEO) {
            Row(
                Modifier.align(Alignment.BottomStart).padding(5.dp).clip(RoundedCornerShape(50))
                    .background(Color.Black.copy(alpha = 0.55f)).padding(horizontal = 6.dp, vertical = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(NbIcons.Play, null, tint = Color.White, modifier = Modifier.size(10.dp))
                if (item.durationMs > 0) {
                    Spacer(Modifier.width(3.dp))
                    Text(formatDuration(item.durationMs / 1000.0), color = Color.White, fontFamily = FontFamily.Monospace, fontSize = 10.sp)
                }
            }
        }
        if (item.inPhoneGallery) {
            Box(
                Modifier.align(Alignment.TopEnd).padding(5.dp).size(18.dp).clip(CircleShape).background(Color.Black.copy(alpha = 0.55f)),
                contentAlignment = Alignment.Center,
            ) { Icon(NbIcons.Phone, "Dans la galerie du téléphone", tint = Color.White, modifier = Modifier.size(12.dp)) }
        }
        if (selecting) {
            Box(
                Modifier.align(Alignment.TopStart).padding(6.dp).size(20.dp).clip(CircleShape)
                    .background(if (selected) c.accent else Color.Black.copy(alpha = 0.35f))
                    .border(1.5.dp, Color.White, CircleShape),
                contentAlignment = Alignment.Center,
            ) { if (selected) Icon(NbIcons.Check, null, tint = Color.White, modifier = Modifier.size(13.dp)) }
        }
    }
}

// ---------------------------------------------------------------- Visionneuse

@Composable
fun GalleryViewer(state: ViewerState) {
    val ctx = LocalContext.current
    val lib = app.library
    val scope = rememberCoroutineScope()
    val items = state.ids.mapNotNull { lib.byId(it) }
    if (items.isEmpty()) { LaunchedEffect(Unit) { Nav.viewer = null }; return }
    val pager = rememberPagerState(initialPage = state.start.coerceIn(0, items.lastIndex)) { items.size }
    var chrome by remember { mutableStateOf(true) }
    var zoomed by remember { mutableStateOf(false) }
    var askDelete by remember { mutableStateOf(false) }
    val current = items.getOrNull(pager.currentPage.coerceIn(0, items.lastIndex)) ?: items[0]

    Box(Modifier.fillMaxSize().background(Color.Black).clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) {}) {
        HorizontalPager(
            state = pager,
            userScrollEnabled = !zoomed,
            key = { items.getOrNull(it)?.id ?: it },
            modifier = Modifier.fillMaxSize(),
        ) { page ->
            val item = items.getOrNull(page) ?: return@HorizontalPager
            if (item.kind == MediaKind.PHOTO) ZoomImage(item, onTap = { chrome = !chrome }, onZoom = { zoomed = it })
            else PlayerPage(item, active = pager.currentPage == page, chrome = chrome, onTap = { chrome = !chrome })
        }

        if (chrome) {
            Row(
                Modifier.fillMaxWidth().background(Color.Black.copy(alpha = 0.5f)).statusBarsPadding().padding(4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                NbIconButton(NbIcons.Back, "Fermer", tint = Color.White) { Nav.viewer = null }
                Column(Modifier.weight(1f)) {
                    Text(current.title, color = Color.White, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(
                        listOfNotNull(
                            "${pager.currentPage + 1}/${items.size}",
                            current.quality.takeIf { it.isNotBlank() && it != "Fichier" },
                            current.size.takeIf { it > 0 }?.let { formatBytes(it) },
                            SimpleDateFormat("d MMM yyyy", Locale.FRANCE).format(Date(current.created)),
                        ).joinToString(" · "),
                        color = Color(0xFF9A9A98), style = MaterialTheme.typography.bodySmall, maxLines = 1,
                    )
                }
            }
            Column(Modifier.align(Alignment.BottomCenter).fillMaxWidth().background(Color.Black.copy(alpha = 0.5f)).navigationBarsPadding()) {
                if (current.inPhoneGallery) Text(
                    "● Aussi dans la galerie du téléphone", color = Color(0xFF9A9A98), style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.padding(start = 16.dp, top = 8.dp),
                )
                Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), horizontalArrangement = Arrangement.SpaceEvenly) {
                    if (!current.inPhoneGallery) ViewerAction(NbIcons.Phone, "Galerie du tél") { scope.launch { toPhone(listOf(current)) } }
                    else if (current.inApp) ViewerAction(NbIcons.Close, "Retirer du tél") {
                        app.prompts.toast(if (lib.removeFromPhoneGallery(current)) "Retiré de la galerie du téléphone" else "Impossible de le retirer")
                    }
                    ViewerAction(NbIcons.Share, "Partager") { shareItems(ctx, listOf(current)) }
                    current.sourceUrl?.takeIf { it.startsWith("http") }?.let { src ->
                        ViewerAction(NbIcons.Globe, "Source") {
                            Nav.viewer = null
                            app.tabs.newTab(src, secret = app.tabs.secretMode)
                            Nav.screen = Screen.BROWSER
                        }
                    }
                    ViewerAction(NbIcons.Trash, "Supprimer", danger = true) { askDelete = true }
                }
            }
        }
    }

    if (askDelete) NbDialog(
        "Supprimer « ${current.title.take(40)} » ?",
        if (current.inPhoneGallery) "Supprimé de la galerie de l'appli. La copie dans la galerie du téléphone est conservée."
        else "Le fichier sera supprimé définitivement.",
        confirm = "Supprimer" to {
            askDelete = false
            lib.delete(current, everywhere = false)
            if (items.size <= 1) Nav.viewer = null
        },
        dismiss = "Annuler" to { askDelete = false },
        destructive = true,
        onDismiss = { askDelete = false },
    )
}

@Composable
private fun ViewerAction(icon: ImageVector, label: String, danger: Boolean = false, onClick: () -> Unit) {
    Column(
        Modifier.clip(RoundedCornerShape(14.dp)).clickable(onClick = onClick).padding(horizontal = 10.dp, vertical = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Icon(icon, label, tint = if (danger) Color(0xFFD71921) else Color.White, modifier = Modifier.size(22.dp))
        Spacer(Modifier.height(4.dp))
        Text(label, color = Color(0xFFCFCFCD), style = MaterialTheme.typography.labelMedium)
    }
}

@Composable
private fun ZoomImage(item: MediaItem, onTap: () -> Unit, onZoom: (Boolean) -> Unit) {
    val lib = app.library
    val img by produceState<ImageBitmap?>(lib.cachedThumb(item), item.id) { lib.fullImage(item, 2048)?.let { value = it } }
    var scale by remember { mutableFloatStateOf(1f) }
    var offset by remember { mutableStateOf(Offset.Zero) }
    Box(
        Modifier.fillMaxSize()
            .pointerInput(item.id) {
                detectTapGestures(
                    onTap = { onTap() },
                    onDoubleTap = {
                        if (scale > 1f) { scale = 1f; offset = Offset.Zero } else scale = 2.5f
                        onZoom(scale > 1f)
                    },
                )
            }
            .pointerInput(item.id) {
                // Pincer pour zoomer ; glisser ne déplace l'image qu'une fois zoomée (sinon : photo suivante).
                awaitEachGesture {
                    awaitFirstDown(requireUnconsumed = false)
                    do {
                        val event = awaitPointerEvent()
                        val fingers = event.changes.count { it.pressed }
                        if (fingers > 1 || scale > 1f) {
                            scale = (scale * event.calculateZoom()).coerceIn(1f, 6f)
                            offset = if (scale <= 1.01f) Offset.Zero else offset + event.calculatePan()
                            event.changes.forEach { if (it.positionChanged()) it.consume() }
                            onZoom(scale > 1.01f)
                        }
                    } while (event.changes.any { it.pressed })
                }
            },
        contentAlignment = Alignment.Center,
    ) {
        val b = img
        if (b != null) Image(
            b, item.title,
            Modifier.fillMaxSize().graphicsLayer(scaleX = scale, scaleY = scale, translationX = offset.x, translationY = offset.y),
            contentScale = ContentScale.Fit,
        )
    }
}

@Composable
private fun PlayerPage(item: MediaItem, active: Boolean, chrome: Boolean, onTap: () -> Unit) {
    val c = Nb.c
    val uri: Uri? = remember(item.id) { app.library.uriOf(item) }
    val isActive by rememberUpdatedState(active)
    var view by remember { mutableStateOf<VideoView?>(null) }
    var playing by remember { mutableStateOf(false) }
    var position by remember { mutableLongStateOf(0L) }
    var duration by remember { mutableLongStateOf(item.durationMs) }
    var dragging by remember { mutableStateOf<Float?>(null) }

    LaunchedEffect(active) {
        val v = view ?: return@LaunchedEffect
        if (!active) { v.pause(); playing = false }
    }
    LaunchedEffect(playing) {
        while (playing) { view?.let { position = it.currentPosition.toLong() }; delay(250) }
    }
    DisposableEffect(item.id) { onDispose { view?.stopPlayback() } }

    Box(
        Modifier.fillMaxSize().clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) { onTap() },
        contentAlignment = Alignment.Center,
    ) {
        if (uri != null) AndroidView(
            factory = { ctx ->
                VideoView(ctx).apply {
                    setOnPreparedListener { mp ->
                        duration = mp.duration.toLong()
                        if (isActive) { start(); playing = true } else seekTo(1)
                    }
                    setOnCompletionListener { playing = false; position = duration }
                    setOnErrorListener { _, _, _ -> playing = false; app.prompts.toast("Lecture impossible"); true }
                    setVideoURI(uri)
                    view = this
                }
            },
            modifier = Modifier.wrapContentSize(),
        )
        if (item.kind == MediaKind.AUDIO) Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Icon(NbIcons.Music, null, tint = c.accent, modifier = Modifier.size(64.dp))
            Spacer(Modifier.height(14.dp))
            Text(item.title, color = Color.White, style = MaterialTheme.typography.titleMedium, maxLines = 2,
                overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(horizontal = 32.dp))
        }
        if (chrome || !playing) {
            Box(
                Modifier.size(72.dp).clip(CircleShape).background(Color.Black.copy(alpha = 0.5f))
                    .border(1.dp, Color.White.copy(alpha = 0.6f), CircleShape)
                    .clickable {
                        val v = view ?: return@clickable
                        if (v.isPlaying) { v.pause(); playing = false } else { v.start(); playing = true }
                    },
                contentAlignment = Alignment.Center,
            ) { Icon(if (playing) NbIcons.Pause else NbIcons.Play, if (playing) "Pause" else "Lecture", tint = Color.White, modifier = Modifier.size(30.dp)) }
        }
        if (chrome && duration > 0) {
            Column(Modifier.align(Alignment.BottomCenter).fillMaxWidth().navigationBarsPadding().padding(start = 18.dp, end = 18.dp, bottom = 96.dp)) {
                Slider(
                    value = dragging ?: (position.toFloat() / duration).coerceIn(0f, 1f),
                    onValueChange = { dragging = it },
                    onValueChangeFinished = {
                        dragging?.let { f -> val to = (f * duration).toLong(); view?.seekTo(to.toInt()); position = to }
                        dragging = null
                    },
                    colors = SliderDefaults.colors(thumbColor = Color.White, activeTrackColor = c.accent, inactiveTrackColor = Color(0xFF3A3A3A)),
                )
                Row(Modifier.fillMaxWidth()) {
                    Text(formatDuration(position / 1000.0), color = Color.White, fontFamily = FontFamily.Monospace, fontSize = 12.sp)
                    Spacer(Modifier.weight(1f))
                    Text(formatDuration(duration / 1000.0), color = Color(0xFF9A9A98), fontFamily = FontFamily.Monospace, fontSize = 12.sp)
                }
            }
        }
    }
}

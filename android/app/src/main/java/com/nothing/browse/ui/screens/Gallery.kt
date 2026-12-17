package com.nothing.browse.ui.screens

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.RangeSlider
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.ui.graphics.asImageBitmap
import androidx.media3.common.C
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.Tracks
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.PlayerView
import com.nothing.browse.download.MediaProbe
import com.nothing.browse.download.ToolJob
import com.nothing.browse.download.ToolStatus
import com.nothing.browse.ui.components.DotMatrixText
import com.nothing.browse.ui.components.DotProgress
import com.nothing.browse.ui.components.OutlinePill
import com.nothing.browse.ui.components.SectionLabel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import androidx.media3.common.MediaItem as ExoItem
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
                    if (current.kind != MediaKind.PHOTO) ViewerAction(NbIcons.Scissors, "Outils") { Nav.toolsFor = current.id }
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
        Modifier.clip(RoundedCornerShape(14.dp)).clickable(onClick = onClick).padding(horizontal = 6.dp, vertical = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Icon(icon, label, tint = if (danger) Color(0xFFD71921) else Color.White, modifier = Modifier.size(22.dp))
        Spacer(Modifier.height(4.dp))
        Text(label, color = Color(0xFFCFCFCD), style = MaterialTheme.typography.labelMedium, maxLines = 1, softWrap = false)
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

@androidx.annotation.OptIn(markerClass = [UnstableApi::class])
@Composable
private fun PlayerPage(item: MediaItem, active: Boolean, chrome: Boolean, onTap: () -> Unit) {
    val c = Nb.c
    val ctx = LocalContext.current
    val uri: Uri? = remember(item.id) { app.library.uriOf(item) }
    val player = remember(item.id) { ExoPlayer.Builder(ctx).build() }
    var playing by remember { mutableStateOf(false) }
    var position by remember { mutableLongStateOf(0L) }
    var duration by remember { mutableLongStateOf(item.durationMs) }
    var dragging by remember { mutableStateOf<Float?>(null) }
    var speed by remember { mutableFloatStateOf(1f) }
    var textLangs by remember { mutableStateOf<List<String?>>(emptyList()) }
    var subsOn by remember { mutableStateOf(item.subLang != null) }
    var resumedAt by remember { mutableStateOf<Long?>(null) }

    fun save() {
        val d = player.duration.takeIf { it > 0 } ?: duration
        val p = player.currentPosition
        // Presque fini ou à peine commencé : on repartira du début.
        app.library.setPosition(item, if (p < 3000 || (d > 0 && p > d - 5000)) 0L else p)
    }

    fun applyText() {
        player.trackSelectionParameters = player.trackSelectionParameters.buildUpon()
            .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, !subsOn)
            .setPreferredTextLanguage(item.subLang)
            .setSelectUndeterminedTextLanguage(true)
            .build()
    }

    DisposableEffect(item.id) {
        val listener = object : Player.Listener {
            override fun onIsPlayingChanged(isPlaying: Boolean) {
                playing = isPlaying
                if (!isPlaying) save()
            }

            override fun onPlaybackStateChanged(state: Int) {
                if (state == Player.STATE_READY && player.duration > 0) duration = player.duration
                if (state == Player.STATE_ENDED) { position = duration; app.library.setPosition(item, 0L) }
            }

            override fun onTracksChanged(tracks: Tracks) {
                textLangs = tracks.groups.filter { it.type == C.TRACK_TYPE_TEXT }.map { g -> g.getTrackFormat(0).language }
                if (com.nothing.browse.BuildConfig.DEBUG) android.util.Log.i("NBTest", "lecteur ${item.title}: sous-titres=$textLangs actifs=$subsOn")
            }

            override fun onPlayerError(error: PlaybackException) {
                app.prompts.toast("Lecture impossible")
            }
        }
        player.addListener(listener)
        if (uri != null) {
            player.setMediaItem(ExoItem.fromUri(uri))
            applyText()
            player.prepare()
            val saved = item.position
            if (saved > 3000) { player.seekTo(saved); resumedAt = saved }
        }
        onDispose {
            save()
            player.removeListener(listener)
            player.release()
        }
    }
    LaunchedEffect(active) { if (active) player.play() else player.pause() }
    LaunchedEffect(playing) { while (playing) { position = player.currentPosition; delay(250) } }
    LaunchedEffect(resumedAt) { if (resumedAt != null) { delay(5000); resumedAt = null } }

    Box(
        Modifier.fillMaxSize().clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) { onTap() },
        contentAlignment = Alignment.Center,
    ) {
        if (uri != null) AndroidView(
            factory = { context ->
                PlayerView(context).apply {
                    useController = false
                    useArtwork = false
                    setShutterBackgroundColor(android.graphics.Color.BLACK)
                    setKeepContentOnPlayerReset(true)
                    this.player = player
                }
            },
            modifier = Modifier.fillMaxSize(),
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
                        if (player.isPlaying) player.pause()
                        else {
                            if (player.playbackState == Player.STATE_ENDED) player.seekTo(0)
                            player.play()
                        }
                    },
                contentAlignment = Alignment.Center,
            ) { Icon(if (playing) NbIcons.Pause else NbIcons.Play, if (playing) "Pause" else "Lecture", tint = Color.White, modifier = Modifier.size(30.dp)) }
        }
        resumedAt?.let { at ->
            Row(
                Modifier.align(Alignment.TopCenter).statusBarsPadding().padding(top = 70.dp).clip(RoundedCornerShape(50))
                    .background(Color.Black.copy(alpha = 0.7f)).padding(start = 14.dp, end = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("Reprise à ${formatDuration(at / 1000.0)}", color = Color.White, style = MaterialTheme.typography.bodySmall)
                Text(
                    "Depuis le début", color = c.accent, style = MaterialTheme.typography.labelLarge,
                    modifier = Modifier.clip(RoundedCornerShape(50)).clickable { player.seekTo(0); position = 0; resumedAt = null }
                        .padding(horizontal = 10.dp, vertical = 8.dp),
                )
            }
        }
        if (chrome && duration > 0) {
            Column(Modifier.align(Alignment.BottomCenter).fillMaxWidth().navigationBarsPadding().padding(start = 18.dp, end = 18.dp, bottom = 96.dp)) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                    if (textLangs.isNotEmpty()) PlayerChip(if (subsOn) "Sous-titres ✓" else "Sous-titres", subsOn) {
                        subsOn = !subsOn
                        applyText()
                    }
                    Spacer(Modifier.width(8.dp))
                    PlayerChip(speedLabel(speed), speed != 1f) {
                        val steps = listOf(1f, 1.25f, 1.5f, 2f, 0.5f, 0.75f)
                        speed = steps[(steps.indexOf(speed) + 1) % steps.size]
                        player.setPlaybackSpeed(speed)
                    }
                }
                Slider(
                    value = dragging ?: (position.toFloat() / duration).coerceIn(0f, 1f),
                    onValueChange = { dragging = it },
                    onValueChangeFinished = {
                        dragging?.let { f -> val to = (f * duration).toLong(); player.seekTo(to); position = to }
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

private fun speedLabel(s: Float) = (if (s % 1f == 0f) s.toInt().toString() else s.toString().replace('.', ',')) + "×"

@Composable
private fun PlayerChip(label: String, on: Boolean, onClick: () -> Unit) {
    Box(
        Modifier.clip(RoundedCornerShape(50)).background(if (on) Color.White else Color.Black.copy(alpha = 0.55f))
            .border(1.dp, Color.White.copy(alpha = 0.6f), RoundedCornerShape(50))
            .clickable(onClick = onClick).padding(horizontal = 12.dp, vertical = 6.dp),
    ) { Text(label, color = if (on) Color.Black else Color.White, style = MaterialTheme.typography.labelMedium) }
}

// ---------------------------------------------------------------- Outils (couper, son, compresser)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ToolsSheet(item: MediaItem) {
    val c = Nb.c
    val tools = app.tools
    val probe by produceState<MediaProbe?>(null, item.id) { value = withContext(Dispatchers.IO) { tools.probe(item) } }
    var trim by remember { mutableStateOf(false) }
    ModalBottomSheet(
        onDismissRequest = { Nav.toolsFor = null },
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = c.surface,
    ) {
        Column(Modifier.fillMaxWidth().navigationBarsPadding().padding(bottom = 12.dp)) {
            Row(Modifier.padding(horizontal = 20.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(NbIcons.Scissors, null, tint = c.accent, modifier = Modifier.size(22.dp))
                Spacer(Modifier.width(10.dp))
                DotMatrixText("OUTILS", c.text, dot = 3.dp)
            }
            Text(
                listOfNotNull(
                    item.title,
                    probe?.takeIf { it.hasVideo && it.shortSide > 0 }?.let { "${it.shortSide}p" },
                    item.size.takeIf { it > 0 }?.let { formatBytes(it) },
                ).joinToString(" · "),
                color = c.textDim, style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(horizontal = 20.dp, vertical = 6.dp),
            )
            Text(
                "Le résultat est ajouté à la galerie, l'original est conservé.",
                color = c.textFaint, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(horizontal = 20.dp),
            )
            HorizontalDivider(color = c.line, modifier = Modifier.padding(vertical = 8.dp))
            SheetRow(NbIcons.Scissors, "Couper un passage") { trim = true }
            if (item.kind == MediaKind.VIDEO) {
                SheetRow(NbIcons.Music, "Extraire le son (MP3)") { tools.extractAudio(item) }
            } else if (!item.mime.contains("mpeg")) {
                SheetRow(NbIcons.Music, "Convertir en MP3") { tools.extractAudio(item) }
            }
            if (item.kind == MediaKind.VIDEO) {
                SectionLabel("Compresser (fichier plus léger)")
                val heights = listOf(720, 480, 360).filter { probe == null || probe!!.shortSide == 0 || it < probe!!.shortSide }
                if (heights.isEmpty()) Text(
                    "Vidéo déjà en petite résolution.", color = c.textDim, style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.padding(horizontal = 20.dp),
                ) else Row(Modifier.padding(horizontal = 20.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    heights.forEach { h ->
                        OutlinePill(when (h) { 720 -> "720p"; 480 -> "480p"; else -> "360p" }) { tools.compress(item, h, probe) }
                    }
                }
            }
            val jobs = tools.jobsFor(item.id)
            if (jobs.isNotEmpty()) {
                SectionLabel("En cours / terminés")
                jobs.forEach { j -> ToolJobRow(j) }
            }
        }
    }
    if (trim) TrimDialog(item, probe) { trim = false }
}

@Composable
private fun ToolJobRow(j: ToolJob) {
    val c = Nb.c
    Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(j.kind.label, color = c.text, style = MaterialTheme.typography.bodyMedium)
                Text(
                    when (j.status) {
                        ToolStatus.RUNNING -> "%.0f %%".format(j.progress)
                        ToolStatus.DONE -> "Terminé · ajouté à la galerie"
                        ToolStatus.FAILED -> "Échec : " + (j.error ?: "")
                        ToolStatus.CANCELLED -> "Annulé"
                    },
                    color = if (j.status == ToolStatus.FAILED) c.danger else c.textDim, style = MaterialTheme.typography.bodySmall,
                    maxLines = 2, overflow = TextOverflow.Ellipsis,
                )
            }
            when (j.status) {
                ToolStatus.RUNNING -> NbIconButton(NbIcons.Close, "Annuler", tint = c.textDim) { app.tools.cancel(j) }
                ToolStatus.DONE -> app.library.byId(j.resultId)?.let { res ->
                    NbIconButton(NbIcons.Play, "Voir", tint = c.accent) { Nav.toolsFor = null; Nav.openViewer(res, listOf(res)) }
                }
                else -> {}
            }
        }
        if (j.status == ToolStatus.RUNNING) DotProgress(j.progress / 100f, Modifier.padding(top = 6.dp), dotSize = 4.dp)
    }
}

@Composable
private fun TrimDialog(item: MediaItem, probe: MediaProbe?, onClose: () -> Unit) {
    val c = Nb.c
    val total = (probe?.durationMs ?: item.durationMs).coerceAtLeast(1000L)
    var range by remember { mutableStateOf(0f..total.toFloat()) }
    var precise by remember { mutableStateOf(false) }
    val video = item.kind == MediaKind.VIDEO
    val startFrame by produceState<ImageBitmap?>(null, video, range.start.toLong() / 500) {
        if (video) value = withContext(Dispatchers.IO) { frameAt(item, range.start.toLong()) }
    }
    val endFrame by produceState<ImageBitmap?>(null, video, range.endInclusive.toLong() / 500) {
        if (video) value = withContext(Dispatchers.IO) { frameAt(item, range.endInclusive.toLong()) }
    }
    NbDialog(
        "Couper", "Gardez le passage entre les deux curseurs.",
        confirm = "Couper" to {
            val s = range.start.toLong(); val e = range.endInclusive.toLong()
            if (e - s < 500) app.prompts.toast("Passage trop court")
            else { app.tools.trim(item, s, e, precise); onClose() }
        },
        dismiss = "Annuler" to onClose,
        onDismiss = onClose,
    ) {
        if (video) Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf(startFrame, endFrame).forEach { f ->
                Box(
                    Modifier.weight(1f).aspectRatio(16f / 9f).clip(RoundedCornerShape(10.dp)).background(Color.Black),
                    contentAlignment = Alignment.Center,
                ) { if (f != null) Image(f, null, Modifier.fillMaxSize(), contentScale = ContentScale.Fit) }
            }
        }
        Spacer(Modifier.height(8.dp))
        RangeSlider(
            value = range,
            onValueChange = { range = it },
            valueRange = 0f..total.toFloat(),
            colors = SliderDefaults.colors(thumbColor = c.accent, activeTrackColor = c.accent, inactiveTrackColor = c.surfaceHigh),
        )
        Row(Modifier.fillMaxWidth()) {
            Text(formatDuration(range.start / 1000.0), color = c.text, fontFamily = FontFamily.Monospace, fontSize = 13.sp)
            Spacer(Modifier.weight(1f))
            Text(
                "durée " + formatDuration((range.endInclusive - range.start) / 1000.0),
                color = c.textDim, fontFamily = FontFamily.Monospace, fontSize = 12.sp,
            )
            Spacer(Modifier.weight(1f))
            Text(formatDuration(range.endInclusive / 1000.0), color = c.text, fontFamily = FontFamily.Monospace, fontSize = 13.sp)
        }
        if (video) {
            Spacer(Modifier.height(8.dp))
            Row(Modifier.fillMaxWidth().clickable { precise = !precise }, verticalAlignment = Alignment.CenterVertically) {
                Checkbox(precise, { precise = it }, colors = CheckboxDefaults.colors(checkedColor = c.accent, uncheckedColor = c.textDim))
                Column {
                    Text("Coupe précise", color = c.text, style = MaterialTheme.typography.bodyMedium)
                    Text("À l'image près, mais plus lente (vidéo réencodée)", color = c.textDim, style = MaterialTheme.typography.bodySmall)
                }
            }
        }
    }
}

private fun frameAt(item: MediaItem, ms: Long): ImageBitmap? {
    val uri = app.library.uriOf(item) ?: return null
    val r = android.media.MediaMetadataRetriever()
    return try {
        r.setDataSource(app, uri)
        val f = if (android.os.Build.VERSION.SDK_INT >= 27) r.getScaledFrameAtTime(ms * 1000, android.media.MediaMetadataRetriever.OPTION_CLOSEST_SYNC, 320, 180)
        else r.getFrameAtTime(ms * 1000, android.media.MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
        f?.asImageBitmap()
    } catch (e: Exception) {
        null
    } finally {
        runCatching { r.release() }
    }
}

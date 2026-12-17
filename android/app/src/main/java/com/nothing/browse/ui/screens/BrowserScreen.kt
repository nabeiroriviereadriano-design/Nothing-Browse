package com.nothing.browse.ui.screens

import android.app.Activity
import android.graphics.Bitmap
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.material3.HorizontalDivider
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import com.nothing.browse.browser.Translations
import com.nothing.browse.ui.components.NbGeckoView
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsTopHeight
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import com.nothing.browse.app
import com.nothing.browse.browser.Tab
import com.nothing.browse.browser.displayUrl
import com.nothing.browse.ui.Nav
import com.nothing.browse.ui.Screen
import com.nothing.browse.ui.components.DotMatrixText
import com.nothing.browse.ui.components.DotProgress
import com.nothing.browse.ui.components.NbIconButton
import com.nothing.browse.ui.components.NbIcons
import com.nothing.browse.ui.components.SiteBadge
import com.nothing.browse.ui.components.dotGrid
import com.nothing.browse.ui.theme.Nb
import kotlinx.coroutines.delay
import org.mozilla.geckoview.BasicSelectionActionDelegate
import org.mozilla.geckoview.GeckoSession
import org.mozilla.geckoview.GeckoView
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Accès à la vue Gecko (captures pour l'écran des onglets). */
object BrowserView {
    var view: GeckoView? = null
    /** Avancement du geste « tirer pour actualiser ». */
    var pull by mutableFloatStateOf(0f)

    fun captureCurrent() {
        val v = view ?: return
        val tab = app.tabs.current ?: return
        if (tab.showHome || tab.session == null) return
        runCatching {
            v.capturePixels().accept({ bmp: Bitmap? ->
                if (bmp != null && bmp.width > 0) {
                    val w = (bmp.width / 3).coerceAtLeast(1)
                    val h = (bmp.height / 3).coerceAtLeast(1)
                    tab.thumbnail = Bitmap.createScaledBitmap(bmp, w, h, true).asImageBitmap()
                }
            }, { })
        }
    }
}

@Composable
fun BrowserScreen() {
    val c = Nb.c
    val tm = app.tabs
    val tab = tm.current
    val full = tab?.fullscreen == true
    val pip = Nav.pip
    val settings by app.prefs.settings.collectAsState()
    val activity = LocalContext.current as? Activity
    val bars = !full && !pip
    val top = settings.toolbarTop

    Column(Modifier.fillMaxSize().background(if (pip) Color.Black else c.bg).imePadding()) {
        if (bars) Spacer(Modifier.fillMaxWidth().windowInsetsTopHeight(WindowInsets.statusBars).background(c.bg))
        if (bars && top) Toolbar(tab, atTop = true)
        Box(Modifier.weight(1f).fillMaxWidth()) {
            val session: GeckoSession? = tab?.session
            AndroidView(
                factory = { ctx ->
                    NbGeckoView(ctx).also { v ->
                        BrowserView.view = v
                        v.onPull = { BrowserView.pull = it }
                        v.onRefresh = {
                            if (com.nothing.browse.BuildConfig.DEBUG) android.util.Log.i("NBTest", "tirer pour actualiser")
                            app.tabs.current?.session?.reload()
                        }
                    }
                },
                update = { v ->
                    (v as? NbGeckoView)?.pullEnabled = settings.pullToRefresh && !pip && tab?.showHome == false
                    if (session != null && v.session !== session) {
                        if (v.session != null) v.releaseSession()
                        if (session.selectionActionDelegate == null && activity != null) {
                            session.selectionActionDelegate = BasicSelectionActionDelegate(activity)
                        }
                        v.setSession(session)
                    }
                },
                modifier = Modifier.fillMaxSize(),
            )
            if (!pip) {
                if (tab == null || tab.showHome) HomeScreen(tab)
                if (tab != null && tab.loading && !tab.showHome) {
                    DotProgress(tab.progress / 100f, Modifier.align(if (top) Alignment.TopCenter else Alignment.BottomCenter), dotSize = 3.dp)
                }
                PullIndicator(BrowserView.pull, Modifier.align(Alignment.TopCenter))
                if (tab != null && !full && !tab.showHome && tab.media.isNotEmpty() && settings.showMediaBadge) {
                    MediaPill(tab.media.size, Modifier.align(Alignment.BottomEnd).padding(16.dp)) { Nav.openDownload(tab) }
                }
                if (Nav.findOpen && tab != null && !tab.showHome) FindBar(tab, Modifier.align(if (top) Alignment.TopCenter else Alignment.BottomCenter))
            }
        }
        if (bars && !top) Toolbar(tab, atTop = false)
        else if (bars) Spacer(Modifier.navigationBarsPadding())
    }
}

/** Cercle qui descend pendant le geste « tirer pour actualiser ». */
@Composable
private fun PullIndicator(pull: Float, modifier: Modifier) {
    if (pull <= 0f) return
    val c = Nb.c
    val ready = pull >= 1f
    Box(
        modifier
            .offset(y = (pull.coerceAtMost(1.4f) * 56).dp - 20.dp)
            .size(40.dp)
            .clip(CircleShape)
            .background(c.surface)
            .border(1.dp, if (ready) c.accent else c.line, CircleShape),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            NbIcons.Reload, "Actualiser", tint = if (ready) c.accent else c.textDim,
            modifier = Modifier.size(20.dp).graphicsLayer(rotationZ = pull * 300f, alpha = pull.coerceIn(0.3f, 1f)),
        )
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun Toolbar(tab: Tab?, atTop: Boolean) {
    val c = Nb.c
    val tm = app.tabs
    val settings by app.prefs.settings.collectAsState()
    val density = LocalDensity.current
    var drag by remember { mutableFloatStateOf(0f) }
    val shown by animateFloatAsState(drag, label = "swipe")
    Column(
        Modifier.fillMaxWidth().background(c.bg)
            .then(if (atTop) Modifier else Modifier.navigationBarsPadding())
    ) {
        if (!atTop) HorizontalDivider(color = c.line, thickness = 0.5.dp)
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 6.dp, vertical = 6.dp)
                .pointerInput(settings.swipeTabs, tab?.id) {
                    if (!settings.swipeTabs || tab == null) return@pointerInput
                    // Glisser sur la barre : onglet précédent / suivant. Lu avant les boutons
                    // (passe « Initial ») pour qu'un glissé ne soit jamais pris pour un appui.
                    val limit = with(density) { 72.dp.toPx() }
                    awaitEachGesture {
                        val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                        var dragging = false
                        var dx = 0f
                        while (true) {
                            val ev = awaitPointerEvent(PointerEventPass.Initial)
                            val ch = ev.changes.firstOrNull { it.id == down.id } ?: break
                            dx = ch.position.x - down.position.x
                            val dy = ch.position.y - down.position.y
                            if (!dragging && kotlin.math.abs(dx) > viewConfiguration.touchSlop && kotlin.math.abs(dx) > kotlin.math.abs(dy) * 1.2f) {
                                dragging = true
                            }
                            if (dragging) {
                                ch.consume()
                                drag = dx.coerceIn(-limit * 1.6f, limit * 1.6f)
                            }
                            if (!ch.pressed) break
                        }
                        drag = 0f
                        if (dragging) {
                            val list = tm.visible(tab.private)
                            val i = list.indexOf(tab)
                            val target = when {
                                dx <= -limit -> list.getOrNull(i + 1)
                                dx >= limit -> list.getOrNull(i - 1)
                                else -> null
                            }
                            if (com.nothing.browse.BuildConfig.DEBUG) android.util.Log.i("NBTest", "glissé barre dx=$dx onglet ${i + 1}/${list.size} -> ${target?.let { list.indexOf(it) + 1 }}")
                            if (target != null) {
                                BrowserView.captureCurrent()
                                tm.select(target)
                                app.prompts.toast("Onglet ${list.indexOf(target) + 1} / ${list.size}")
                            }
                        }
                    }
                },
            verticalAlignment = Alignment.CenterVertically,
        ) {
            val canBack = tab != null && (tab.canGoBack || (!tab.showHome && tab.homeBelow) || tab.parentId != null)
            NbIconButton(NbIcons.Back, "Retour", enabled = canBack) { tab?.let { tm.back(it) } }
            AddressPill(tab, Modifier.weight(1f).graphicsLayer(translationX = shown * 0.6f, alpha = 1f - (kotlin.math.abs(shown) / with(density) { 400.dp.toPx() }).coerceIn(0f, 0.6f)))
            Spacer(Modifier.width(2.dp))
            Box {
                NbIconButton(NbIcons.Download, "Télécharger la vidéo", enabled = tab != null && !tab.showHome) {
                    tab?.let { Nav.openDownload(it) }
                }
                if (tab != null && !tab.showHome && tab.media.isNotEmpty()) {
                    Box(
                        Modifier.align(Alignment.TopEnd).offset((-6).dp, 8.dp).size(8.dp).clip(CircleShape).background(c.accent)
                    )
                }
            }
            // Compteur d'onglets (appui long : nouvel onglet)
            val count = tm.visible(tab?.private == true).size
            val red = tab?.private == true || tm.secretMode
            Box(
                Modifier
                    .size(44.dp)
                    .clip(CircleShape)
                    .combinedClickable(
                        onClick = {
                            BrowserView.captureCurrent()
                            Nav.tabsPrivate = tab?.private == true && !tm.secretMode
                            Nav.open(Screen.TABS)
                        },
                        onLongClick = { tm.newTab(private = tab?.private == true); Nav.editingUrl = true },
                    ),
                contentAlignment = Alignment.Center,
            ) {
                Box(
                    Modifier.size(22.dp).border(1.6.dp, if (red) c.accent else c.text, RoundedCornerShape(6.dp)),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        if (count > 99) "∞" else count.toString(),
                        color = c.text, fontFamily = FontFamily.Monospace, fontSize = 11.sp,
                    )
                }
            }
            NbIconButton(NbIcons.More, "Menu") { Nav.menuOpen = true }
        }
        if (atTop) HorizontalDivider(color = c.line, thickness = 0.5.dp)
    }
}

@Composable
private fun AddressPill(tab: Tab?, modifier: Modifier) {
    val c = Nb.c
    val engine = app.prefs.engine
    val text = when {
        tab == null || tab.showHome -> "Rechercher ou saisir une adresse"
        else -> displayUrl(tab.url, engine)
    }
    Row(
        modifier
            .height(44.dp)
            .clip(RoundedCornerShape(50))
            .background(c.surface)
            .border(1.dp, if (tab?.private == true || tab?.secret == true) c.accent.copy(alpha = 0.6f) else c.line, RoundedCornerShape(50))
            .clickable { Nav.editingUrl = true }
            .padding(start = 14.dp, end = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        val icon = when {
            tab?.secret == true -> NbIcons.Vault
            tab?.private == true -> NbIcons.Private
            tab == null || tab.showHome -> NbIcons.Search
            tab.url.startsWith("https") && tab.secure -> NbIcons.Lock
            tab.url.startsWith("http:") -> NbIcons.Unlock
            else -> NbIcons.Globe
        }
        Icon(icon, null, tint = if (tab?.url?.startsWith("http:") == true || tab?.secret == true) c.accent else c.textDim, modifier = Modifier.size(16.dp))
        Spacer(Modifier.width(8.dp))
        Text(
            text,
            color = if (tab == null || tab.showHome) c.textDim else c.text,
            style = MaterialTheme.typography.bodyMedium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        val settings by app.prefs.settings.collectAsState()
        if (tab != null && !tab.showHome && (tab.translatedTo != null || tab.translating ||
                (settings.offerTranslate && Translations.shouldOffer(tab)))) {
            NbIconButton(
                NbIcons.Translate, "Traduire la page", size = 36.dp,
                tint = if (tab.translatedTo != null || tab.translating) c.accent else c.textDim,
            ) { Nav.translateFor = tab.id }
        }
        if (tab != null && !tab.showHome) {
            NbIconButton(if (tab.loading) NbIcons.Close else NbIcons.Reload, if (tab.loading) "Arrêter" else "Recharger", size = 36.dp, tint = c.textDim) {
                if (tab.loading) tab.session?.stop() else tab.session?.reload()
            }
        }
    }
}

@Composable
private fun MediaPill(count: Int, modifier: Modifier, onClick: () -> Unit) {
    val c = Nb.c
    Row(
        modifier
            .clip(RoundedCornerShape(50))
            .background(c.accent)
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 11.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(NbIcons.Download, null, tint = Color.White, modifier = Modifier.size(18.dp))
        Spacer(Modifier.width(8.dp))
        Text(
            if (count == 1) "1 vidéo" else "$count vidéos",
            color = Color.White, style = MaterialTheme.typography.labelLarge,
        )
    }
}

@Composable
private fun FindBar(tab: Tab, modifier: Modifier) {
    val c = Nb.c
    var query by remember { mutableStateOf("") }
    var result by remember { mutableStateOf("") }
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { focus.requestFocus() }
    fun find(flags: Int, q: String?) {
        tab.session?.finder?.find(q, flags)?.accept({ r ->
            result = if (r == null || !r.found) "0/0" else "${r.current}/${r.total}"
        }, { })
    }
    Row(
        modifier.fillMaxWidth().padding(8.dp).clip(RoundedCornerShape(50)).background(c.surface)
            .border(1.dp, c.line, RoundedCornerShape(50)).padding(start = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        BasicTextField(
            value = query,
            onValueChange = { query = it; if (it.isNotEmpty()) find(0, it) else { tab.session?.finder?.clear(); result = "" } },
            singleLine = true,
            textStyle = TextStyle(color = c.text, fontSize = 15.sp),
            cursorBrush = SolidColor(c.accent),
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
            keyboardActions = KeyboardActions(onSearch = { find(0, null) }),
            modifier = Modifier.weight(1f).focusRequester(focus),
            decorationBox = { inner ->
                if (query.isEmpty()) Text("Rechercher dans la page", color = c.textFaint, fontSize = 15.sp)
                inner()
            },
        )
        Text(result, color = c.textDim, style = MaterialTheme.typography.bodySmall)
        NbIconButton(NbIcons.Back, "Précédent", size = 38.dp, modifier = Modifier.offset(x = 2.dp)) {
            find(GeckoSession.FINDER_FIND_BACKWARDS, null)
        }
        NbIconButton(NbIcons.Forward, "Suivant", size = 38.dp) { find(GeckoSession.FINDER_FIND_FORWARD, null) }
        NbIconButton(NbIcons.Close, "Fermer", size = 38.dp) {
            tab.session?.finder?.clear(); Nav.findOpen = false
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun HomeScreen(tab: Tab?) {
    val c = Nb.c
    val private = tab?.private == true
    val now by produceState(Date()) {
        while (true) { value = Date(); delay(1000L * (60 - (System.currentTimeMillis() / 1000) % 60)) }
    }
    val time = remember(now) { SimpleDateFormat("HH:mm", Locale.FRANCE).format(now) }
    val date = remember(now) { SimpleDateFormat("EEEE d MMMM", Locale.FRANCE).format(now).uppercase(Locale.FRANCE) }
    val secret = tab?.secret ?: app.tabs.secretMode
    val marks = app.bookmarksFor(secret)
    val pinned = marks.items.filter { it.pinned }.take(8)

    Box(Modifier.fillMaxSize().background(c.bg).dotGrid(c.surfaceHigh, spacing = 14.dp, radius = 0.9.dp)) {
        Column(
            Modifier.fillMaxSize().padding(horizontal = 24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Spacer(Modifier.weight(0.7f))
            // Appui long sur l'horloge : accès discret à l'espace secret.
            Box(
                Modifier.clip(RoundedCornerShape(12.dp)).combinedClickable(
                    onClick = {},
                    onLongClick = { if (secret) SecretActions.leave() else SecretActions.requestEnter() },
                ).padding(6.dp)
            ) { DotMatrixText(time, c.text, dot = 9.dp) }
            Spacer(Modifier.height(12.dp))
            Text(date, color = c.textDim, style = MaterialTheme.typography.labelSmall)
            if (secret) {
                Spacer(Modifier.height(22.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(NbIcons.Vault, null, tint = c.accent, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(8.dp))
                    DotMatrixText("SECRET", c.accent, dot = 3.dp)
                }
                Spacer(Modifier.height(8.dp))
                Text(
                    "Espace séparé : onglets, connexions, historique et vidéos à part.",
                    color = c.textDim, style = MaterialTheme.typography.bodySmall,
                )
            } else if (private) {
                Spacer(Modifier.height(22.dp))
                DotMatrixText("PRIVE", c.accent, dot = 3.dp)
                Spacer(Modifier.height(8.dp))
                Text(
                    "Ni historique, ni cookies conservés après fermeture des onglets privés.",
                    color = c.textDim, style = MaterialTheme.typography.bodySmall,
                )
            }
            Spacer(Modifier.height(30.dp))
            Row(
                Modifier.fillMaxWidth().height(52.dp).clip(RoundedCornerShape(50)).background(c.surface)
                    .border(1.dp, c.line, RoundedCornerShape(50)).clickable { Nav.editingUrl = true }
                    .padding(horizontal = 18.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(NbIcons.Search, null, tint = c.textDim, modifier = Modifier.size(20.dp))
                Spacer(Modifier.width(12.dp))
                Text("Rechercher ou saisir une adresse", color = c.textDim, style = MaterialTheme.typography.bodyLarge)
            }
            Spacer(Modifier.height(28.dp))
            if (pinned.isNotEmpty() && (!private || secret)) {
                pinned.chunked(4).forEach { row ->
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
                        row.forEach { b ->
                            Column(
                                Modifier.width(76.dp).clip(RoundedCornerShape(14.dp))
                                    .combinedClickable(
                                        onClick = { tab?.let { app.tabs.load(it, b.url) } ?: app.tabs.newTab(b.url) },
                                        onLongClick = { marks.setPinned(b, false); app.prompts.toast("Retiré de l'accueil") },
                                    )
                                    .padding(vertical = 8.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                            ) {
                                SiteBadge(b.url, 48.dp, title = b.title)
                                Spacer(Modifier.height(6.dp))
                                Text(
                                    b.title, color = c.text, style = MaterialTheme.typography.labelMedium,
                                    maxLines = 1, overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                        repeat(4 - row.size) { Spacer(Modifier.width(76.dp)) }
                    }
                }
            }
            Spacer(Modifier.weight(1f))
        }
    }
}

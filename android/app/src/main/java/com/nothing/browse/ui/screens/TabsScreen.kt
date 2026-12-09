package com.nothing.browse.ui.screens

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.nothing.browse.app
import com.nothing.browse.browser.Tab
import com.nothing.browse.ui.Nav
import com.nothing.browse.ui.Screen
import com.nothing.browse.ui.components.DotMatrixText
import com.nothing.browse.ui.components.EmptyState
import com.nothing.browse.ui.components.NbIconButton
import com.nothing.browse.ui.components.NbIcons
import com.nothing.browse.ui.components.SiteBadge
import com.nothing.browse.ui.components.dotGrid
import com.nothing.browse.ui.theme.Nb

@Composable
fun TabsScreen() {
    val c = Nb.c
    val tm = app.tabs
    val secret = tm.secretMode
    val private = Nav.tabsPrivate && !secret
    val list = tm.visible(private)
    Column(Modifier.fillMaxSize().statusBarsPadding()) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 6.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            NbIconButton(NbIcons.Back, "Retour") { Nav.screen = Screen.BROWSER }
            if (secret) {
                Segment("Espace secret ${list.size}", true, accent = true) {}
            } else {
                Segment("Onglets ${tm.visible(false).size}", !private) { Nav.tabsPrivate = false }
                Spacer(Modifier.width(8.dp))
                Segment("Privé ${tm.visible(true).size}", private, accent = true) { Nav.tabsPrivate = true }
            }
            Spacer(Modifier.weight(1f))
            if (list.isNotEmpty()) NbIconButton(NbIcons.Trash, "Tout fermer", tint = c.textDim) {
                tm.closeAll(private)
                if (private) Nav.tabsPrivate = false
                Nav.screen = Screen.BROWSER
            }
            NbIconButton(NbIcons.Plus, "Nouvel onglet") {
                tm.newTab(private = private)
                Nav.screen = Screen.BROWSER
                Nav.editingUrl = true
            }
        }
        if (list.isEmpty()) {
            EmptyState(if (private) "PRIVE" else "AUCUN", if (private) "Aucun onglet privé ouvert." else "Aucun onglet ouvert.")
        } else LazyVerticalGrid(
            columns = GridCells.Fixed(2),
            contentPadding = PaddingValues(12.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
            modifier = Modifier.fillMaxSize().navigationBarsPadding(),
        ) {
            items(list, key = { it.id }) { t -> TabCard(t, t.id == tm.currentId) }
        }
    }
}

@Composable
private fun Segment(text: String, on: Boolean, accent: Boolean = false, onClick: () -> Unit) {
    val c = Nb.c
    val col = if (accent) c.accent else c.text
    Box(
        Modifier.clip(RoundedCornerShape(50)).background(if (on) col else Color.Transparent)
            .border(1.dp, if (on) col else c.line, RoundedCornerShape(50)).clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 8.dp),
    ) {
        Text(text, color = if (on) (if (accent) Color.White else c.bg) else c.text, style = MaterialTheme.typography.labelMedium)
    }
}

@Composable
private fun TabCard(t: Tab, selected: Boolean) {
    val c = Nb.c
    val tm = app.tabs
    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(c.surface)
            .border(if (selected) 2.dp else 1.dp, if (selected) c.accent else c.line, RoundedCornerShape(20.dp))
            .clickable { tm.select(t); Nav.screen = Screen.BROWSER },
    ) {
        Row(Modifier.fillMaxWidth().padding(start = 10.dp, top = 6.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            SiteBadge(t.url, 22.dp, t.private, title = if (t.showHome) "Accueil" else t.title)
            Spacer(Modifier.width(8.dp))
            Text(t.displayTitle, color = c.text, style = MaterialTheme.typography.labelMedium, maxLines = 1,
                overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
            NbIconButton(NbIcons.Close, "Fermer l'onglet", size = 34.dp, tint = c.textDim) { tm.close(t) }
        }
        Box(Modifier.fillMaxWidth().aspectRatio(0.82f).padding(6.dp).clip(RoundedCornerShape(14.dp)).background(c.bg)) {
            val thumb = t.thumbnail
            if (thumb != null && !t.showHome) {
                Image(thumb, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop, alignment = Alignment.TopCenter)
            } else Box(Modifier.fillMaxSize().dotGrid(c.surfaceHigh, 10.dp, 1.dp), contentAlignment = Alignment.Center) {
                if (t.showHome) DotMatrixText("NB", c.textFaint, dot = 4.dp)
                else Icon(NbIcons.Globe, null, tint = c.textFaint, modifier = Modifier.size(28.dp))
            }
            if (t.media.isNotEmpty()) Box(
                Modifier.align(Alignment.TopEnd).padding(8.dp).size(10.dp).clip(CircleShape).background(c.accent)
            )
        }
    }
}

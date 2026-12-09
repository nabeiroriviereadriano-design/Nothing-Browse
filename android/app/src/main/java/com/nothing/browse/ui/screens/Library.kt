package com.nothing.browse.ui.screens

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.nothing.browse.app
import com.nothing.browse.data.Bookmark
import com.nothing.browse.data.HistoryEntry
import com.nothing.browse.ui.Nav
import com.nothing.browse.ui.Screen
import com.nothing.browse.ui.components.EmptyState
import com.nothing.browse.ui.components.NbIconButton
import com.nothing.browse.ui.components.NbIcons
import com.nothing.browse.ui.components.ScreenHeader
import com.nothing.browse.ui.components.SectionLabel
import com.nothing.browse.ui.components.SiteBadge
import com.nothing.browse.ui.theme.Nb
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

private fun openUrl(url: String) {
    val t = app.tabs.current
    if (t != null && !t.private) app.tabs.load(t, url) else app.tabs.newTab(url)
    Nav.screen = Screen.BROWSER
}

@OptIn(ExperimentalFoundationApi::class, ExperimentalMaterial3Api::class)
@Composable
fun BookmarksScreen() {
    val c = Nb.c
    var menu by remember { mutableStateOf<Bookmark?>(null) }
    var rename by remember { mutableStateOf<Bookmark?>(null) }
    Column(Modifier.fillMaxSize()) {
        ScreenHeader("Favoris", onBack = { Nav.screen = Screen.BROWSER })
        val marks = app.activeBookmarks.items
        if (marks.isEmpty()) EmptyState("VIDE", "Ajoutez une page avec ☆ dans le menu.")
        else LazyColumn(Modifier.fillMaxSize().navigationBarsPadding()) {
            items(marks, key = { it.url }) { b ->
                LinkRow(b.title, b.url, pinned = b.pinned, onClick = { openUrl(b.url) }, onLong = { menu = b })
            }
        }
    }
    menu?.let { b ->
        ModalBottomSheet(onDismissRequest = { menu = null }, containerColor = c.surface,
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
            Column(Modifier.fillMaxWidth().navigationBarsPadding().padding(bottom = 10.dp)) {
                Text(b.title, color = c.text, style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(horizontal = 20.dp))
                HorizontalDivider(color = c.line, modifier = Modifier.padding(vertical = 8.dp))
                SheetRow(NbIcons.Plus, "Ouvrir dans un nouvel onglet") { menu = null; app.tabs.newTab(b.url); Nav.screen = Screen.BROWSER }
                SheetRow(NbIcons.Private, "Ouvrir en onglet privé") { menu = null; app.tabs.newTab(b.url, private = true); Nav.screen = Screen.BROWSER }
                SheetRow(NbIcons.Home, if (b.pinned) "Retirer de l'accueil" else "Épingler à l'accueil") { menu = null; app.activeBookmarks.setPinned(b, !b.pinned) }
                SheetRow(NbIcons.Edit, "Renommer") { menu = null; rename = b }
                SheetRow(NbIcons.Trash, "Supprimer", danger = true) { menu = null; app.activeBookmarks.remove(b) }
            }
        }
    }
    rename?.let { b ->
        var text by remember(b.url) { mutableStateOf(b.title) }
        NbDialog(
            "Renommer", "",
            confirm = "OK" to { app.activeBookmarks.rename(b, text.ifBlank { b.title }); rename = null },
            dismiss = "Annuler" to { rename = null },
            onDismiss = { rename = null },
        ) { NbField(text, { text = it }, "Nom") }
    }
}

@Composable
fun HistoryScreen() {
    val c = Nb.c
    var query by remember { mutableStateOf("") }
    var confirmClear by remember { mutableStateOf(false) }
    Column(Modifier.fillMaxSize()) {
        ScreenHeader("Historique", onBack = { Nav.screen = Screen.BROWSER }) {
            if (app.activeHistory.items.isNotEmpty()) NbIconButton(NbIcons.Trash, "Effacer l'historique", tint = c.textDim) { confirmClear = true }
        }
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp).height(44.dp).clip(RoundedCornerShape(50))
                .background(c.surface).border(1.dp, c.line, RoundedCornerShape(50)).padding(horizontal = 16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            BasicTextField(
                value = query, onValueChange = { query = it }, singleLine = true,
                textStyle = TextStyle(color = c.text, fontSize = 15.sp), cursorBrush = SolidColor(c.accent),
                modifier = Modifier.fillMaxWidth(),
                decorationBox = { inner -> if (query.isEmpty()) Text("Rechercher dans l'historique", color = c.textFaint, fontSize = 15.sp); inner() },
            )
        }
        val all = app.activeHistory.items
        val list = if (query.isBlank()) all.take(600) else app.activeHistory.search(query, 300)
        if (list.isEmpty()) EmptyState("VIDE", if (query.isBlank()) "Aucune page visitée." else "Aucun résultat.")
        else LazyColumn(Modifier.fillMaxSize().navigationBarsPadding()) {
            var lastDay = ""
            list.forEach { h ->
                val day = dayLabel(h.time)
                if (day != lastDay) {
                    lastDay = day
                    item(key = "d-$day-${h.time}") { SectionLabel(day) }
                }
                item(key = "h-${h.url}-${h.time}") { HistoryRow(h) }
            }
        }
    }
    if (confirmClear) NbDialog(
        "Effacer l'historique ?", "Toutes les pages visitées seront retirées de la liste.",
        confirm = "Effacer" to { app.activeHistory.clear(); confirmClear = false },
        dismiss = "Annuler" to { confirmClear = false },
        destructive = true,
        onDismiss = { confirmClear = false },
    )
}

@Composable
private fun HistoryRow(h: HistoryEntry) {
    val c = Nb.c
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            LinkRow(h.title.ifBlank { h.url }, h.url, pinned = false, onClick = { openUrl(h.url) }, onLong = {})
        }
        NbIconButton(NbIcons.Close, "Retirer", size = 40.dp, tint = c.textFaint) { app.activeHistory.remove(h) }
        Spacer(Modifier.width(8.dp))
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun LinkRow(title: String, url: String, pinned: Boolean, onClick: () -> Unit, onLong: () -> Unit) {
    val c = Nb.c
    Row(
        Modifier.fillMaxWidth().combinedClickable(onClick = onClick, onLongClick = onLong).padding(horizontal = 20.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        SiteBadge(url, 36.dp, title = title.takeIf { it != url })
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text(title, color = c.text, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(url, color = c.textDim, style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        if (pinned) Text("●", color = c.accent)
    }
}

private fun dayLabel(t: Long): String {
    val cal = Calendar.getInstance()
    val today = cal.get(Calendar.DAY_OF_YEAR) to cal.get(Calendar.YEAR)
    cal.add(Calendar.DAY_OF_YEAR, -1)
    val yest = cal.get(Calendar.DAY_OF_YEAR) to cal.get(Calendar.YEAR)
    cal.timeInMillis = t
    val d = cal.get(Calendar.DAY_OF_YEAR) to cal.get(Calendar.YEAR)
    return when (d) {
        today -> "Aujourd'hui"
        yest -> "Hier"
        else -> SimpleDateFormat("EEEE d MMMM yyyy", Locale.FRANCE).format(Date(t))
    }
}

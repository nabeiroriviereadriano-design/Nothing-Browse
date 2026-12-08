package com.nothing.browse.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.nothing.browse.app
import com.nothing.browse.browser.siteName
import com.nothing.browse.ui.theme.Nb
import kotlinx.coroutines.delay

@Composable
fun NbIconButton(
    icon: ImageVector,
    desc: String,
    modifier: Modifier = Modifier,
    tint: Color = Nb.c.text,
    enabled: Boolean = true,
    size: Dp = 44.dp,
    onClick: () -> Unit,
) {
    Box(
        modifier
            .size(size)
            .clip(CircleShape)
            .clickable(enabled = enabled, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Icon(icon, desc, tint = if (enabled) tint else Nb.c.textFaint, modifier = Modifier.size(22.dp))
    }
}

/** Libellé de section en majuscules monospace. */
@Composable
fun SectionLabel(text: String, modifier: Modifier = Modifier) {
    Text(
        text.uppercase(),
        color = Nb.c.textDim,
        style = MaterialTheme.typography.labelSmall,
        modifier = modifier.padding(start = 20.dp, end = 20.dp, top = 22.dp, bottom = 8.dp),
    )
}

@Composable
fun ScreenHeader(title: String, onBack: () -> Unit, actions: @Composable RowScope.() -> Unit = {}) {
    val c = Nb.c
    Row(
        Modifier.fillMaxWidth().statusBarsPadding().padding(horizontal = 6.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        NbIconButton(NbIcons.Back, "Retour", onClick = onBack)
        Spacer(Modifier.width(4.dp))
        BoxWithConstraints(Modifier.weight(1f)) {
            val dot = minOf(3.dp, maxWidth / (title.length * 6 + 1).coerceAtLeast(1))
            DotMatrixText(title, c.text, dot = dot)
        }
        actions()
    }
}

@Composable
fun SettingRow(title: String, sub: String? = null, icon: ImageVector? = null, danger: Boolean = false, onClick: () -> Unit) {
    val c = Nb.c
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 20.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (icon != null) {
            Icon(icon, null, tint = if (danger) c.danger else c.textDim, modifier = Modifier.size(22.dp))
            Spacer(Modifier.width(16.dp))
        }
        Column(Modifier.weight(1f)) {
            Text(title, color = if (danger) c.danger else c.text, style = MaterialTheme.typography.bodyLarge)
            if (sub != null) Text(sub, color = c.textDim, style = MaterialTheme.typography.bodySmall)
        }
    }
}

@Composable
fun ToggleRow(title: String, sub: String?, value: Boolean, onChange: (Boolean) -> Unit) {
    val c = Nb.c
    Row(
        Modifier.fillMaxWidth().clickable { onChange(!value) }.padding(horizontal = 20.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, color = c.text, style = MaterialTheme.typography.bodyLarge)
            if (sub != null) Text(sub, color = c.textDim, style = MaterialTheme.typography.bodySmall)
        }
        Spacer(Modifier.width(12.dp))
        Switch(
            value, onChange,
            colors = SwitchDefaults.colors(
                checkedThumbColor = Color.White, checkedTrackColor = c.accent,
                uncheckedThumbColor = c.textDim, uncheckedTrackColor = c.surfaceHigh, uncheckedBorderColor = c.line,
            ),
        )
    }
}

/** Choix parmi plusieurs valeurs, sous forme de pastilles. */
@Composable
fun <T> ChipRow(options: List<Pair<T, String>>, selected: T, onSelect: (T) -> Unit) {
    val c = Nb.c
    androidx.compose.foundation.lazy.LazyRow(
        contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 20.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        modifier = Modifier.padding(bottom = 10.dp),
    ) {
        items(options.size) { i ->
            val (v, label) = options[i]
            val on = v == selected
            Box(
                Modifier
                    .clip(RoundedCornerShape(50))
                    .background(if (on) c.text else Color.Transparent)
                    .border(1.dp, if (on) c.text else c.line, RoundedCornerShape(50))
                    .clickable { onSelect(v) }
                    .padding(horizontal = 14.dp, vertical = 8.dp),
            ) {
                Text(label, color = if (on) c.bg else c.text, style = MaterialTheme.typography.labelMedium)
            }
        }
    }
}

/** Pastille ronde avec l'initiale du site (pas de favicon téléchargée : rapide et privé). */
@Composable
fun SiteBadge(url: String, size: Dp = 40.dp, private: Boolean = false, title: String? = null) {
    val c = Nb.c
    val source = title?.takeIf { it.isNotBlank() } ?: siteName(url)
    val letter = source.firstOrNull { it.isLetterOrDigit() }?.uppercaseChar()?.toString() ?: "•"
    Box(
        Modifier.size(size).clip(CircleShape).background(c.surfaceHigh)
            .border(1.dp, if (private) c.accent else c.line, CircleShape),
        contentAlignment = Alignment.Center,
    ) {
        Text(letter, color = c.text, fontFamily = FontFamily.Monospace, fontSize = (size.value * 0.4f).sp)
    }
}

/** Barre de progression en points, pleine largeur. */
@Composable
fun DotProgress(fraction: Float, modifier: Modifier = Modifier, on: Color = Nb.c.accent, off: Color = Nb.c.surfaceHigh, dotSize: Dp = 6.dp) {
    BoxWithConstraints(modifier.fillMaxWidth()) {
        val n = (maxWidth / (dotSize + 2.dp)).toInt().coerceIn(8, 80)
        DotBar(fraction, on, off, dots = n, dot = maxWidth / n)
    }
}

/** Petit message temporaire en bas de l'écran. */
@Composable
fun ToastHost(modifier: Modifier = Modifier) {
    val bridge = app.prompts
    val msg = bridge.toast
    val id = bridge.toastId
    LaunchedEffect(id) {
        if (msg != null) { delay(2600); bridge.clearToast(id) }
    }
    val c = Nb.c
    AnimatedVisibility(
        visible = msg != null,
        enter = fadeIn() + slideInVertically { it / 2 },
        exit = fadeOut() + slideOutVertically { it / 2 },
        modifier = modifier,
    ) {
        Box(
            Modifier
                .padding(horizontal = 24.dp)
                .clip(RoundedCornerShape(50))
                .background(if (c.dark) Color(0xFFF2F2F0) else Color(0xFF111111))
                .padding(horizontal = 18.dp, vertical = 11.dp),
        ) {
            Text(
                msg.orEmpty(), color = if (c.dark) Color.Black else Color.White,
                style = MaterialTheme.typography.bodyMedium, maxLines = 2, overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
fun OutlinePill(text: String, modifier: Modifier = Modifier, accent: Boolean = false, onClick: () -> Unit) {
    val c = Nb.c
    Box(
        modifier
            .clip(RoundedCornerShape(50))
            .background(if (accent) c.accent else Color.Transparent)
            .border(BorderStroke(1.dp, if (accent) c.accent else c.text), RoundedCornerShape(50))
            .clickable(onClick = onClick)
            .padding(horizontal = 18.dp, vertical = 10.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(text, color = if (accent) Color.White else c.text, style = MaterialTheme.typography.labelLarge)
    }
}

@Composable
fun EmptyState(title: String, sub: String) {
    val c = Nb.c
    BoxWithConstraints(Modifier.fillMaxWidth().padding(vertical = 40.dp, horizontal = 24.dp), contentAlignment = Alignment.Center) {
      val dot = minOf(4.dp, maxWidth / (title.length * 6 + 1).coerceAtLeast(1))
      Column(horizontalAlignment = Alignment.CenterHorizontally) {
        DotMatrixText(title, c.textFaint, dot = dot)
        Spacer(Modifier.height(14.dp))
        if (sub.isNotBlank()) Text(sub, color = c.textDim, style = MaterialTheme.typography.bodyMedium)
      }
    }
}

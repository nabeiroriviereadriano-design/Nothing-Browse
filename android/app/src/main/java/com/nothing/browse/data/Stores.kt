package com.nothing.browse.data

import android.content.Context
import androidx.compose.runtime.mutableStateListOf
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

data class HistoryEntry(val url: String, val title: String, val time: Long)
data class Bookmark(val url: String, val title: String, val time: Long, val pinned: Boolean)

/** Écriture JSON atomique, regroupée (une écriture max toutes les 800 ms). */
private class JsonFile(val file: File) {
    private val io = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var pending: Job? = null

    fun read(): JSONArray? = runCatching { JSONArray(file.readText()) }.getOrNull()

    fun cancel() { pending?.cancel() }

    fun saveLater(produce: () -> JSONArray) {
        val data = produce() // instantané pris sur le thread principal
        pending?.cancel()
        pending = io.launch {
            delay(800)
            val tmp = File(file.parentFile, file.name + ".tmp")
            tmp.writeText(data.toString())
            tmp.renameTo(file)
        }
    }
}

class HistoryStore(context: Context, fileName: String = "history.json") {
    private val file = File(context.filesDir, fileName)
    private val json = JsonFile(file)
    val items = mutableStateListOf<HistoryEntry>()

    init {
        json.read()?.let { a ->
            for (i in 0 until a.length()) {
                val o = a.getJSONObject(i)
                items += HistoryEntry(o.getString("u"), o.optString("t"), o.optLong("d"))
            }
        }
    }

    fun add(url: String, title: String?) {
        if (!url.startsWith("http")) return
        val idx = items.indexOfFirst { it.url == url }
        val old = if (idx >= 0) items.removeAt(idx) else null
        items.add(0, HistoryEntry(url, title?.takeIf { it.isNotBlank() } ?: old?.title ?: "", System.currentTimeMillis()))
        while (items.size > MAX) items.removeAt(items.lastIndex)
        persist()
    }

    fun updateTitle(url: String, title: String) {
        val idx = items.indexOfFirst { it.url == url }
        if (idx >= 0 && title.isNotBlank() && items[idx].title != title) {
            items[idx] = items[idx].copy(title = title); persist()
        }
    }

    fun remove(e: HistoryEntry) { items.remove(e); persist() }

    /** Ajoute les visites d'une sauvegarde (les plus récentes gardées). */
    fun merge(a: JSONArray) {
        val seen = items.mapTo(HashSet()) { it.url }
        for (i in 0 until a.length()) {
            val o = a.getJSONObject(i)
            val u = o.optString("u")
            if (u.isNotBlank() && seen.add(u)) items += HistoryEntry(u, o.optString("t"), o.optLong("d"))
        }
        val sorted = items.sortedByDescending { it.time }.take(MAX)
        items.clear(); items.addAll(sorted)
        persist()
    }
    fun wipe() { items.clear(); json.cancel(); file.delete() }
    fun clear() { items.clear(); persist() }

    fun search(q: String, limit: Int = 8): List<HistoryEntry> {
        if (q.isBlank()) return emptyList()
        val s = q.lowercase()
        return items.asSequence().filter { it.url.lowercase().contains(s) || it.title.lowercase().contains(s) }.take(limit).toList()
    }

    private fun persist() = json.saveLater {
        JSONArray().apply { items.forEach { put(JSONObject().put("u", it.url).put("t", it.title).put("d", it.time)) } }
    }

    companion object { const val MAX = 3000 }
}

class BookmarkStore(context: Context, fileName: String = "bookmarks.json") {
    private val file = File(context.filesDir, fileName)
    private val json = JsonFile(file)
    val items = mutableStateListOf<Bookmark>()

    init {
        val a = json.read()
        if (a == null) {
            // Raccourcis de départ sur l'accueil.
            val now = System.currentTimeMillis()
            items += Bookmark("https://m.youtube.com/", "YouTube", now, true)
            items += Bookmark("https://fr.wikipedia.org/", "Wikipédia", now, true)
            items += Bookmark("https://www.reddit.com/", "Reddit", now, true)
            items += Bookmark("https://addons.mozilla.org/fr/android/", "Extensions", now, true)
            persist()
        } else for (i in 0 until a.length()) {
            val o = a.getJSONObject(i)
            items += Bookmark(o.getString("u"), o.optString("t"), o.optLong("d"), o.optBoolean("p"))
        }
    }

    fun isBookmarked(url: String) = items.any { it.url == url }

    fun toggle(url: String, title: String) {
        val i = items.indexOfFirst { it.url == url }
        if (i >= 0) items.removeAt(i) else items.add(0, Bookmark(url, title.ifBlank { url }, System.currentTimeMillis(), false))
        persist()
    }

    fun setPinned(b: Bookmark, pinned: Boolean) {
        val i = items.indexOf(b)
        if (i >= 0) { items[i] = b.copy(pinned = pinned); persist() }
    }

    fun rename(b: Bookmark, title: String) {
        val i = items.indexOf(b)
        if (i >= 0) { items[i] = b.copy(title = title); persist() }
    }

    fun remove(b: Bookmark) { items.remove(b); persist() }

    /** Ajoute les favoris d'une sauvegarde absents d'ici. */
    fun merge(a: JSONArray) {
        val seen = items.mapTo(HashSet()) { it.url }
        for (i in 0 until a.length()) {
            val o = a.getJSONObject(i)
            val u = o.optString("u")
            if (u.isNotBlank() && seen.add(u)) items += Bookmark(u, o.optString("t"), o.optLong("d"), o.optBoolean("p"))
        }
        persist()
    }
    fun wipe() { items.clear(); json.cancel(); file.delete() }

    fun search(q: String, limit: Int = 5): List<Bookmark> {
        if (q.isBlank()) return emptyList()
        val s = q.lowercase()
        return items.filter { it.url.lowercase().contains(s) || it.title.lowercase().contains(s) }.take(limit)
    }

    private fun persist() = json.saveLater {
        JSONArray().apply { items.forEach { put(JSONObject().put("u", it.url).put("t", it.title).put("d", it.time).put("p", it.pinned)) } }
    }
}

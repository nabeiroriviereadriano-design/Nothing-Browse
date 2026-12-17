package com.nothing.browse.download

import org.json.JSONObject
import java.util.Locale

/** Une qualité proposée à l'utilisateur. */
data class QualityOption(
    val key: String,
    val label: String,
    val detail: String,
    val height: Int?,
    /** Sélecteur yt-dlp (-f). */
    val format: String,
    /** mp3 / m4a pour une extraction audio, sinon null. */
    val audioFormat: String? = null,
    val size: Long? = null,
) {
    val audioOnly get() = audioFormat != null
}

/** Sous-titres proposés par le site ([auto] : générés automatiquement). */
data class SubTrack(val lang: String, val label: String, val auto: Boolean)

data class MediaInfo(
    val sourceUrl: String,
    val referer: String?,
    val title: String,
    val thumbnail: String?,
    val duration: Double?,
    val extractor: String,
    val isLive: Boolean,
    val options: List<QualityOption>,
    val subtitles: List<SubTrack> = emptyList(),
)

private data class Fmt(
    val id: String,
    val ext: String,
    val height: Int,
    val vcodec: String?,
    val acodec: String?,
    val size: Long?,
    val tbr: Double,
    val fps: Double,
) {
    val hasVideo get() = vcodec != "none" && (height > 0 || vcodec != null)
    val audioOnly get() = vcodec == "none" && acodec != null && acodec != "none"
}

object MediaParser {

    fun parse(root: JSONObject, sourceUrl: String, referer: String?): MediaInfo {
        var o = root
        if (o.optString("_type") == "playlist") o = o.optJSONArray("entries")?.optJSONObject(0) ?: o
        val duration = o.optDouble("duration").takeIf { !it.isNaN() && it > 0 }
        val arr = o.optJSONArray("formats")
        val fmts = ArrayList<Fmt>()
        if (arr != null) for (i in 0 until arr.length()) {
            val f = arr.optJSONObject(i) ?: continue
            val proto = f.optString("protocol")
            if (proto.startsWith("mhtml")) continue // planches de miniatures
            if (f.optString("format_note").contains("storyboard", true)) continue
            val tbr = f.optDouble("tbr").takeIf { !it.isNaN() } ?: 0.0
            val size = f.optLong("filesize").takeIf { it > 0 }
                ?: f.optLong("filesize_approx").takeIf { it > 0 }
                ?: if (tbr > 0 && duration != null) (tbr * 1000 / 8 * duration).toLong() else null
            fmts += Fmt(
                id = f.optString("format_id"),
                ext = f.optString("ext"),
                height = f.optInt("height", 0),
                vcodec = f.optString("vcodec").ifBlank { null }.takeIf { !f.isNull("vcodec") },
                acodec = f.optString("acodec").ifBlank { null }.takeIf { !f.isNull("acodec") },
                size = size,
                tbr = tbr,
                fps = f.optDouble("fps").takeIf { !it.isNaN() } ?: 0.0,
            )
        }
        if (fmts.isEmpty() && o.has("url")) {
            // Une seule source directe, sans liste de formats.
            fmts += Fmt(
                o.optString("format_id", "0"), o.optString("ext"), o.optInt("height", 0),
                o.optString("vcodec").ifBlank { null }, o.optString("acodec").ifBlank { null },
                o.optLong("filesize").takeIf { it > 0 }, 0.0, 0.0,
            )
        }

        val options = ArrayList<QualityOption>()
        val bestAudio = fmts.filter { it.audioOnly }.maxByOrNull { it.tbr }
        val videos = fmts.filter { it.hasVideo && it.height > 0 }
        val heights = videos.map { it.height }.distinct().sortedDescending()

        if (heights.isNotEmpty()) {
            val top = videos.filter { it.height == heights.first() }.maxByOrNull { it.tbr }
            options += QualityOption(
                "best", "Meilleure", sizeLabel(estimate(top, bestAudio)) + "${heights.first()}p",
                heights.first(), "bv*+ba/b", size = estimate(top, bestAudio),
            )
            for (h in heights) {
                val c = videos.filter { it.height == h }
                val pick = c.firstOrNull { it.vcodec?.startsWith("avc") == true || it.vcodec?.startsWith("h264") == true }
                    ?: c.maxByOrNull { it.tbr }
                val fps = c.maxOf { it.fps }.toInt()
                val size = estimate(pick, bestAudio)
                val codec = codecName(pick?.vcodec)
                options += QualityOption(
                    key = "h$h",
                    label = "${h}p" + if (fps > 30) fps.toString() else "",
                    detail = listOfNotNull(sizeLabel(size).removeSuffix(" · ").ifBlank { null }, codec).joinToString(" · "),
                    height = h,
                    format = "bv*[height=$h]+ba/b[height=$h]/bv*[height<=$h]+ba/b[height<=$h]/b",
                    size = size,
                )
            }
        } else if (fmts.any { !it.audioOnly }) {
            val f = fmts.filter { !it.audioOnly }.maxByOrNull { it.size ?: 0L }
            options += QualityOption(
                "orig", "Original", listOfNotNull(f?.ext?.uppercase()?.ifBlank { null }, f?.size?.let { formatBytes(it) }).joinToString(" · "),
                null, "b/bv*+ba", size = f?.size,
            )
        }
        if (bestAudio != null || fmts.any { it.acodec != null && it.acodec != "none" }) {
            val s = bestAudio?.size
            options += QualityOption("mp3", "Audio MP3", listOfNotNull(s?.let { "~" + formatBytes(it) }, "320 kb/s max").joinToString(" · "), null, "ba/b", "mp3", s)
            options += QualityOption("m4a", "Audio M4A", listOfNotNull(s?.let { "~" + formatBytes(it) }, "sans perte").joinToString(" · "), null, "ba[ext=m4a]/ba/b", "m4a", s)
        }

        return MediaInfo(
            subtitles = parseSubs(o),
            sourceUrl = sourceUrl,
            referer = referer,
            title = o.optString("title").ifBlank { o.optString("id").ifBlank { "Vidéo" } },
            thumbnail = o.optString("thumbnail").ifBlank { null },
            duration = duration,
            extractor = o.optString("extractor_key").ifBlank { o.optString("extractor") },
            isLive = o.optBoolean("is_live", false),
            options = options,
        )
    }

    private val IGNORED_SUBS = setOf("live_chat", "danmaku", "rechat", "comments")

    /** Langue lisible en français : « fr » → « Français », « en-orig » → « Anglais (original) ». */
    fun langLabel(code: String): String {
        val orig = code.endsWith("-orig")
        val tag = code.removeSuffix("-orig")
        val l = Locale.forLanguageTag(tag)
        val name = l.getDisplayName(Locale.FRENCH).ifBlank { tag }.replaceFirstChar { it.titlecase(Locale.FRENCH) }
        return if (orig) "$name (original)" else name
    }

    private fun parseSubs(o: JSONObject): List<SubTrack> {
        val user = Locale.getDefault().language
        fun base(k: String) = k.removeSuffix("-orig").substringBefore('-').lowercase()
        val manual = ArrayList<SubTrack>()
        o.optJSONObject("subtitles")?.let { subs ->
            subs.keys().forEach { k -> if (k !in IGNORED_SUBS && (subs.optJSONArray(k)?.length() ?: 0) > 0) manual += SubTrack(k, langLabel(k), false) }
        }
        val auto = ArrayList<SubTrack>()
        o.optJSONObject("automatic_captions")?.let { subs ->
            // Des dizaines de traductions automatiques : on garde l'original, le français et l'anglais.
            subs.keys().forEach { k ->
                if (k in IGNORED_SUBS || (subs.optJSONArray(k)?.length() ?: 0) == 0) return@forEach
                val keep = k.endsWith("-orig") || base(k) == user || base(k) == "en" || base(k) == "fr"
                if (keep && manual.none { it.lang == k }) auto += SubTrack(k, langLabel(k) + " · auto", true)
            }
        }
        val order = compareBy<SubTrack> { if (base(it.lang) == user) 0 else if (base(it.lang) == "en") 1 else 2 }.thenBy { it.label }
        return manual.sortedWith(order).take(14) + auto.sortedWith(order).take(4)
    }

    private fun estimate(v: Fmt?, a: Fmt?): Long? {
        val vs = v?.size ?: return null
        val needsAudio = v.acodec == null || v.acodec == "none"
        return vs + if (needsAudio) (a?.size ?: 0L) else 0L
    }

    private fun sizeLabel(s: Long?): String = if (s == null) "" else "~" + formatBytes(s) + " · "

    private fun codecName(c: String?): String? = when {
        c == null -> null
        c.startsWith("avc") || c.startsWith("h264") -> "H.264"
        c.startsWith("vp09") || c.startsWith("vp9") -> "VP9"
        c.startsWith("av01") -> "AV1"
        c.startsWith("hev") || c.startsWith("hvc") || c.startsWith("h265") -> "H.265"
        else -> null
    }
}

fun formatBytes(b: Long): String {
    if (b < 1024) return "$b o"
    val units = listOf("Ko", "Mo", "Go", "To")
    var v = b / 1024.0
    var i = 0
    while (v >= 1024 && i < units.lastIndex) { v /= 1024; i++ }
    return if (v >= 100) "%.0f %s".format(v, units[i]) else "%.1f %s".format(v, units[i]).replace('.', ',')
}

fun formatDuration(sec: Double?): String {
    if (sec == null) return ""
    val s = sec.toLong()
    val h = s / 3600; val m = (s % 3600) / 60; val r = s % 60
    return if (h > 0) "%d:%02d:%02d".format(h, m, r) else "%d:%02d".format(m, r)
}

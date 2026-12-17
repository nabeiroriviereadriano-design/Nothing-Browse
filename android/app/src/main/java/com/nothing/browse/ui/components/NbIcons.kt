package com.nothing.browse.ui.components

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.addPathNodes
import androidx.compose.ui.unit.dp

/** Pictogrammes au trait fin, géométriques (style Nothing OS). */
object NbIcons {
    private fun stroke(name: String, d: String, w: Float = 1.6f): ImageVector =
        ImageVector.Builder(name, 24.dp, 24.dp, 24f, 24f)
            .addPath(
                pathData = addPathNodes(d),
                fill = null,
                stroke = SolidColor(Color.Black),
                strokeLineWidth = w,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round,
            ).build()

    private fun filled(name: String, d: String): ImageVector =
        ImageVector.Builder(name, 24.dp, 24.dp, 24f, 24f)
            .addPath(pathData = addPathNodes(d), fill = SolidColor(Color.Black))
            .build()

    private fun circle(cx: Float, cy: Float, r: Float) =
        "M${cx + r},$cy A$r,$r 0 1,1 ${cx - r},$cy A$r,$r 0 1,1 ${cx + r},${cy}Z "

    val Back by lazy { stroke("back", "M15,5 L8,12 L15,19") }
    val Forward by lazy { stroke("forward", "M9,5 L16,12 L9,19") }
    val Reload by lazy { stroke("reload", "M19,12 A7,7 0 1,1 16.6,6.7 M17.2,3.2 L17.2,7.3 L13.1,7.3") }
    val Close by lazy { stroke("close", "M6.5,6.5 L17.5,17.5 M17.5,6.5 L6.5,17.5") }
    val Download by lazy { stroke("download", "M12,4 L12,15 M7,10.5 L12,15.5 L17,10.5 M5,19.5 L19,19.5") }
    val More by lazy { filled("more", circle(12f, 5f, 1.7f) + circle(12f, 12f, 1.7f) + circle(12f, 19f, 1.7f)) }
    val Home by lazy { stroke("home", "M4,11 L12,4 L20,11 M6.5,9 L6.5,20 L17.5,20 L17.5,9") }
    val Bookmark by lazy { stroke("bookmark", "M7,4 L17,4 L17,20 L12,16 L7,20 Z") }
    val BookmarkOn by lazy { filled("bookmarkOn", "M7,4 L17,4 L17,20 L12,16 L7,20 Z") }
    val History by lazy { stroke("history", circle(12f, 12f, 8f) + "M12,7.5 L12,12 L15,14") }
    val Extension by lazy { stroke("ext", "M5,8 L8.5,8 A2,2 0 1,1 12.5,8 L16,8 L16,11.5 A2,2 0 1,1 16,15.5 L16,19 L5,19 Z") }
    val Settings by lazy {
        stroke(
            "settings",
            circle(12f, 12f, 3f) + "M12,3 L12,5.5 M12,18.5 L12,21 M3,12 L5.5,12 M18.5,12 L21,12 " +
                "M5.6,5.6 L7.4,7.4 M16.6,16.6 L18.4,18.4 M5.6,18.4 L7.4,16.6 M16.6,7.4 L18.4,5.6",
        )
    }
    val Private by lazy {
        stroke("private", "M3,11 L21,11 M6.5,11 L8,6 L16,6 L17.5,11 " + circle(7.5f, 16f, 2.5f) + circle(16.5f, 16f, 2.5f) + "M10,16 L14,16")
    }
    val Desktop by lazy { stroke("desktop", "M4,5 L20,5 L20,16 L4,16 Z M9,20 L15,20 M12,16 L12,20") }
    val Share by lazy {
        stroke("share", "M8.3,10.8 L15.7,6.7 M8.3,13.2 L15.7,17.3 " + circle(6f, 12f, 2.5f) + circle(18f, 5.5f, 2.5f) + circle(18f, 18.5f, 2.5f))
    }
    val Search by lazy { stroke("search", circle(10.5f, 10.5f, 5.5f) + "M14.5,14.5 L19.5,19.5") }
    val Copy by lazy { stroke("copy", "M8,8 L19,8 L19,19 L8,19 Z M5,15.5 L5,5 L15.5,5") }
    val OpenNew by lazy { stroke("open", "M14,4 L20,4 L20,10 M20,4 L11,13 M18,14 L18,20 L4,20 L4,6 L10,6") }
    val Lock by lazy { stroke("lock", "M6,11 L18,11 L18,20 L6,20 Z M8.5,11 L8.5,8 A3.5,3.5 0 0,1 15.5,8 L15.5,11") }
    val Unlock by lazy { stroke("unlock", "M6,11 L18,11 L18,20 L6,20 Z M8.5,11 L8.5,8 A3.5,3.5 0 0,1 15.2,6.5") }
    val Plus by lazy { stroke("plus", "M12,5 L12,19 M5,12 L19,12") }
    val Trash by lazy { stroke("trash", "M5,7 L19,7 M10,7 L10,4.5 L14,4.5 L14,7 M7,7 L8,20 L16,20 L17,7") }
    val Check by lazy { stroke("check", "M5,12.5 L10,17.5 L19,7") }
    val Video by lazy { stroke("video", "M4,6.5 L15,6.5 L15,17.5 L4,17.5 Z M15,10.5 L20,7.5 L20,16.5 L15,13.5") }
    val Music by lazy {
        stroke("music", circle(6.5f, 18f, 2.5f) + "M9,18 L9,5.5 L19,3.5 L19,15.5 " + circle(16.5f, 15.5f, 2.5f))
    }
    val File by lazy { stroke("file", "M6,3 L14,3 L18,7 L18,21 L6,21 Z M14,3 L14,7 L18,7") }
    val Globe by lazy {
        stroke("globe", circle(12f, 12f, 8f) + "M4,12 L20,12 M12,4 C15.5,7 15.5,17 12,20 M12,4 C8.5,7 8.5,17 12,20")
    }
    val ArrowUpLeft by lazy { stroke("insert", "M17,17 L7,7 M7,14 L7,7 L14,7") }
    val Edit by lazy { stroke("edit", "M4,20 L8,20 L19,9 L15,5 L4,16 Z") }
    val Pin by lazy { stroke("pin", "M9,4 L15,4 L14,10 L17,13 L7,13 L10,10 Z M12,13 L12,20") }
    val Stop by lazy { stroke("stop", "M7,7 L17,7 L17,17 L7,17 Z") }
    val Info by lazy { stroke("info", circle(12f, 12f, 8.5f) + "M12,11 L12,16.5 M12,7.6 L12,7.7", 1.8f) }
    val Update by lazy { stroke("update", "M12,20 L12,8 M7,12.5 L12,7.5 L17,12.5 M5,4.5 L19,4.5") }
    val Text by lazy { stroke("text", "M5,6 L19,6 M12,6 L12,19 M9,19 L15,19") }
    val Vault by lazy {
        stroke("vault", "M5,4 L19,4 L19,18 L5,18 Z M7,18 L7,20 M17,18 L17,20 " + circle(12f, 11f, 3.2f) + "M12,11 L14.2,8.8")
    }
    val Fingerprint by lazy {
        stroke(
            "fingerprint",
            "M7,6.5 A7,7 0 0,1 17,6.5 M5.2,10.5 A7,7 0 0,1 18.8,10.5 M8,19 C7,16.5 7,14.5 7.6,12.8 A4.5,4.5 0 0,1 16.4,12.8 " +
                "C17,14.5 16.8,16.8 16,19 M10.5,20 C9.8,17.8 9.6,15.6 10.3,13.9 A1.8,1.8 0 0,1 13.7,13.9 C14.3,15.6 14,18 13.3,20.5",
        )
    }
    val Backspace by lazy { stroke("backspace", "M8,6 L20,6 L20,18 L8,18 L3,12 Z M11,9.5 L16,14.5 M16,9.5 L11,14.5") }
    val Exit by lazy { stroke("exit", "M10,5 L5,5 L5,19 L10,19 M14,8 L18,12 L14,16 M18,12 L9,12") }
    val Gallery by lazy {
        stroke("gallery", "M4,5 L20,5 L20,19 L4,19 Z M4,16 L9,11 L13,15 L15.5,12.5 L20,17 " + circle(15.5f, 8.8f, 1.5f))
    }
    val Phone by lazy { stroke("phone", "M7.5,3 L16.5,3 L16.5,21 L7.5,21 Z M11,18 L13,18") }
    val Play by lazy { filled("play", "M8,5 L19,12 L8,19 Z") }
    val Pause by lazy { filled("pause", "M7,5 L10.5,5 L10.5,19 L7,19 Z M13.5,5 L17,5 L17,19 L13.5,19 Z") }
    val Translate by lazy {
        stroke(
            "translate",
            "M4,5 L12,5 M8,3 L8,5 M10.5,5 C10,9 7.5,12 4.5,13.5 M6.5,8.5 C7.5,10.5 9.5,12 11.5,13 " +
                "M13,21 L16.5,12 L20,21 M14.2,18 L18.8,18",
        )
    }
    val Key by lazy { stroke("key", circle(7.5f, 12f, 3.5f) + "M11,12 L20.5,12 M17.5,12 L17.5,15 M20.5,12 L20.5,14.5") }
    val Scissors by lazy { stroke("scissors", circle(6.5f, 7f, 2.5f) + circle(6.5f, 17f, 2.5f) + "M8.6,8.4 L19.5,16.5 M8.6,15.6 L19.5,7.5") }
    val Pip by lazy { stroke("pip", "M3,5 L21,5 L21,19 L3,19 Z M12,12 L18.5,12 L18.5,16.5 L12,16.5 Z") }
    val Subtitles by lazy { stroke("cc", "M3,6 L21,6 L21,18 L3,18 Z M6,14.5 L10,14.5 M12,14.5 L18,14.5 M6,11 L13,11 M15,11 L18,11") }
    val Speed by lazy { stroke("speed", "M4,17 A8,8 0 1,1 20,17 M12,13 L16,8.5 " + circle(12f, 13f, 1f)) }
    val Archive by lazy { stroke("archive", "M4,5 L20,5 L20,9 L4,9 Z M5.5,9 L5.5,19 L18.5,19 L18.5,9 M10,13 L14,13") }
    val Compress by lazy { stroke("compress", "M8,3.5 L8,8 L3.5,8 M16,3.5 L16,8 L20.5,8 M8,20.5 L8,16 L3.5,16 M16,20.5 L16,16 L20.5,16") }
    val Eye by lazy {
        stroke("eye", "M2.5,12 C5,7 9,5 12,5 C15,5 19,7 21.5,12 C19,17 15,19 12,19 C9,19 5,17 2.5,12 Z " + circle(12f, 12f, 3f))
    }
    val EyeOff by lazy {
        stroke("eyeOff", "M2.5,12 C5,7 9,5 12,5 C15,5 19,7 21.5,12 C19,17 15,19 12,19 C9,19 5,17 2.5,12 Z M4,4 L20,20")
    }
    val Grid by lazy { stroke("grid", "M5,5 L10.5,5 L10.5,10.5 L5,10.5 Z M13.5,5 L19,5 L19,10.5 L13.5,10.5 Z M5,13.5 L10.5,13.5 L10.5,19 L5,19 Z M13.5,13.5 L19,13.5 L19,19 L13.5,19 Z") }
}

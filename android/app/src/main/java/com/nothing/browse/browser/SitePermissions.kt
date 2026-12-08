package com.nothing.browse.browser

import com.nothing.browse.NothingBrowseApp
import org.mozilla.geckoview.GeckoResult
import org.mozilla.geckoview.GeckoSession
import org.mozilla.geckoview.GeckoSession.PermissionDelegate
import org.mozilla.geckoview.GeckoSession.PermissionDelegate.ContentPermission

/** Autorisations demandées par les sites (position, caméra, micro…). */
class SitePermissions(private val app: NothingBrowseApp, private val tab: Tab?) : PermissionDelegate {

    override fun onAndroidPermissionsRequest(
        session: GeckoSession,
        permissions: Array<String>?,
        callback: PermissionDelegate.Callback,
    ) {
        if (permissions.isNullOrEmpty()) { callback.grant(); return }
        val ask = ActivityBridge.requestPermissions
        if (ask == null) { callback.reject(); return }
        ask(permissions) { ok -> if (ok) callback.grant() else callback.reject() }
    }

    override fun onContentPermissionRequest(session: GeckoSession, perm: ContentPermission): GeckoResult<Int>? {
        val host = hostOf(perm.uri).ifBlank { "Ce site" }
        return when (perm.permission) {
            // Lecture auto des vidéos, stockage persistant et DRM de lecture : autorisés.
            PermissionDelegate.PERMISSION_AUTOPLAY_AUDIBLE,
            PermissionDelegate.PERMISSION_AUTOPLAY_INAUDIBLE,
            PermissionDelegate.PERMISSION_PERSISTENT_STORAGE,
            PermissionDelegate.PERMISSION_MEDIA_KEY_SYSTEM_ACCESS -> GeckoResult.fromValue(ContentPermission.VALUE_ALLOW)
            PermissionDelegate.PERMISSION_GEOLOCATION -> ask(host, "souhaite connaître votre position.")
            PermissionDelegate.PERMISSION_STORAGE_ACCESS ->
                ask(host, "souhaite utiliser ses cookies sur ${hostOf(perm.thirdPartyOrigin).ifBlank { "un autre site" }} (connexion).")
            PermissionDelegate.PERMISSION_XR -> ask(host, "souhaite utiliser la réalité virtuelle.")
            PermissionDelegate.PERMISSION_LOCAL_NETWORK_ACCESS,
            PermissionDelegate.PERMISSION_LOCAL_DEVICE_ACCESS -> ask(host, "souhaite accéder aux appareils de votre réseau local.")
            PermissionDelegate.PERMISSION_DESKTOP_NOTIFICATION -> GeckoResult.fromValue(ContentPermission.VALUE_DENY)
            PermissionDelegate.PERMISSION_TRACKING -> null
            else -> GeckoResult.fromValue(ContentPermission.VALUE_DENY)
        }
    }

    override fun onMediaPermissionRequest(
        session: GeckoSession,
        uri: String,
        video: Array<PermissionDelegate.MediaSource>?,
        audio: Array<PermissionDelegate.MediaSource>?,
        callback: PermissionDelegate.MediaCallback,
    ) {
        val what = when {
            !video.isNullOrEmpty() && !audio.isNullOrEmpty() -> "la caméra et le micro"
            !video.isNullOrEmpty() -> "la caméra"
            else -> "le micro"
        }
        app.prompts.show(
            UiPrompt.Confirm(hostOf(uri).ifBlank { "Ce site" }, "souhaite utiliser $what.", "Autoriser", "Refuser") { ok ->
                if (ok == true) callback.grant(video?.firstOrNull(), audio?.firstOrNull()) else callback.reject()
            }
        )
    }

    private fun ask(host: String, text: String): GeckoResult<Int> {
        val r = GeckoResult<Int>()
        val p = UiPrompt.Confirm(host, text, "Autoriser", "Refuser") { ok ->
            r.complete(if (ok == true) ContentPermission.VALUE_ALLOW else ContentPermission.VALUE_DENY)
        }
        p.onCancelled = { r.complete(ContentPermission.VALUE_DENY) }
        app.prompts.show(p)
        return r
    }
}

package com.nothing.browse.data

import android.content.Context
import android.os.SystemClock
import android.util.Base64
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import java.security.MessageDigest
import java.security.SecureRandom
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.PBEKeySpec

enum class LockType { PIN, PASSWORD }

/**
 * Verrou de l'espace secret : code PIN ou mot de passe (empreinte PBKDF2 salée, jamais
 * le code lui-même), empreinte digitale en option, verrouillage automatique et
 * temporisation après plusieurs erreurs. Aucun compte : un code oublié ne se récupère pas.
 */
class SecretVault(context: Context) {
    private val sp = context.getSharedPreferences("secret_vault", Context.MODE_PRIVATE)

    /** Écran de verrouillage affiché. */
    var showLock by mutableStateOf(false)
    /** Assistant de création affiché. */
    var showSetup by mutableStateOf(false)
    /** Réglages de l'espace secret affichés. */
    var showSettings by mutableStateOf(false)
    var unlocked by mutableStateOf(false)
        private set

    var configuredState by mutableStateOf(sp.contains(KEY_HASH))
        private set
    val configured: Boolean get() = configuredState

    var lockType: LockType
        get() = runCatching { LockType.valueOf(sp.getString("type", "PIN")!!) }.getOrDefault(LockType.PIN)
        private set(v) = sp.edit().putString("type", v.name).apply()

    var biometric by mutableStateOf(sp.getBoolean("biometric", false))
        private set

    /** Délai avant verrouillage une fois l'appli quittée (0 = immédiat). */
    var autoLockMs by mutableStateOf(sp.getLong("autolock", 0L))
        private set

    /** Entrée « Espace secret » masquée du menu (accès : appui long sur l'horloge). */
    var hideEntry by mutableStateOf(sp.getBoolean("hide", false))
        private set

    private var backgroundAt = 0L

    fun changeBiometric(on: Boolean) { biometric = on; sp.edit().putBoolean("biometric", on).apply() }
    fun setAutoLock(ms: Long) { autoLockMs = ms; sp.edit().putLong("autolock", ms).apply() }
    fun changeHideEntry(on: Boolean) { hideEntry = on; sp.edit().putBoolean("hide", on).apply() }

    fun setup(type: LockType, secret: String, useBiometric: Boolean) {
        val salt = ByteArray(16).also { SecureRandom().nextBytes(it) }
        sp.edit()
            .putString(KEY_SALT, Base64.encodeToString(salt, Base64.NO_WRAP))
            .putString(KEY_HASH, Base64.encodeToString(derive(secret, salt), Base64.NO_WRAP))
            .putString("type", type.name)
            .putInt("pin_len", if (type == LockType.PIN) secret.length else 0)
            .putBoolean("biometric", useBiometric)
            .putInt("fails", 0)
            .apply()
        biometric = useBiometric
        configuredState = true
    }

    /** Vérifie le code ; gère la temporisation après 5 erreurs (30 s, puis double). */
    fun check(secret: String): Boolean {
        if (lockoutRemainingMs() > 0) return false
        val salt = Base64.decode(sp.getString(KEY_SALT, "") ?: "", Base64.NO_WRAP)
        val expected = Base64.decode(sp.getString(KEY_HASH, "") ?: "", Base64.NO_WRAP)
        val ok = expected.isNotEmpty() && MessageDigest.isEqual(derive(secret, salt), expected)
        if (ok) {
            sp.edit().putInt("fails", 0).putLong("lock_until", 0L).apply()
        } else {
            val fails = sp.getInt("fails", 0) + 1
            val e = sp.edit().putInt("fails", fails)
            if (fails >= 5) {
                val wait = 30_000L shl (fails - 5).coerceAtMost(6)
                e.putLong("lock_until", System.currentTimeMillis() + wait)
            }
            e.apply()
        }
        return ok
    }

    fun failures(): Int = sp.getInt("fails", 0)

    /** Longueur du code PIN (validation automatique dès le dernier chiffre). */
    val pinLength: Int get() = sp.getInt("pin_len", 0)

    /** Déverrouillage par empreinte réussi : remet le compteur d'erreurs à zéro. */
    fun biometricOk() { sp.edit().putInt("fails", 0).putLong("lock_until", 0L).apply() }

    fun lockoutRemainingMs(): Long =
        (sp.getLong("lock_until", 0L) - System.currentTimeMillis()).coerceAtLeast(0L)

    fun markUnlocked() {
        unlocked = true
        showLock = false
    }

    fun lock() {
        unlocked = false
    }

    fun onBackground() {
        backgroundAt = SystemClock.elapsedRealtime()
        if (unlocked && autoLockMs == 0L) lock()
    }

    /** true si l'espace vient d'être verrouillé (délai dépassé). */
    fun onForeground(): Boolean {
        if (unlocked && SystemClock.elapsedRealtime() - backgroundAt >= autoLockMs && backgroundAt > 0) {
            lock(); return true
        }
        return false
    }

    /** Oublie le code et les réglages (l'effacement des données est fait par l'appli). */
    fun reset() {
        sp.edit().clear().apply()
        unlocked = false
        biometric = false
        autoLockMs = 0L
        hideEntry = false
        configuredState = false
    }

    /** Code (empreinte PBKDF2, jamais le code lui-même) et réglages, pour la sauvegarde chiffrée. */
    fun exportState(): org.json.JSONObject {
        val o = org.json.JSONObject()
        sp.all.forEach { (k, v) -> if (k != "fails" && k != "lock_until" && v != null) o.put(k, v) }
        return o
    }

    /** Recrée l'espace secret d'une sauvegarde (seulement s'il n'en existe pas ici). */
    fun importState(o: org.json.JSONObject) {
        if (configured || !o.has(KEY_HASH)) return
        val e = sp.edit()
        o.keys().forEach { k ->
            when (val v = o.get(k)) {
                is Boolean -> e.putBoolean(k, v)
                is Int -> if (k == "autolock") e.putLong(k, v.toLong()) else e.putInt(k, v)
                is Long -> e.putLong(k, v)
                is String -> e.putString(k, v)
            }
        }
        e.commit()
        biometric = sp.getBoolean("biometric", false)
        autoLockMs = sp.getLong("autolock", 0L)
        hideEntry = sp.getBoolean("hide", false)
        configuredState = sp.contains(KEY_HASH)
    }

    private fun derive(secret: String, salt: ByteArray): ByteArray {
        val spec = PBEKeySpec(secret.toCharArray(), salt, 120_000, 256)
        return try {
            SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded
        } finally {
            spec.clearPassword()
        }
    }

    companion object {
        private const val KEY_HASH = "hash"
        private const val KEY_SALT = "salt"
    }
}

package fr.ardoise.app.data

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.io.File
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/** Small key/value store encrypted with an AES-GCM key held by the Android Keystore. */
class SecureStore(context: Context) {
    private val prefs = context.getSharedPreferences("secure_store" + Profiles.suffix(context), Context.MODE_PRIVATE)
    private val alias = "ardoise_master_key"

    private fun key(): SecretKey {
        val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (ks.getEntry(alias, null) as? KeyStore.SecretKeyEntry)?.let { return it.secretKey }
        val gen = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        gen.init(
            KeyGenParameterSpec.Builder(alias, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .build()
        )
        return gen.generateKey()
    }

    fun put(name: String, value: String?) {
        if (value == null) {
            prefs.edit().remove(name).apply(); return
        }
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, key())
        val enc = cipher.doFinal(value.toByteArray(Charsets.UTF_8))
        val packed = Base64.encodeToString(cipher.iv, Base64.NO_WRAP) + ":" + Base64.encodeToString(enc, Base64.NO_WRAP)
        prefs.edit().putString(name, packed).apply()
    }

    fun get(name: String): String? {
        val packed = prefs.getString(name, null) ?: return null
        return runCatching {
            val (iv, enc) = packed.split(":").map { Base64.decode(it, Base64.NO_WRAP) }
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, iv))
            String(cipher.doFinal(enc), Charsets.UTF_8)
        }.onFailure { android.util.Log.w("Ardoise", "secure read failed for $name: ${it.javaClass.simpleName}") }.getOrNull()
    }

    fun clear() = prefs.edit().clear().apply()
}

/** Raw JSON responses kept on disk so the app keeps working offline. */
class DiskCache(context: Context) {
    private val dir = File(context.filesDir, "ed_cache" + Profiles.suffix(context)).apply { mkdirs() }

    private fun file(key: String) = File(dir, key.replace(Regex("[^A-Za-z0-9_.-]"), "_") + ".json")

    fun put(key: String, value: String) = runCatching { file(key).writeText(value) }

    fun get(key: String): Pair<String, Long>? {
        val f = file(key)
        return if (f.exists()) runCatching { f.readText() to f.lastModified() }.getOrNull() else null
    }

    fun clear() {
        dir.listFiles()?.forEach { it.delete() }
    }
}

enum class ThemeMode { SYSTEM, LIGHT, DARK }

/** AI server reached through the Ardoise website: HTTPS from the phone, relayed to the llama.cpp server. */
const val DEFAULT_AI_URL = "https://ardoise-eleve.pages.dev/ai"
/** The same llama.cpp server reached directly (plain HTTP). */
const val DIRECT_AI_URL = "http://38.247.187.124:18080"

data class AppSettings(
    val themeMode: ThemeMode = ThemeMode.SYSTEM,
    val dynamicColor: Boolean = false,
    val accent: Int = 0,
    val showClassAverage: Boolean = true,
    val compactGrades: Boolean = false,
    val liquidGlass: Boolean = false,
    val liveLesson: Boolean = true,
    // Notifications
    val notifEnabled: Boolean = true,
    val notifGrades: Boolean = true,
    val notifHomework: Boolean = true,
    val notifMessages: Boolean = true,
    val notifSchoolLife: Boolean = true,
    val notifTimetable: Boolean = true,
    val notifInterval: Int = 60,
    // AI assistant
    val aiUrl: String = DEFAULT_AI_URL,
    val aiConsent: Boolean = false,
    val aiThinking: Boolean = false,
    val aiIncludeData: Boolean = true,
)

class SettingsStore(context: Context) {
    private val prefs = context.getSharedPreferences("settings" + Profiles.suffix(context), Context.MODE_PRIVATE)

    fun load() = AppSettings(
        themeMode = runCatching { ThemeMode.valueOf(prefs.getString("theme", "SYSTEM")!!) }.getOrDefault(ThemeMode.SYSTEM),
        dynamicColor = prefs.getBoolean("dynamic", false),
        accent = prefs.getInt("accent", 0),
        showClassAverage = prefs.getBoolean("class_avg", true),
        compactGrades = prefs.getBoolean("compact", false),
        liquidGlass = prefs.getBoolean("glass", false),
        liveLesson = prefs.getBoolean("live", true),
        notifEnabled = prefs.getBoolean("n_on", true),
        notifGrades = prefs.getBoolean("n_grades", true),
        notifHomework = prefs.getBoolean("n_hw", true),
        notifMessages = prefs.getBoolean("n_msg", true),
        notifSchoolLife = prefs.getBoolean("n_vs", true),
        notifTimetable = prefs.getBoolean("n_tt", true),
        notifInterval = prefs.getInt("n_interval", 60),
        // Older versions saved the direct HTTP address as the default: move them to the HTTPS relay once.
        aiUrl = (prefs.getString("ai_url", DEFAULT_AI_URL) ?: DEFAULT_AI_URL).let { u ->
            if (u == DIRECT_AI_URL && !prefs.getBoolean("ai_url_v2", false)) DEFAULT_AI_URL else u
        },
        aiConsent = prefs.getBoolean("ai_consent", false),
        aiThinking = prefs.getBoolean("ai_think", false),
        aiIncludeData = prefs.getBoolean("ai_data", true),
    )

    fun save(s: AppSettings) = prefs.edit()
        .putString("theme", s.themeMode.name)
        .putBoolean("dynamic", s.dynamicColor)
        .putInt("accent", s.accent)
        .putBoolean("class_avg", s.showClassAverage)
        .putBoolean("compact", s.compactGrades)
        .putBoolean("glass", s.liquidGlass)
        .putBoolean("live", s.liveLesson)
        .putBoolean("n_on", s.notifEnabled)
        .putBoolean("n_grades", s.notifGrades)
        .putBoolean("n_hw", s.notifHomework)
        .putBoolean("n_msg", s.notifMessages)
        .putBoolean("n_vs", s.notifSchoolLife)
        .putBoolean("n_tt", s.notifTimetable)
        .putInt("n_interval", s.notifInterval)
        .putString("ai_url", s.aiUrl)
        .putBoolean("ai_url_v2", true)
        .putBoolean("ai_consent", s.aiConsent)
        .putBoolean("ai_think", s.aiThinking)
        .putBoolean("ai_data", s.aiIncludeData)
        .apply()

    var selectedStudent: Int
        get() = prefs.getInt("student", 0)
        set(v) = prefs.edit().putInt("student", v).apply()

    var askedNotificationPermission: Boolean
        get() = prefs.getBoolean("asked_notif", false)
        set(v) = prefs.edit().putBoolean("asked_notif", v).apply()
}

/** How a student's avatar is drawn: photo from the school, own photo, an icon, or initials. */
enum class AvatarKind { SCHOOL_PHOTO, CUSTOM_PHOTO, ICON, INITIALS }

data class AvatarStyle(val kind: AvatarKind = AvatarKind.SCHOOL_PHOTO, val icon: Int = 0, val color: Int = 0)

class AvatarStore(private val context: Context) {
    private val prefs = context.getSharedPreferences("avatars" + Profiles.suffix(context), Context.MODE_PRIVATE)
    private val dir = File(context.filesDir, "avatars" + Profiles.suffix(context)).apply { mkdirs() }

    fun photoFile(studentId: Int) = File(dir, "$studentId.jpg")

    fun load(studentId: Int) = AvatarStyle(
        kind = runCatching { AvatarKind.valueOf(prefs.getString("k$studentId", null)!!) }.getOrDefault(AvatarKind.SCHOOL_PHOTO),
        icon = prefs.getInt("i$studentId", 0),
        color = prefs.getInt("c$studentId", 0),
    )

    fun save(studentId: Int, s: AvatarStyle) = prefs.edit()
        .putString("k$studentId", s.kind.name).putInt("i$studentId", s.icon).putInt("c$studentId", s.color).apply()

    fun clear() {
        prefs.edit().clear().apply()
        dir.listFiles()?.forEach { it.delete() }
    }
}

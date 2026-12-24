package fr.ardoise.app.data

import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager

/** The 11 colour palettes (seed colours) — shared with the watch, which receives the index. */
object Palettes {
    data class Palette(val name: String, val seed: Long)

    val all = listOf(
        Palette("Indigo", 0xFF4F46E5),
        Palette("Océan", 0xFF0284C7),
        Palette("Émeraude", 0xFF059669),
        Palette("Corail", 0xFFE5484D),
        Palette("Améthyste", 0xFF8B5CF6),
        Palette("Ambre", 0xFFD97706),
        Palette("Rose", 0xFFDB2777),
        Palette("Lagon", 0xFF0D9488),
        Palette("Forêt", 0xFF3F7D3A),
        Palette("Nuit", 0xFF1E40AF),
        Palette("Graphite", 0xFF57534E),
        // Unlocked by the Christmas Eve gift (see Gift): hidden until then.
        Palette("Aurore", 0xFFA21CAF),
    )
}

/**
 * 16 launcher icons, implemented as activity-aliases (fr.ardoise.app.IconN): only one is
 * enabled at a time. The choice is per device (not per profile).
 */
object AppIcons {
    val names = listOf(
        "Classique", "Océan", "Émeraude", "Corail", "Améthyste", "Ambre", "Nuit", "Neige",
        "Tableau", "Arc-en-ciel", "Crayon", "Livre", "Diplôme", "Étoile", "Éclair", "Noël",
    )

    fun mipmap(context: Context, i: Int): Int =
        context.resources.getIdentifier("ic_launcher_$i", "mipmap", context.packageName)

    private fun prefs(context: Context) = context.getSharedPreferences("global", Context.MODE_PRIVATE)

    fun current(context: Context): Int = prefs(context).getInt("app_icon", 0)

    fun apply(context: Context, index: Int) {
        val pm = context.packageManager
        val pkg = context.packageName
        // Enable the new one first so the app never ends up without a launcher entry.
        pm.setComponentEnabledSetting(
            ComponentName(pkg, "fr.ardoise.app.Icon$index"),
            PackageManager.COMPONENT_ENABLED_STATE_ENABLED, PackageManager.DONT_KILL_APP,
        )
        names.indices.filter { it != index }.forEach {
            pm.setComponentEnabledSetting(
                ComponentName(pkg, "fr.ardoise.app.Icon$it"),
                if (it == 0) PackageManager.COMPONENT_ENABLED_STATE_DISABLED else PackageManager.COMPONENT_ENABLED_STATE_DEFAULT,
                PackageManager.DONT_KILL_APP,
            )
        }
        prefs(context).edit().putInt("app_icon", index).apply()
    }
}

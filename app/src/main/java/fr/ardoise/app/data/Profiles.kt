package fr.ardoise.app.data

import android.content.Context
import android.content.Intent
import fr.ardoise.app.MainActivity
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.UUID

/**
 * Several École Directe accounts on the same phone. Each profile has its own encrypted
 * credentials, cache, settings, avatars and AI conversations: every store appends
 * [suffix] to its file / preference names. The first profile ("default") keeps the original
 * names so existing installs need no migration.
 */
object Profiles {
    data class Profile(
        val id: String,
        val label: String,       // custom name chosen by the user ("" = use [name])
        val name: String,        // account holder, filled after login
        val detail: String,      // class · school
        val studentId: Int = 0,
    ) {
        val title get() = label.ifBlank { name.ifBlank { "Nouveau compte" } }
    }

    private fun prefs(ctx: Context) = ctx.applicationContext.getSharedPreferences("profiles", Context.MODE_PRIVATE)

    fun active(ctx: Context): String = prefs(ctx).getString("active", "default") ?: "default"

    fun suffix(ctx: Context): String = suffixOf(active(ctx))
    private fun suffixOf(id: String) = if (id == "default") "" else "_$id"

    fun list(ctx: Context): List<Profile> {
        val arr = runCatching { JSONArray(prefs(ctx).getString("list", "[]")) }.getOrDefault(JSONArray())
        val out = (0 until arr.length()).map { arr.getJSONObject(it) }.map {
            Profile(it.optString("id"), it.optString("label"), it.optString("name"), it.optString("detail"), it.optInt("sid"))
        }.toMutableList()
        val act = active(ctx)
        if (out.none { it.id == act }) out.add(0, Profile(act, "", "", ""))
        return out
    }

    private fun save(ctx: Context, list: List<Profile>) {
        val arr = JSONArray()
        list.forEach {
            arr.put(JSONObject().put("id", it.id).put("label", it.label).put("name", it.name).put("detail", it.detail).put("sid", it.studentId))
        }
        prefs(ctx).edit().putString("list", arr.toString()).apply()
    }

    fun update(ctx: Context, id: String, transform: (Profile) -> Profile) {
        val l = list(ctx)
        save(ctx, l.map { if (it.id == id) transform(it) else it })
    }

    /** Called after each successful login of the active profile. */
    fun onLoggedIn(ctx: Context, account: Account) {
        val st = account.students.firstOrNull()
        update(ctx, active(ctx)) {
            it.copy(
                name = account.fullName,
                detail = if (account.isParent) "Compte parent · ${account.students.size} enfant(s)"
                else listOfNotNull(st?.className?.ifBlank { null }, st?.school?.ifBlank { null }).joinToString(" · "),
                studentId = st?.id ?: 0,
            )
        }
    }

    fun create(ctx: Context): String {
        val id = UUID.randomUUID().toString().take(8)
        save(ctx, list(ctx) + Profile(id, "", "", ""))
        return id
    }

    fun setActive(ctx: Context, id: String) {
        prefs(ctx).edit().putString("active", id).commit()
    }

    fun photoFile(ctx: Context, id: String): File =
        File(ctx.filesDir, "profiles").apply { mkdirs() }.let { File(it, "$id.jpg") }

    /** True when this profile has credentials saved (can be opened without logging in again). */
    fun hasLogin(ctx: Context, id: String): Boolean =
        ctx.getSharedPreferences("secure_store" + suffixOf(id), Context.MODE_PRIVATE).let { it.contains("password") || it.contains("demo") }

    /** Deletes everything stored for a profile. */
    fun remove(ctx: Context, id: String) {
        val sfx = suffixOf(id)
        listOf("secure_store", "settings", "avatars", "social", "legal", "friends", "tasks", "focus", "canteen").forEach {
            ctx.getSharedPreferences(it + sfx, Context.MODE_PRIVATE).edit().clear().commit()
            if (sfx.isNotEmpty()) ctx.deleteSharedPreferences(it + sfx)
        }
        listOf("ed_cache", "avatars", "ai", "friends", "documents").forEach { File(ctx.filesDir, it + sfx).deleteRecursively() }
        photoFile(ctx, id).delete()
        save(ctx, list(ctx).filter { it.id != id })
        if (active(ctx) == id) setActive(ctx, list(ctx).firstOrNull { it.id != id }?.id ?: "default")
    }

    /** Restarts the app process so every store is rebuilt for the newly active profile. */
    fun restart(ctx: Context) {
        val i = Intent(ctx, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
        ctx.startActivity(i)
        Runtime.getRuntime().exit(0)
    }

    fun switchTo(ctx: Context, id: String) {
        if (id == active(ctx)) return
        LiveLesson.stop(ctx)
        setActive(ctx, id)
        restart(ctx)
    }
}

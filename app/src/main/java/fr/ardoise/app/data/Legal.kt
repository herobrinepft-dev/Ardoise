package fr.ardoise.app.data

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

/**
 * Terms of use (CGU) and privacy policy.
 *
 * The texts ship in the app (assets/legal) so that the first acceptance works offline; the
 * server can publish newer versions. Each version has an integer number; `requiredVersion` is
 * the newest version that needs a new consent (fixing a typo does not). Acceptances (version +
 * date) are stored on the phone, then recorded on the server with a retry queue.
 */
object Legal {
    enum class Kind(val key: String, val label: String, val short: String) {
        CGU("cgu", "Conditions générales d'utilisation", "CGU"),
        PRIVACY("privacy", "Politique de confidentialité", "Confidentialité");

        companion object {
            fun from(key: String) = entries.firstOrNull { it.key == key } ?: CGU
        }
    }

    data class Doc(
        val kind: Kind,
        val version: Int,
        val label: String,
        val title: String,
        val summary: String,
        val content: String,
        val requiredVersion: Int,
        val publishedAt: Long,
    )

    data class Acceptance(val kind: Kind, val version: Int, val acceptedAt: Long, val synced: Boolean)

    private fun prefs(ctx: Context) = ctx.getSharedPreferences("legal" + Profiles.suffix(ctx), Context.MODE_PRIVATE)
    private fun cache(ctx: Context) = ctx.getSharedPreferences("legal_docs", Context.MODE_PRIVATE)

    /** Parses the "<!-- version: 1 | label: 1.0 | consent: yes | summary: … -->" header. */
    fun parse(kind: Kind, text: String): Doc {
        val m = Regex("^<!--(.*?)-->\\s*", RegexOption.DOT_MATCHES_ALL).find(text)
        val meta = m?.groupValues?.get(1).orEmpty().split("|").mapNotNull { p ->
            val i = p.indexOf(':'); if (i < 0) null else p.substring(0, i).trim() to p.substring(i + 1).trim()
        }.toMap()
        val content = (if (m != null) text.substring(m.range.last + 1) else text).trim()
        val version = meta["version"]?.toIntOrNull() ?: 1
        return Doc(
            kind, version, meta["label"] ?: "$version", Regex("^#\\s+(.+)$", RegexOption.MULTILINE).find(content)?.groupValues?.get(1)?.trim() ?: kind.label,
            meta["summary"].orEmpty(), content, version, 0,
        )
    }

    fun bundled(ctx: Context, kind: Kind): Doc =
        parse(kind, ctx.assets.open("legal/${kind.key}.md").bufferedReader().use { it.readText() })

    /** The newest known version: from the server when it is newer than the bundled one. */
    fun current(ctx: Context, kind: Kind): Doc {
        val local = bundled(ctx, kind)
        val remote = cache(ctx).getString(kind.key, null)?.let { s ->
            runCatching {
                val o = JSONObject(s)
                Doc(kind, o.getInt("version"), o.optString("label"), o.optString("title"), o.optString("summary"),
                    o.getString("content"), o.optInt("required_version", o.getInt("version")), o.optLong("published_at") * 1000)
            }.getOrNull()
        }
        return if (remote != null && remote.version >= local.version) remote else local
    }

    fun accepted(ctx: Context, kind: Kind): Acceptance? = prefs(ctx).getString("acc_${kind.key}", null)?.let { s ->
        runCatching { JSONObject(s).let { Acceptance(kind, it.getInt("v"), it.getLong("at"), it.optBoolean("synced")) } }.getOrNull()
    }

    /** Documents that must be (re)accepted before using the app. */
    fun pending(ctx: Context): List<Doc> = Kind.entries.map { current(ctx, it) }.filter { d ->
        val a = accepted(ctx, d.kind)
        a == null || a.version < d.requiredVersion
    }

    fun needsConsent(ctx: Context) = pending(ctx).isNotEmpty()

    /** True when this is a new version of a document accepted before (not the first acceptance). */
    fun isUpdate(ctx: Context, d: Doc) = accepted(ctx, d.kind) != null

    fun accept(ctx: Context, docs: List<Doc>) {
        val now = System.currentTimeMillis()
        val e = prefs(ctx).edit()
        val history = history(ctx).toMutableList()
        docs.forEach { d ->
            e.putString("acc_${d.kind.key}", JSONObject().put("v", d.version).put("at", now).put("synced", false).toString())
            history.add(0, Acceptance(d.kind, d.version, now, false))
        }
        e.putString("history", JSONArray(history.take(50).map { it.toJson() }).toString()).apply()
    }

    private fun Acceptance.toJson() = JSONObject().put("k", kind.key).put("v", version).put("at", acceptedAt).put("synced", synced)

    /** Local history of acceptances (most recent first). */
    fun history(ctx: Context): List<Acceptance> = runCatching {
        JSONArray(prefs(ctx).getString("history", "[]")).objects().map {
            Acceptance(Kind.from(it.optString("k")), it.optInt("v"), it.optLong("at"), it.optBoolean("synced"))
        }
    }.getOrDefault(emptyList())

    /** Downloads the latest published versions (public endpoint). */
    suspend fun refresh(ctx: Context) {
        if (!Social.configured) return
        val docs = Social.fetchLegal(ctx)
        val e = cache(ctx).edit()
        Kind.entries.forEach { k -> docs.optJSONObject(k.key)?.let { e.putString(k.key, it.toString()) } }
        e.apply()
    }

    /** Sends the acceptances not yet recorded on the server. Safe to call often. */
    suspend fun sync(ctx: Context) {
        if (!Social.configured) return
        // Everything again if the acceptances were recorded on another server.
        val sameServer = prefs(ctx).getString("synced_to", null) == Social.serverUrl
        val unsynced = history(ctx).filter { !it.synced || !sameServer }
        if (unsynced.isEmpty()) return
        val items = JSONArray(unsynced.map { JSONObject().put("kind", it.kind.key).put("version", it.version).put("accepted_at", it.acceptedAt / 1000) })
        Social.sendConsents(ctx, items)
        val e = prefs(ctx).edit().putString("synced_to", Social.serverUrl)
        e.putString("history", JSONArray(history(ctx).map { it.copy(synced = true).toJson() }).toString())
        Kind.entries.forEach { k -> accepted(ctx, k)?.let { a -> e.putString("acc_${k.key}", JSONObject().put("v", a.version).put("at", a.acceptedAt).put("synced", true).toString()) } }
        e.apply()
    }

    fun reset(ctx: Context) = prefs(ctx).edit().clear().apply()
}

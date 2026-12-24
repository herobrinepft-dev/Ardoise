package fr.ardoise.app.data

import android.content.Context
import fr.ardoise.app.BuildConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.util.concurrent.TimeUnit

/** Error returned by the Ardoise server (or a network problem, with [code] = "network"). */
class SocialException(val status: Int, val code: String, message: String) : Exception(message)

/**
 * Client of the Ardoise social server (Cloudflare Worker + Turso, see /backend).
 *
 * The app only holds a random bearer token, created by the server on registration and
 * stored encrypted ([SecureStore]). The Turso credentials never leave the server.
 * Accounts are per Ardoise profile and never linked to the École Directe identity.
 */
class SocialApi(private val baseUrl: String, private val token: () -> String?) {
    private val json = "application/json; charset=utf-8".toMediaType()

    fun call(method: String, path: String, body: JSONObject? = null, auth: Boolean = true): JSONObject {
        if (baseUrl.isBlank()) throw SocialException(0, "not_configured", "Le serveur Ardoise n'est pas configuré dans cette version.")
        val b = Request.Builder().url(baseUrl.trimEnd('/') + path)
            .header("Accept", "application/json")
            .header("User-Agent", "Ardoise-Android/${BuildConfig.VERSION_NAME}")
        if (auth) {
            val t = token() ?: throw SocialException(401, "unauthorized", "Compte Ardoise manquant.")
            b.header("Authorization", "Bearer $t")
        }
        val rb = body?.toString()?.toRequestBody(json)
        b.method(method, rb ?: if (method == "POST" || method == "PUT" || method == "PATCH") "{}".toRequestBody(json) else null)
        // Retries network failures and 502/503 for idempotent requests (and POSTs that the server dedups).
        var lastError: Exception? = null
        repeat(3) { attempt ->
            try {
                http.newCall(b.build()).execute().use { res ->
                    val text = res.body?.string().orEmpty()
                    val o = runCatching { JSONObject(text) }.getOrElse { JSONObject() }
                    if (res.isSuccessful) return o
                    val e = SocialException(res.code, o.optString("error", "http_${res.code}"), o.optString("message").ifBlank { "Erreur du serveur Ardoise (${res.code})." })
                    if (res.code in listOf(502, 503, 504) && attempt < 2) { lastError = e; Thread.sleep(400L shl attempt); return@repeat }
                    throw e
                }
            } catch (e: IOException) {
                lastError = e
                if (attempt < 2) Thread.sleep(400L shl attempt)
            }
        }
        val e = lastError
        if (e is SocialException) throw e
        throw SocialException(0, "network", "Serveur Ardoise injoignable. Vérifie ta connexion Internet.")
    }

    companion object {
        val http: OkHttpClient = OkHttpClient.Builder()
            .connectTimeout(10, TimeUnit.SECONDS)
            .readTimeout(15, TimeUnit.SECONDS)
            .callTimeout(25, TimeUnit.SECONDS)
            .retryOnConnectionFailure(true)
            .build()
    }
}

object Social {
    val serverUrl: String get() = BuildConfig.SOCIAL_URL
    val configured: Boolean get() = serverUrl.isNotBlank()

    data class Profile(val id: String, val displayName: String, val className: String, val avatarColor: Int, val friendCode: String)

    private val lock = Mutex()

    private fun store(ctx: Context) = SecureStore(ctx)
    private fun prefs(ctx: Context) = ctx.getSharedPreferences("social" + Profiles.suffix(ctx), Context.MODE_PRIVATE)

    fun token(ctx: Context): String? = store(ctx).get("social_token")

    /** An account belongs to one server: if the app is pointed to another one, start afresh. */
    private fun checkServer(ctx: Context) {
        val p = prefs(ctx)
        val stored = p.getString("server", null)
        if (stored != null && stored != serverUrl) forget(ctx)
    }

    fun hasAccount(ctx: Context): Boolean {
        checkServer(ctx)
        return prefs(ctx).getString("profile", null) != null && token(ctx) != null
    }

    fun api(ctx: Context) = SocialApi(serverUrl) { token(ctx) }

    fun profile(ctx: Context): Profile? = checkServer(ctx).let { prefs(ctx).getString("profile", null) }?.let { runCatching { parseProfile(JSONObject(it)) }.getOrNull() }

    private fun parseProfile(o: JSONObject) = Profile(
        id = o.getString("id"), displayName = o.optString("display_name"), className = o.optString("class_name"),
        avatarColor = o.optInt("avatar_color"), friendCode = o.optString("friend_code"),
    )

    private fun saveProfile(ctx: Context, user: JSONObject): Profile {
        prefs(ctx).edit().putString("profile", user.toString()).putString("server", serverUrl).apply()
        return parseProfile(user)
    }

    /** Creates the anonymous account if needed (once per profile). */
    suspend fun ensureAccount(ctx: Context): Profile = withContext(Dispatchers.IO) {
        lock.withLock {
            profile(ctx)?.takeIf { token(ctx) != null }?.let { return@withLock it }
            val r = api(ctx).call("POST", "/v1/register", JSONObject().put("app_version", BuildConfig.VERSION_NAME), auth = false)
            store(ctx).put("social_token", r.getString("token"))
            saveProfile(ctx, r.getJSONObject("user"))
        }
    }

    /** Server-side state lost (account deleted elsewhere): forget it locally. */
    private fun <T> guard(ctx: Context, block: () -> T): T = try {
        block()
    } catch (e: SocialException) {
        if (e.status == 401 && e.code == "unauthorized") forget(ctx)
        throw e
    }

    fun forget(ctx: Context) {
        store(ctx).put("social_token", null)
        prefs(ctx).edit().clear().apply()
        friendsFile(ctx).delete()
    }

    suspend fun refreshProfile(ctx: Context): Profile = withContext(Dispatchers.IO) {
        guard(ctx) { saveProfile(ctx, api(ctx).call("GET", "/v1/me").getJSONObject("user")) }
    }

    suspend fun updateProfile(ctx: Context, name: String? = null, className: String? = null, color: Int? = null): Profile = withContext(Dispatchers.IO) {
        ensureAccount(ctx)
        val b = JSONObject().put("app_version", BuildConfig.VERSION_NAME)
        name?.let { b.put("display_name", it) }
        className?.let { b.put("class_name", it) }
        color?.let { b.put("avatar_color", it) }
        guard(ctx) { saveProfile(ctx, api(ctx).call("PATCH", "/v1/me", b).getJSONObject("user")) }
    }

    suspend fun newCode(ctx: Context): Profile = withContext(Dispatchers.IO) {
        guard(ctx) { saveProfile(ctx, api(ctx).call("POST", "/v1/me/code").getJSONObject("user")) }
    }

    /** Right to erasure: deletes the server account, then everything local. */
    suspend fun deleteAccount(ctx: Context) = withContext(Dispatchers.IO) {
        if (hasAccount(ctx)) {
            try { api(ctx).call("DELETE", "/v1/me") } catch (e: SocialException) { if (e.status != 401) throw e }
        }
        forget(ctx)
    }

    /** Recovery key = the account token, to move the Ardoise account to a new phone. */
    fun recoveryKey(ctx: Context): String? = token(ctx)

    suspend fun restore(ctx: Context, key: String): Profile = withContext(Dispatchers.IO) {
        val k = key.trim()
        if (k.length < 30) throw SocialException(400, "bad_key", "Cette clé de récupération n'est pas valide.")
        val user = SocialApi(serverUrl) { k }.call("GET", "/v1/me").getJSONObject("user")
        store(ctx).put("social_token", k)
        friendsFile(ctx).delete()
        saveProfile(ctx, user).also { runCatching { pullPrefs(ctx) } }
    }

    // ---------- Friends ----------

    data class Person(val id: String, val name: String, val className: String, val color: Int)
    data class Request(val id: String, val person: Person, val createdAt: Long, val incoming: Boolean)
    data class Snapshot(
        val friends: List<Friends.Friend>,
        val incoming: List<Request>,
        val outgoing: List<Request>,
        val fetchedAt: Long,
    )

    private fun friendsFile(ctx: Context) = File(File(ctx.filesDir, "friends" + Profiles.suffix(ctx)).apply { mkdirs() }, "social.json")

    private fun person(o: JSONObject) = Person(o.getString("id"), o.optString("display_name"), o.optString("class_name"), o.optInt("avatar_color"))

    private fun parseSnapshot(ctx: Context, o: JSONObject, fetchedAt: Long): Snapshot {
        val hidden = Friends.hiddenIds(ctx)
        val friends = o.optJSONArray("friends").objects().map { f ->
            val share = f.optJSONObject("share")
            val p = person(f)
            Friends.Friend(
                id = p.id, name = p.name, className = p.className, color = p.color,
                expires = share?.let { java.time.Instant.ofEpochSecond(it.getLong("expires_at")).atZone(java.time.ZoneId.systemDefault()).toLocalDate() },
                lessons = share?.let { Friends.decodePayload(it.optString("payload")) }.orEmpty(),
                hidden = p.id in hidden,
                since = f.optLong("since"),
            )
        }
        val inc = o.optJSONArray("incoming").objects().map { Request(it.getString("id"), person(it.getJSONObject("from")), it.optLong("created_at"), true) }
        val out = o.optJSONArray("outgoing").objects().map { Request(it.getString("id"), person(it.getJSONObject("to")), it.optLong("created_at"), false) }
        return Snapshot(friends, inc, out, fetchedAt)
    }

    /** Last list received from the server, for offline use. */
    fun cachedSnapshot(ctx: Context): Snapshot? = friendsFile(ctx).takeIf { it.exists() }?.let { f ->
        runCatching { parseSnapshot(ctx, JSONObject(f.readText()), f.lastModified()) }.getOrNull()
    }

    suspend fun fetchFriends(ctx: Context): Snapshot = withContext(Dispatchers.IO) {
        val o = guard(ctx) { api(ctx).call("GET", "/v1/friends") }
        friendsFile(ctx).writeText(o.toString())
        parseSnapshot(ctx, o, System.currentTimeMillis())
    }

    /** Returns "pending" or "accepted" (when they had already asked me). */
    suspend fun sendRequest(ctx: Context, code: String): Pair<String, Person?> = withContext(Dispatchers.IO) {
        ensureAccount(ctx)
        val r = guard(ctx) { api(ctx).call("POST", "/v1/friends/requests", JSONObject().put("code", code)) }
        val p = r.optJSONObject("friend") ?: r.optJSONObject("request")?.optJSONObject("to")
        r.optString("status") to p?.let { person(it) }
    }

    suspend fun accept(ctx: Context, requestId: String) = withContext(Dispatchers.IO) { guard(ctx) { api(ctx).call("POST", "/v1/friends/requests/$requestId/accept") } }
    suspend fun decline(ctx: Context, requestId: String) = withContext(Dispatchers.IO) { guard(ctx) { api(ctx).call("POST", "/v1/friends/requests/$requestId/decline") } }
    suspend fun cancel(ctx: Context, requestId: String) = withContext(Dispatchers.IO) { guard(ctx) { api(ctx).call("DELETE", "/v1/friends/requests/$requestId") } }
    suspend fun remove(ctx: Context, userId: String) = withContext(Dispatchers.IO) { guard(ctx) { api(ctx).call("DELETE", "/v1/friends/$userId") } }

    // ---------- Timetable share ----------

    suspend fun uploadShare(ctx: Context, payload: String, expiresEpoch: Long) = withContext(Dispatchers.IO) {
        guard(ctx) { api(ctx).call("PUT", "/v1/share", JSONObject().put("payload", payload).put("expires_at", expiresEpoch)) }
        prefs(ctx).edit().putLong("share_uploaded", System.currentTimeMillis()).putString("share_hash", payload.hashCode().toString()).apply()
    }

    suspend fun stopShare(ctx: Context) = withContext(Dispatchers.IO) {
        guard(ctx) { api(ctx).call("DELETE", "/v1/share") }
        prefs(ctx).edit().remove("share_uploaded").remove("share_hash").apply()
    }

    fun shareUploadedAt(ctx: Context) = prefs(ctx).getLong("share_uploaded", 0)
    fun shareHash(ctx: Context) = prefs(ctx).getString("share_hash", null)

    // ---------- Preferences ----------

    /** Display preferences saved on the server (restored with the recovery key). */
    fun prefsJson(s: AppSettings, festive: String, icon: Int) = JSONObject()
        .put("theme", s.themeMode.name).put("accent", s.accent).put("dynamic", s.dynamicColor)
        .put("glass", s.liquidGlass).put("compact", s.compactGrades).put("class_avg", s.showClassAverage)
        .put("festive", festive).put("icon", icon)

    suspend fun pushPrefs(ctx: Context, data: JSONObject) = withContext(Dispatchers.IO) {
        if (!hasAccount(ctx)) return@withContext
        val h = data.toString().hashCode().toString()
        if (prefs(ctx).getString("prefs_hash", null) == h) return@withContext
        guard(ctx) { api(ctx).call("PUT", "/v1/prefs", JSONObject().put("data", data)) }
        prefs(ctx).edit().putString("prefs_hash", h).apply()
    }

    /** Applies the preferences stored on the server to this profile. */
    suspend fun pullPrefs(ctx: Context): Boolean = withContext(Dispatchers.IO) {
        val d = guard(ctx) { api(ctx).call("GET", "/v1/prefs") }.optJSONObject("data") ?: return@withContext false
        if (d.length() == 0) return@withContext false
        val store = SettingsStore(ctx)
        val s = store.load()
        store.save(
            s.copy(
                themeMode = runCatching { ThemeMode.valueOf(d.optString("theme")) }.getOrDefault(s.themeMode),
                accent = d.optInt("accent", s.accent), dynamicColor = d.optBoolean("dynamic", s.dynamicColor),
                liquidGlass = d.optBoolean("glass", s.liquidGlass), compactGrades = d.optBoolean("compact", s.compactGrades),
                showClassAverage = d.optBoolean("class_avg", s.showClassAverage),
            )
        )
        d.optString("festive").takeIf { it.isNotBlank() }?.let { Festive.setMode(ctx, runCatching { Festive.Mode.valueOf(it) }.getOrDefault(Festive.Mode.AUTO)) }
        true
    }

    // ---------- Legal ----------

    suspend fun fetchLegal(ctx: Context): JSONObject = withContext(Dispatchers.IO) {
        api(ctx).call("GET", "/v1/legal", auth = false).optJSONObject("documents") ?: JSONObject()
    }

    suspend fun sendConsents(ctx: Context, items: JSONArray) = withContext(Dispatchers.IO) {
        ensureAccount(ctx)
        guard(ctx) { api(ctx).call("POST", "/v1/legal/consents", JSONObject().put("items", items).put("app_version", BuildConfig.VERSION_NAME)) }
    }

    suspend fun consentHistory(ctx: Context): List<Legal.Acceptance> = withContext(Dispatchers.IO) {
        guard(ctx) { api(ctx).call("GET", "/v1/legal/consents") }.optJSONArray("consents").objects().map {
            Legal.Acceptance(Legal.Kind.from(it.optString("kind")), it.optInt("version"), it.optLong("accepted_at") * 1000, synced = true)
        }
    }

    /** Small helper for background retries. */
    suspend fun <T> retrying(times: Int = 3, block: suspend () -> T): T {
        var last: Exception? = null
        repeat(times) { i ->
            try { return block() } catch (e: SocialException) {
                if (e.code != "network") throw e
                last = e; delay(800L shl i)
            }
        }
        throw last!!
    }
}

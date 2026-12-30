package fr.ardoise.app.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.Cookie
import okhttp3.CookieJar
import okhttp3.HttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import java.net.URLEncoder
import java.util.concurrent.TimeUnit

class EdException(val code: Int, message: String) : Exception(message)

sealed interface LoginResult {
    data class Success(val data: JSONObject) : LoginResult
    data object DoubleAuth : LoginResult
}

data class QcmQuestion(val question: String, val options: List<QcmOption>)
data class QcmOption(val raw: String, val label: String)

/**
 * Minimal client for the (unofficial) EcoleDirecte JSON API.
 * Every call is a POST with a `verbe` query parameter and a form body `data=<json>`.
 */
class EdApi {
    companion object {
        const val API = "https://api.ecoledirecte.com/v3/"
        const val VERSION = "4.75.0"
        // The session token is bound to the User-Agent that obtained it: keep it constant.
        const val USER_AGENT =
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36"
        private val FORM = "application/x-www-form-urlencoded; charset=UTF-8".toMediaType()

        fun friendly(code: Int, message: String): String = when (code) {
            505 -> "Identifiant ou mot de passe incorrect."
            516 -> "Votre établissement a fermé l'accès à École Directe pour le moment."
            517 -> "La version de l'API utilisée n'est plus acceptée. Une mise à jour de l'application est nécessaire."
            520, 525 -> "Votre session a expiré. Reconnectez-vous."
            535 -> "Votre établissement n'est pas disponible actuellement (vacances ou maintenance)."
            40129 -> "Requête refusée par le serveur."
            else -> message.ifBlank { "Erreur inattendue (code $code)." }
        }
    }

    private val cookies = mutableMapOf<String, Cookie>()
    private val jar = object : CookieJar {
        override fun saveFromResponse(url: HttpUrl, cookies: List<Cookie>) {
            synchronized(this@EdApi.cookies) { cookies.forEach { this@EdApi.cookies[it.name] = it } }
        }

        override fun loadForRequest(url: HttpUrl): List<Cookie> =
            synchronized(cookies) { cookies.values.filter { it.matches(url) } }
    }

    val http: OkHttpClient = OkHttpClient.Builder()
        .cookieJar(jar)
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(40, TimeUnit.SECONDS)
        .build()

    @Volatile
    var token: String? = null

    /** Demo mode: every call is answered locally with fictional data (see [DemoData]). */
    @Volatile
    var demo: Boolean = false

    /** Pronote account: every call is answered from Pronote, translated to this format (see [PronoteBridge]). */
    @Volatile
    var pronote: PronoteBridge? = null

    /** Temporary token returned with a 250 (double auth) login response, sent as `2fa-token`. */
    @Volatile
    private var twoFaToken: String? = null

    /** Called when the token expired: must log in again (and update [token]). */
    var reloginHandler: (suspend () -> Unit)? = null
    private val reloginLock = Mutex()

    private fun base(url: String) = Request.Builder().url(url)
        .header("User-Agent", USER_AGENT)
        .header("Accept", "application/json, text/plain, */*")
        .header("Accept-Language", "fr-FR,fr;q=0.9")
        .header("Origin", "https://www.ecoledirecte.com")
        .header("Referer", "https://www.ecoledirecte.com/")

    private fun body(json: JSONObject) =
        ("data=" + URLEncoder.encode(json.toString(), "UTF-8")).toRequestBody(FORM)

    private fun execute(req: Request): JSONObject {
        http.newCall(req).execute().use { resp ->
            val text = resp.body?.string().orEmpty()
            if (text.isBlank()) throw EdException(resp.code, "Le serveur n'a pas répondu (HTTP ${resp.code}).")
            val json = try {
                JSONObject(text)
            } catch (e: JSONException) {
                throw EdException(-1, "Réponse inattendue du serveur (HTTP ${resp.code}).")
            }
            val newToken = json.str("token").ifBlank { resp.header("X-Token").orEmpty() }
            if (newToken.isNotBlank()) token = newToken
            resp.header("2fa-token")?.takeIf { it.isNotBlank() }?.let { twoFaToken = it }
            android.util.Log.d("Ardoise", "${req.url.encodedPath} -> code ${json.optInt("code")} ${json.str("message")}")
            return json
        }
    }

    suspend fun login(username: String, password: String, fa: Pair<String, String>?): LoginResult =
        withContext(Dispatchers.IO) {
            synchronized(cookies) { cookies.clear() }
            token = null
            twoFaToken = null
            // 1. Obtain the GTK cookie (required since 2025).
            http.newCall(base("${API}login.awp?gtk=1&v=$VERSION").get().build()).execute().close()
            val gtk = synchronized(cookies) { cookies["GTK"]?.value }

            // 2. Log in.
            val payload = JSONObject()
                .put("identifiant", username)
                .put("motdepasse", password)
                .put("isRelogin", false)
                .put("uuid", "")
            if (fa != null) {
                payload.put("fa", JSONArray().put(JSONObject().put("cn", fa.first).put("cv", fa.second)))
                payload.put("cn", fa.first).put("cv", fa.second)
            }
            val rb = base("${API}login.awp?v=$VERSION").post(body(payload))
            if (gtk != null) rb.header("X-Gtk", gtk)
            val json = execute(rb.build())
            when (val code = json.optInt("code")) {
                200 -> LoginResult.Success(json.optJSONObject("data") ?: JSONObject())
                250 -> {
                    if (twoFaToken == null) twoFaToken = token
                    LoginResult.DoubleAuth
                }
                else -> throw EdException(code, friendly(code, json.str("message")))
            }
        }

    private suspend fun doubleAuthCall(verbe: String, payload: JSONObject): JSONObject {
        val t = twoFaToken ?: token
        val json = withContext(Dispatchers.IO) {
            val rb = base("${API}connexion/doubleauth.awp?verbe=$verbe&v=$VERSION").post(body(payload))
            if (t != null) rb.header("2fa-token", t)
            execute(rb.build())
        }
        return when (val code = json.optInt("code")) {
            200 -> json
            505 -> throw EdException(code, "Mauvaise réponse à la question de sécurité. Réessayez.")
            520, 525 -> throw EdException(code, "La vérification de sécurité a expiré. Reconnectez-vous.")
            else -> throw EdException(code, friendly(code, json.str("message")))
        }
    }

    suspend fun qcmQuestion(): QcmQuestion {
        val data = doubleAuthCall("get", JSONObject()).optJSONObject("data") ?: JSONObject()
        return QcmQuestion(
            question = decodeB64(data.str("question")),
            options = data.optJSONArray("propositions").strings().map { QcmOption(it, decodeB64(it)) },
        )
    }

    /** Returns (cn, cv) to be reused at every following login. */
    suspend fun qcmAnswer(option: QcmOption): Pair<String, String> {
        val data = doubleAuthCall("post", JSONObject().put("choix", option.raw))
            .optJSONObject("data") ?: JSONObject()
        val cn = data.str("cn")
        val cv = data.str("cv")
        if (cn.isBlank() || cv.isBlank()) throw EdException(-1, "Réponse incorrecte à la question de sécurité.")
        return cn to cv
    }

    suspend fun call(
        path: String,
        verbe: String = "get",
        payload: JSONObject = JSONObject(),
        query: String = "",
        retry: Boolean = true,
    ): JSONObject {
        if (demo) return DemoData.respond(path, verbe, payload, query)
        pronote?.let { return it.respond(path, verbe, payload) }
        val tokenUsed = token
        val json = withContext(Dispatchers.IO) {
            val sep = if (path.contains('?')) "&" else "?"
            val rb = base("$API$path${sep}verbe=$verbe&v=$VERSION$query").post(body(payload))
            tokenUsed?.let { rb.header("X-Token", it) }
            execute(rb.build())
        }
        val code = json.optInt("code")
        if (code == 200) return json
        val handler = reloginHandler
        if ((code == 520 || code == 525) && retry && handler != null) {
            reloginLock.withLock { if (token == tokenUsed || token == null) handler() }
            return call(path, verbe, payload, query, retry = false)
        }
        throw EdException(code, friendly(code, json.str("message")))
    }

    /**
     * Downloads a school document (report card, certificate…). École Directe answers with the
     * file itself, or with a JSON error (expired session, missing file).
     */
    suspend fun downloadDocument(id: Int, type: String, archiveYear: String?, retry: Boolean = true): ByteArray {
        if (demo) return DemoData.documentFile(id)
        if (pronote != null) throw EdException(-1, "Les documents ne sont pas encore disponibles avec Pronote.")
        val tokenUsed = token
        val payload = JSONObject().put("forceDownload", 0)
        if (archiveYear != null) payload.put("archive", true).put("anneeArchive", archiveYear)
        val bytes = withContext(Dispatchers.IO) {
            val url = "${API}telechargement.awp?verbe=get&fichierId=$id&leTypeDeFichier=${URLEncoder.encode(type, "UTF-8")}&v=$VERSION"
            val rb = base(url).post(body(payload))
            tokenUsed?.let { rb.header("X-Token", it) }
            http.newCall(rb.build()).execute().use { it.body?.bytes() ?: ByteArray(0) }
        }
        val head = String(bytes, 0, minOf(bytes.size, 64), Charsets.ISO_8859_1).trimStart()
        if (!head.startsWith("{")) {
            if (bytes.size < 32) throw EdException(-1, "Le document est vide ou n'a pas pu être téléchargé.")
            return bytes
        }
        val json = runCatching { JSONObject(String(bytes, Charsets.UTF_8)) }.getOrNull()
            ?: throw EdException(-1, "Le document n'a pas pu être téléchargé.")
        val code = json.optInt("code")
        val handler = reloginHandler
        if ((code == 520 || code == 525) && retry && handler != null) {
            reloginLock.withLock { if (token == tokenUsed || token == null) handler() }
            return downloadDocument(id, type, archiveYear, retry = false)
        }
        throw EdException(code, friendly(code, json.str("message").ifBlank { "Le document n'a pas pu être téléchargé." }))
    }

    suspend fun download(url: String): ByteArray? = if (demo || pronote != null) null else withContext(Dispatchers.IO) {
        val full = if (url.startsWith("//")) "https:$url" else url
        runCatching {
            http.newCall(base(full).get().build()).execute().use { r ->
                if (r.isSuccessful) r.body?.bytes() else null
            }
        }.getOrNull()
    }
}

package fr.ardoise.app.data

import android.util.Base64
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.Cookie
import okhttp3.CookieJar
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.math.BigInteger
import java.security.KeyFactory
import java.security.MessageDigest
import java.security.SecureRandom
import java.security.spec.RSAPublicKeySpec
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import java.util.concurrent.TimeUnit
import java.util.zip.Deflater
import java.util.zip.Inflater
import javax.crypto.Cipher
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * Pronote (Index Éducation) support.
 *
 * Pronote speaks its own protocol: the page of the "espace" gives a session number, then every
 * call is an encrypted (AES-CBC) and sometimes compressed JSON message posted to
 * `appelfonction/<espace>/<session>/<order>`. The login is a challenge encrypted with a key
 * derived from the password (or from the mobile token of a QR code). The protocol was learnt
 * from the open-source pronotepy library (MIT licence).
 *
 * To keep the whole app unchanged, [PronoteBridge] answers the École Directe paths that the
 * app calls with École Directe-shaped JSON built from Pronote data (like the demo mode does).
 * Supported: grades and averages, timetable, homework (with "done" ticks). Other screens are empty.
 */
class PronoteException(message: String, val needPin: Boolean = false) : Exception(message)

/**
 * How to log in: identifiers ([Mode.PASSWORD]), the short-lived tokens of a QR code
 * ([Mode.QR], first login only), or the mobile token issued at each QR / token login ([Mode.TOKEN]).
 */
data class PronoteCredentials(
    val url: String,
    val username: String,
    val password: String,
    val mode: Mode,
    val uuid: String,
    val deviceName: String = "Ardoise",
) {
    enum class Mode { PASSWORD, QR, TOKEN }
    val mobile get() = mode != Mode.PASSWORD

    fun toJson(): String = JSONObject().put("url", url).put("u", username).put("p", password).put("m", mode.name)
        .put("uuid", uuid).put("dev", deviceName).toString()

    companion object {
        fun fromJson(s: String?): PronoteCredentials? = runCatching {
            val o = JSONObject(s ?: return null)
            PronoteCredentials(o.getString("url"), o.getString("u"), o.getString("p"), Mode.valueOf(o.getString("m")), o.getString("uuid"), o.optString("dev", "Ardoise"))
        }.getOrNull()
    }
}

private object PCrypto {
    // Public RSA key of the Pronote web client (eleve.js).
    private val MODULUS = BigInteger(
        "130337874517286041778445012253514395801341480334668979416920989365464528904618150245388048105865059387076357492684573172203245221386376405947824377827224846860699130638566643129067735803555082190977267155957271492183684665050351182476506458843580431717209261903043895605014125081521285387341454154194253026277",
    )

    fun md5(b: ByteArray): ByteArray = MessageDigest.getInstance("MD5").digest(b)
    fun sha256Hex(s: String): String = MessageDigest.getInstance("SHA-256").digest(s.toByteArray()).hex().uppercase()

    fun aes(mode: Int, key: ByteArray, iv: ByteArray, data: ByteArray): ByteArray {
        val c = Cipher.getInstance("AES/CBC/PKCS5Padding")
        c.init(mode, SecretKeySpec(key, "AES"), IvParameterSpec(iv))
        return c.doFinal(data)
    }

    fun rsa(data: ByteArray): ByteArray {
        val key = KeyFactory.getInstance("RSA").generatePublic(RSAPublicKeySpec(MODULUS, BigInteger.valueOf(65537)))
        val c = Cipher.getInstance("RSA/ECB/PKCS1Padding")
        c.init(Cipher.ENCRYPT_MODE, key)
        return c.doFinal(data)
    }

    fun deflateRaw(data: ByteArray): ByteArray {
        val d = Deflater(6, true)
        d.setInput(data); d.finish()
        val out = ByteArrayOutputStream()
        val buf = ByteArray(8192)
        while (!d.finished()) out.write(buf, 0, d.deflate(buf))
        d.end()
        return out.toByteArray()
    }

    fun inflateRaw(data: ByteArray): ByteArray {
        val i = Inflater(true)
        i.setInput(data)
        val out = ByteArrayOutputStream()
        val buf = ByteArray(8192)
        while (!i.finished()) {
            val n = i.inflate(buf)
            if (n == 0 && (i.needsInput() || i.needsDictionary())) break
            out.write(buf, 0, n)
        }
        i.end()
        return out.toByteArray()
    }
}

private fun ByteArray.hex(): String = joinToString("") { "%02x".format(it) }
private fun String.unhex(): ByteArray = ByteArray(length / 2) { substring(it * 2, it * 2 + 2).toInt(16).toByte() }

/** One logged-in Pronote session. */
class PronoteSession private constructor(
    private val http: OkHttpClient,
    private val root: String,
    private val attrs: Map<String, String>,
    private var key: ByteArray,
    private var iv: ByteArray,
    val params: JSONObject,
) {
    private var order = 1
    private val encrypt = attrs["CrA"] == "true"
    private val compress = attrs["CoA"] == "true"
    private val espace get() = attrs["a"].orEmpty()
    private val sessionId get() = attrs["h"].orEmpty()

    lateinit var user: JSONObject
        private set
    var onglets: Set<Int> = emptySet()
        private set
    /** Next mobile token (QR code / token logins), to store for the next login. */
    var nextToken: String? = null
        private set

    /** Calls are numbered and chained: Pronote accepts them one at a time, in order. */
    @Synchronized
    fun post(function: String, data: JSONObject? = null, onglet: Int? = null): JSONObject {
        val body = JSONObject()
        if (onglet != null) body.put("Signature", JSONObject().put("onglet", onglet))
        if (data != null) body.put("data", data)
        return rawPost(function, body)
    }

    private fun rawPost(function: String, payload: JSONObject, newIv: ByteArray? = null): JSONObject {
        var bytes: ByteArray? = null
        var sec: Any = payload
        if (compress) {
            val hexJson = payload.toString().toByteArray(Charsets.UTF_8).hex()
            bytes = PCrypto.deflateRaw(hexJson.toByteArray(Charsets.US_ASCII))
            sec = bytes.hex().uppercase()
        }
        if (encrypt) {
            sec = PCrypto.aes(Cipher.ENCRYPT_MODE, key, iv, bytes ?: payload.toString().toByteArray(Charsets.UTF_8)).hex().uppercase()
        }
        val no = PCrypto.aes(Cipher.ENCRYPT_MODE, key, iv, order.toString().toByteArray()).hex()
        val json = JSONObject().put("session", sessionId.toLong()).put("no", no).put("id", function).put("dataSec", sec)
        val req = Request.Builder()
            .url("$root/appelfonction/$espace/$sessionId/$no")
            .post(json.toString().toRequestBody("application/json".toMediaType()))
            .build()
        val text = http.newCall(req).execute().use { r ->
            if (!r.isSuccessful) throw PronoteException("Pronote ne répond pas (erreur ${r.code}).")
            r.body?.bytes()?.toString(Charsets.UTF_8).orEmpty()
        }
        order += 2
        val res = runCatching { JSONObject(text) }.getOrElse { throw PronoteException("Réponse de Pronote illisible.") }
        res.optJSONObject("Erreur")?.let { e ->
            throw PronoteException(
                when (e.optInt("G")) {
                    10 -> "La session Pronote a expiré."
                    25 -> "Trop de tentatives de connexion. Patiente quelques minutes avant de réessayer."
                    else -> e.optString("Titre").ifBlank { "Pronote a refusé la demande." }
                },
            )
        }
        if (newIv != null) iv = newIv
        var data: Any = res.opt("dataSec") ?: JSONObject()
        if (encrypt && data is String) {
            val plain = PCrypto.aes(Cipher.DECRYPT_MODE, key, iv, (data as String).unhex())
            data = if (compress) plain else JSONObject(plain.toString(Charsets.UTF_8))
        }
        if (compress) {
            val raw = when (data) { is ByteArray -> data as ByteArray; is String -> (data as String).unhex(); else -> null }
            if (raw != null) data = JSONObject(PCrypto.inflateRaw(raw).toString(Charsets.UTF_8))
        }
        return (data as? JSONObject) ?: JSONObject()
    }

    /** Week number of Pronote (1 = week of the first Monday of the school year). */
    fun week(d: LocalDate): Int = 1 + (ChronoUnit.DAYS.between(firstMonday, d) / 7).toInt()

    val firstMonday: LocalDate by lazy { pDate(params.optJSONObject("PremierLundi")?.optString("V")) ?: LocalDate.now() }

    companion object {
        private val rnd = SecureRandom()

        private fun client(mobile: Boolean): OkHttpClient {
            val store = mutableMapOf<String, Cookie>()
            return OkHttpClient.Builder()
                .cookieJar(object : CookieJar {
                    override fun saveFromResponse(url: HttpUrl, cookies: List<Cookie>) {
                        synchronized(store) { cookies.forEach { store[it.domain + it.path + it.name] = it } }
                    }
                    override fun loadForRequest(url: HttpUrl) = synchronized(store) { store.values.filter { it.matches(url) } }
                })
                .addInterceptor { chain ->
                    chain.proceed(chain.request().newBuilder().header("User-Agent", if (mobile) "iPhone" else "Mozilla/5.0 (X11; Ubuntu; Linux x86_64; rv:73.0) Gecko/20100101 Firefox/73.0").build())
                }
                .connectTimeout(20, TimeUnit.SECONDS).readTimeout(40, TimeUnit.SECONDS).build()
        }

        private fun attributes(html: String): Map<String, String> {
            val m = Regex("""Start ?\(\{([^}]*)\}\)""").find(html)
                ?: throw PronoteException("Cette adresse n'est pas une page Pronote. Vérifie l'adresse de ton espace Pronote.")
            return m.groupValues[1].split(",").mapNotNull { part ->
                val i = part.indexOf(':'); if (i < 0) null
                else part.substring(0, i).trim().trim('\'', '"') to part.substring(i + 1).trim().trim('\'', '"')
            }.toMap()
        }

        /** Opens a session and logs in. Blocking: call on Dispatchers.IO. */
        fun login(c: PronoteCredentials, pin: String? = null): PronoteSession {
            val http = client(c.mobile)
            val root = c.url.substringBefore('?').substringBeforeLast('/')
            val html = http.newCall(Request.Builder().url(c.url).get().build()).execute().use { r ->
                if (!r.isSuccessful) throw PronoteException("Impossible d'ouvrir Pronote (erreur ${r.code}).")
                r.body?.string().orEmpty()
            }
            if ("Votre adresse IP" in html && "suspendue" in html) throw PronoteException("Ton adresse IP est temporairement bloquée par Pronote.")
            val attrs = attributes(html)
            if (attrs["h"].isNullOrBlank()) throw PronoteException("Pronote n'a pas ouvert de session. Réessaie dans un instant.")

            val ivTemp = ByteArray(16).also { rnd.nextBytes(it) }
            val s = PronoteSession(http, root, attrs, PCrypto.md5(ByteArray(0)), ByteArray(16), JSONObject())
            val uuid = Base64.encodeToString(if (attrs["http"] == "true") PCrypto.rsa(ivTemp) else ivTemp, Base64.NO_WRAP)
            val fp = s.rawPost("FonctionParametres", JSONObject().put("data", JSONObject().put("Uuid", uuid).put("identifiantNav", JSONObject.NULL)), newIv = PCrypto.md5(ivTemp))
            val general = fp.optJSONObject("data")?.optJSONObject("General") ?: JSONObject()
            val session = PronoteSession(http, root, attrs, s.key, s.iv, general).also { it.order = s.order }
            session.authenticate(c, pin)
            return session
        }

        /** Decodes the JSON of a Pronote "application mobile" QR code with its 4-digit code. */
        fun fromQr(qr: String, pin: String, uuid: String): PronoteCredentials {
            val o = runCatching { JSONObject(qr) }.getOrElse { throw PronoteException("Ce QR code ne vient pas de Pronote.") }
            val url = o.optString("url").ifBlank { throw PronoteException("Ce QR code ne vient pas de Pronote.") }
            val key = PCrypto.md5(pin.toByteArray())
            fun dec(h: String) = runCatching { PCrypto.aes(Cipher.DECRYPT_MODE, key, ByteArray(16), h.unhex()).toString(Charsets.UTF_8) }
                .getOrElse { throw PronoteException("Code de confirmation incorrect.") }
            val login = dec(o.optString("login"))
            val jeton = dec(o.optString("jeton"))
            // The mobile application uses the "mobile." variant of the page, with these parameters.
            val base = url.substringBefore('?').substringBefore('#')
            val page = base.substringAfterLast('/')
            val fixed = base.substringBeforeLast('/') + "/" + (if (page.startsWith("mobile.")) page else "mobile.$page") +
                "?fd=1&bydlg=A6ABB224-12DD-4E31-AD3E-8A39A1C2C335&login=true"
            return PronoteCredentials(fixed, login, jeton, PronoteCredentials.Mode.QR, uuid)
        }

        /** "https://xxx.index-education.net/pronote/" → ".../pronote/eleve.html" (student space). */
        fun normalizeUrl(input: String): String {
            var u = input.trim()
            if (!u.startsWith("http")) u = "https://$u"
            val url = u.toHttpUrlOrNull() ?: throw PronoteException("Adresse Pronote invalide.")
            val segs = url.pathSegments.filter { it.isNotBlank() }.toMutableList()
            if (segs.lastOrNull()?.endsWith(".html") == true) {
                if (segs.last().startsWith("mobile.")) segs[segs.lastIndex] = segs.last().removePrefix("mobile.")
            } else segs += "eleve.html"
            return url.newBuilder().encodedPath("/" + segs.joinToString("/")).query(null).fragment(null).build().toString()
        }

        fun pDate(s: String?): LocalDate? {
            if (s.isNullOrBlank()) return null
            val d = s.substringBefore(' ')
            return runCatching { LocalDate.parse(d, DateTimeFormatter.ofPattern("dd/MM/yyyy")) }.getOrNull()
                ?: runCatching { LocalDate.parse(d, DateTimeFormatter.ofPattern("dd/MM/yy")) }.getOrNull()
        }

        fun pDateTime(s: String?): LocalDateTime? {
            if (s.isNullOrBlank()) return null
            return runCatching { LocalDateTime.parse(s, DateTimeFormatter.ofPattern("dd/MM/yyyy HH:mm:ss")) }.getOrNull()
                ?: pDate(s)?.atStartOfDay()
        }
    }

    private fun authenticate(c: PronoteCredentials, pin: String?) {
        val mobile = c.mobile
        val qr = c.mode == PronoteCredentials.Mode.QR
        val ident = JSONObject()
            .put("genreConnexion", 0).put("genreEspace", espace.toIntOrNull() ?: 3).put("identifiant", c.username)
            .put("pourENT", false).put("enConnexionAuto", false).put("demandeConnexionAuto", false)
            .put("demandeConnexionAppliMobile", qr).put("demandeConnexionAppliMobileJeton", qr)
            .put("enConnexionAppliMobile", c.mode == PronoteCredentials.Mode.TOKEN).put("uuidAppliMobile", if (mobile) c.uuid else "").put("loginTokenSAV", "")
        val idr = post("Identification", ident).optJSONObject("data") ?: JSONObject()
        val challenge = idr.optString("challenge")
        var user = c.username
        var pass = c.password
        if (idr.optBoolean("modeCompLog")) user = user.lowercase()
        if (idr.optBoolean("modeCompMdp")) pass = pass.lowercase()
        val hash = PCrypto.sha256Hex(idr.optString("alea") + pass)
        val authKey = PCrypto.md5((user + hash).toByteArray())
        val ch = PCrypto.aes(Cipher.ENCRYPT_MODE, authKey, iv, challenge.toByteArray()).hex()
        val auth = post("Authentification", JSONObject().put("connexion", 0).put("challenge", ch).put("espace", espace.toIntOrNull() ?: 3))
            .optJSONObject("data") ?: JSONObject()
        val cle = auth.optString("cle")
        if (cle.isBlank()) {
            throw PronoteException(if (mobile) "La connexion par QR code a expiré. Génère un nouveau QR code dans Pronote." else "Identifiant ou mot de passe incorrect.")
        }
        // New session key: MD5 of the byte list sent by the server, decrypted with the password key.
        val work = PCrypto.aes(Cipher.DECRYPT_MODE, authKey, iv, cle.unhex()).toString(Charsets.UTF_8)
        key = PCrypto.md5(work.split(",").map { it.trim().toInt().toByte() }.toByteArray())

        auth.optJSONObject("actionsDoubleAuth")?.optString("V")?.let { v ->
            val actions = runCatching { JSONArray(v) }.getOrNull()?.let { a -> (0 until a.length()).map { a.optInt(it) } }.orEmpty()
            val verifyPin = 3 in actions
            val register = 3 in actions || 5 in actions
            var encPin: String? = null
            if (verifyPin) {
                if (pin.isNullOrBlank()) throw PronoteException("Ton compte Pronote est protégé par un code PIN.", needPin = true)
                encPin = PCrypto.aes(Cipher.ENCRYPT_MODE, key, iv, pin.toByteArray()).hex()
                val r = post("SecurisationCompteDoubleAuth", JSONObject().put("action", 0).put("codePin", encPin))
                if (r.optJSONObject("data")?.optBoolean("result") != true) throw PronoteException("Code PIN incorrect.", needPin = true)
            }
            if (register) {
                val d = JSONObject().put("action", 3).put("avecIdentification", true).put("strIdentification", c.deviceName)
                encPin?.let { d.put("codePin", it) }
                post("SecurisationCompteDoubleAuth", d)
            }
        }
        nextToken = auth.optString("jetonConnexionAppliMobile").takeIf { it.isNotBlank() }

        val pu = post("ParametresUtilisateur").optJSONObject("data") ?: JSONObject()
        this.user = pu.optJSONObject("ressource") ?: JSONObject()
        val set = mutableSetOf<Int>()
        fun walk(x: Any?) {
            when (x) {
                is JSONArray -> for (i in 0 until x.length()) walk(x.opt(i))
                is JSONObject -> { x.optInt("G", -1).takeIf { it >= 0 }?.let(set::add); x.keys().forEach { walk(x.opt(it)) } }
            }
        }
        walk(pu.opt("listeOnglets"))
        onglets = set
        // 3: student space (web), 6: student space (mobile). Parents and teachers are not supported yet.
        if (espace != "3" && espace != "6") {
            throw PronoteException("Pour l'instant, Ardoise ne gère que l'espace Élèves de Pronote (pas encore les comptes parents).")
        }
    }

}

/**
 * Answers the École Directe paths used by the app with data from Pronote, translated to the
 * École Directe format (see [DemoData] for the same idea with fictional data).
 */
class PronoteBridge(private var creds: PronoteCredentials, private val onToken: (PronoteCredentials) -> Unit) {
    @Volatile private var session: PronoteSession? = null
    private val lock = Mutex()
    private val D = DateTimeFormatter.ISO_LOCAL_DATE
    private val DT = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm")
    /** Pronote homework ids ("147#…") by the Int id given to the app. */
    private val homeworkIds = java.util.concurrent.ConcurrentHashMap<Int, String>()

    val studentId: Int get() = creds.username.hashCode().let { if (it < 0) -it else it }.coerceAtLeast(1)

    suspend fun connect(pin: String? = null): PronoteSession = withContext(Dispatchers.IO) {
        lock.withLock {
            val s = PronoteSession.login(creds, pin)
            session = s
            // Each QR / token login gives the token of the next one.
            s.nextToken?.let { t -> if (creds.mobile) { creds = creds.copy(password = t, mode = PronoteCredentials.Mode.TOKEN); onToken(creds) } }
            s
        }
    }

    private suspend fun <T> withSession(block: (PronoteSession) -> T): T = withContext(Dispatchers.IO) {
        val s = session ?: connect()
        try { block(s) } catch (e: PronoteException) {
            // Expired or broken session: log in again once.
            block(connect())
        }
    }

    private fun ok(data: Any) = JSONObject().put("code", 200).put("token", "pronote").put("data", data)

    fun account(s: PronoteSession): JSONObject {
        val u = s.user
        val full = u.optString("L")
        // Pronote gives "NOM Prénom": the leading upper-case words are the last name.
        val words = full.split(' ').filter { it.isNotBlank() }
        val last = words.takeWhile { w -> w == w.uppercase() && w.any { it.isLetter() } }.ifEmpty { words.take(1) }
        val first = words.drop(last.size).joinToString(" ")
        val school = u.optJSONObject("Etablissement")?.optJSONObject("V")?.optString("L").orEmpty()
        val cls = u.optJSONObject("classeDEleve")?.optString("L").orEmpty()
        val y = s.firstMonday.let { if (it.monthValue >= 7) it.year else it.year - 1 }
        return JSONObject().put(
            "accounts", JSONArray().put(
                JSONObject().put("id", studentId).put("main", true).put("typeCompte", "E")
                    .put("prenom", first).put("nom", last.joinToString(" ")).put("nomEtablissement", school)
                    .put("anneeScolaireCourante", "$y-${y + 1}").put("source", "pronote")
                    .put("profile", JSONObject().put("classe", JSONObject().put("libelle", cls)).put("photo", "")),
            ),
        )
    }

    suspend fun respond(path: String, verbe: String, payload: JSONObject): JSONObject {
        val p = path.substringBefore('?').lowercase()
        return when {
            p.endsWith("/notes.awp") -> ok(if (payload.optString("anneeScolaire").isNotBlank()) JSONObject().put("periodes", JSONArray()).put("notes", JSONArray()) else withSession(::grades))
            p.endsWith("/emploidutemps.awp") -> {
                val from = runCatching { LocalDate.parse(payload.optString("dateDebut")) }.getOrDefault(LocalDate.now())
                ok(withSession { timetable(it, from) })
            }
            p.endsWith("/cahierdetexte.awp") && verbe == "put" -> { withSession { setDone(it, payload) }; ok(JSONObject()) }
            p.endsWith("/cahierdetexte.awp") -> ok(withSession { homework(it).first })
            p.contains("/cahierdetexte/") -> {
                val day = runCatching { LocalDate.parse(p.substringAfterLast('/').removeSuffix(".awp")) }.getOrDefault(LocalDate.now())
                ok(withSession { homeworkDay(it, day) })
            }
            p.endsWith("/messages.awp") -> ok(JSONObject().put("messages", JSONObject().put("received", JSONArray())))
            p.endsWith("/viescolaire.awp") -> ok(JSONObject().put("absencesRetards", JSONArray()).put("sanctionsEncouragements", JSONArray()))
            p.endsWith("/timelineaccueilcommun.awp") -> ok(JSONObject().put("postits", JSONArray()))
            p.endsWith("/timeline.awp") -> ok(JSONArray())
            p.endsWith("documents.awp") -> ok(JSONObject())
            else -> ok(JSONObject())
        }
    }

    // ---------- Grades ----------

    private fun num(o: JSONObject?, key: String): String = o?.optJSONObject(key)?.optString("V").orEmpty()

    /** Special grades are sent as "|1" (absent), "|2" (exempted)… */
    private fun grade(v: String): String = if (v.startsWith("|")) when (v.getOrNull(1)) {
        '1' -> "Abs"; '2' -> "Disp"; '3' -> "NN"; '4' -> "Inap"; '5' -> "NR"; '6' -> "Abs"; '7' -> "NR"; '8' -> "Fél"; else -> "—"
    } else v

    private fun code(name: String): String = name.uppercase().replace(Regex("[^A-Z0-9ÉÈÀÙÂÊÎÔÛÇ]+"), "_").trim('_').take(24).ifBlank { "MAT" }

    private fun grades(s: PronoteSession): JSONObject {
        val all = s.params.optJSONArray("ListePeriodes").objectsP()
        // One family of periods (trimesters, or semesters), like on the Pronote home page.
        val genre = all.firstOrNull { it.optInt("G") == 1 }?.optInt("G") ?: all.firstOrNull { it.optInt("G") > 0 }?.optInt("G") ?: 0
        val pers = all.filter { it.optInt("G") == genre }
        val periodes = JSONArray()
        val notes = JSONArray()
        val today = LocalDate.now()
        for (per in pers) {
            val start = PronoteSession.pDate(per.optJSONObject("dateDebut")?.optString("V"))
            val end = PronoteSession.pDate(per.optJSONObject("dateFin")?.optString("V"))
            if (start != null && start.isAfter(today)) {
                periodes.put(periodJson(per, start, end, JSONArray(), null, null)); continue
            }
            val r = runCatching {
                s.post("DernieresNotes", JSONObject().put("Periode", JSONObject().put("N", per.optString("N")).put("L", per.optString("L"))), 198)
                    .optJSONObject("data") ?: JSONObject()
            }.getOrDefault(JSONObject())
            val disciplines = JSONArray()
            r.optJSONObject("listeServices")?.optJSONArray("V").objectsP().forEach { sv ->
                val name = sv.optString("L")
                disciplines.put(
                    JSONObject().put("codeMatiere", code(name)).put("discipline", name).put("coef", 1)
                        .put("moyenne", grade(num(sv, "moyEleve"))).put("moyenneClasse", num(sv, "moyClasse"))
                        .put("moyenneMin", num(sv, "moyMin")).put("moyenneMax", num(sv, "moyMax"))
                        .put("professeurs", JSONArray()).put("appreciations", JSONArray()),
                )
            }
            r.optJSONObject("listeDevoirs")?.optJSONArray("V").objectsP().forEach { g ->
                val subject = g.optJSONObject("service")?.optJSONObject("V")?.optString("L").orEmpty()
                val value = grade(num(g, "note"))
                val outOf = num(g, "bareme").ifBlank { "20" }
                notes.put(
                    JSONObject().put("id", g.optString("N")).put("devoir", g.optString("commentaire").ifBlank { "Évaluation" })
                        .put("codeMatiere", code(subject)).put("libelleMatiere", subject).put("codePeriode", per.optString("N"))
                        .put("typeDevoir", if (g.optBoolean("estBonus")) "BONUS" else if (g.optBoolean("estFacultatif")) "FACULTATIF" else "")
                        .put("date", PronoteSession.pDate(num(g, "date"))?.format(D).orEmpty())
                        .put("valeur", value).put("noteSur", outOf).put("coef", g.optDouble("coefficient", 1.0).let { if (it % 1.0 == 0.0) it.toInt().toString() else it.toString() })
                        .put("moyenneClasse", num(g, "moyenne")).put("minClasse", num(g, "noteMin")).put("maxClasse", num(g, "noteMax"))
                        .put("nonSignificatif", g.optBoolean("estFacultatif") && !g.optBoolean("estBonus"))
                        .put("enLettre", value.toDoubleOrNull() == null && value.replace(',', '.').toDoubleOrNull() == null),
                )
            }
            periodes.put(periodJson(per, start, end, disciplines, num(r, "moyGenerale").takeIf { it.isNotBlank() }, num(r, "moyGeneraleClasse").takeIf { it.isNotBlank() }))
        }
        return JSONObject().put("periodes", periodes).put("notes", notes)
    }

    private fun periodJson(per: JSONObject, start: LocalDate?, end: LocalDate?, disciplines: JSONArray, general: String?, classGeneral: String?) =
        JSONObject().put("codePeriode", per.optString("N")).put("idPeriode", per.optString("N")).put("periode", per.optString("L"))
            .put("annuel", false).put("dateDebut", start?.format(D).orEmpty()).put("dateFin", end?.format(D).orEmpty())
            .put("cloture", end != null && LocalDate.now().isAfter(end))
            .put("ensembleMatieres", JSONObject().put("disciplines", disciplines).apply {
                general?.let { put("moyenneGenerale", it) }
                classGeneral?.let { put("moyenneClasse", it) }
            })

    // ---------- Timetable ----------

    private fun timetable(s: PronoteSession, monday: LocalDate): JSONArray {
        val w = s.week(monday)
        val res = JSONObject(s.user.toString())
        val data = JSONObject().put("ressource", res).put("Ressource", res).put("avecAbsencesEleve", false).put("avecConseilDeClasse", true)
            .put("estEDTPermanence", false).put("avecAbsencesRessource", true).put("avecDisponibilites", true).put("avecInfosPrefsGrille", true)
            .put("NumeroSemaine", w).put("numeroSemaine", w)
        val r = s.post("PageEmploiDuTemps", data, 16).optJSONObject("data") ?: JSONObject()
        val ends = s.params.optJSONObject("ListeHeuresFin")?.optJSONArray("V").objectsP()
        val starts = s.params.optJSONObject("ListeHeures")?.optJSONArray("V").objectsP()
        val out = JSONArray()
        r.optJSONArray("ListeCours").objectsP().forEach { c ->
            val start = PronoteSession.pDateTime(c.optJSONObject("DateDuCours")?.optString("V")) ?: return@forEach
            val end = PronoteSession.pDateTime(c.optJSONObject("DateDuCoursFin")?.optString("V"))
                ?: endOf(c, start, ends, starts)
            var subject = ""; val teachers = mutableListOf<String>(); val rooms = mutableListOf<String>(); val groups = mutableListOf<String>()
            c.optJSONObject("ListeContenus")?.optJSONArray("V").objectsP().forEach { x ->
                when (x.optInt("G", -1)) {
                    16 -> subject = x.optString("L"); 3 -> teachers += x.optString("L"); 17 -> rooms += x.optString("L"); 2 -> groups += x.optString("L")
                }
            }
            val status = c.optString("Statut")
            val cancelled = c.optBoolean("estAnnule")
            out.put(
                JSONObject().put("id", c.optString("N")).put("matiere", subject.ifBlank { c.optString("memo").ifBlank { status } })
                    .put("codeMatiere", code(subject)).put("prof", teachers.joinToString(", ")).put("salle", rooms.joinToString(", "))
                    .put("groupe", groups.joinToString(", ")).put("color", c.optString("CouleurFond"))
                    .put("start_date", start.format(DT)).put("end_date", end.format(DT))
                    .put("isAnnule", cancelled).put("isModifie", !cancelled && status.isNotBlank())
                    .put("typeCours", if (c.optBoolean("estRetenue")) "RETENUE" else "COURS")
                    .put("devoirAFaire", c.optBoolean("AvecTafPublie")),
            )
        }
        return out
    }

    /** Pronote gives a "place" in the week grid and a duration in slots. */
    private fun endOf(c: JSONObject, start: LocalDateTime, ends: List<JSONObject>, starts: List<JSONObject>): LocalDateTime {
        val place = c.optInt("place", -1)
        val duree = c.optInt("duree", 1).coerceAtLeast(1)
        fun time(l: String) = runCatching { LocalTime.parse(l.replace('h', ':').padStart(5, '0')) }.getOrNull()
        if (place >= 0 && ends.size > 1) {
            val endPlace = place % (ends.size - 1) + duree - 1
            ends.firstOrNull { it.optInt("G") == endPlace }?.optString("L")?.let(::time)?.let { return start.with(it) }
        }
        // Fallback: slot length from the grid of start times.
        val t = starts.mapNotNull { time(it.optString("L")) }
        val slot = if (t.size > 1) ChronoUnit.MINUTES.between(t[0], t[1]) else 60
        return start.plusMinutes(slot * duree)
    }

    // ---------- Homework ----------

    private fun localId(n: String): Int = (n.hashCode() and 0x7fffffff).coerceAtLeast(1).also { homeworkIds[it] = n }

    @Volatile private var hwCache: Triple<PronoteSession, Long, Pair<JSONObject, List<JSONObject>>>? = null

    /** The list is asked once for the list and the detail of each day (kept 60 s). */
    private fun homework(s: PronoteSession): Pair<JSONObject, List<JSONObject>> = synchronized(this) {
        hwCache?.let { (cs, at, v) -> if (cs === s && System.currentTimeMillis() - at < 60_000) return v }
        homeworkFetch(s).also { hwCache = Triple(s, System.currentTimeMillis(), it) }
    }

    private fun homeworkFetch(s: PronoteSession): Pair<JSONObject, List<JSONObject>> {
        val today = LocalDate.now()
        // Like École Directe: homework from today on, over the next weeks.
        val from = s.week(today).coerceAtLeast(1)
        val to = from + 4
        val r = s.post("PageCahierDeTexte", JSONObject().put("domaine", JSONObject().put("_T", 8).put("V", "[$from..$to]")), 88)
            .optJSONObject("data") ?: JSONObject()
        val list = r.optJSONObject("ListeTravauxAFaire")?.optJSONArray("V").objectsP()
        val o = JSONObject()
        list.forEach { h ->
            val due = PronoteSession.pDate(h.optJSONObject("PourLe")?.optString("V")) ?: return@forEach
            if (due.isBefore(today)) return@forEach
            val subject = h.optJSONObject("Matiere")?.optJSONObject("V")?.optString("L").orEmpty()
            val arr = o.optJSONArray(due.format(D)) ?: JSONArray().also { o.put(due.format(D), it) }
            arr.put(
                JSONObject().put("idDevoir", localId(h.optString("N"))).put("matiere", subject).put("codeMatiere", code(subject))
                    .put("donneLe", PronoteSession.pDate(h.optJSONObject("DonneLe")?.optString("V"))?.format(D).orEmpty())
                    .put("aFaire", true).put("effectue", h.optBoolean("TAFFait")).put("interrogation", false)
                    .put("rendreEnLigne", h.optBoolean("avecRendu") && h.optInt("genreRendu") == 1),
            )
        }
        return o to list
    }

    private fun homeworkDay(s: PronoteSession, day: LocalDate): JSONObject {
        val matieres = JSONArray()
        homework(s).second.forEach { h ->
            if (PronoteSession.pDate(h.optJSONObject("PourLe")?.optString("V")) != day) return@forEach
            val subject = h.optJSONObject("Matiere")?.optJSONObject("V")?.optString("L").orEmpty()
            val teacher = h.optJSONObject("listeProfesseurs")?.optJSONArray("V").objectsP().joinToString(", ") { it.optString("L") }
            val html = h.optJSONObject("descriptif")?.optString("V").orEmpty()
            val docs = JSONArray()
            h.optJSONObject("ListePieceJointe")?.optJSONArray("V").objectsP().forEach { docs.put(JSONObject().put("libelle", it.optString("L"))) }
            val id = localId(h.optString("N"))
            matieres.put(
                JSONObject().put("id", id).put("matiere", subject).put("codeMatiere", code(subject)).put("nomProf", if (teacher.isBlank()) "" else " par $teacher")
                    .put("aFaire", JSONObject().put("idDevoir", id).put("contenu", b64(html)).put("documents", docs)
                        .put("contenuDeSeance", JSONObject().put("contenu", ""))),
            )
        }
        return JSONObject().put("date", day.format(D)).put("matieres", matieres)
    }

    private fun setDone(s: PronoteSession, payload: JSONObject) {
        val list = JSONArray()
        fun add(key: String, done: Boolean) = payload.optJSONArray(key)?.let { a ->
            for (i in 0 until a.length()) homeworkIds[a.optInt(i)]?.let { list.put(JSONObject().put("N", it).put("TAFFait", done)) }
        }
        add("idDevoirsEffectues", true)
        add("idDevoirsNonEffectues", false)
        if (list.length() > 0) { s.post("SaisieTAFFaitEleve", JSONObject().put("listeTAF", list), 88); hwCache = null }
    }

    private fun b64(s: String) = Base64.encodeToString(s.toByteArray(), Base64.NO_WRAP)
}

private fun JSONArray?.objectsP(): List<JSONObject> =
    if (this == null) emptyList() else (0 until length()).mapNotNull { optJSONObject(it) }

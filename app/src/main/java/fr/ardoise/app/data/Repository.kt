package fr.ardoise.app.data

import android.content.Context
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import org.json.JSONObject
import java.time.LocalDate

data class Fetched<T>(val data: T, val fromCache: Boolean, val time: Long)

sealed interface LoginOutcome {
    data class LoggedIn(val account: Account, val offline: Boolean = false) : LoginOutcome
    data class NeedQcm(val question: QcmQuestion) : LoginOutcome
}

class Repository(private val appContext: Context) {
    val context get() = appContext
    val api = EdApi()
    private val secure = SecureStore(context)
    private val cache = DiskCache(context)
    val settings = SettingsStore(context)
    val avatars = AvatarStore(context)

    var account: Account? = null
        private set

    private var sessionCreds: Pair<String, String>? = null
    private var pendingRemember = false

    init {
        api.reloginHandler = {
            val (u, p) = sessionCreds ?: throw EdException(525, EdApi.friendly(525, ""))
            val r = api.login(u, p, storedFa())
            if (r !is LoginResult.Success) throw EdException(525, EdApi.friendly(525, ""))
        }
    }

    private fun storedFa(): Pair<String, String>? {
        val cn = secure.get("fa_cn") ?: return null
        val cv = secure.get("fa_cv") ?: return null
        return cn to cv
    }

    /** Read once: the secure store decrypts through the Android Keystore. */
    var isDemo: Boolean = secure.get("demo") == "1"
        private set

    val hasSavedLogin: Boolean get() = isDemo || secure.get("pronote") != null || (secure.get("username") != null && secure.get("password") != null)

    /** The account comes from Pronote instead of École Directe. */
    val isPronote: Boolean get() = api.pronote != null

    /**
     * Logs in to Pronote (identifiers or QR code). [remember] keeps what is needed for the next
     * login, encrypted: the identifiers, or the mobile token (renewed at each login).
     */
    suspend fun loginPronote(creds: PronoteCredentials, remember: Boolean, pin: String? = null): LoginOutcome {
        if (isDemo) { secure.put("demo", null); isDemo = false; api.demo = false; cache.clear() }
        val bridge = PronoteBridge(creds) { updated -> if (remember) secure.put("pronote", updated.toJson()) }
        val session = bridge.connect(pin)
        if (remember && creds.mode == PronoteCredentials.Mode.PASSWORD) secure.put("pronote", creds.toJson())
        api.pronote = bridge
        api.token = "pronote"
        val data = bridge.account(session)
        val acc = Account.parse(data)
        account = acc
        cache.put("account", data.toString())
        return LoginOutcome.LoggedIn(acc)
    }

    /** Opens Ardoise with a fictional student, without any École Directe account. */
    fun startDemo(): LoginOutcome {
        secure.put("demo", "1")
        isDemo = true
        api.pronote = null
        api.demo = true
        api.token = "demo"
        val data = DemoData.account()
        val acc = Account.parse(data)
        account = acc
        cache.put("account", data.toString())
        return LoginOutcome.LoggedIn(acc)
    }

    suspend fun login(username: String, password: String, remember: Boolean): LoginOutcome {
        if (isDemo) { secure.put("demo", null); isDemo = false; api.demo = false; cache.clear() }
        api.pronote = null
        sessionCreds = username to password
        pendingRemember = remember
        return when (val r = api.login(username, password, storedFa())) {
            is LoginResult.Success -> finish(r.data)
            LoginResult.DoubleAuth -> LoginOutcome.NeedQcm(api.qcmQuestion())
        }
    }

    suspend fun answerQcm(option: QcmOption): LoginOutcome {
        val (cn, cv) = api.qcmAnswer(option)
        secure.put("fa_cn", cn)
        secure.put("fa_cv", cv)
        val (u, p) = sessionCreds ?: throw EdException(-1, "Session perdue, reconnectez-vous.")
        return when (val r = api.login(u, p, cn to cv)) {
            is LoginResult.Success -> finish(r.data)
            LoginResult.DoubleAuth -> LoginOutcome.NeedQcm(api.qcmQuestion())
        }
    }

    private fun finish(data: JSONObject): LoginOutcome {
        val acc = Account.parse(data)
        account = acc
        cache.put("account", data.toString())
        val (u, p) = sessionCreds!!
        if (pendingRemember) {
            secure.put("username", u)
            secure.put("password", p)
        }
        return LoginOutcome.LoggedIn(acc)
    }

    /** Silent login at startup; falls back to the cached account when offline. */
    suspend fun autoLogin(): LoginOutcome? {
        if (isDemo) return startDemo()
        PronoteCredentials.fromJson(secure.get("pronote"))?.let { creds ->
            return try {
                loginPronote(creds, remember = true)
            } catch (e: PronoteException) {
                offlinePronote(creds) ?: throw e
            } catch (e: Exception) {
                offlinePronote(creds) ?: throw e
            }
        }
        val u = secure.get("username") ?: return null
        val p = secure.get("password") ?: return null
        return try {
            login(u, p, remember = true)
        } catch (e: EdException) {
            if (e.code == 505) throw e
            offlineAccount() ?: throw e
        } catch (e: Exception) {
            offlineAccount() ?: throw e
        }
    }

    /** Offline: cached data, and Pronote is contacted again at the next refresh. */
    private fun offlinePronote(creds: PronoteCredentials): LoginOutcome? {
        api.pronote = PronoteBridge(creds) { updated -> secure.put("pronote", updated.toJson()) }
        return offlineAccount()
    }

    private fun offlineAccount(): LoginOutcome? {
        val (json, _) = cache.get("account") ?: return null
        val acc = runCatching { Account.parse(JSONObject(json)) }.getOrNull() ?: return null
        account = acc
        return LoginOutcome.LoggedIn(acc, offline = true)
    }

    fun logout() {
        android.util.Log.d("Ardoise", "logout requested", Throwable("logout trace"))
        secure.clear()
        isDemo = false
        api.demo = false
        api.pronote = null
        cache.clear()
        docsDir().deleteRecursively()
        avatars.clear()
        api.token = null
        account = null
        sessionCreds = null
        runCatching { LiveLesson.update(appContext) }
    }

    // ---------- Data with offline fallback ----------

    private suspend fun <T> fetch(key: String, remote: suspend () -> JSONObject, parse: (JSONObject) -> T): Fetched<T> {
        return try {
            val json = remote()
            val parsed = parse(json)
            cache.put(key, json.toString())
            Fetched(parsed, false, System.currentTimeMillis())
        } catch (e: Exception) {
            val (cached, time) = cache.get(key) ?: throw e
            Fetched(parse(JSONObject(cached)), true, time)
        }
    }

    /** Grades of a previous school year ("2024-2025"), when École Directe still serves them. */
    suspend fun gradesForYear(student: Student, year: String) = fetch("grades_${student.id}_$year", {
        api.call("eleves/${student.id}/notes.awp", payload = JSONObject().put("anneeScolaire", year))
    }, GradesData::parse)

    fun cached(key: String): JSONObject? = cache.get(key)?.first?.let { runCatching { JSONObject(it) }.getOrNull() }

    suspend fun grades(student: Student) = fetch("grades_${student.id}", {
        api.call("eleves/${student.id}/notes.awp", payload = JSONObject().put("anneeScolaire", ""))
    }, GradesData::parse)

    suspend fun timetable(student: Student, monday: LocalDate) = fetch("tt_${student.id}_$monday", {
        api.call(
            "E/${student.id}/emploidutemps.awp",
            payload = JSONObject()
                .put("dateDebut", monday.toString())
                .put("dateFin", monday.plusDays(6).toString())
                .put("avecTrous", false),
        )
    }, Lesson::parseList)

    suspend fun homework(student: Student, withDetails: Boolean = true): Fetched<List<Homework>> = coroutineScope {
        val list = fetch("hw_${student.id}", { api.call("Eleves/${student.id}/cahierdetexte.awp") }, Homework::parseList)
        if (!withDetails) return@coroutineScope list
        val dates = list.data.map { it.due }.distinct()
        val details = dates.map { d ->
            async {
                runCatching {
                    fetch("hwday_${student.id}_$d", {
                        api.call("Eleves/${student.id}/cahierdetexte/$d.awp")
                    }, Homework::parseDay).data
                }.getOrDefault(emptyMap())
            }
        }.awaitAll().fold(mutableMapOf<Int, (Homework) -> Homework>()) { acc, m -> acc.apply { putAll(m) } }
        list.copy(data = list.data.map { h -> details[h.id]?.invoke(h) ?: h })
    }

    suspend fun setHomeworkDone(student: Student, id: Int, done: Boolean) {
        val payload = JSONObject()
            .put("idDevoirsEffectues", org.json.JSONArray().apply { if (done) put(id) })
            .put("idDevoirsNonEffectues", org.json.JSONArray().apply { if (!done) put(id) })
        api.call("Eleves/${student.id}/cahierdetexte.awp", verbe = "put", payload = payload)
    }

    suspend fun schoolLife(student: Student) = fetch("vs_${student.id}", {
        api.call("eleves/${student.id}/viescolaire.awp")
    }, SchoolLife::parse)

    private fun messagesBase(student: Student): String {
        val acc = account
        return if (acc != null && acc.isParent) "familles/${acc.id}" else "eleves/${student.id}"
    }

    suspend fun messages(student: Student) = fetch("msg_${student.id}", {
        api.call(
            "${messagesBase(student)}/messages.awp?force=false&typeRecuperation=received&idClasseur=0" +
                "&orderBy=date&order=desc&query=&onlyRead=&page=0&itemsPerPage=100&getAll=0",
            payload = JSONObject().put("anneeMessages", account?.schoolYear ?: Account.defaultSchoolYear()),
        )
    }, MessageItem::parseList)

    suspend fun message(student: Student, id: Int) = fetch("msgc_${student.id}_$id", {
        api.call(
            "${messagesBase(student)}/messages/$id.awp",
            query = "&mode=destinataire",
            payload = JSONObject().put("anneeMessages", account?.schoolYear ?: Account.defaultSchoolYear()),
        )
    }) { root ->
        val d = root.optJSONObject("data") ?: JSONObject()
        MessageContent(decodeB64(d.str("content")), d.optJSONArray("files").objects().map { it.str("libelle") })
    }

    suspend fun homeFeed(student: Student): Fetched<HomeFeed> = coroutineScope {
        val postits = async {
            runCatching {
                fetch("postits_${student.id}", { api.call("E/${student.id}/timelineAccueilCommun.awp") }, ::parsePostits)
            }.getOrNull()
        }
        val timeline = async {
            runCatching {
                fetch("timeline_${student.id}", { api.call("eleves/${student.id}/timeline.awp") }, ::parseTimeline)
            }.getOrNull()
        }
        val p = postits.await()
        val t = timeline.await()
        if (p == null && t == null) throw EdException(-1, "Impossible de charger les actualités.")
        Fetched(
            HomeFeed(p?.data.orEmpty(), t?.data.orEmpty()),
            fromCache = (p?.fromCache ?: true) && (t?.fromCache ?: true),
            time = maxOf(p?.time ?: 0, t?.time ?: 0),
        )
    }

    suspend fun photo(url: String): ByteArray? = if (url.isBlank()) null else api.download(url)

    // ---------- Report cards and documents ----------

    /** Documents of one school year; previous years come from the École Directe archives. */
    suspend fun documents(student: Student, year: String, current: Boolean) = fetch("docs_${student.id}_$year", {
        val path = if (account?.isParent == true) "familleDocuments.awp" else "elevesDocuments.awp"
        api.call(path, query = "&archive=" + if (current) "" else year)
    }) { SchoolDocs.parse(it, year, archive = !current, studentId = student.id) }

    private fun docsDir() = java.io.File(appContext.filesDir, "documents" + Profiles.suffix(appContext))

    /** Where a downloaded document is kept (private to the app, deleted at logout). */
    fun documentFile(doc: SchoolDoc): java.io.File? =
        java.io.File(docsDir(), "${doc.studentId}/${doc.year}").listFiles()?.firstOrNull { it.name.startsWith("${doc.category.key}_${doc.id}.") }

    /** Returns the document file, downloading it the first time. */
    suspend fun openDocument(doc: SchoolDoc): java.io.File {
        documentFile(doc)?.takeIf { it.length() > 0 }?.let { return it }
        val bytes = api.downloadDocument(doc.id, doc.type, if (doc.archive) doc.year else null)
        val ext = SchoolDocs.extension(SchoolDocs.mime(bytes))
        return kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
            val dir = java.io.File(docsDir(), "${doc.studentId}/${doc.year}").apply { mkdirs() }
            java.io.File(dir, "${doc.category.key}_${doc.id}.$ext").also { it.writeBytes(bytes) }
        }
    }
}

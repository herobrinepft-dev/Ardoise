package fr.ardoise.app.data

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.OffsetDateTime
import java.time.temporal.IsoFields
import java.time.temporal.TemporalAdjusters
import java.util.concurrent.TimeUnit
import kotlin.math.roundToInt

/**
 * TurboSelf (school canteen: balance, meal bookings, history, QR code).
 *
 * Unofficial: it talks to the same REST API as the TurboSelf mobile app. The login and password
 * are sent only to TurboSelf, and kept encrypted on this phone (Android Keystore), like the
 * École Directe ones. Nothing goes through Ardoise's server.
 */
object TurboSelf {
    private const val BASE = "https://api-rest-prod.incb.fr/api"
    // The API is made for the official app; this is the client name it expects.
    private const val UA = "MyTurboself/86 CFNetwork/3890.100.1 Darwin/27.0.0"
    private val JSON_TYPE = "application/json; charset=utf-8".toMediaType()

    private val http = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .build()

    class TsException(val code: Int, message: String) : Exception(message)

    data class Host(
        val firstName: String,
        val lastName: String,
        val division: String,
        /** Price of one lunch, in cents (0 when unknown). */
        val lunchPrice: Int,
        val cardNumber: String,
        val canBook: Boolean,
        val schoolId: Int,
    ) { val fullName get() = "$firstName $lastName".trim() }

    data class School(val name: String, val city: String, val message: String, val qrAllowed: Boolean)

    data class Balance(val label: String, val cents: Int, val estimatedCents: Int?, val estimatedNote: String)

    data class Day(val weekId: Int, val dayOfWeek: Int, val date: LocalDate, val booked: Int, val canBook: Boolean, val message: String)

    data class Week(val id: Int, val number: Int, val monday: LocalDate, val terminal: String, val days: List<Day>)

    data class WeekLoad(val data: Week? = null, val loading: Boolean = false, val error: String? = null, val updated: Long = 0)

    data class Movement(val date: LocalDateTime?, val label: String, val cents: Int)

    data class Snapshot(
        val host: Host,
        val school: School?,
        val balances: List<Balance>,
        val history: List<Movement>,
        val updated: Long = System.currentTimeMillis(),
    ) {
        val mainBalance get() = balances.firstOrNull()
        /** Meals left with the main balance, when the meal price is known. */
        val mealsLeft get() = mainBalance?.takeIf { host.lunchPrice > 0 }?.let { (it.cents / host.lunchPrice).coerceAtLeast(0) }
    }

    sealed interface State {
        data object Disconnected : State
        data class Loading(val previous: Snapshot?) : State
        data class Ready(val data: Snapshot) : State
        data class Failed(val message: String, val previous: Snapshot?, val needsLogin: Boolean) : State
    }

    private val _state = MutableStateFlow<State>(State.Disconnected)
    val state = _state.asStateFlow()

    /** Weeks of bookings, keyed by offset from the current week (0 = this week). */
    private val _weeks = MutableStateFlow<Map<Int, WeekLoad>>(emptyMap())
    val weeks = _weeks.asStateFlow()

    // ---------- Session ----------

    private var token: String? = null
    private var tokenUntil = 0L
    private var hostId: Int = 0
    private var loadedFor: String? = null

    private fun store(ctx: Context) = SecureStore(ctx.applicationContext)

    fun isConnected(ctx: Context): Boolean = store(ctx).get("ts_user") != null || store(ctx).get("ts_demo") == "1"

    private fun isDemo(ctx: Context) = store(ctx).get("ts_demo") == "1"

    /** Resets the in-memory state when the active profile changes. */
    fun attach(ctx: Context) {
        val sfx = Profiles.suffix(ctx)
        if (loadedFor == sfx) return
        loadedFor = sfx
        token = null; tokenUntil = 0; hostId = 0
        _weeks.value = emptyMap()
        _state.value = if (isConnected(ctx)) State.Loading(null) else State.Disconnected
    }

    suspend fun connect(ctx: Context, username: String, password: String, demo: Boolean) {
        attach(ctx)
        val s = store(ctx)
        if (demo) {
            s.put("ts_demo", "1")
        } else {
            login(username.trim(), password)
            s.put("ts_user", username.trim())
            s.put("ts_pass", password)
            s.put("ts_demo", null)
        }
        refresh(ctx)
    }

    fun disconnect(ctx: Context) {
        val s = store(ctx)
        listOf("ts_user", "ts_pass", "ts_demo", "ts_cache").forEach { s.put(it, null) }
        token = null; tokenUntil = 0; hostId = 0
        _weeks.value = emptyMap()
        _state.value = State.Disconnected
        demoBookings.clear()
    }

    private suspend fun login(username: String, password: String) {
        val res = call("POST", "v1/auth/login", JSONObject().put("username", username).put("password", password), auth = false)
        val o = res as? JSONObject ?: throw TsException(-1, "Réponse inattendue de TurboSelf.")
        token = o.optString("access_token").ifBlank { throw TsException(-1, "TurboSelf n'a pas donné de jeton de connexion.") }
        hostId = o.optInt("hoteId")
        tokenUntil = System.currentTimeMillis() + 50 * 60_000L
    }

    private suspend fun ensureLogin(ctx: Context) {
        if (token != null && System.currentTimeMillis() < tokenUntil) return
        val s = store(ctx)
        val user = s.get("ts_user"); val pass = s.get("ts_pass")
        if (user == null || pass == null) throw TsException(401, "Reconnecte ton compte TurboSelf.")
        login(user, pass)
    }

    private suspend fun call(method: String, path: String, body: Any? = null, auth: Boolean = true): Any? = withContext(Dispatchers.IO) {
        val req = Request.Builder().url("$BASE/$path")
            .header("User-Agent", UA)
            .header("Accept", "application/json")
            .apply { if (auth) token?.let { header("Authorization", "Bearer $it") } }
            .method(method, body?.toString()?.toRequestBody(JSON_TYPE))
            .build()
        val resp = try { http.newCall(req).execute() } catch (e: java.io.IOException) {
            throw TsException(-2, "Impossible de joindre TurboSelf. Vérifie ta connexion internet.")
        }
        resp.use { r ->
            val text = r.body?.string().orEmpty()
            if (!r.isSuccessful) {
                val msg = when (r.code) {
                    400, 401, 403 -> if (path == "v1/auth/login") "Identifiant ou mot de passe TurboSelf incorrect." else "TurboSelf a refusé la demande (${r.code})."
                    404 -> "Cette fonction n'est pas disponible dans ton établissement."
                    in 500..599 -> "TurboSelf ne répond pas pour le moment (${r.code}). Réessaie plus tard."
                    else -> "Erreur TurboSelf (${r.code})."
                }
                throw TsException(r.code, msg)
            }
            val t = text.trim()
            when {
                t.isEmpty() -> null
                t.startsWith("[") -> JSONArray(t)
                t.startsWith("{") -> JSONObject(t)
                else -> t
            }
        }
    }

    /** Authenticated call, logging in again once if the token expired. */
    private suspend fun authed(ctx: Context, method: String, path: (Int) -> String, body: Any? = null): Any? {
        ensureLogin(ctx)
        return try { call(method, path(hostId), body) } catch (e: TsException) {
            if (e.code != 401 && e.code != 403) throw e
            token = null; ensureLogin(ctx); call(method, path(hostId), body)
        }
    }

    // ---------- Data ----------

    suspend fun refresh(ctx: Context) {
        attach(ctx)
        if (!isConnected(ctx)) { _state.value = State.Disconnected; return }
        val previous = (state.value as? State.Ready)?.data ?: (state.value as? State.Loading)?.previous
            ?: (state.value as? State.Failed)?.previous ?: cached(ctx)
        _state.value = State.Loading(previous)
        try {
            val snap = if (isDemo(ctx)) TurboSelfDemo.snapshot() else fetchSnapshot(ctx)
            store(ctx).put("ts_cache", encode(snap).toString())
            _state.value = State.Ready(snap)
            syncCard(ctx, snap)
        } catch (e: TsException) {
            _state.value = State.Failed(e.message ?: "Erreur TurboSelf.", previous, needsLogin = e.code == 401)
        } catch (e: Exception) {
            if (e is kotlinx.coroutines.CancellationException) throw e
            _state.value = State.Failed("Réponse inattendue de TurboSelf.", previous, needsLogin = false)
        }
    }

    private suspend fun fetchSnapshot(ctx: Context): Snapshot {
        val h = authed(ctx, "GET", { "v1/hotes/$it" }) as? JSONObject ?: throw TsException(-1, "Compte TurboSelf introuvable.")
        val host = parseHost(h)
        val balances = runCatching { authed(ctx, "GET", { "v1/comptes/hotes/$it/3" }) as? JSONArray }.getOrNull().objects().map {
            Balance(
                label = it.optJSONObject("appli")?.optString("lib").orEmpty().ifBlank { "Solde" },
                cents = cents(it.opt("montant")),
                estimatedCents = if (it.has("montantEstime") && !it.isNull("montantEstime")) cents(it.opt("montantEstime")) else null,
                estimatedNote = it.optString("montantEstimeMsg"),
            )
        }
        val school = runCatching {
            (authed(ctx, "GET", { "v1/etablissements/etabId/${host.schoolId}" }) as? JSONObject)?.let { e ->
                val conf = e.optJSONObject("configuration")
                School(e.optString("nom"), e.optString("ville"), conf?.optString("msgAccueil").orEmpty(), conf?.optBoolean("autoriseQrCodeEleve") ?: false)
            }
        }.getOrNull()
        val history = runCatching { authed(ctx, "GET", { "v1/historiques/hotes/$it" }) as? JSONArray }.getOrNull().objects().map {
            Movement(parseDate(it.optString("date")), it.optString("detail").ifBlank { "Opération" }, cents(it.opt("credit")) - cents(it.opt("debit")))
        }.sortedByDescending { it.date }
        return Snapshot(host, school, balances, history)
    }

    private fun parseHost(h: JSONObject) = Host(
        firstName = h.optString("prenom").lowercase().split(" ", "-").joinToString(" ") { it.replaceFirstChar(Char::uppercase) }.trim(),
        lastName = h.optString("nom").uppercase(),
        division = h.optString("division"),
        lunchPrice = h.opt("prixDej")?.let { price(it) } ?: 0,
        cardNumber = h.optString("carteCodee").trim().removeSuffix("null"),
        canBook = h.optBoolean("droitReservation", true),
        schoolId = h.optJSONObject("etab")?.optInt("id") ?: 0,
    )

    /** Amounts in the API are in cents. */
    private fun cents(v: Any?): Int = when (v) {
        is Number -> v.toDouble().roundToInt()
        is String -> v.replace(',', '.').toDoubleOrNull()?.roundToInt() ?: 0
        else -> 0
    }

    /** The meal price may come in euros (3.6) or in cents (360). */
    private fun price(v: Any?): Int {
        val d = when (v) { is Number -> v.toDouble(); is String -> v.replace(',', '.').toDoubleOrNull() ?: 0.0; else -> 0.0 }
        return if (d < 30) (d * 100).roundToInt() else d.roundToInt()
    }

    private fun parseDate(s: String): LocalDateTime? = runCatching { OffsetDateTime.parse(s).toLocalDateTime() }.getOrNull()
        ?: runCatching { LocalDateTime.parse(s.take(19)) }.getOrNull()

    // ---------- Bookings ----------

    fun mondayOf(offset: Int, today: LocalDate = LocalDate.now()): LocalDate {
        // On the weekend, "this week" already means the coming one: the self is closed anyway.
        val base = if (today.dayOfWeek >= DayOfWeek.SATURDAY) today.plusWeeks(1) else today
        return base.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY)).plusWeeks(offset.toLong())
    }

    suspend fun loadWeek(ctx: Context, offset: Int, force: Boolean = false) {
        val cur = _weeks.value[offset]
        if (!force && cur != null && (cur.data != null || cur.loading)) return
        _weeks.update { it + (offset to (cur ?: WeekLoad()).copy(loading = true, error = null)) }
        try {
            val monday = mondayOf(offset)
            val week = if (isDemo(ctx)) TurboSelfDemo.week(monday, demoBookings) else {
                val num = monday.get(IsoFields.WEEK_OF_WEEK_BASED_YEAR)
                val res = authed(ctx, "GET", { "v1/reservations/hotes/$it/semaines?num=$num" }) as? JSONObject
                res?.optJSONArray("rsvWebDto").objects().firstOrNull()?.let { parseWeek(it, monday) }
            }
            _weeks.update { it + (offset to WeekLoad(data = week, updated = System.currentTimeMillis())) }
        } catch (e: TsException) {
            _weeks.update { it + (offset to (cur ?: WeekLoad()).copy(loading = false, error = e.message)) }
        } catch (e: Exception) {
            if (e is kotlinx.coroutines.CancellationException) throw e
            _weeks.update { it + (offset to (cur ?: WeekLoad()).copy(loading = false, error = "Réservations illisibles.")) }
        }
    }

    private fun parseWeek(w: JSONObject, fallbackMonday: LocalDate): Week {
        val number = w.optInt("semaine")
        val year = w.optInt("annee")
        val monday = if (number > 0 && year > 2000) runCatching {
            LocalDate.of(year, 6, 1).with(IsoFields.WEEK_OF_WEEK_BASED_YEAR, number.toLong()).with(DayOfWeek.MONDAY)
        }.getOrDefault(fallbackMonday) else fallbackMonday
        val id = w.optInt("id")
        val days = w.optJSONArray("jours").objects().map { d ->
            val dow = d.optInt("dayOfWeek").coerceIn(1, 7)
            Day(id, dow, monday.plusDays(dow - 1L), d.optInt("dayReserv"), d.optBoolean("autorise"), d.optString("msg").takeIf { it != "null" }.orEmpty())
        }.sortedBy { it.dayOfWeek }
        return Week(id, number, monday, w.optJSONObject("borne")?.optString("lib").orEmpty(), days)
    }

    private val demoBookings = mutableMapOf<LocalDate, Int>()

    /** Books (meals = 1) or cancels (meals = 0) a day. Returns the new count. */
    suspend fun book(ctx: Context, offset: Int, day: Day, meals: Int): Int {
        val result = if (isDemo(ctx)) {
            demoBookings[day.date] = meals; meals
        } else {
            val body = JSONObject().put("dayOfWeek", day.dayOfWeek).put("dayReserv", meals)
                .put("web", JSONObject().put("id", day.weekId)).put("hasHoteResaSoirActive", false)
            (authed(ctx, "POST", { "v2/hotes/$it/reservations-jours" }, body) as? JSONObject)?.optInt("dayReserv", meals) ?: meals
        }
        _weeks.update { m ->
            val load = m[offset] ?: return@update m
            val week = load.data ?: return@update m
            m + (offset to load.copy(data = week.copy(days = week.days.map { if (it.date == day.date) it.copy(booked = result) else it })))
        }
        return result
    }

    // ---------- Card & cache ----------

    /** Puts the TurboSelf card in "Cartes de cantine", once. */
    private fun syncCard(ctx: Context, s: Snapshot) {
        val number = s.host.cardNumber
        if (number.isBlank()) return
        CanteenCards.load(ctx)
        val existing = CanteenCards.list.value.firstOrNull { it.number == number }
        if (existing != null) {
            s.mainBalance?.let { CanteenCards.upsert(ctx, existing.copy(balance = euros(it.cents))) }
            return
        }
        CanteenCards.upsert(
            ctx,
            CanteenCards.Card(
                CanteenCards.newId(), "TurboSelf", number,
                if (s.school?.qrAllowed != false) CanteenCards.Format.QR else CanteenCards.Format.CODE_128,
                color = 4, holder = s.host.fullName, note = "Ajoutée depuis TurboSelf",
                balance = s.mainBalance?.let { euros(it.cents) }.orEmpty(),
                favorite = CanteenCards.list.value.none { it.favorite },
            ),
        )
    }

    fun euros(cents: Int): String {
        val sign = if (cents < 0) "−" else ""
        val a = kotlin.math.abs(cents)
        return "$sign${a / 100},${(a % 100).toString().padStart(2, '0')} €"
    }

    private fun encode(s: Snapshot): JSONObject = JSONObject()
        .put("host", JSONObject().put("fn", s.host.firstName).put("ln", s.host.lastName).put("div", s.host.division)
            .put("price", s.host.lunchPrice).put("card", s.host.cardNumber).put("book", s.host.canBook).put("etab", s.host.schoolId))
        .put("school", s.school?.let { JSONObject().put("name", it.name).put("city", it.city).put("msg", it.message).put("qr", it.qrAllowed) })
        .put("bal", JSONArray().apply { s.balances.forEach { put(JSONObject().put("l", it.label).put("c", it.cents).put("e", it.estimatedCents ?: JSONObject.NULL).put("n", it.estimatedNote)) } })
        .put("hist", JSONArray().apply { s.history.take(60).forEach { put(JSONObject().put("d", it.date?.toString()).put("l", it.label).put("c", it.cents)) } })
        .put("t", s.updated)

    private fun cached(ctx: Context): Snapshot? = runCatching {
        val o = JSONObject(store(ctx).get("ts_cache") ?: return null)
        val h = o.getJSONObject("host")
        Snapshot(
            Host(h.optString("fn"), h.optString("ln"), h.optString("div"), h.optInt("price"), h.optString("card"), h.optBoolean("book"), h.optInt("etab")),
            o.optJSONObject("school")?.let { School(it.optString("name"), it.optString("city"), it.optString("msg"), it.optBoolean("qr")) },
            o.optJSONArray("bal").objects().map { Balance(it.optString("l"), it.optInt("c"), if (it.isNull("e")) null else it.optInt("e"), it.optString("n")) },
            o.optJSONArray("hist").objects().map { Movement(runCatching { LocalDateTime.parse(it.optString("d")) }.getOrNull(), it.optString("l"), it.optInt("c")) },
            o.optLong("t"),
        )
    }.getOrNull()
}

/** Fictional TurboSelf account for the demo mode. */
internal object TurboSelfDemo {
    fun snapshot(): TurboSelf.Snapshot {
        val now = LocalDateTime.now()
        val history = buildList {
            add(TurboSelf.Movement(now.minusDays(1).withHour(12).withMinute(18), "Repas", -365))
            add(TurboSelf.Movement(now.minusDays(2).withHour(12).withMinute(25), "Repas", -365))
            add(TurboSelf.Movement(now.minusDays(4).withHour(18).withMinute(2), "Rechargement en ligne", 3000))
            add(TurboSelf.Movement(now.minusDays(5).withHour(12).withMinute(10), "Repas", -365))
            add(TurboSelf.Movement(now.minusDays(6).withHour(12).withMinute(31), "Repas", -365))
            add(TurboSelf.Movement(now.minusDays(8).withHour(10).withMinute(5), "Cafétéria : pain au chocolat", -120))
            add(TurboSelf.Movement(now.minusDays(9).withHour(12).withMinute(14), "Repas", -365))
        }
        return TurboSelf.Snapshot(
            TurboSelf.Host("Camille", "EXEMPLE", "1ère G2", 365, "TS-2026-1142", true, 1),
            TurboSelf.School("Lycée Ardoise (démo)", "Bordeaux", "Bon appétit ! Pensez à réserver avant 9 h 30.", true),
            listOf(TurboSelf.Balance("Self", 2190, 1825, "Solde estimé après tes réservations")),
            history,
        )
    }

    fun week(monday: LocalDate, overrides: Map<LocalDate, Int>): TurboSelf.Week {
        val today = LocalDate.now()
        val days = (1..5).map { d ->
            val date = monday.plusDays(d - 1L)
            val default = if (date.dayOfWeek == DayOfWeek.WEDNESDAY) 0 else 1
            TurboSelf.Day(
                weekId = 7000 + monday.dayOfYear, dayOfWeek = d, date = date,
                booked = overrides[date] ?: if (date.isBefore(today)) default else if (d == 4) 0 else default,
                canBook = date.isAfter(today) || (date == today && LocalDateTime.now().hour < 9),
                message = if (date.dayOfWeek == DayOfWeek.WEDNESDAY) "Pas de service le mercredi après-midi" else "",
            )
        }
        return TurboSelf.Week(7000 + monday.dayOfYear, monday.get(IsoFields.WEEK_OF_WEEK_BASED_YEAR), monday, "Self principal", days)
    }
}

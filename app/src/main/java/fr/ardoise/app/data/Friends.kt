package fr.ardoise.app.data

import android.content.Context
import android.util.Base64
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.File
import java.security.MessageDigest
import java.time.DayOfWeek
import java.time.Duration
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import java.time.temporal.TemporalAdjusters
import java.util.UUID
import java.util.zip.Deflater
import java.util.zip.Inflater

/**
 * "Tes potes dans ton planning" — without any server.
 *
 * Each user builds a *share card*: their lessons for the next weeks (subjects, times, and
 * optionally rooms / teachers), their first name and class, an audience and an expiry date.
 * The card is compressed into a code (ARD1:…) carried by a QR code or a link (ardoise://ami/…)
 * that can be sent through any messaging app. The receiving app keeps it locally and computes
 * common lessons, study periods and free slots. Nothing ever leaves the phones except what
 * the user explicitly shares.
 */
object Friends {
    const val PREFIX = "ARD1:"
    const val LINK = "ardoise://ami/"

    enum class Audience(val label: String, val description: String) {
        PERSON("Une personne", "Toute personne à qui tu donnes le code"),
        CLASS("Ma classe", "Seuls les élèves de ta classe pourront l'ajouter"),
        LEVEL("Mon niveau", "Les élèves du même niveau dans ton établissement"),
        SCHOOL("Mon établissement", "Les élèves de ton établissement"),
    }

    data class SharedLesson(
        val start: LocalDateTime,
        val end: LocalDateTime,
        val subject: String,
        val code: String,
        val room: String,
        val teacher: String,
    )

    data class Friend(
        val id: String,
        val name: String,
        val className: String,
        val school: String,
        val color: Int,
        val expires: LocalDate,
        val received: Long,
        val lessons: List<SharedLesson>,
        val isRequest: Boolean,        // came with "ajoute-moi aussi": not accepted yet
        val sharedBack: Boolean,       // I sent my own code in return
        val hidden: Boolean = false,   // "masquer de mon agenda" without deleting
    ) {
        val expired get() = expires.isBefore(LocalDate.now())
    }

    data class Card(
        val id: String,
        val name: String,
        val className: String,
        val school: String,
        val audience: Audience,
        val scopeHash: String,
        val expires: LocalDate,
        val request: Boolean,
        val lessons: List<SharedLesson>,
    )

    data class MyShare(
        val name: String,
        val includeRooms: Boolean = true,
        val includeTeachers: Boolean = false,
        val audience: Audience = Audience.PERSON,
        val weeks: Int = 2,
        val paused: Boolean = false,
    )

    // ---------- Storage ----------

    private fun file(ctx: Context) = File(File(ctx.filesDir, "friends" + Profiles.suffix(ctx)).apply { mkdirs() }, "friends.json")

    private fun root(ctx: Context): JSONObject =
        file(ctx).takeIf { it.exists() }?.let { runCatching { JSONObject(it.readText()) }.getOrNull() } ?: JSONObject()

    private fun write(ctx: Context, o: JSONObject) = file(ctx).writeText(o.toString())

    /** Stable random identifier of this user's card (not linked to the École Directe id). */
    fun myId(ctx: Context): String {
        val r = root(ctx)
        r.optString("me_id").takeIf { it.isNotBlank() }?.let { return it }
        val id = UUID.randomUUID().toString().replace("-", "").take(16)
        write(ctx, r.put("me_id", id))
        return id
    }

    fun myShare(ctx: Context, defaultName: String): MyShare {
        val o = root(ctx).optJSONObject("share") ?: return MyShare(defaultName)
        return MyShare(
            name = o.optString("name").ifBlank { defaultName },
            includeRooms = o.optBoolean("rooms", true),
            includeTeachers = o.optBoolean("teachers", false),
            audience = runCatching { Audience.valueOf(o.optString("aud")) }.getOrDefault(Audience.PERSON),
            weeks = o.optInt("weeks", 2),
            paused = o.optBoolean("paused", false),
        )
    }

    fun saveShare(ctx: Context, s: MyShare) {
        write(
            ctx, root(ctx).put(
                "share", JSONObject().put("name", s.name).put("rooms", s.includeRooms).put("teachers", s.includeTeachers)
                    .put("aud", s.audience.name).put("weeks", s.weeks).put("paused", s.paused),
            ),
        )
    }

    fun list(ctx: Context): List<Friend> = root(ctx).optJSONArray("friends").objects().mapNotNull { parseFriend(it) }
        .sortedWith(compareBy({ !it.isRequest }, { it.name.lowercase() }))

    private fun saveList(ctx: Context, list: List<Friend>) {
        val arr = JSONArray()
        list.forEach { f ->
            arr.put(
                JSONObject().put("id", f.id).put("name", f.name).put("class", f.className).put("school", f.school)
                    .put("color", f.color).put("exp", f.expires.toString()).put("rcv", f.received)
                    .put("req", f.isRequest).put("back", f.sharedBack).put("hidden", f.hidden)
                    .put("l", encodeLessons(f.lessons))
            )
        }
        write(ctx, root(ctx).put("friends", arr))
    }

    private fun parseFriend(o: JSONObject): Friend? = runCatching {
        Friend(
            id = o.getString("id"), name = o.optString("name"), className = o.optString("class"), school = o.optString("school"),
            color = o.optInt("color"), expires = LocalDate.parse(o.getString("exp")), received = o.optLong("rcv"),
            lessons = decodeLessons(o.optJSONArray("l") ?: JSONArray()),
            isRequest = o.optBoolean("req"), sharedBack = o.optBoolean("back"), hidden = o.optBoolean("hidden"),
        )
    }.getOrNull()

    fun update(ctx: Context, id: String, t: (Friend) -> Friend) = saveList(ctx, list(ctx).map { if (it.id == id) t(it) else it })

    fun remove(ctx: Context, id: String) {
        saveList(ctx, list(ctx).filter { it.id != id })
        // Remember it so a stale link sent again later is not silently re-added.
        val r = root(ctx)
        val blocked = r.optJSONArray("removed") ?: JSONArray()
        blocked.put(id)
        write(ctx, r.put("removed", blocked))
    }

    private fun wasRemoved(ctx: Context, id: String): Boolean {
        val arr = root(ctx).optJSONArray("removed") ?: return false
        return (0 until arr.length()).any { arr.optString(it) == id }
    }

    /** Friends whose card is valid and visible, for the agenda. */
    fun active(ctx: Context) = list(ctx).filter { !it.isRequest && !it.expired && !it.hidden }

    // ---------- Building my card ----------

    fun level(className: String): String =
        className.uppercase().trim().replace(Regex("[\\s-]*(\\d+|[A-Z])$"), "").ifBlank { className.uppercase() }

    private fun sha(s: String): String =
        MessageDigest.getInstance("SHA-256").digest(s.lowercase().trim().toByteArray()).joinToString("") { "%02x".format(it) }.take(16)

    private fun scopeHash(aud: Audience, student: Student): String = when (aud) {
        Audience.PERSON -> ""
        Audience.CLASS -> sha(student.school + "|" + student.className)
        Audience.LEVEL -> sha(student.school + "|" + level(student.className))
        Audience.SCHOOL -> sha(student.school)
    }

    /** Lessons from today to [weeks] weeks ahead, from the cached timetable. */
    fun myLessons(repo: Repository, student: Student, weeks: Int): List<Lesson> {
        val monday = LocalDate.now().with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))
        return (0..weeks).flatMap { w ->
            repo.cached("tt_${student.id}_${monday.plusWeeks(w.toLong())}")?.let { Lesson.parseList(it) }.orEmpty()
        }.filter { !it.cancelled && !it.start.toLocalDate().isBefore(LocalDate.now()) }
            .distinctBy { it.start.toString() + it.subjectCode }
    }

    fun buildCode(ctx: Context, repo: Repository, student: Student, share: MyShare, request: Boolean): String {
        val lessons = myLessons(repo, student, share.weeks).map {
            SharedLesson(it.start, it.end, it.subject, it.subjectCode, if (share.includeRooms) it.room else "", if (share.includeTeachers) it.teacher else "")
        }
        val expires = LocalDate.now().plusWeeks(share.weeks.toLong()).plusDays(1)
        val o = JSONObject()
            .put("v", 1).put("id", myId(ctx)).put("n", share.name.take(30)).put("c", student.className)
            .put("s", if (share.audience == Audience.PERSON) "" else student.school)
            .put("a", share.audience.name).put("h", scopeHash(share.audience, student))
            .put("x", expires.toString()).put("r", request)
            .put("l", encodeLessons(lessons))
        return PREFIX + compress(o.toString())
    }

    fun linkFor(code: String) = LINK + code.removePrefix(PREFIX)

    // ---------- Reading a friend's card ----------

    sealed interface ImportResult {
        data class Added(val friend: Friend, val wasKnown: Boolean) : ImportResult
        data class Refused(val reason: String) : ImportResult
    }

    fun extractCode(text: String): String? {
        val t = text.trim()
        Regex("ARD1:[A-Za-z0-9_\\-]+").find(t)?.let { return it.value }
        Regex("ardoise://ami/([A-Za-z0-9_\\-]+)").find(t)?.let { return PREFIX + it.groupValues[1] }
        return null
    }

    fun decode(code: String): Card? = runCatching {
        val o = JSONObject(decompress(code.removePrefix(PREFIX)))
        Card(
            id = o.getString("id"), name = o.optString("n"), className = o.optString("c"), school = o.optString("s"),
            audience = runCatching { Audience.valueOf(o.optString("a")) }.getOrDefault(Audience.PERSON),
            scopeHash = o.optString("h"), expires = LocalDate.parse(o.getString("x")), request = o.optBoolean("r"),
            lessons = decodeLessons(o.getJSONArray("l")),
        )
    }.getOrNull()

    /** Checks the audience chosen by the sender against my own account, then stores the card. */
    fun import(ctx: Context, code: String, me: Student?): ImportResult {
        val card = decode(code) ?: return ImportResult.Refused("Ce code n'est pas valide ou est incomplet.")
        if (card.id == myId(ctx)) return ImportResult.Refused("C'est ton propre code 🙂")
        if (card.expires.isBefore(LocalDate.now())) return ImportResult.Refused("Ce partage a expiré. Demande un nouveau code à ${card.name}.")
        if (card.audience != Audience.PERSON) {
            val st = me ?: return ImportResult.Refused("Connecte-toi pour ajouter ce partage.")
            if (scopeHash(card.audience, st) != card.scopeHash) {
                return ImportResult.Refused(
                    "${card.name} a réservé son emploi du temps à " + when (card.audience) {
                        Audience.CLASS -> "sa classe."
                        Audience.LEVEL -> "son niveau."
                        else -> "son établissement."
                    }
                )
            }
        }
        val list = list(ctx)
        val old = list.firstOrNull { it.id == card.id }
        if (old == null && wasRemoved(ctx, card.id)) {
            // Re-adding someone removed earlier is allowed but explicit: unblock it.
            val r = root(ctx)
            val arr = r.optJSONArray("removed") ?: JSONArray()
            val kept = JSONArray().apply { (0 until arr.length()).map { arr.optString(it) }.filter { it != card.id }.forEach { put(it) } }
            write(ctx, r.put("removed", kept))
        }
        val friend = Friend(
            id = card.id, name = card.name.ifBlank { "Ami" }, className = card.className, school = card.school,
            color = old?.color ?: (list.size % 8), expires = card.expires, received = System.currentTimeMillis(),
            lessons = card.lessons,
            isRequest = old?.isRequest ?: card.request,
            sharedBack = old?.sharedBack ?: false,
            hidden = old?.hidden ?: false,
        ).let { if (old != null && !card.request) it.copy(isRequest = false) else it }
        saveList(ctx, list.filter { it.id != card.id } + friend)
        return ImportResult.Added(friend, old != null)
    }

    fun accept(ctx: Context, id: String) = update(ctx, id) { it.copy(isRequest = false) }

    // ---------- Comparison ----------

    private fun norm(s: String) = java.text.Normalizer.normalize(s.lowercase(), java.text.Normalizer.Form.NFD)
        .replace(Regex("[^a-z0-9]"), "")

    private fun sameSubject(a: Lesson, b: SharedLesson): Boolean =
        (a.subjectCode.isNotBlank() && a.subjectCode.equals(b.code, true)) || norm(a.subject) == norm(b.subject)

    private fun overlap(s1: LocalDateTime, e1: LocalDateTime, s2: LocalDateTime, e2: LocalDateTime): Long =
        Duration.between(maxOf(s1, s2), minOf(e1, e2)).toMinutes()

    /** Friends attending the same lesson: same time and subject (and same room when both are known). */
    fun commonWith(lesson: Lesson, friends: List<Friend>): List<Friend> = friends.filter { f ->
        f.lessons.any { o ->
            val ov = overlap(lesson.start, lesson.end, o.start, o.end)
            ov >= Duration.between(lesson.start, lesson.end).toMinutes() / 2 && sameSubject(lesson, o) &&
                (lesson.room.isBlank() || o.room.isBlank() || norm(lesson.room) == norm(o.room))
        }
    }

    enum class SlotKind(val label: String) { STUDY("Permanence en commun"), LUNCH("Pause déjeuner ensemble"), FREE("Libres en même temps") }

    data class Slot(val start: LocalDateTime, val end: LocalDateTime, val kind: SlotKind) {
        val minutes get() = Duration.between(start, end).toMinutes()
    }

    data class DayComparison(
        val day: LocalDate,
        val common: List<Pair<Lesson, SharedLesson>>,
        val slots: List<Slot>,
        val mine: List<Lesson>,
        val theirs: List<SharedLesson>,
    )

    /** Busy intervals → free intervals inside [from, to]. */
    private fun free(busy: List<Pair<LocalDateTime, LocalDateTime>>, from: LocalDateTime, to: LocalDateTime): List<Pair<LocalDateTime, LocalDateTime>> {
        val out = mutableListOf<Pair<LocalDateTime, LocalDateTime>>()
        var cursor = from
        busy.sortedBy { it.first }.forEach { (s, e) ->
            if (s.isAfter(cursor)) out += cursor to minOf(s, to)
            if (e.isAfter(cursor)) cursor = e
        }
        if (cursor.isBefore(to)) out += cursor to to
        return out.filter { Duration.between(it.first, it.second).toMinutes() >= 25 }
    }

    fun compare(mine: List<Lesson>, friend: Friend, day: LocalDate): DayComparison {
        val m = mine.filter { it.start.toLocalDate() == day && !it.cancelled }.sortedBy { it.start }
        val t = friend.lessons.filter { it.start.toLocalDate() == day }.sortedBy { it.start }
        val common = m.mapNotNull { l ->
            t.firstOrNull { o ->
                overlap(l.start, l.end, o.start, o.end) >= Duration.between(l.start, l.end).toMinutes() / 2 && sameSubject(l, o) &&
                    (l.room.isBlank() || o.room.isBlank() || norm(l.room) == norm(o.room))
            }?.let { l to it }
        }
        val slots = mutableListOf<Slot>()
        if (m.isNotEmpty() && t.isNotEmpty()) {
            // Only during the school day of both: from the later first lesson to the earlier last one,
            // plus the lunch break which both usually spend at school.
            val from = maxOf(m.first().start, t.first().start)
            val to = minOf(m.maxOf { it.end }, t.maxOf { it.end })
            if (from.isBefore(to)) {
                val busy = m.map { it.start to it.end } + t.map { it.start to it.end }
                free(busy, from, to).forEach { (s, e) ->
                    val lunch = s.toLocalTime() < LocalTime.of(14, 0) && e.toLocalTime() > LocalTime.of(11, 30)
                    slots += Slot(s, e, if (lunch) SlotKind.LUNCH else SlotKind.STUDY)
                }
            }
            // Both done early (e.g. Wednesday afternoon): free at the same time.
            val endBoth = maxOf(m.maxOf { it.end }, t.maxOf { it.end })
            val dayEnd = day.atTime(18, 0)
            if (endBoth.isBefore(dayEnd) && Duration.between(endBoth, dayEnd).toMinutes() >= 60) slots += Slot(endBoth, dayEnd, SlotKind.FREE)
        }
        return DayComparison(day, common, slots, m, t)
    }

    // ---------- Encoding ----------

    private val D = DateTimeFormatter.ofPattern("yyMMdd")
    private val T = DateTimeFormatter.ofPattern("HHmm")

    /** Compact form: subjects in a dictionary, each lesson "date|start|end|subjectIndex|room|teacher". */
    private fun encodeLessons(list: List<SharedLesson>): JSONArray {
        val subjects = list.map { it.code + "\u0001" + it.subject }.distinct()
        val arr = JSONArray()
        arr.put(JSONArray(subjects))
        list.forEach {
            arr.put(
                listOf(it.start.format(D), it.start.format(T), it.end.format(T), subjects.indexOf(it.code + "\u0001" + it.subject).toString(), it.room, it.teacher)
                    .joinToString("|").trimEnd('|')
            )
        }
        return arr
    }

    private fun decodeLessons(arr: JSONArray): List<SharedLesson> {
        if (arr.length() == 0) return emptyList()
        val dict = arr.getJSONArray(0).let { d -> (0 until d.length()).map { d.getString(it).split("\u0001", limit = 2) } }
        return (1 until arr.length()).mapNotNull { i ->
            runCatching {
                val p = arr.getString(i).split("|")
                val date = LocalDate.parse(p[0], D)
                val sub = dict[p[3].toInt()]
                SharedLesson(
                    date.atTime(LocalTime.parse(p[1], T)), date.atTime(LocalTime.parse(p[2], T)),
                    sub.getOrElse(1) { "" }, sub[0], p.getOrElse(4) { "" }, p.getOrElse(5) { "" },
                )
            }.getOrNull()
        }
    }

    private fun compress(s: String): String {
        val d = Deflater(Deflater.BEST_COMPRESSION, true)
        d.setInput(s.toByteArray(Charsets.UTF_8)); d.finish()
        val out = ByteArrayOutputStream(); val buf = ByteArray(4096)
        while (!d.finished()) out.write(buf, 0, d.deflate(buf))
        d.end()
        return Base64.encodeToString(out.toByteArray(), Base64.URL_SAFE or Base64.NO_WRAP or Base64.NO_PADDING)
    }

    private fun decompress(s: String): String {
        val bytes = Base64.decode(s, Base64.URL_SAFE or Base64.NO_WRAP or Base64.NO_PADDING)
        val inf = Inflater(true); inf.setInput(bytes)
        val out = ByteArrayOutputStream(); val buf = ByteArray(4096)
        var guard = 0
        while (!inf.finished() && guard++ < 10_000) {
            val n = inf.inflate(buf)
            if (n == 0 && (inf.needsInput() || inf.needsDictionary())) break
            out.write(buf, 0, n)
            if (out.size() > 2_000_000) break
        }
        inf.end()
        return out.toString(Charsets.UTF_8.name())
    }
}

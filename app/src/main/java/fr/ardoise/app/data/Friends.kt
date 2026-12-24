package fr.ardoise.app.data

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.time.DayOfWeek
import java.time.Duration
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.temporal.TemporalAdjusters

/**
 * "Tes potes dans ton planning", with friend codes.
 *
 * Each user has a personal code (K7P2-9QXM) given by the Ardoise server. Adding a code sends a
 * friend request; once accepted, both see each other's shared timetable (subjects and times,
 * and optionally rooms / teachers) until the expiry date they chose. Friend relations live on
 * the server ([Social]); the comparison (common lessons, free slots) is computed on the phone.
 */
object Friends {
    /** Invitation links go through the website: clickable everywhere, and they open the app directly (App Links). */
    const val SITE = "https://ardoise-eleve.pages.dev"
    const val LINK = "$SITE/ami/"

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
        val color: Int,
        /** End of the timetable they share with me (null = nothing shared right now). */
        val expires: LocalDate?,
        val lessons: List<SharedLesson>,
        val hidden: Boolean = false,   // "masquer de mon agenda" without removing
        val since: Long = 0,
    ) {
        val expired get() = expires == null || expires.isBefore(LocalDate.now())
    }

    data class MyShare(
        val includeRooms: Boolean = true,
        val includeTeachers: Boolean = false,
        val weeks: Int = 2,
        val paused: Boolean = false,
    )

    // ---------- Local settings ----------

    private fun prefs(ctx: Context) = ctx.getSharedPreferences("friends" + Profiles.suffix(ctx), Context.MODE_PRIVATE)

    fun myShare(ctx: Context): MyShare {
        val p = prefs(ctx)
        return MyShare(p.getBoolean("rooms", true), p.getBoolean("teachers", false), p.getInt("weeks", 2), p.getBoolean("paused", false))
    }

    fun saveShare(ctx: Context, s: MyShare) = prefs(ctx).edit()
        .putBoolean("rooms", s.includeRooms).putBoolean("teachers", s.includeTeachers)
        .putInt("weeks", s.weeks).putBoolean("paused", s.paused).apply()

    /** True once the user chose a display name and turned the friends feature on. */
    fun isSetup(ctx: Context) = prefs(ctx).getBoolean("setup", false)
    fun setSetup(ctx: Context, on: Boolean) = prefs(ctx).edit().putBoolean("setup", on).apply()

    fun hiddenIds(ctx: Context): Set<String> = prefs(ctx).getStringSet("hidden", emptySet()).orEmpty()

    fun setHidden(ctx: Context, id: String, hidden: Boolean) {
        val set = hiddenIds(ctx).toMutableSet().apply { if (hidden) add(id) else remove(id) }
        prefs(ctx).edit().putStringSet("hidden", set).apply()
    }

    /** Accepted friends from the last server snapshot. */
    fun list(ctx: Context): List<Friend> = Social.cachedSnapshot(ctx)?.friends.orEmpty()

    /** Friends whose share is valid and visible, for the agenda and the watch. */
    fun active(ctx: Context) = list(ctx).filter { !it.expired && !it.hidden }

    // ---------- Codes ----------

    /** Extracts a friend code from typed text, an invitation link (https://…/ami/…) or an ardoise://ami/ link: "K7P2-9QXM", or null. */
    fun extractCode(text: String): String? {
        val t = text.trim().uppercase()
        Regex("(?:ARDOISE:/|\\.PAGES\\.DEV)/AMI/([0-9A-Z]{4})-?([0-9A-Z]{4})").find(t)?.let { return it.groupValues[1] + "-" + it.groupValues[2] }
        Regex("(?<![0-9A-Z])([2-9A-HJ-NP-Z]{4})[- ]?([2-9A-HJ-NP-Z]{4})(?![0-9A-Z])").find(t)?.let { return it.groupValues[1] + "-" + it.groupValues[2] }
        return null
    }

    fun linkFor(code: String) = LINK + code

    // ---------- Building my share ----------

    /** Lessons from today to [weeks] weeks ahead, from the cached timetable. */
    fun myLessons(repo: Repository, student: Student, weeks: Int): List<Lesson> {
        val monday = LocalDate.now().with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))
        return (0..weeks).flatMap { w ->
            repo.cached("tt_${student.id}_${monday.plusWeeks(w.toLong())}")?.let { Lesson.parseList(it) }.orEmpty()
        }.filter { !it.cancelled && !it.start.toLocalDate().isBefore(LocalDate.now()) }
            .distinctBy { it.start.toString() + it.subjectCode }
    }

    /** Payload stored on the server and read by friends, plus its expiry (epoch seconds). */
    fun buildPayload(repo: Repository, student: Student, share: MyShare): Pair<String, Long> {
        val lessons = myLessons(repo, student, share.weeks).map {
            SharedLesson(it.start, it.end, it.subject, it.subjectCode, if (share.includeRooms) it.room else "", if (share.includeTeachers) it.teacher else "")
        }
        val expires = LocalDate.now().plusWeeks(share.weeks.toLong()).plusDays(1)
        val payload = JSONObject().put("v", 2).put("l", encodeLessons(lessons)).toString()
        return payload to expires.atStartOfDay(ZoneId.systemDefault()).toEpochSecond()
    }

    fun decodePayload(payload: String): List<SharedLesson> =
        runCatching { decodeLessons(JSONObject(payload).getJSONArray("l")) }.getOrDefault(emptyList())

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

}

package fr.ardoise.app.data

import android.util.Base64
import org.json.JSONArray
import org.json.JSONObject
import java.time.LocalDate
import java.time.LocalDateTime

// ---------- JSON helpers ----------

fun String.edDouble(): Double? = trim().replace(',', '.').replace(" ", "").toDoubleOrNull()

fun JSONObject.str(key: String): String = if (!has(key) || isNull(key)) "" else optString(key, "")

fun JSONObject.dbl(key: String): Double? = if (!has(key) || isNull(key)) null else when (val v = opt(key)) {
    is Number -> v.toDouble()
    is String -> v.edDouble()
    else -> null
}

fun JSONObject.bool(key: String): Boolean = when (val v = opt(key)) {
    is Boolean -> v
    is Number -> v.toInt() != 0
    is String -> v.equals("true", true) || v == "1"
    else -> false
}

fun JSONArray?.objects(): List<JSONObject> =
    if (this == null) emptyList() else (0 until length()).mapNotNull { optJSONObject(it) }

fun JSONArray?.strings(): List<String> =
    if (this == null) emptyList() else (0 until length()).map { optString(it) }

fun parseDate(s: String): LocalDate? = runCatching { LocalDate.parse(s.trim().take(10)) }.getOrNull()

fun parseDateTime(s: String): LocalDateTime? =
    runCatching { LocalDateTime.parse(s.trim().take(16).replace(' ', 'T')) }.getOrNull()

fun decodeB64(s: String): String {
    if (s.isBlank()) return ""
    return runCatching { String(Base64.decode(s, Base64.DEFAULT), Charsets.UTF_8) }.getOrDefault(s)
}

// ---------- Account ----------

data class Student(
    val id: Int,
    val firstName: String,
    val lastName: String,
    val className: String,
    val photo: String,
    val school: String,
    /** Canteen badge number École Directe shares when the school enables it (CANTINE_BARCODE module). */
    val badge: String = "",
) {
    val fullName get() = "$firstName $lastName".trim()
    val initials get() = (firstName.take(1) + lastName.take(1)).uppercase()
}

data class Account(
    val id: Int,
    val type: String,
    val firstName: String,
    val lastName: String,
    val email: String,
    val school: String,
    val schoolYear: String,
    val students: List<Student>,
) {
    val isParent get() = type != "E"
    val fullName get() = "$firstName $lastName".trim()

    companion object {
        fun parse(data: JSONObject): Account {
            val accounts = data.optJSONArray("accounts").objects()
            val acc = accounts.firstOrNull { it.bool("main") } ?: accounts.firstOrNull()
                ?: throw EdException(-1, "Aucun compte n'a été trouvé.")
            val profile = acc.optJSONObject("profile") ?: JSONObject()
            val school = acc.str("nomEtablissement")
            val type = acc.str("typeCompte")
            val students = if (type == "E") {
                listOf(
                    Student(
                        id = acc.optInt("id"),
                        firstName = acc.str("prenom"),
                        lastName = acc.str("nom"),
                        className = profile.optJSONObject("classe")?.str("libelle").orEmpty(),
                        photo = profile.str("photo"),
                        school = school,
                        badge = canteenBadge(acc.optJSONArray("modules")),
                    )
                )
            } else {
                profile.optJSONArray("eleves").objects().map {
                    Student(
                        id = it.optInt("id"),
                        firstName = it.str("prenom"),
                        lastName = it.str("nom"),
                        className = it.optJSONObject("classe")?.str("libelle").orEmpty(),
                        photo = it.str("photo"),
                        school = it.str("nomEtablissement").ifBlank { school },
                        badge = canteenBadge(it.optJSONArray("modules")),
                    )
                }
            }
            val year = acc.str("anneeScolaireCourante").ifBlank { defaultSchoolYear() }
            return Account(
                id = acc.optInt("id"),
                type = type,
                firstName = acc.str("prenom"),
                lastName = acc.str("nom"),
                email = acc.str("email"),
                school = school,
                schoolYear = year,
                students = students,
            )
        }

        private fun canteenBadge(modules: org.json.JSONArray?): String =
            modules.objects().firstOrNull { it.str("code").equals("CANTINE_BARCODE", true) && it.optBoolean("enable", true) }
                ?.optJSONObject("params")?.str("numeroBadge").orEmpty().trim()

        fun defaultSchoolYear(today: LocalDate = LocalDate.now()): String {
            val start = if (today.monthValue >= 8) today.year else today.year - 1
            return "$start-${start + 1}"
        }
    }
}

// ---------- Grades ----------

data class Grade(
    val id: String,
    val title: String,
    val subjectCode: String,
    val subjectName: String,
    val periodCode: String,
    val type: String,
    val date: LocalDate?,
    val value: Double?,
    val display: String,
    val outOf: Double,
    val coef: Double,
    val classAvg: Double?,
    val classMin: Double?,
    val classMax: Double?,
    val significant: Boolean,
    val comment: String,
    val simulated: Boolean = false,
) {
    val on20: Double? get() = value?.let { if (outOf > 0) it / outOf * 20.0 else null }
    val classOn20: Double? get() = classAvg?.let { if (outOf > 0) it / outOf * 20.0 else null }
    val counts: Boolean get() = significant && on20 != null && coef > 0
}

data class SubjectInfo(
    val code: String,
    val name: String,
    val coef: Double,
    val officialAvg: Double?,
    val classAvg: Double?,
    val min: Double?,
    val max: Double?,
    val teachers: List<String>,
    val appreciation: String = "",
)

/** Teacher comments are base64 in recent API versions, plain text (or HTML) in older ones. */
fun edText(raw: String): String {
    if (raw.isBlank()) return ""
    val t = raw.trim()
    val decoded = if (t.length >= 8 && !t.contains(' ') && Regex("^[A-Za-z0-9+/=]+$").matches(t) && t.length % 4 == 0) {
        decodeB64(t).takeIf { d -> d.none { it == '\uFFFD' || (it.isISOControl() && it != '\n' && it != '\r' && it != '\t') } } ?: t
    } else t
    return decoded.replace(Regex("<br\\s*/?>", RegexOption.IGNORE_CASE), "\n").replace(Regex("<[^>]+>"), "")
        .replace("&nbsp;", " ").replace("&amp;", "&").replace("&#039;", "'").replace("&quot;", "\"").trim()
}

data class Period(
    val code: String,
    val name: String,
    val annual: Boolean,
    val start: LocalDate?,
    val end: LocalDate?,
    val closed: Boolean,
    val subjects: List<SubjectInfo>,
    val officialGeneral: Double?,
    val classGeneral: Double?,
    val generalAppreciation: String = "",
)

data class GradesData(val periods: List<Period>, val grades: List<Grade>) {
    companion object {
        fun parse(root: JSONObject): GradesData {
            val data = root.optJSONObject("data") ?: JSONObject()
            val periods = data.optJSONArray("periodes").objects().map { p ->
                val ens = p.optJSONObject("ensembleMatieres") ?: JSONObject()
                val subjects = ens.optJSONArray("disciplines").objects()
                    .filter { !it.bool("groupeMatiere") && !it.bool("sousMatiere") }
                    .map { d ->
                        SubjectInfo(
                            code = d.str("codeMatiere"),
                            name = d.str("discipline"),
                            coef = d.dbl("coef") ?: 1.0,
                            officialAvg = d.dbl("moyenne"),
                            classAvg = d.dbl("moyenneClasse"),
                            min = d.dbl("moyenneMin"),
                            max = d.dbl("moyenneMax"),
                            teachers = d.optJSONArray("professeurs").objects().map { it.str("nom") }.filter { it.isNotBlank() },
                            appreciation = d.optJSONArray("appreciations").objects().map { edText(it.str("texte")) }
                                .filter { it.isNotBlank() }.joinToString(" "),
                        )
                    }
                Period(
                    code = p.str("codePeriode").ifBlank { p.str("idPeriode") },
                    name = p.str("periode"),
                    annual = p.bool("annuel"),
                    start = parseDate(p.str("dateDebut")),
                    end = parseDate(p.str("dateFin")),
                    closed = p.bool("cloture"),
                    subjects = subjects,
                    officialGeneral = ens.dbl("moyenneGenerale"),
                    classGeneral = ens.dbl("moyenneClasse"),
                    generalAppreciation = listOf("appreciationPP", "appreciationCE", "appreciationGenerale")
                        .mapNotNull { k -> ens.optJSONObject(k)?.str("texte")?.let(::edText)?.takeIf { it.isNotBlank() } }
                        .joinToString("\n"),
                )
            }
            val grades = data.optJSONArray("notes").objects().map { n ->
                val raw = n.str("valeur").trim()
                Grade(
                    id = n.str("id"),
                    title = n.str("devoir").ifBlank { "Évaluation" },
                    subjectCode = n.str("codeMatiere"),
                    subjectName = n.str("libelleMatiere"),
                    periodCode = n.str("codePeriode"),
                    type = n.str("typeDevoir"),
                    date = parseDate(n.str("date")),
                    value = if (n.bool("enLettre")) null else raw.edDouble(),
                    display = raw.ifBlank { "—" },
                    outOf = n.dbl("noteSur") ?: 20.0,
                    coef = n.dbl("coef") ?: 1.0,
                    classAvg = n.dbl("moyenneClasse"),
                    classMin = n.dbl("minClasse"),
                    classMax = n.dbl("maxClasse"),
                    significant = !n.bool("nonSignificatif"),
                    comment = n.str("commentaire"),
                )
            }
            return GradesData(periods, grades)
        }
    }
}

/** Computed view of a period: subjects with their grades and averages. */
data class SubjectView(
    val code: String,
    val name: String,
    val coef: Double,
    val teachers: List<String>,
    val grades: List<Grade>,
    val average: Double?,
    val officialAvg: Double?,
    val classAvg: Double?,
    val min: Double?,
    val max: Double?,
) {
    val shownAvg: Double? get() = if (grades.any { it.simulated }) average else officialAvg ?: average
}

object Averages {
    /**
     * The period to show by default: the one containing today if it already has grades,
     * otherwise the latest period that has grades (e.g. at the very start of a new term).
     */
    fun currentPeriod(data: GradesData, today: LocalDate = LocalDate.now()): Period? {
        val normal = data.periods.filter { !it.annual }
        fun hasGrades(p: Period) = data.grades.any { it.periodCode == p.code } || p.officialGeneral != null
        val now = normal.firstOrNull { p -> p.start != null && p.end != null && !today.isBefore(p.start) && !today.isAfter(p.end) }
        if (now != null && hasGrades(now)) return now
        return normal.lastOrNull { hasGrades(it) } ?: now ?: data.periods.firstOrNull()
    }

    fun subject(grades: List<Grade>): Double? {
        val g = grades.filter { it.counts }
        val total = g.sumOf { it.coef }
        if (g.isEmpty() || total <= 0) return null
        return g.sumOf { it.on20!! * it.coef } / total
    }

    fun classSubject(grades: List<Grade>): Double? {
        val g = grades.filter { it.significant && it.classOn20 != null && it.coef > 0 }
        val total = g.sumOf { it.coef }
        if (g.isEmpty() || total <= 0) return null
        return g.sumOf { it.classOn20!! * it.coef } / total
    }

    fun general(subjects: List<Pair<Double?, Double>>): Double? {
        val valid = subjects.filter { it.first != null }
        if (valid.isEmpty()) return null
        val allZero = valid.all { it.second <= 0 }
        val weights = valid.map { if (allZero) 1.0 else it.second.coerceAtLeast(0.0) }
        val total = weights.sum()
        if (total <= 0) return null
        return valid.indices.sumOf { valid[it].first!! * weights[it] } / total
    }

    fun buildSubjects(period: Period, allGrades: List<Grade>): List<SubjectView> {
        val grades = if (period.annual) allGrades else allGrades.filter { it.periodCode == period.code }
        val byCode = grades.groupBy { it.subjectCode }
        val known = period.subjects.map { s ->
            val g = byCode[s.code].orEmpty().sortedByDescending { it.date }
            SubjectView(
                code = s.code, name = s.name, coef = s.coef, teachers = s.teachers, grades = g,
                average = subject(g), officialAvg = s.officialAvg,
                classAvg = s.classAvg ?: classSubject(g), min = s.min, max = s.max,
            )
        }
        val knownCodes = known.map { it.code }.toSet()
        val extra = byCode.filterKeys { it !in knownCodes }.map { (code, g) ->
            SubjectView(
                code = code, name = g.first().subjectName.ifBlank { code }, coef = 1.0, teachers = emptyList(),
                grades = g.sortedByDescending { it.date }, average = subject(g), officialAvg = null,
                classAvg = classSubject(g), min = null, max = null,
            )
        }
        return known + extra
    }

    fun generalOf(subjects: List<SubjectView>): Double? = general(subjects.map { it.shownAvg to it.coef })

    /** Evolution of the general average over time (date -> average). */
    fun evolution(period: Period, allGrades: List<Grade>): List<Pair<LocalDate, Double>> {
        val grades = (if (period.annual) allGrades else allGrades.filter { it.periodCode == period.code })
            .filter { it.counts && it.date != null }
        val dates = grades.mapNotNull { it.date }.distinct().sorted()
        val coefs = period.subjects.associate { it.code to it.coef }
        return dates.mapNotNull { d ->
            val upTo = grades.filter { !it.date!!.isAfter(d) }.groupBy { it.subjectCode }
            general(upTo.map { (code, g) -> subject(g) to (coefs[code] ?: 1.0) })?.let { d to it }
        }
    }
}

// ---------- Timetable ----------

data class Lesson(
    val id: String,
    val subject: String,
    val subjectCode: String,
    val teacher: String,
    val room: String,
    val group: String,
    val start: LocalDateTime,
    val end: LocalDateTime,
    val color: String,
    val cancelled: Boolean,
    val modified: Boolean,
    val type: String,
    val hasHomework: Boolean,
) {
    companion object {
        /** Real lessons only: holidays and all-day entries ("Congé", "Vacances"…) are left out, see [daysOff]. */
        fun parseList(root: JSONObject): List<Lesson> = root.optJSONArray("data").objects().mapNotNull { c ->
            val start = parseDateTime(c.str("start_date")) ?: return@mapNotNull null
            val end = parseDateTime(c.str("end_date")) ?: start.plusHours(1)
            if (isDayOff(c, start, end)) return@mapNotNull null
            Lesson(
                id = c.str("id"),
                subject = cleanLabel(c.str("matiere")).ifBlank { cleanLabel(c.str("text")) }.ifBlank { "Cours" },
                subjectCode = c.str("codeMatiere"),
                teacher = c.str("prof"),
                room = c.str("salle"),
                group = c.str("groupe").ifBlank { c.str("classe") },
                start = start,
                end = end,
                color = c.str("color"),
                cancelled = c.bool("isAnnule"),
                modified = c.bool("isModifie"),
                type = c.str("typeCours"),
                hasHomework = c.bool("devoirAFaire"),
            )
        }.sortedBy { it.start }

        /** Holidays, bank holidays and other all-day entries of a timetable week, one per day. */
        fun daysOff(root: JSONObject): List<DayOff> = root.optJSONArray("data").objects().flatMap { c ->
            val start = parseDateTime(c.str("start_date")) ?: return@flatMap emptyList()
            val end = parseDateTime(c.str("end_date")) ?: start
            if (!isDayOff(c, start, end)) return@flatMap emptyList()
            val label = cleanLabel(c.str("text")).ifBlank { cleanLabel(c.str("matiere")) }.ifBlank { "Congé" }
            val holiday = dayOffWords.any { it in (label + " " + c.str("typeCours")).lowercase() }
            generateSequence(start.toLocalDate()) { it.plusDays(1) }.takeWhile { !it.isAfter(end.toLocalDate()) }
                .map { DayOff(it, label.lowercase().replaceFirstChar { ch -> ch.titlecase() }, holiday) }.toList()
        }.distinctBy { it.date }.sortedBy { it.date }

        private val dayOffWords = listOf("congé", "conge", "vacance", "férié", "ferie", "pont", "fermeture")

        private fun isDayOff(c: JSONObject, start: LocalDateTime, end: LocalDateTime): Boolean {
            val type = c.str("typeCours").uppercase()
            if ("CONGE" in type || "VACANCE" in type || "FERIE" in type) return true
            val label = (c.str("matiere") + " " + c.str("text")).lowercase()
            if (c.str("codeMatiere").isBlank() && dayOffWords.any { it in label }) return true
            // A "lesson" of 8 hours or more is an all-day entry (trip, closure…), not a lesson.
            return java.time.Duration.between(start, end).toHours() >= 8
        }

        private fun cleanLabel(s: String) = s.trim().trim('"', '\'', '«', '»', ' ').trim()
    }
}

data class DayOff(val date: LocalDate, val label: String, val holiday: Boolean)

// ---------- Homework ----------

data class Homework(
    val id: Int,
    val due: LocalDate,
    val subject: String,
    val subjectCode: String,
    val givenOn: LocalDate?,
    val done: Boolean,
    val isTest: Boolean,
    val online: Boolean,
    val teacher: String = "",
    val html: String = "",
    val sessionHtml: String = "",
    val attachments: List<String> = emptyList(),
) {
    companion object {
        fun parseList(root: JSONObject): List<Homework> {
            val data = root.optJSONObject("data") ?: return emptyList()
            val out = mutableListOf<Homework>()
            for (key in data.keys()) {
                val date = parseDate(key) ?: continue
                data.optJSONArray(key).objects().forEach { h ->
                    if (h.has("aFaire") && !h.bool("aFaire")) return@forEach
                    out += Homework(
                        id = h.optInt("idDevoir"),
                        due = date,
                        subject = h.str("matiere"),
                        subjectCode = h.str("codeMatiere"),
                        givenOn = parseDate(h.str("donneLe")),
                        done = h.bool("effectue"),
                        isTest = h.bool("interrogation"),
                        online = h.bool("rendreEnLigne"),
                    )
                }
            }
            return out.sortedWith(compareBy({ it.due }, { it.subject }))
        }

        /** Parses the day detail endpoint into idDevoir -> enriched fields. */
        fun parseDay(root: JSONObject): Map<Int, (Homework) -> Homework> {
            val data = root.optJSONObject("data") ?: return emptyMap()
            val out = mutableMapOf<Int, (Homework) -> Homework>()
            data.optJSONArray("matieres").objects().forEach { m ->
                val af = m.optJSONObject("aFaire") ?: return@forEach
                val id = af.optInt("idDevoir", m.optInt("id"))
                val html = decodeB64(af.str("contenu"))
                val seance = decodeB64(af.optJSONObject("contenuDeSeance")?.str("contenu").orEmpty())
                    .ifBlank { decodeB64(m.optJSONObject("contenuDeSeance")?.str("contenu").orEmpty()) }
                val docs = af.optJSONArray("documents").objects().map { it.str("libelle") }
                val teacher = m.str("nomProf").removePrefix(" par ").trim()
                out[id] = { h -> h.copy(html = html, sessionHtml = seance, attachments = docs, teacher = teacher) }
            }
            return out
        }
    }
}

// ---------- Vie scolaire ----------

data class AttendanceEvent(
    val id: String,
    val kind: String,
    val date: LocalDate?,
    val display: String,
    val label: String,
    val reason: String,
    val justified: Boolean,
    val comment: String,
)

data class Sanction(
    val id: String,
    val kind: String,
    val date: LocalDate?,
    val display: String,
    val label: String,
    val reason: String,
    val by: String,
    val todo: String,
) {
    val positive get() = kind.contains("ncourag", true)
}

data class SchoolLife(val events: List<AttendanceEvent>, val sanctions: List<Sanction>) {
    val absences get() = events.filter { it.kind.equals("Absence", true) }
    val delays get() = events.filter { it.kind.equals("Retard", true) }

    companion object {
        fun parse(root: JSONObject): SchoolLife {
            val data = root.optJSONObject("data") ?: JSONObject()
            val events = data.optJSONArray("absencesRetards").objects().map {
                AttendanceEvent(
                    id = it.str("id"), kind = it.str("typeElement"), date = parseDate(it.str("date")),
                    display = it.str("displayDate"), label = it.str("libelle"), reason = it.str("motif"),
                    justified = it.bool("justifie"), comment = it.str("commentaire"),
                )
            }.sortedByDescending { it.date }
            val sanctions = data.optJSONArray("sanctionsEncouragements").objects().map {
                Sanction(
                    id = it.str("id"), kind = it.str("typeElement"), date = parseDate(it.str("date")),
                    display = it.str("displayDate"), label = it.str("libelle"), reason = it.str("motif"),
                    by = it.str("par"), todo = it.str("aFaire"),
                )
            }.sortedByDescending { it.date }
            return SchoolLife(events, sanctions)
        }
    }
}

// ---------- Messages ----------

data class MessageItem(
    val id: Int,
    val subject: String,
    val date: LocalDateTime?,
    val from: String,
    val read: Boolean,
    val files: Int,
    /** Sender role from École Directe: "E" = student, "P" = teacher, "A" = staff… */
    val role: String = "",
) {
    /** True when another student wrote the message (otherwise it comes from the school). */
    val fromStudent get() = role.equals("E", ignoreCase = true)

    companion object {
        fun parseList(root: JSONObject): List<MessageItem> {
            val msgs = root.optJSONObject("data")?.optJSONObject("messages") ?: return emptyList()
            return msgs.optJSONArray("received").objects().map { m ->
                val from = m.optJSONObject("from")
                val name = from?.str("name").orEmpty().ifBlank {
                    listOf(from?.str("civilite"), from?.str("prenom"), from?.str("nom")).filterNot { it.isNullOrBlank() }.joinToString(" ")
                }
                MessageItem(
                    id = m.optInt("id"),
                    subject = m.str("subject").ifBlank { "(Sans objet)" },
                    date = parseDateTime(m.str("date")),
                    from = name.ifBlank { "Expéditeur inconnu" },
                    read = m.bool("read"),
                    files = m.optJSONArray("files")?.length() ?: 0,
                    role = from?.str("role").orEmpty(),
                )
            }.sortedByDescending { it.date }
        }
    }
}

data class MessageContent(val html: String, val files: List<String>)

// ---------- Home info ----------

data class Postit(val id: String, val html: String, val author: String, val date: LocalDate?)

data class TimelineItem(val date: LocalDate?, val type: String, val title: String, val subtitle: String, val content: String)

data class HomeFeed(val postits: List<Postit>, val timeline: List<TimelineItem>)

fun parsePostits(root: JSONObject): List<Postit> {
    val data = root.optJSONObject("data") ?: return emptyList()
    return data.optJSONArray("postits").objects().map {
        Postit(
            id = it.str("id"),
            html = decodeB64(it.str("contenu")),
            author = it.optJSONObject("auteur")?.let { a -> "${a.str("prenom")} ${a.str("nom")}".trim() }.orEmpty(),
            date = parseDate(it.str("dateCreation").ifBlank { it.str("dateDebut") }),
        )
    }
}

fun parseTimeline(root: JSONObject): List<TimelineItem> = root.optJSONArray("data").objects().map {
    TimelineItem(
        date = parseDate(it.str("date")), type = it.str("typeElement"), title = it.str("titre"),
        subtitle = it.str("soustitre"), content = it.str("contenu"),
    )
}

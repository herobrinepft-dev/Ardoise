package fr.ardoise.app.data

import android.util.Base64
import org.json.JSONArray
import org.json.JSONObject
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter

/**
 * Demo mode: lets people try Ardoise without an École Directe account. Answers every API call
 * with fictional data in the exact format of the École Directe server, generated around today's
 * date, so the whole app (averages, agenda, live lesson, widgets, AI, watch…) works unchanged.
 * Nothing is sent over the network.
 */
object DemoData {
    const val STUDENT_ID = 1000
    const val SCHOOL = "Lycée Ardoise (démo)"
    const val CLASS = "1ère G2"

    private data class Subj(val code: String, val name: String, val coef: Double, val teacher: String, val color: String, val level: Double)

    private val subjects = listOf(
        Subj("FRANC", "FRANÇAIS", 4.0, "Mme Lefèvre", "#E5484D", 13.5),
        Subj("MATHS", "SPÉ. MATHÉMATIQUES", 8.0, "M. Bernard", "#4F46E5", 15.0),
        Subj("PHYCH", "SPÉ. PHYSIQUE-CHIMIE", 8.0, "Mme Moreau", "#0EA5E9", 14.0),
        Subj("SVT", "SPÉ. SVT", 8.0, "M. Petit", "#10B981", 16.0),
        Subj("HIGEO", "HISTOIRE-GÉOGRAPHIE", 3.0, "M. Garnier", "#D97706", 12.5),
        Subj("AGL1", "ANGLAIS LV1", 3.0, "Mrs Taylor", "#DB2777", 15.5),
        Subj("ESP2", "ESPAGNOL LV2", 2.0, "Sra García", "#F59E0B", 11.5),
        Subj("ESCI", "ENSEIGNEMENT SCIENTIFIQUE", 2.0, "Mme Moreau", "#14B8A6", 13.0),
        Subj("EPS", "ÉDUCATION PHYSIQUE ET SPORTIVE", 2.0, "M. Fontaine", "#22C55E", 16.5),
        Subj("EMC", "ENSEIGNEMENT MORAL ET CIVIQUE", 1.0, "M. Garnier", "#8B5CF6", 14.5),
    )
    private fun subj(code: String) = subjects.first { it.code == code }

    /** Weekly timetable: day (1 = Monday) → (start hour, duration in hours, subject, room). */
    private val week = mapOf(
        1 to listOf(Slot(8, 1, "FRANC", "B12"), Slot(9, 2, "MATHS", "B204"), Slot(11, 1, "AGL1", "A101"), Slot(14, 1, "HIGEO", "C03"), Slot(15, 2, "PHYCH", "Labo 2")),
        2 to listOf(Slot(8, 2, "SVT", "Labo 1"), Slot(10, 1, "ESP2", "A104"), Slot(11, 1, "FRANC", "B12"), Slot(14, 2, "EPS", "Gymnase"), Slot(16, 1, "EMC", "C03")),
        3 to listOf(Slot(8, 1, "MATHS", "B204"), Slot(9, 1, "AGL1", "A101"), Slot(10, 2, "HIGEO", "C03")),
        4 to listOf(Slot(8, 1, "PHYCH", "Labo 2"), Slot(9, 2, "FRANC", "B12"), Slot(11, 1, "ESCI", "B110"), Slot(14, 1, "MATHS", "B204"), Slot(15, 1, "ESP2", "A104")),
        5 to listOf(Slot(8, 1, "SVT", "Labo 1"), Slot(9, 1, "AGL1", "A101"), Slot(10, 2, "MATHS", "B204"), Slot(13, 1, "HIGEO", "C03"), Slot(14, 1, "FRANC", "B12")),
    )
    private data class Slot(val hour: Int, val hours: Int, val code: String, val room: String)

    private data class Hw(val offset: Int, val code: String, val html: String, val test: Boolean, val session: String)

    private val homework = listOf(
        Hw(-2, "FRANC", "<p>Relire la scène 1 de l'acte I et relever les procédés d'ironie.</p>", false, "Lecture analytique : Juste la fin du monde, prologue."),
        Hw(-1, "MATHS", "<p>Exercices 21 à 25 p. 108 : calcul de dérivées.</p>", false, "Dérivée d'un produit et d'un quotient."),
        Hw(1, "MATHS", "<p>Exercices 34 à 38 p. 112 (variations de fonctions).</p><p>Bien justifier le signe de la dérivée.</p>", false, "Lien entre signe de la dérivée et variations."),
        Hw(1, "AGL1", "<p>Apprendre le vocabulaire de l'unité 4 (<i>Identities and exchanges</i>).</p>", false, "Compréhension orale : podcast sur le multilinguisme."),
        Hw(2, "FRANC", "<p>Lire l'acte II de <b>Juste la fin du monde</b> et préparer deux questions pour le débat.</p>", false, ""),
        Hw(3, "PHYCH", "<p><b>Contrôle</b> sur les réactions d'oxydoréduction : demi-équations, couples oxydant/réducteur.</p>", true, "Équilibrer une équation d'oxydoréduction."),
        Hw(4, "HIGEO", "<p>Préparer une fiche de révision sur la Révolution française (1789-1799) : dates clés et acteurs.</p>", false, ""),
        Hw(6, "SVT", "<p><b>Contrôle</b> : la méiose et la fécondation, brassages génétiques.</p>", true, "Schématiser la méiose avec deux paires de chromosomes."),
        Hw(7, "ESP2", "<p>Rédiger 10 lignes au passé : <i>¿Qué hiciste el verano pasado?</i></p>", false, ""),
        Hw(8, "ESCI", "<p>Finir le TP sur l'énergie solaire et rendre le compte rendu.</p>", false, ""),
    )

    /** Homework ticked in demo mode (kept for the session). */
    private val doneOverrides = mutableMapOf<Int, Boolean>()

    private val D: DateTimeFormatter = DateTimeFormatter.ISO_LOCAL_DATE
    private val DT: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm")
    private fun b64(s: String) = Base64.encodeToString(s.toByteArray(), Base64.NO_WRAP)
    private fun ok(data: Any) = JSONObject().put("code", 200).put("token", "demo").put("data", data)

    /** Stable pseudo-random number in [0, 1) for a seed (same data at every launch). */
    private fun rnd(seed: Int): Double {
        var x = seed.toLong() * 2654435761L + 1013904223L
        x = x xor (x ushr 13); x *= 0x5bd1e995L; x = x xor (x ushr 15)
        return ((x and 0xFFFFFF).toDouble()) / 0x1000000
    }

    private fun schoolDay(offset: Int, today: LocalDate = LocalDate.now()): LocalDate {
        var d = today
        var n = offset
        val step = if (n >= 0) 1L else -1L
        while (n != 0) {
            d = d.plusDays(step)
            if (d.dayOfWeek != DayOfWeek.SATURDAY && d.dayOfWeek != DayOfWeek.SUNDAY) n -= step.toInt()
        }
        return d
    }

    private fun yearStart(today: LocalDate = LocalDate.now()) = if (today.monthValue >= 8) today.year else today.year - 1

    // ---------- Account ----------

    fun account(): JSONObject = JSONObject().put(
        "accounts", JSONArray().put(
            JSONObject().put("id", STUDENT_ID).put("main", true).put("typeCompte", "E")
                .put("prenom", "Camille").put("nom", "Exemple").put("nomEtablissement", SCHOOL)
                .put("anneeScolaireCourante", "${yearStart()}-${yearStart() + 1}")
                .put("modules", JSONArray().put(
                    JSONObject().put("code", "CANTINE_BARCODE").put("enable", true).put("params", JSONObject().put("numeroBadge", "20261142")),
                ))
                .put("profile", JSONObject().put("classe", JSONObject().put("libelle", CLASS)).put("photo", "")),
        ),
    )

    // ---------- Router ----------

    fun respond(path: String, verbe: String, payload: JSONObject, query: String = ""): JSONObject {
        val p = path.substringBefore('?').lowercase()
        return when {
            p.endsWith("/notes.awp") -> ok(grades())
            p.endsWith("/emploidutemps.awp") -> ok(timetable(LocalDate.parse(payload.optString("dateDebut", LocalDate.now().toString()))))
            p.endsWith("/cahierdetexte.awp") && verbe == "put" -> {
                payload.optJSONArray("idDevoirsEffectues")?.let { a -> for (i in 0 until a.length()) doneOverrides[a.optInt(i)] = true }
                payload.optJSONArray("idDevoirsNonEffectues")?.let { a -> for (i in 0 until a.length()) doneOverrides[a.optInt(i)] = false }
                ok(JSONObject())
            }
            p.endsWith("/cahierdetexte.awp") -> ok(homeworkList())
            p.contains("/cahierdetexte/") -> ok(homeworkDay(LocalDate.parse(p.substringAfterLast('/').removeSuffix(".awp"))))
            p.endsWith("/viescolaire.awp") -> ok(schoolLife())
            p.contains("/messages/") -> ok(messageContent(p.substringAfterLast('/').removeSuffix(".awp").toIntOrNull() ?: 0))
            p.endsWith("/messages.awp") -> ok(JSONObject().put("messages", JSONObject().put("received", messages())))
            p.endsWith("/timelineaccueilcommun.awp") -> ok(JSONObject().put("postits", postits()))
            p.endsWith("/timeline.awp") -> ok(timeline())
            p.endsWith("documents.awp") -> ok(documents(Regex("archive=([0-9-]*)").find(query)?.groupValues?.get(1).orEmpty()))
            else -> ok(JSONObject())
        }
    }

    // ---------- Grades ----------

    private data class Per(val code: String, val name: String, val start: LocalDate, val end: LocalDate)

    private fun periods(): List<Per> {
        val y = yearStart()
        return listOf(
            Per("A001", "Trimestre 1", LocalDate.of(y, 9, 1), LocalDate.of(y, 11, 30)),
            Per("A002", "Trimestre 2", LocalDate.of(y, 12, 1), LocalDate.of(y + 1, 3, 8)),
            Per("A003", "Trimestre 3", LocalDate.of(y + 1, 3, 9), LocalDate.of(y + 1, 7, 4)),
        )
    }

    private val titles = mapOf(
        "FRANC" to listOf("Commentaire de texte", "Dissertation", "Lecture cursive", "Question de grammaire", "Oral : explication linéaire"),
        "MATHS" to listOf("Second degré", "Suites numériques", "Dérivation", "Interrogation flash", "Probabilités conditionnelles"),
        "PHYCH" to listOf("TP : dosage", "Quantité de matière", "Ondes mécaniques", "Oxydoréduction", "Interrogation"),
        "SVT" to listOf("Mitose", "Expression du génome", "TP microscope", "Méiose", "Écosystèmes"),
        "HIGEO" to listOf("Croquis", "Étude de documents", "Révolution française", "Question problématisée"),
        "AGL1" to listOf("Compréhension orale", "Expression écrite", "Vocabulary test", "Oral presentation"),
        "ESP2" to listOf("Comprensión escrita", "Vocabulario", "Expresión oral"),
        "ESCI" to listOf("Énergie solaire", "Histoire de la Terre", "TP"),
        "EPS" to listOf("Badminton", "Course de demi-fond", "Acrosport"),
        "EMC" to listOf("Débat argumenté", "Exposé"),
    )

    private fun grades(): JSONObject {
        val today = LocalDate.now()
        val pers = periods()
        val notes = JSONArray()
        val byPeriod = mutableMapOf<String, MutableList<Triple<Subj, Double, Double>>>() // value/20, class/20
        subjects.forEachIndexed { si, s ->
            val every = if (s.coef >= 4) 11L else 17L
            var d = LocalDate.of(yearStart(), 9, 12).plusDays((si * 3).toLong())
            var k = 0
            while (d.isBefore(today)) {
                if (d.dayOfWeek != DayOfWeek.SATURDAY && d.dayOfWeek != DayOfWeek.SUNDAY) {
                    val per = pers.firstOrNull { !d.isBefore(it.start) && !d.isAfter(it.end) } ?: break
                    val seed = si * 100 + k
                    val outOf = if (rnd(seed + 7) < 0.2) 10.0 else 20.0
                    val on20 = (s.level + (rnd(seed) - 0.5) * 7 + k * 0.08).coerceIn(4.0, 20.0)
                    val value = Math.round(on20 * outOf / 20 * 2) / 2.0
                    val cls = (on20 - 1.5 - rnd(seed + 3) * 2).coerceIn(5.0, 17.0)
                    val clsOut = Math.round(cls * outOf / 20 * 100) / 100.0
                    val tl = titles[s.code] ?: listOf("Évaluation")
                    notes.put(
                        JSONObject().put("id", "demo-${s.code}-$k").put("devoir", tl[k % tl.size])
                            .put("codeMatiere", s.code).put("libelleMatiere", s.name).put("codePeriode", per.code)
                            .put("typeDevoir", if (k % 3 == 2) "ORAL" else "DEVOIR SURVEILLÉ").put("date", d.format(D))
                            .put("valeur", fmt(value)).put("noteSur", fmt(outOf)).put("coef", if (k % 4 == 3) "2" else "1")
                            .put("moyenneClasse", fmt(clsOut)).put("minClasse", fmt(Math.max(0.0, clsOut - outOf * 0.3)))
                            .put("maxClasse", fmt(Math.min(outOf, clsOut + outOf * 0.3))).put("nonSignificatif", false).put("enLettre", false),
                    )
                    byPeriod.getOrPut(per.code) { mutableListOf() }.add(Triple(s, on20, cls))
                    k++
                }
                d = d.plusDays(every)
            }
        }
        val periodes = JSONArray()
        pers.forEach { per ->
            val closed = today.isAfter(per.end)
            val disciplines = JSONArray()
            subjects.forEach { s ->
                val g = byPeriod[per.code].orEmpty().filter { it.first == s }
                val clsAvg = if (g.isEmpty()) "" else fmt(g.map { it.third }.average())
                disciplines.put(
                    JSONObject().put("codeMatiere", s.code).put("discipline", s.name).put("coef", s.coef)
                        .put("moyenneClasse", clsAvg).put("moyenneMin", if (g.isEmpty()) "" else fmt(g.minOf { it.third } - 4))
                        .put("moyenneMax", if (g.isEmpty()) "" else fmt(Math.min(20.0, g.maxOf { it.third } + 4)))
                        .put("professeurs", JSONArray().put(JSONObject().put("nom", s.teacher)))
                        .put("appreciations", JSONArray().apply {
                            if (closed && g.isNotEmpty()) put(JSONObject().put("texte", appreciation(g.map { it.second }.average())))
                        }),
                )
            }
            periodes.put(
                JSONObject().put("codePeriode", per.code).put("idPeriode", per.code).put("periode", per.name).put("annuel", false)
                    .put("dateDebut", per.start.format(D)).put("dateFin", per.end.format(D)).put("cloture", closed)
                    .put("ensembleMatieres", JSONObject().put("disciplines", disciplines).apply {
                        if (closed) put("appreciationPP", JSONObject().put("texte", "Trimestre sérieux et régulier. Camille participe volontiers ; il faut maintenant gagner en rigueur à l'écrit. Continuez ainsi !"))
                    }),
            )
        }
        return JSONObject().put("periodes", periodes).put("notes", notes)
    }

    private fun appreciation(avg: Double) = when {
        avg >= 16 -> "Excellent trimestre, travail approfondi et participation constructive."
        avg >= 13 -> "Bon trimestre. Des résultats solides, poursuivez vos efforts."
        avg >= 10 -> "Ensemble correct mais irrégulier : le travail personnel doit être plus approfondi."
        else -> "Des difficultés : il faut revoir les bases et ne pas hésiter à poser des questions."
    }

    private fun fmt(v: Double): String = if (v % 1.0 == 0.0) v.toInt().toString() else String.format(java.util.Locale.FRANCE, "%.2f", v).trimEnd('0').trimEnd(',')

    // ---------- Timetable ----------

    private fun timetable(from: LocalDate): JSONArray {
        val arr = JSONArray()
        val dueSubjects = homework.groupBy({ schoolDay(it.offset) }, { it.code })
        for (i in 0..6) {
            val day = from.plusDays(i.toLong())
            val slots = week[day.dayOfWeek.value] ?: continue
            // Christmas holidays: École Directe sends one all-day "Congé" entry instead of lessons.
            if (day.monthValue == 12 && day.dayOfMonth >= 19 || day.monthValue == 1 && day.dayOfMonth <= 3) {
                arr.put(
                    JSONObject().put("id", "demo-off-${day.format(D)}").put("text", "Congé").put("matiere", "").put("codeMatiere", "")
                        .put("start_date", day.atTime(0, 0).format(DT)).put("end_date", day.atTime(23, 59).format(DT))
                        .put("isAnnule", false).put("typeCours", "CONGE"),
                )
                continue
            }
            slots.forEachIndexed { n, sl ->
                val s = subj(sl.code)
                val start = day.atTime(sl.hour, 0)
                // One cancelled lesson every other week, for realism.
                val cancelled = day.dayOfWeek == DayOfWeek.THURSDAY && sl.code == "ESP2" && (day.dayOfYear / 7) % 2 == 0
                arr.put(
                    JSONObject().put("id", "demo-${day.format(D)}-$n").put("matiere", s.name).put("codeMatiere", s.code)
                        .put("prof", s.teacher).put("salle", sl.room).put("classe", CLASS).put("color", s.color)
                        .put("start_date", start.format(DT)).put("end_date", start.plusHours(sl.hours.toLong()).format(DT))
                        .put("isAnnule", cancelled).put("isModifie", false).put("typeCours", "COURS")
                        .put("devoirAFaire", dueSubjects[day]?.contains(s.code) == true),
                )
            }
        }
        return arr
    }

    // ---------- Homework ----------

    private fun hwId(i: Int) = 5000 + i

    private fun homeworkList(): JSONObject {
        val o = JSONObject()
        homework.forEachIndexed { i, h ->
            val due = schoolDay(h.offset)
            val s = subj(h.code)
            val arr = o.optJSONArray(due.format(D)) ?: JSONArray().also { o.put(due.format(D), it) }
            arr.put(
                JSONObject().put("idDevoir", hwId(i)).put("matiere", s.name).put("codeMatiere", s.code)
                    .put("donneLe", schoolDay(h.offset - 3).format(D)).put("aFaire", true)
                    .put("effectue", doneOverrides[hwId(i)] ?: (h.offset < 0)).put("interrogation", h.test).put("rendreEnLigne", false),
            )
        }
        return o
    }

    private fun homeworkDay(date: LocalDate): JSONObject {
        val matieres = JSONArray()
        homework.forEachIndexed { i, h ->
            if (schoolDay(h.offset) != date) return@forEachIndexed
            val s = subj(h.code)
            matieres.put(
                JSONObject().put("id", hwId(i)).put("matiere", s.name).put("codeMatiere", s.code).put("nomProf", " par ${s.teacher}")
                    .put("aFaire", JSONObject().put("idDevoir", hwId(i)).put("contenu", b64(h.html)).put("documents", JSONArray())
                        .put("contenuDeSeance", JSONObject().put("contenu", if (h.session.isBlank()) "" else b64("<p>${h.session}</p>")))),
            )
        }
        return JSONObject().put("date", date.format(D)).put("matieres", matieres)
    }

    // ---------- School life ----------

    private fun schoolLife(): JSONObject {
        val y = yearStart()
        val abs = LocalDate.of(y, 10, 14)
        val late = schoolDay(-6)
        return JSONObject()
            .put("absencesRetards", JSONArray()
                .put(JSONObject().put("id", "1").put("typeElement", "Absence").put("date", abs.format(D)).put("displayDate", "le ${abs.dayOfMonth} octobre de 08:00 à 17:00")
                    .put("libelle", "1 journée").put("motif", "Rendez-vous médical").put("justifie", true))
                .put(JSONObject().put("id", "2").put("typeElement", "Retard").put("date", late.format(D)).put("displayDate", "le ${late.format(DateTimeFormatter.ofPattern("d MMMM", java.util.Locale.FRANCE))} à 08:00")
                    .put("libelle", "10 minutes").put("motif", "Transport").put("justifie", false)))
            .put("sanctionsEncouragements", JSONArray()
                .put(JSONObject().put("id", "3").put("typeElement", "Encouragement").put("date", LocalDate.of(y, 12, 5).format(D)).put("displayDate", "le 5 décembre")
                    .put("libelle", "Félicitations du conseil de classe").put("motif", "Excellent premier trimestre").put("par", "Conseil de classe")))
    }

    // ---------- Messages ----------

    private data class Msg(val id: Int, val from: String, val subject: String, val hoursAgo: Long, val read: Boolean, val files: Int, val html: String, val role: String = "P")

    private val msgs = listOf(
        Msg(9001, "Mme Lefèvre", "Sortie au théâtre jeudi prochain", 5, false, 1,
            "<p>Bonjour à tous,</p><p>Nous irons voir <b>Juste la fin du monde</b> jeudi prochain. Rendez-vous à 19 h devant le théâtre. L'autorisation de sortie est jointe.</p><p>Bonne journée,<br>Mme Lefèvre</p>"),
        Msg(9005, "Léa Martin", "Exposé d'histoire : on se répartit les parties ?", 2, false, 0,
            "<p>Salut ! Je propose que tu fasses l'introduction et la partie sur 1789, je m'occupe du reste. Ça te va ? 😊</p>", role = "E"),
        Msg(9002, "Vie scolaire", "Rappel : carnet de correspondance", 30, false, 0,
            "<p>Merci de penser à faire signer votre carnet de correspondance avant vendredi.</p>", role = "A"),
        Msg(9003, "M. Bernard", "Corrigé du devoir de mathématiques", 75, true, 1,
            "<p>Bonjour,</p><p>Vous trouverez le corrigé du dernier devoir en pièce jointe. Pensez à refaire les exercices 2 et 3.</p>"),
        Msg(9004, "Direction", "Bienvenue dans le mode démo d'Ardoise", 200, true, 0,
            "<p>Ce compte est <b>fictif</b> : toutes les données (notes, emploi du temps, devoirs, messages) sont des exemples générés par Ardoise.</p><p>Connecte-toi avec ton compte École Directe pour retrouver tes vraies informations.</p>", role = "A"),
        Msg(9006, "Hugo Petit", "Les notes du cours de physique", 260, true, 1,
            "<p>Voilà les photos de mes notes du cours de lundi, bon courage pour le contrôle !</p>", role = "E"),
        Msg(9007, "Mme Lefèvre", "Lectures conseillées pour les vacances", 24L * 40, true, 1,
            "<p>Bonjour,</p><p>Voici une petite liste de lectures pour les vacances. Rien d'obligatoire, juste du plaisir !</p>"),
        Msg(9008, "Direction", "Calendrier des conseils de classe", 24L * 55, true, 1,
            "<p>Le calendrier des conseils de classe du trimestre est disponible en pièce jointe.</p>", role = "A"),
    )

    private fun messages(): JSONArray = JSONArray().apply {
        val now = LocalDateTime.now()
        msgs.forEach { m ->
            put(
                JSONObject().put("id", m.id).put("subject", m.subject).put("date", now.minusHours(m.hoursAgo).format(DT) + ":00")
                    .put("read", m.read).put("from", JSONObject().put("name", m.from).put("role", m.role))
                    .put("files", JSONArray().apply { repeat(m.files) { put(JSONObject().put("libelle", "document.pdf")) } }),
            )
        }
    }

    private fun messageContent(id: Int): JSONObject {
        val m = msgs.firstOrNull { it.id == id } ?: return JSONObject()
        return JSONObject().put("content", b64(m.html))
            .put("files", JSONArray().apply { repeat(m.files) { put(JSONObject().put("libelle", if (m.id == 9001) "autorisation-sortie.pdf" else "corrige-devoir.pdf")) } })
    }

    // ---------- Home feed ----------

    private fun postits() = JSONArray().put(
        JSONObject().put("id", "p1").put("contenu", b64("<p>👋 <b>Mode démo</b> : tu explores Ardoise avec un élève fictif. Les données sont des exemples.</p>"))
            .put("auteur", JSONObject().put("prenom", "Équipe").put("nom", "Ardoise")).put("dateCreation", LocalDate.now().format(D)),
    )

    private fun timeline() = JSONArray()
        .put(JSONObject().put("date", schoolDay(-1).format(D)).put("typeElement", "Note").put("titre", "Nouvelle note en mathématiques").put("soustitre", "Dérivation"))
        .put(JSONObject().put("date", schoolDay(-3).format(D)).put("typeElement", "Messagerie").put("titre", "Nouveau message").put("soustitre", "Mme Lefèvre"))

    // ---------- Documents (report cards…) ----------

    /** Years back from the current one (0 = current) that have demo documents. */
    private fun docYearIndex(archive: String): Int? {
        if (archive.isBlank()) return 0
        val start = archive.substringBefore('-').toIntOrNull() ?: return null
        return (yearStart() - start).takeIf { it in 1..2 }
    }

    private fun doc(id: Int, title: String, date: LocalDate, type: String = "Doc") =
        JSONObject().put("id", id).put("libelle", title).put("date", date.format(D)).put("type", type)
            .put("idEleve", STUDENT_ID).put("signatureDemandee", false)

    private fun documents(archive: String): JSONObject {
        val back = docYearIndex(archive)
        val data = JSONObject().put("notes", JSONArray()).put("viescolaire", JSONArray()).put("administratifs", JSONArray())
            .put("inscriptions", JSONArray()).put("factures", JSONArray()).put("entreprises", JSONArray())
        if (back == null) return data
        val y = yearStart() - back
        val today = LocalDate.now()
        val ends = listOf(LocalDate.of(y, 12, 12), LocalDate.of(y + 1, 3, 20), LocalDate.of(y + 1, 6, 26))
        ends.forEachIndexed { t, end ->
            if (back > 0 || end.isBefore(today)) data.getJSONArray("notes").put(doc(back * 100 + 1 + t, "Bulletin du ${listOf("1er", "2e", "3e")[t]} trimestre", end, "Note"))
        }
        data.getJSONArray("administratifs").put(doc(back * 100 + 10, "Certificat de scolarité ${y}-${y + 1}", LocalDate.of(y, 9, 8)))
        if (back == 0) {
            data.getJSONArray("administratifs").put(doc(11, "Règlement intérieur", LocalDate.of(y, 9, 2)))
            data.getJSONArray("viescolaire").put(doc(20, "Autorisation de sortie pédagogique", LocalDate.of(y, 11, 18)))
        } else {
            data.getJSONArray("inscriptions").put(doc(back * 100 + 30, "Fiche de réinscription", LocalDate.of(y + 1, 5, 15)))
        }
        return data
    }

    /** A real PDF, drawn on the phone, so the document viewer works in demo mode. */
    fun documentFile(id: Int): ByteArray {
        val back = id / 100
        val y = yearStart() - back
        val n = id % 100
        val pdf = android.graphics.pdf.PdfDocument()
        val page = pdf.startPage(android.graphics.pdf.PdfDocument.PageInfo.Builder(595, 842, 1).create())
        val c = page.canvas
        val p = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG)
        fun text(s: String, x: Float, yy: Float, size: Float, bold: Boolean = false, color: Int = 0xFF111827.toInt()) {
            p.textSize = size; p.color = color; p.isFakeBoldText = bold; c.drawText(s, x, yy, p)
        }
        p.color = 0xFF4F46E5.toInt(); c.drawRect(0f, 0f, 595f, 92f, p)
        text(SCHOOL, 40f, 42f, 20f, true, 0xFFFFFFFF.toInt())
        text("Année scolaire $y-${y + 1} · document de démonstration", 40f, 68f, 11f, false, 0xFFE0E7FF.toInt())
        text("Camille Exemple · ${if (back == 0) CLASS else if (back == 1) "2nde 4" else "3e B"}", 40f, 128f, 13f, true)
        if (n in 1..3) {
            text("Bulletin du ${listOf("1er", "2e", "3e")[n - 1]} trimestre", 40f, 160f, 22f, true)
            p.color = 0xFFF3F4F6.toInt(); c.drawRect(40f, 182f, 555f, 204f, p)
            text("Matière", 50f, 198f, 11f, true); text("Moyenne", 330f, 198f, 11f, true); text("Appréciation", 410f, 198f, 11f, true)
            val remarks = listOf("Très bon travail.", "Bon trimestre, continue.", "Ensemble sérieux.", "Des progrès, persévère.", "Excellent investissement.")
            var total = 0.0; var coefs = 0.0
            subjects.forEachIndexed { i, s ->
                val avg = (s.level + (rnd(id * 13 + i) - 0.5) * 3 - back * 0.4).coerceIn(6.0, 19.5)
                total += avg * s.coef; coefs += s.coef
                val yy = 226f + i * 26f
                text(s.name.lowercase().replaceFirstChar { it.titlecase() }.take(34), 50f, yy, 11f)
                text(String.format(java.util.Locale.FRANCE, "%.2f", avg), 330f, yy, 11f, true)
                text(remarks[(id + i) % remarks.size], 410f, yy, 10f, false, 0xFF4B5563.toInt())
                p.color = 0xFFE5E7EB.toInt(); c.drawLine(40f, yy + 9f, 555f, yy + 9f, p)
            }
            val general = total / coefs
            text("Moyenne générale : " + String.format(java.util.Locale.FRANCE, "%.2f", general) + " / 20", 40f, 520f, 15f, true)
            text("Appréciation du conseil de classe :", 40f, 556f, 12f, true)
            text(if (general >= 14) "Excellent trimestre, félicitations du conseil." else "Trimestre satisfaisant, continuez vos efforts.", 40f, 576f, 12f)
        } else {
            val title = when (n) { 10 -> "Certificat de scolarité"; 11 -> "Règlement intérieur"; 20 -> "Autorisation de sortie pédagogique"; else -> "Fiche de réinscription" }
            text(title, 40f, 170f, 22f, true)
            listOf(
                "Ce document a été généré par le mode démo d'Ardoise.",
                "Il remplace les vrais documents d'École Directe pour découvrir",
                "l'application sans compte. Aucune donnée réelle n'y figure.",
            ).forEachIndexed { i, l -> text(l, 40f, 210f + i * 20f, 12f) }
        }
        text("Ardoise · mode démo", 40f, 810f, 9f, false, 0xFF9CA3AF.toInt())
        pdf.finishPage(page)
        val out = java.io.ByteArrayOutputStream()
        pdf.writeTo(out); pdf.close()
        return out.toByteArray()
    }
}

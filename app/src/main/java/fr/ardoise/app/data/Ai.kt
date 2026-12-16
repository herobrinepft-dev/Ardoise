package fr.ardoise.app.data

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.withContext
import okhttp3.Call
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale
import java.util.concurrent.TimeUnit

// ======================= Client =======================

data class ChatTurn(val role: String, val content: String)

/** A streamed piece of the answer: visible text and/or "thinking" text. */
data class AiDelta(val content: String = "", val reasoning: String = "")

class AiClient {
    private val http = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(180, TimeUnit.SECONDS)
        .writeTimeout(60, TimeUnit.SECONDS)
        .build()

    private fun base(url: String) = url.trim().trimEnd('/')

    /** Returns the model name when the server answers. */
    suspend fun ping(url: String): String = withContext(Dispatchers.IO) {
        http.newCall(Request.Builder().url(base(url) + "/v1/models").get().build()).execute().use { r ->
            if (!r.isSuccessful) throw IOException("HTTP ${r.code}")
            val json = JSONObject(r.body?.string().orEmpty())
            json.optJSONArray("data")?.optJSONObject(0)?.optString("id").orEmpty().ifBlank { "llama.cpp" }
        }
    }

    fun stream(url: String, turns: List<ChatTurn>, thinking: Boolean): Flow<AiDelta> = callbackFlow {
        val body = JSONObject()
            .put("messages", JSONArray().apply {
                turns.forEach { put(JSONObject().put("role", it.role).put("content", it.content)) }
            })
            .put("stream", true)
            .put("temperature", if (thinking) 0.6 else 0.7)
            .put("top_p", 0.9)
            .put("max_tokens", 4096)
            .put("cache_prompt", true)
            .put("chat_template_kwargs", JSONObject().put("enable_thinking", thinking))
        val req = Request.Builder()
            .url(base(url) + "/v1/chat/completions")
            .header("Accept", "text/event-stream")
            .post(body.toString().toRequestBody("application/json".toMediaType()))
            .build()
        val call: Call = http.newCall(req)
        val worker = Thread {
            try {
                call.execute().use { resp ->
                    if (!resp.isSuccessful) {
                        val msg = resp.body?.string().orEmpty().take(300)
                        close(IOException("Le serveur IA a répondu HTTP ${resp.code}. $msg"))
                        return@use
                    }
                    val src = resp.body!!.source()
                    while (!src.exhausted()) {
                        val line = src.readUtf8Line() ?: break
                        if (!line.startsWith("data:")) continue
                        val payload = line.removePrefix("data:").trim()
                        if (payload == "[DONE]") break
                        val json = runCatching { JSONObject(payload) }.getOrNull() ?: continue
                        json.optJSONObject("error")?.let { close(IOException(it.optString("message", "Erreur du serveur IA"))); return@use }
                        val delta = json.optJSONArray("choices")?.optJSONObject(0)?.optJSONObject("delta") ?: continue
                        val c = if (delta.isNull("content")) "" else delta.optString("content")
                        val r = if (delta.isNull("reasoning_content")) "" else delta.optString("reasoning_content")
                        if (c.isNotEmpty() || r.isNotEmpty()) trySend(AiDelta(c, r))
                    }
                    close()
                }
            } catch (e: Exception) {
                close(if (call.isCanceled()) null else e)
            }
        }
        worker.start()
        awaitClose { call.cancel() }
    }.flowOn(Dispatchers.IO)
}

/** Splits "<think>…</think>" blocks (Qwen) from the visible answer. */
fun splitThinking(raw: String): Pair<String, String> {
    val start = raw.indexOf("<think>")
    if (start < 0) return "" to raw
    val end = raw.indexOf("</think>", start)
    return if (end < 0) raw.substring(start + 7) to raw.substring(0, start)
    else raw.substring(start + 7, end).trim() to (raw.substring(0, start) + raw.substring(end + 8)).trimStart()
}

// ======================= School context (anonymised) =======================

object AiContext {
    private val df = DateTimeFormatter.ofPattern("EEEE d MMMM yyyy", Locale.FRANCE)
    private val sd = DateTimeFormatter.ofPattern("dd/MM", Locale.FRANCE)

    private fun n(v: Double?): String = if (v == null) "?" else String.format(Locale.FRANCE, "%.2f", v).trimEnd('0').trimEnd(',')

    fun stripHtml(html: String): String = html
        .replace(Regex("(?i)<br\\s*/?>|</p>|</li>|</div>"), "\n")
        .replace(Regex("<[^>]+>"), "")
        .replace("&nbsp;", " ").replace("&amp;", "&").replace("&lt;", "<").replace("&gt;", ">")
        .replace("&#039;", "'").replace("&quot;", "\"").replace("&rsquo;", "'")
        .replace(Regex("[ \\t]+"), " ")
        .replace(Regex("\\n\\s*\\n+"), "\n")
        .trim()

    /**
     * Builds a compact summary of the student's school data. Contains no name, login or school:
     * only the class level, grades, homework and lesson contents.
     */
    fun build(
        className: String,
        grades: GradesData?,
        homework: List<Homework>,
        lessons: List<Lesson>,
        life: SchoolLife?,
        maxChars: Int = 12_000,
    ): String {
        val sb = StringBuilder()
        sb.appendLine("Date du jour : ${LocalDate.now().format(df)}.")
        if (className.isNotBlank()) sb.appendLine("Classe de l'élève : $className.")

        if (grades != null && grades.periods.isNotEmpty()) {
            val normal = grades.periods.filter { !it.annual }
            val period = Averages.currentPeriod(grades) ?: grades.periods.first()
            val subjects = Averages.buildSubjects(period, grades.grades)
            val general = period.officialGeneral ?: Averages.generalOf(subjects)
            sb.appendLine()
            sb.appendLine("## Résultats — ${period.name}")
            sb.appendLine("Moyenne générale : ${n(general)}/20${period.classGeneral?.let { " (moyenne de classe ${n(it)})" }.orEmpty()}.")
            sb.appendLine("Par matière (moyenne élève | moyenne classe | coef) puis dernières notes :")
            subjects.sortedBy { it.shownAvg ?: 99.0 }.forEach { s ->
                sb.append("- ${s.name} : ${n(s.shownAvg)} | ${n(s.classAvg)} | coef ${n(s.coef)}")
                val last = s.grades.take(6)
                if (last.isNotEmpty()) {
                    sb.append(" — ")
                    sb.append(last.joinToString("; ") { g ->
                        "${g.display}/${n(g.outOf)}${g.classAvg?.let { " (cl. ${n(it)})" }.orEmpty()} « ${g.title.take(60)} »${g.date?.let { " ${it.format(sd)}" }.orEmpty()}"
                    })
                }
                sb.appendLine()
            }
            // Previous periods, for trends.
            val previous = normal.filter { it.end != null && period.start != null && it.end.isBefore(period.start) }
            if (previous.isNotEmpty()) {
                sb.appendLine("Moyennes des périodes précédentes : " + previous.joinToString(", ") { p ->
                    "${p.name} ${n(p.officialGeneral ?: Averages.generalOf(Averages.buildSubjects(p, grades.grades)))}"
                })
            }
        }

        val upcoming = homework.filter { !it.due.isBefore(LocalDate.now()) }.take(15)
        if (upcoming.isNotEmpty()) {
            sb.appendLine()
            sb.appendLine("## Devoirs à venir")
            upcoming.forEach { h ->
                val text = stripHtml(h.html).replace("\n", " ").take(220)
                sb.appendLine("- ${h.due.format(sd)} ${h.subject}${if (h.isTest) " [CONTRÔLE]" else ""}${if (h.done) " [fait]" else ""} : $text")
            }
        }

        val sessions = homework.filter { it.sessionHtml.isNotBlank() }.take(10)
        if (sessions.isNotEmpty()) {
            sb.appendLine()
            sb.appendLine("## Contenus de cours récents")
            sessions.forEach { h ->
                sb.appendLine("- ${h.subject} : ${stripHtml(h.sessionHtml).replace("\n", " ").take(300)}")
            }
        }

        if (lessons.isNotEmpty()) {
            sb.appendLine()
            sb.appendLine("## Emploi du temps (matières de la semaine)")
            lessons.filter { !it.cancelled }.groupBy { it.start.toLocalDate() }.forEach { (d, l) ->
                sb.appendLine("- ${d.format(sd)} : " + l.joinToString(", ") { it.subject.lowercase() })
            }
        }

        if (life != null) {
            sb.appendLine()
            sb.appendLine(
                "## Vie scolaire : ${life.absences.size} absence(s) dont ${life.absences.count { !it.justified }} non justifiée(s), " +
                    "${life.delays.size} retard(s), ${life.sanctions.count { !it.positive }} sanction(s), ${life.sanctions.count { it.positive }} encouragement(s)."
            )
        }
        return sb.toString().take(maxChars)
    }

    fun systemPrompt(context: String?): String = buildString {
        appendLine(
            """Tu es « Ardoise IA », un tuteur scolaire bienveillant, patient et exigeant pour un élève français.
Règles :
- Réponds toujours en français, en tutoyant l'élève, avec un ton encourageant mais honnête.
- Adapte le niveau d'explication à sa classe. Explique étape par étape et donne des exemples concrets.
- Formate tes réponses en Markdown simple : titres (##), listes, **gras**, tableaux simples si utile. N'utilise pas LaTeX : écris les formules en texte (ex. x² + 3x = 0, a/b, √2).
- Pour un exercice, ne donne pas la solution immédiatement si l'élève veut s'entraîner : guide-le, puis corrige ses réponses.
- Si une information manque, dis-le plutôt que d'inventer. Ne prétends jamais connaître le contenu exact d'un cours qui ne t'a pas été fourni.
- Reste centré sur la scolarité, l'organisation du travail et la motivation."""
        )
        if (!context.isNullOrBlank()) {
            appendLine()
            appendLine("Voici les données scolaires actuelles de l'élève (issues de son espace École Directe) :")
            appendLine(context)
        } else {
            appendLine()
            appendLine("L'élève n'a pas partagé ses données scolaires : base-toi uniquement sur ce qu'il te dit.")
        }
    }
}

// ======================= Quick actions =======================

enum class AiAction(val title: String, val subtitle: String, val needsSubject: Boolean) {
    ANALYZE("Analyser mes notes", "Moyennes, tendances, comparaison", false),
    STRENGTHS("Forces et difficultés", "Ce qui va bien, ce qui coince", false),
    SHEET("Fiche de révision", "Synthèse claire d'un chapitre", true),
    EXERCISES("Exercices sur mesure", "Entraînement corrigé par l'IA", true),
    REVIEW("Réviser un cours", "Quiz interactif, question par question", true),
    ASK("Poser une question", "Explications détaillées", false);

    fun prompt(subject: String = "", topic: String = "", count: Int = 5): String = when (this) {
        ANALYZE -> "Analyse en détail mes notes et ma moyenne : vue d'ensemble, matières en progression ou en baisse, écart avec la moyenne de classe, " +
            "matières où un petit effort rapporterait le plus de points (en tenant compte des coefficients), puis 3 priorités concrètes pour les prochaines semaines."
        STRENGTHS -> "Identifie mes points forts et mes difficultés à partir de mes résultats. Pour chaque difficulté, explique les causes probables " +
            "et propose un plan d'action précis (méthode, fréquence, type d'exercices). Termine par un message de motivation."
        SHEET -> "Génère une fiche de révision complète en $subject${if (topic.isNotBlank()) " sur : $topic" else " sur le chapitre actuel (déduis-le de mes devoirs et contenus de cours)"}. " +
            "Structure : ## Notions clés, ## Définitions, ## Méthodes / formules, ## Exemple résolu, ## Pièges fréquents, ## Mini-quiz (5 questions, réponses à la fin)."
        EXERCISES -> "Crée $count exercices personnalisés de difficulté progressive en $subject${if (topic.isNotBlank()) " sur : $topic" else " sur le chapitre actuel"}, " +
            "adaptés à mon niveau et à mes résultats dans cette matière. Numérote-les et ne donne PAS les corrections : j'enverrai mes réponses et tu me corrigeras en expliquant mes erreurs."
        REVIEW -> "Fais-moi réviser $subject${if (topic.isNotBlank()) " (thème : $topic)" else ""} de façon interactive : pose-moi UNE seule question à la fois, " +
            "attends ma réponse, corrige-la en expliquant, puis passe à la question suivante en augmentant la difficulté. Commence maintenant par la première question."
        ASK -> ""
    }
}

// ======================= Conversations =======================

data class AiMessage(
    val id: Long,
    val role: String, // "user" | "assistant"
    val text: String,
    val thinking: String = "",
    val streaming: Boolean = false,
    val error: String? = null,
    /** Short label shown instead of [text] (quick actions send a long prompt). */
    val display: String = "",
)

data class Conversation(
    val id: Long,
    val title: String,
    val updated: Long,
    val messages: List<AiMessage>,
    val withData: Boolean,
)

class ConversationStore(context: Context) {
    private val dir = File(context.filesDir, "ai" + Profiles.suffix(context)).apply { mkdirs() }

    fun list(): List<Conversation> = dir.listFiles { f -> f.name.endsWith(".json") }.orEmpty()
        .mapNotNull { runCatching { parse(JSONObject(it.readText())) }.getOrNull() }
        .sortedByDescending { it.updated }

    fun save(c: Conversation) {
        if (c.messages.none { it.role == "user" }) return
        val json = JSONObject()
            .put("id", c.id).put("title", c.title).put("updated", c.updated).put("withData", c.withData)
            .put("messages", JSONArray().apply {
                c.messages.filter { !it.streaming }.forEach {
                    put(
                        JSONObject().put("id", it.id).put("role", it.role).put("text", it.text)
                            .put("thinking", it.thinking).put("display", it.display)
                            .put("error", it.error ?: JSONObject.NULL)
                    )
                }
            })
        runCatching { File(dir, "${c.id}.json").writeText(json.toString()) }
    }

    fun delete(id: Long) = File(dir, "$id.json").delete()
    fun clear() = dir.listFiles()?.forEach { it.delete() }

    private fun parse(o: JSONObject) = Conversation(
        id = o.getLong("id"), title = o.optString("title"), updated = o.optLong("updated"), withData = o.optBoolean("withData", true),
        messages = o.optJSONArray("messages").objects().map {
            AiMessage(
                id = it.optLong("id"), role = it.optString("role"), text = it.optString("text"),
                thinking = it.optString("thinking"), display = it.optString("display"),
                error = if (it.isNull("error")) null else it.optString("error"),
            )
        },
    )
}

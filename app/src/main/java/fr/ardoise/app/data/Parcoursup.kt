package fr.ardoise.app.data

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.util.Locale
import java.util.concurrent.TimeUnit

/**
 * Parcoursup open data (Licence Ouverte Etalab — source : ministère de l'Enseignement supérieur,
 * data.enseignementsup-recherche.gouv.fr) through the Opendatasoft Explore v2.1 API, plus
 * Onisep open data (data.onisep.fr) for programmes and careers.
 */
object Parcoursup {
    private const val BASE = "https://data.enseignementsup-recherche.gouv.fr/api/explore/v2.1/catalog/datasets"
    const val DATASET = "fr-esr-parcoursup"
    const val SESSION = "2025"
    /** Previous sessions are published as separate datasets with the same schema. */
    private val HISTORY = listOf("2024" to "fr-esr-parcoursup_2024", "2023" to "fr-esr-parcoursup_2023", "2022" to "fr-esr-parcoursup_2022", "2021" to "fr-esr-parcoursup_2021")
    private const val SPECIALTIES = "fr-esr-parcoursup-enseignements-de-specialite-bacheliers-generaux-3"
    private const val ONISEP = "https://data.onisep.fr/api/v1/dataset"
    private const val ONISEP_FORMATIONS = "5fa591127f501"
    private const val ONISEP_METIERS = "5fa5949243f97"

    const val SOURCE = "Source : Open Data Parcoursup, MESR (Licence Ouverte Etalab) · Onisep"

    private val http = OkHttpClient.Builder().callTimeout(25, TimeUnit.SECONDS).build()

    // ---------- Models ----------

    data class Formation(
        val code: String,             // cod_aff_form
        val name: String,             // lib_for_voe_ins
        val school: String,           // g_ea_lib_vx
        val schoolShort: String,      // detail_forma2 / composante
        val city: String,
        val department: String,
        val academy: String,
        val region: String,
        val filiere: String,          // fili: BTS, Licence, CPGE…
        val diploma: String,          // form_lib_voe_acc
        val detail: String,
        val selective: Boolean,
        val status: String,           // contrat_etab: Public / Privé…
        val capacity: Int?,
        val wishes: Int?,
        val wishesMainPhase: Int?,
        val ranked: Int?,
        val proposals: Int?,
        val admitted: Int?,
        val accessRate: Int?,         // taux_acces_ens
        val lastRanked: Int?,         // ran_grp1 (last candidate called, group 1)
        val lastRankedLabel: String,
        val pctGirls: Double?,
        val pctScholarship: Double?,
        val pctSameAcademy: Double?,
        val pctGeneral: Double?, val pctTechno: Double?, val pctPro: Double?,
        val pctNoMention: Double?, val pctAB: Double?, val pctB: Double?, val pctTB: Double?, val pctTBF: Double?,
        val pctAdmittedStartPhase: Double?,
        val lat: Double?, val lon: Double?,
        val url: String,
        val session: String,
    ) {
        val pctTBTotal get() = (pctTB ?: 0.0) + (pctTBF ?: 0.0)
        val selectivity get() = wishes?.let { w -> capacity?.takeIf { it > 0 }?.let { w.toDouble() / it } }
    }

    data class YearStat(val session: String, val accessRate: Int?, val wishes: Int?, val capacity: Int?, val lastRanked: Int?, val admitted: Int?)

    data class SpecialtyStat(val formation: String, val doublette: List<String>, val wishes: Int, val proposals: Double, val accepted: Int) {
        val rate get() = if (wishes > 0) proposals / wishes * 100 else null
    }

    data class OnisepFormation(val title: String, val type: String, val duration: String, val level: String, val domains: String, val url: String)
    data class Job(val title: String, val domain: String, val url: String)

    data class Filters(
        val query: String = "",
        val academy: String? = null,
        val filiere: String? = null,
        val diploma: String? = null,
        val selective: Boolean? = null,
        val publicOnly: Boolean = false,
        val minAccess: Int? = null,
        val department: String? = null,
    )

    data class Facets(val filieres: List<Pair<String, Int>>, val academies: List<Pair<String, Int>>, val diplomas: List<Pair<String, Int>>)

    // ---------- HTTP helpers ----------

    private suspend fun get(url: String): JSONObject = withContext(Dispatchers.IO) {
        val req = Request.Builder().url(url).header("User-Agent", "Ardoise-Android").build()
        http.newCall(req).execute().use { r ->
            if (!r.isSuccessful) throw IOException("Open Data indisponible (HTTP ${r.code}).")
            JSONObject(r.body!!.string())
        }
    }

    private fun q(s: String) = "\"" + s.replace("\\", "").replace("\"", "") + "\""

    private fun where(f: Filters, session: String = SESSION): String = buildList {
        add("session=${q(session)}")
        f.query.trim().split(Regex("\\s+")).filter { it.length >= 2 }.take(6).forEach { w ->
            add("(search(lib_comp_voe_ins, ${q(w)}) or search(g_ea_lib_vx, ${q(w)}) or search(ville_etab, ${q(w)}))")
        }
        f.academy?.let { add("acad_mies=${q(it)}") }
        f.filiere?.let { add("fili=${q(it)}") }
        f.diploma?.let { add("form_lib_voe_acc=${q(it)}") }
        f.department?.let { add("dep_lib=${q(it)}") }
        f.selective?.let { add("select_form=${q(if (it) "formation sélective" else "formation non sélective")}") }
        if (f.publicOnly) add("contrat_etab=${q("Public")}")
        f.minAccess?.let { add("taux_acces_ens>=$it") }
    }.joinToString(" and ")

    // ---------- Formations ----------

    suspend fun search(f: Filters, offset: Int = 0, limit: Int = 30): Pair<Int, List<Formation>> {
        val url = "$BASE/$DATASET/records".toHttpUrl().newBuilder()
            .addQueryParameter("where", where(f))
            .addQueryParameter("order_by", if (f.query.isBlank()) "voe_tot desc" else "voe_tot desc")
            .addQueryParameter("limit", limit.toString())
            .addQueryParameter("offset", offset.toString())
            .build().toString()
        val o = get(url)
        return o.optInt("total_count") to o.optJSONArray("results").objects().map(::parseFormation)
    }

    suspend fun facets(f: Filters): Facets {
        val url = "$BASE/$DATASET/facets".toHttpUrl().newBuilder()
            .addQueryParameter("where", where(f.copy(academy = null, filiere = null, diploma = null)))
            .addQueryParameter("facet", "fili").addQueryParameter("facet", "acad_mies").addQueryParameter("facet", "form_lib_voe_acc")
            .build().toString()
        val o = get(url)
        fun facet(name: String) = o.optJSONArray("facets").objects().firstOrNull { it.optString("name") == name }
            ?.optJSONArray("facets").objects().map { it.optString("value") to it.optInt("count") }.orEmpty()
        return Facets(facet("fili"), facet("acad_mies").sortedBy { it.first }, facet("form_lib_voe_acc"))
    }

    suspend fun formation(code: String): Formation? {
        val url = "$BASE/$DATASET/records".toHttpUrl().newBuilder()
            .addQueryParameter("where", "cod_aff_form=${q(code)} and session=${q(SESSION)}")
            .addQueryParameter("limit", "1").build().toString()
        return get(url).optJSONArray("results").objects().firstOrNull()?.let(::parseFormation)
    }

    /** Same formation over the previous sessions (same cod_aff_form). */
    suspend fun history(f: Formation): List<YearStat> = coroutineScope {
        val current = YearStat(f.session, f.accessRate, f.wishes, f.capacity, f.lastRanked, f.admitted)
        val past = HISTORY.map { (year, ds) ->
            async {
                runCatching {
                    val url = "$BASE/$ds/records".toHttpUrl().newBuilder()
                        .addQueryParameter("where", "cod_aff_form=${q(f.code)}")
                        .addQueryParameter("select", "session,taux_acces_ens,voe_tot,capa_fin,ran_grp1,acc_tot")
                        .addQueryParameter("limit", "1").build().toString()
                    get(url).optJSONArray("results").objects().firstOrNull()?.let {
                        YearStat(year, it.int("taux_acces_ens"), it.int("voe_tot"), it.int("capa_fin"), it.int("ran_grp1"), it.int("acc_tot"))
                    }
                }.getOrNull()
            }
        }.awaitAll().filterNotNull()
        (listOf(current) + past).sortedBy { it.session }
    }

    /** Admission stats by pair of specialities for this kind of programme (bacheliers généraux). */
    suspend fun specialties(f: Formation): List<SpecialtyStat> {
        val words = (f.filiere + " " + f.detail.ifBlank { f.diploma }).split(Regex("[^\\p{L}0-9]+"))
            .filter { it.length >= 4 && it.lowercase() !in setOf("formation", "formations", "parcours", "mention", "option", "spécialité") }.take(3)
        if (words.isEmpty()) return emptyList()
        val url = "$BASE/$SPECIALTIES/records".toHttpUrl().newBuilder()
            .addQueryParameter("where", words.joinToString(" and ") { "search(formation, ${q(it)})" })
            .addQueryParameter("order_by", "voeux desc")
            .addQueryParameter("limit", "100").build().toString()
        return runCatching {
            get(url).optJSONArray("results").objects().map {
                SpecialtyStat(
                    it.str("formation"),
                    it.optJSONArray("doublette").let { a -> (0 until (a?.length() ?: 0)).map { i -> a!!.getString(i) } },
                    it.optInt("voeux"), it.optDouble("propositions_d_admissions", 0.0), it.optInt("acceptations"),
                )
            }.filter { it.wishes > 0 }
        }.getOrDefault(emptyList())
    }

    suspend fun onisepFormations(query: String): List<OnisepFormation> = runCatching {
        val url = "$ONISEP/$ONISEP_FORMATIONS/search".toHttpUrl().newBuilder()
            .addQueryParameter("q", query).addQueryParameter("size", "8").build().toString()
        get(url).optJSONArray("results").objects().map {
            OnisepFormation(
                it.str("libelle_formation_principal").cap(), it.str("libelle_type_formation"), it.str("duree"),
                it.str("niveau_de_sortie_indicatif"), it.str("domainesous-domaine"), it.str("url_et_id_onisep"),
            )
        }
    }.getOrDefault(emptyList())

    suspend fun jobs(query: String): List<Job> = runCatching {
        val url = "$ONISEP/$ONISEP_METIERS/search".toHttpUrl().newBuilder()
            .addQueryParameter("q", query).addQueryParameter("size", "10").build().toString()
        get(url).optJSONArray("results").objects().map { Job(it.str("libelle_metier").cap(), it.str("domainesous-domaine"), it.str("lien_site_onisepfr")) }
    }.getOrDefault(emptyList())

    private fun String.cap() = replaceFirstChar { it.titlecase(Locale.FRANCE) }
    private fun JSONObject.int(k: String): Int? = if (isNull(k) || !has(k)) null else optString(k).toDoubleOrNull()?.toInt()
    private fun JSONObject.d(k: String): Double? = if (isNull(k) || !has(k)) null else optString(k).toDoubleOrNull()

    private fun parseFormation(o: JSONObject): Formation {
        val geo = o.optJSONObject("g_olocalisation_des_formations")
        return Formation(
            code = o.str("cod_aff_form"), name = o.str("lib_for_voe_ins"), school = o.str("g_ea_lib_vx"),
            schoolShort = o.str("detail_forma2"), city = o.str("ville_etab"), department = o.str("dep_lib"),
            academy = o.str("acad_mies"), region = o.str("region_etab_aff"), filiere = o.str("fili"),
            diploma = o.str("form_lib_voe_acc"), detail = o.str("detail_forma").ifBlank { o.str("fil_lib_voe_acc") },
            selective = o.str("select_form").contains("non", true).not(), status = o.str("contrat_etab"),
            capacity = o.int("capa_fin"), wishes = o.int("voe_tot"), wishesMainPhase = o.int("nb_voe_pp"),
            ranked = o.int("nb_cla_pp"), proposals = o.int("prop_tot"), admitted = o.int("acc_tot"),
            accessRate = o.int("taux_acces_ens"), lastRanked = o.int("ran_grp1"), lastRankedLabel = o.str("lib_grp1"),
            pctGirls = o.d("pct_f"), pctScholarship = o.d("pct_bours"), pctSameAcademy = o.d("pct_aca_orig"),
            pctGeneral = o.d("pct_bg"), pctTechno = o.d("pct_bt"), pctPro = o.d("pct_bp"),
            pctNoMention = o.d("pct_sansmention"), pctAB = o.d("pct_ab"), pctB = o.d("pct_b"), pctTB = o.d("pct_tb"), pctTBF = o.d("pct_tbf"),
            pctAdmittedStartPhase = o.d("pct_acc_debutpp"),
            lat = geo?.optDouble("lat")?.takeIf { !it.isNaN() }, lon = geo?.optDouble("lon")?.takeIf { !it.isNaN() },
            url = o.str("lien_form_psup"), session = o.str("session").ifBlank { SESSION },
        )
    }

    fun toJson(f: Formation): JSONObject = JSONObject()
        .put("cod_aff_form", f.code).put("lib_for_voe_ins", f.name).put("g_ea_lib_vx", f.school).put("detail_forma2", f.schoolShort)
        .put("ville_etab", f.city).put("dep_lib", f.department).put("acad_mies", f.academy).put("region_etab_aff", f.region)
        .put("fili", f.filiere).put("form_lib_voe_acc", f.diploma).put("detail_forma", f.detail)
        .put("select_form", if (f.selective) "formation sélective" else "formation non sélective").put("contrat_etab", f.status)
        .put("capa_fin", f.capacity).put("voe_tot", f.wishes).put("nb_voe_pp", f.wishesMainPhase).put("nb_cla_pp", f.ranked)
        .put("prop_tot", f.proposals).put("acc_tot", f.admitted).put("taux_acces_ens", f.accessRate).put("ran_grp1", f.lastRanked)
        .put("lib_grp1", f.lastRankedLabel).put("pct_f", f.pctGirls).put("pct_bours", f.pctScholarship).put("pct_aca_orig", f.pctSameAcademy)
        .put("pct_bg", f.pctGeneral).put("pct_bt", f.pctTechno).put("pct_bp", f.pctPro).put("pct_sansmention", f.pctNoMention)
        .put("pct_ab", f.pctAB).put("pct_b", f.pctB).put("pct_tb", f.pctTB).put("pct_tbf", f.pctTBF).put("pct_acc_debutpp", f.pctAdmittedStartPhase)
        .put("g_olocalisation_des_formations", if (f.lat != null && f.lon != null) JSONObject().put("lat", f.lat).put("lon", f.lon) else null)
        .put("lien_form_psup", f.url).put("session", f.session)

    fun fromJson(o: JSONObject) = parseFormation(o)

    // ---------- Student profile and indicative estimate ----------

    enum class BacType(val label: String) { GENERAL("Bac général"), TECHNO("Bac technologique"), PRO("Bac professionnel") }

    val Specialties = listOf(
        "Mathématiques", "Physique-Chimie", "Sciences de la vie et de la Terre", "Sciences économiques et sociales",
        "Histoire-géographie, géopolitique et sciences politiques", "Humanités, littérature et philosophie",
        "Langues, littératures et cultures étrangères et régionales", "Numérique et sciences informatiques",
        "Sciences de l'ingénieur", "Arts", "Biologie-écologie", "Éducation physique, pratiques et cultures sportives",
        "Littérature et langues et cultures de l'Antiquité",
    )

    data class Profile(
        val bac: BacType = BacType.GENERAL,
        val specialties: List<String> = emptyList(),
        val options: String = "",
        val academy: String = "",
        val scholarship: Boolean = false,
    )

    enum class Level(val label: String, val emoji: String) {
        SAFE("Sécurisé", "🟢"), REALISTIC("Réaliste", "🔵"), AMBITIOUS("Ambitieux", "🟠"), VERY_AMBITIOUS("Très ambitieux", "🔴"), UNKNOWN("Données insuffisantes", "⚪")
    }

    data class Estimate(
        val level: Level,
        val mentionBand: String,
        val shareAdmittedAbove: Double?,   // % of admitted with a better mention than the estimated one
        val bacShare: Double?,             // % of admitted with the same type of bac
        val sameAcademyBonus: Boolean,
        val reasons: List<String>,
    )

    /** Expected bac mention from the general average (indicative: the bac grade isn't the school average). */
    fun mentionFor(avg: Double?): String = when {
        avg == null -> "?"
        avg >= 18 -> "TB félicitations"
        avg >= 16 -> "TB"
        avg >= 14 -> "B"
        avg >= 12 -> "AB"
        else -> "Sans mention"
    }

    /**
     * Compares the student's average with the profile of admitted candidates. This is a heuristic
     * computed by the app from public aggregate data — not an admission probability.
     */
    fun estimate(f: Formation, average: Double?, p: Profile): Estimate {
        val reasons = mutableListOf<String>()
        val band = mentionFor(average)
        val above: Double? = when (band) {
            "TB félicitations" -> 0.0
            "TB" -> f.pctTBF
            "B" -> f.pctTBTotal
            "AB" -> f.pctTBTotal + (f.pctB ?: 0.0)
            "Sans mention" -> f.pctTBTotal + (f.pctB ?: 0.0) + (f.pctAB ?: 0.0)
            else -> null
        }
        val bacShare = when (p.bac) { BacType.GENERAL -> f.pctGeneral; BacType.TECHNO -> f.pctTechno; BacType.PRO -> f.pctPro }
        val access = f.accessRate
        if (access == null || above == null) return Estimate(Level.UNKNOWN, band, above, bacShare, false, listOf("Moyenne ou statistiques manquantes."))

        var score = when {
            access >= 80 -> 3
            access >= 50 -> 2
            access >= 20 -> 1
            else -> 0
        }
        when {
            above <= 25 -> { score += 2; reasons += "Ta moyenne te place parmi les profils les plus fréquents des admis (${above.toInt()} % ont une meilleure mention)." }
            above <= 55 -> { score += 1; reasons += "${above.toInt()} % des admis avaient une meilleure mention que celle visée par ta moyenne." }
            above <= 80 -> reasons += "La majorité des admis (${above.toInt()} %) avaient une meilleure mention."
            else -> { score -= 1; reasons += "Presque tous les admis (${above.toInt()} %) avaient une meilleure mention." }
        }
        reasons += "Taux d'accès : $access % des candidats ont reçu une proposition."
        if (bacShare != null) {
            if (bacShare < 5) { score -= 1; reasons += "Seulement ${bacShare.toInt()} % des admis venaient d'un ${p.bac.label.lowercase()}." }
            else reasons += "${bacShare.toInt()} % des admis venaient d'un ${p.bac.label.lowercase()}."
        }
        val sameAcademy = p.academy.isNotBlank() && p.academy.equals(f.academy, true)
        if (sameAcademy && !f.selective) { score += 1; reasons += "Formation de ton académie : priorité possible pour les formations non sélectives." }
        if (!f.selective && access >= 90) score = maxOf(score, 4)
        val level = when {
            score >= 5 -> Level.SAFE
            score >= 3 -> Level.REALISTIC
            score >= 1 -> Level.AMBITIOUS
            else -> Level.VERY_AMBITIOUS
        }
        return Estimate(level, band, above, bacShare, sameAcademy, reasons)
    }

    /** Text summary of a formation, for the AI. */
    fun describe(f: Formation, history: List<YearStat>, specs: List<SpecialtyStat>, mySpecs: List<String>): String = buildString {
        appendLine("Formation : ${f.name} — ${f.school} (${f.city}, académie de ${f.academy}). Filière : ${f.filiere}. ${if (f.selective) "Sélective" else "Non sélective"}, ${f.status}.")
        appendLine("Session ${f.session} : ${f.capacity ?: "?"} places, ${f.wishes ?: "?"} vœux, taux d'accès ${f.accessRate ?: "?"} %, ${f.proposals ?: "?"} propositions, ${f.admitted ?: "?"} admis, rang du dernier appelé (${f.lastRankedLabel.ifBlank { "groupe principal" }}) : ${f.lastRanked ?: "?"}.")
        appendLine("Profil des admis : bac général ${f.pctGeneral ?: "?"} %, techno ${f.pctTechno ?: "?"} %, pro ${f.pctPro ?: "?"} % ; mentions — sans ${f.pctNoMention ?: "?"} %, AB ${f.pctAB ?: "?"} %, B ${f.pctB ?: "?"} %, TB ${f.pctTB ?: "?"} %, TB félicitations ${f.pctTBF ?: "?"} % ; boursiers ${f.pctScholarship ?: "?"} %, même académie ${f.pctSameAcademy ?: "?"} %, filles ${f.pctGirls ?: "?"} %.")
        if (history.size > 1) appendLine("Évolution : " + history.joinToString(" ; ") { "${it.session} : accès ${it.accessRate ?: "?"} %, ${it.wishes ?: "?"} vœux, ${it.capacity ?: "?"} places" } + ".")
        if (specs.isNotEmpty()) {
            val mine = specs.filter { s -> mySpecs.isNotEmpty() && s.doublette.all { d -> mySpecs.any { it.startsWith(d.take(10), true) || d.startsWith(it.take(10), true) } } }
            val top = specs.sortedByDescending { it.accepted }.take(5)
            appendLine("Doublettes de spécialités les plus représentées chez les admis (type « ${specs.first().formation} ») : " + top.joinToString(" ; ") { "${it.doublette.joinToString(" + ")} : ${it.accepted} admis, ${it.rate?.toInt() ?: "?"} % de propositions" } + ".")
            if (mine.isNotEmpty()) appendLine("Pour la doublette de l'élève : " + mine.joinToString(" ; ") { "${it.wishes} vœux, ${it.rate?.toInt() ?: "?"} % de propositions, ${it.accepted} admis" } + ".")
        }
    }

    // ---------- Local storage (wish list, profile, AI analyses) ----------

    private fun file(ctx: Context) = File(File(ctx.filesDir, "psup" + Profiles.suffix(ctx)).apply { mkdirs() }, "psup.json")
    private fun root(ctx: Context): JSONObject = file(ctx).takeIf { it.exists() }?.let { runCatching { JSONObject(it.readText()) }.getOrNull() } ?: JSONObject()
    private fun write(ctx: Context, o: JSONObject) = file(ctx).writeText(o.toString())

    fun favorites(ctx: Context): List<Formation> = root(ctx).optJSONArray("fav").objects().map(::fromJson)

    fun isFavorite(ctx: Context, code: String) = favorites(ctx).any { it.code == code }

    fun toggleFavorite(ctx: Context, f: Formation) {
        val list = favorites(ctx)
        val next = if (list.any { it.code == f.code }) list.filter { it.code != f.code } else list + f
        write(ctx, root(ctx).put("fav", JSONArray().apply { next.forEach { put(toJson(it)) } }))
    }

    fun profile(ctx: Context): Profile {
        val o = root(ctx).optJSONObject("profile") ?: return Profile()
        return Profile(
            bac = runCatching { BacType.valueOf(o.optString("bac")) }.getOrDefault(BacType.GENERAL),
            specialties = o.optJSONArray("spe").let { a -> (0 until (a?.length() ?: 0)).map { a!!.getString(it) } },
            options = o.optString("opt"), academy = o.optString("aca"), scholarship = o.optBoolean("brs"),
        )
    }

    fun saveProfile(ctx: Context, p: Profile) = write(
        ctx, root(ctx).put(
            "profile", JSONObject().put("bac", p.bac.name).put("spe", JSONArray(p.specialties)).put("opt", p.options)
                .put("aca", p.academy).put("brs", p.scholarship),
        ),
    )

    fun analysis(ctx: Context, key: String): String? = root(ctx).optJSONObject("ai")?.optString(key)?.takeIf { it.isNotBlank() }
    fun saveAnalysis(ctx: Context, key: String, text: String) {
        val r = root(ctx)
        val ai = r.optJSONObject("ai") ?: JSONObject()
        write(ctx, r.put("ai", ai.put(key, text)))
    }

    /** Guesses the specialities from the subject names of the report card (Première / Terminale). */
    fun guessSpecialties(subjectNames: List<String>): List<String> {
        val names = subjectNames.map { it.lowercase(Locale.FRANCE) }
        fun has(vararg k: String) = names.any { n -> k.any { n.contains(it) } }
        return buildList {
            if (has("spé", "spe ", "spécialité", "specialite")) {
                if (has("math")) add("Mathématiques")
                if (has("physique")) add("Physique-Chimie")
                if (has("svt", "vie et de la terre")) add("Sciences de la vie et de la Terre")
                if (has("ses", "économiques")) add("Sciences économiques et sociales")
                if (has("hggsp", "géopolitique")) add("Histoire-géographie, géopolitique et sciences politiques")
                if (has("hlp", "humanités")) add("Humanités, littérature et philosophie")
                if (has("llcer", "llcer", "littératures et cultures")) add("Langues, littératures et cultures étrangères et régionales")
                if (has("nsi", "numérique et sciences")) add("Numérique et sciences informatiques")
                if (has("sciences de l'ingénieur", "sci. ingénieur", " si")) add("Sciences de l'ingénieur")
            } else {
                if (has("hggsp", "géopolitique")) add("Histoire-géographie, géopolitique et sciences politiques")
                if (has("hlp", "humanités")) add("Humanités, littérature et philosophie")
                if (has("nsi", "numérique et sciences")) add("Numérique et sciences informatiques")
                if (has("llcer")) add("Langues, littératures et cultures étrangères et régionales")
            }
        }
    }
}

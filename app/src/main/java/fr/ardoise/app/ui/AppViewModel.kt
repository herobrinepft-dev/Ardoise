package fr.ardoise.app.ui

import android.app.Application
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import android.net.Uri
import android.os.Build
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import fr.ardoise.app.data.*
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.io.IOException
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.temporal.TemporalAdjusters

data class Load<T>(
    val data: T? = null,
    val loading: Boolean = false,
    val error: String? = null,
    val offline: Boolean = false,
    val updated: Long = 0,
)

sealed interface Session {
    data object Starting : Session
    data object LoggedOut : Session
    data class Qcm(val question: QcmQuestion) : Session
    data class Ready(val account: Account, val offline: Boolean) : Session
}

sealed interface AiStatus {
    data object Unknown : AiStatus
    data object Checking : AiStatus
    data class Online(val model: String) : AiStatus
    data class Offline(val message: String) : AiStatus
}

data class LoginUi(val loading: Boolean = false, val error: String? = null, val pronotePin: Boolean = false)

fun Throwable.userMessage(): String = when (this) {
    is EdException -> message ?: "Erreur"
    is IOException -> "Connexion impossible. Vérifiez votre accès à Internet."
    else -> message ?: "Erreur inattendue"
}

fun mondayOf(d: LocalDate): LocalDate = d.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))

class AppViewModel(app: Application) : AndroidViewModel(app) {
    val repo = Repository(app)

    private val _session = MutableStateFlow<Session>(Session.Starting)
    val session: StateFlow<Session> = _session.asStateFlow()

    private val _loginUi = MutableStateFlow(LoginUi())
    val loginUi = _loginUi.asStateFlow()

    private val _settings = MutableStateFlow(repo.settings.load())
    val settings = _settings.asStateFlow()

    private val _studentIndex = MutableStateFlow(0)
    val studentIndex = _studentIndex.asStateFlow()

    val grades = MutableStateFlow(Load<GradesData>())
    val weeks = MutableStateFlow<Map<LocalDate, Load<List<Lesson>>>>(emptyMap())
    /** Holidays and all-day entries of the loaded weeks, by day. */
    val daysOff = MutableStateFlow<Map<LocalDate, fr.ardoise.app.data.DayOff>>(emptyMap())
    val homework = MutableStateFlow(Load<List<Homework>>())
    val schoolLife = MutableStateFlow(Load<SchoolLife>())
    val messages = MutableStateFlow(Load<List<MessageItem>>())
    val feed = MutableStateFlow(Load<HomeFeed>())
    val messageContent = MutableStateFlow<Map<Int, Load<MessageContent>>>(emptyMap())
    val photos = MutableStateFlow<Map<String, Bitmap?>>(emptyMap())

    /** Simulated grades, per subject code (what-if calculator). */
    val simulated = MutableStateFlow<List<Grade>>(emptyList())

    private val _snack = MutableStateFlow<String?>(null)
    val snack = _snack.asStateFlow()
    fun consumeSnack() { _snack.value = null }

    private val jobs = mutableMapOf<String, Job>()

    private fun handle(outcome: LoginOutcome?) {
        when (outcome) {
            null -> _session.value = Session.LoggedOut
            is LoginOutcome.NeedQcm -> _session.value = Session.Qcm(outcome.question)
            is LoginOutcome.LoggedIn -> {
                val n = outcome.account.students.size
                _studentIndex.value = repo.settings.selectedStudent.coerceIn(0, (n - 1).coerceAtLeast(0))
                loadAvatars(outcome.account)
                Profiles.onLoggedIn(getApplication(), outcome.account)
                reloadFriends()
                checkLegal()
                Festive.refresh(getApplication())
                _session.value = Session.Ready(outcome.account, outcome.offline)
                Notifier.createChannels(getApplication())
                Notifier.schedule(getApplication(), _settings.value)
                Updates.schedule(getApplication())
                _loginUi.value = LoginUi()
                if (outcome.offline) _snack.value = "Mode hors ligne : affichage des dernières données enregistrées."
                refreshAll()
                refreshLegal()
            }
        }
    }

    val student: Student?
        get() = (session.value as? Session.Ready)?.account?.students?.getOrNull(studentIndex.value)

    // ---------- Authentication ----------

    // ---------- Welcome tour (first login) ----------

    private val globalPrefs get() = getApplication<Application>().getSharedPreferences("global", android.content.Context.MODE_PRIVATE)

    /** Shown once, after the first interactive login on this phone. */
    val showWelcome = MutableStateFlow(false)

    private fun prepareWelcome(outcome: LoginOutcome) {
        if (outcome is LoginOutcome.LoggedIn && !globalPrefs.getBoolean("welcome_done", false)) showWelcome.value = true
    }

    fun finishWelcome() {
        globalPrefs.edit().putBoolean("welcome_done", true).apply()
        showWelcome.value = false
    }

    fun login(username: String, password: String, remember: Boolean) {
        if (username.isBlank() || password.isBlank()) {
            _loginUi.value = LoginUi(error = "Renseignez votre identifiant et votre mot de passe."); return
        }
        _loginUi.value = LoginUi(loading = true)
        viewModelScope.launch {
            try {
                val outcome = repo.login(username.trim(), password, remember)
                prepareWelcome(outcome)
                handle(outcome)
                _loginUi.update { it.copy(loading = false) }
            } catch (e: Exception) {
                _loginUi.value = LoginUi(error = e.userMessage())
            }
        }
    }

    // ---------- Pronote ----------

    /** Stable id of this installation for Pronote's "application mobile" logins. */
    private val pronoteUuid: String
        get() = globalPrefs.getString("pronote_uuid", null) ?: java.util.UUID.randomUUID().toString().also {
            globalPrefs.edit().putString("pronote_uuid", it).apply()
        }

    val isPronote: Boolean get() = repo.isPronote

    /** Pronote with the address of the school's Pronote space, an identifier and a password. */
    fun loginPronote(url: String, username: String, password: String, remember: Boolean, pin: String?) {
        if (url.isBlank() || username.isBlank() || password.isBlank()) {
            _loginUi.value = LoginUi(error = "Renseigne l'adresse de Pronote, ton identifiant et ton mot de passe."); return
        }
        runPronote(pin) {
            fr.ardoise.app.data.PronoteCredentials(
                fr.ardoise.app.data.PronoteSession.normalizeUrl(url), username.trim(), password,
                fr.ardoise.app.data.PronoteCredentials.Mode.PASSWORD, pronoteUuid,
            ) to remember
        }
    }

    /** Pronote with the QR code of "Application mobile" (works with ENT accounts too) and its 4-digit code. */
    fun loginPronoteQr(qr: String, code: String, remember: Boolean, pin: String?) {
        if (code.length != 4) { _loginUi.value = LoginUi(error = "Entre le code à 4 chiffres choisi dans Pronote."); return }
        runPronote(pin) { fr.ardoise.app.data.PronoteSession.fromQr(qr, code, pronoteUuid) to remember }
    }

    private fun runPronote(pin: String?, creds: () -> Pair<fr.ardoise.app.data.PronoteCredentials, Boolean>) {
        _loginUi.value = LoginUi(loading = true, pronotePin = _loginUi.value.pronotePin)
        viewModelScope.launch {
            try {
                val (c, remember) = creds()
                val outcome = repo.loginPronote(c, remember, pin?.takeIf { it.isNotBlank() })
                prepareWelcome(outcome)
                handle(outcome)
                _loginUi.update { it.copy(loading = false) }
            } catch (e: fr.ardoise.app.data.PronoteException) {
                _loginUi.value = LoginUi(error = e.message, pronotePin = e.needPin || _loginUi.value.pronotePin)
            } catch (e: Exception) {
                _loginUi.value = LoginUi(error = e.userMessage())
            }
        }
    }

    fun clearLoginError() { _loginUi.value = LoginUi() }

    /** Demo mode: explore the app with a fictional student, without an École Directe account. */
    val isDemo: Boolean get() = repo.isDemo

    fun startDemo() {
        val outcome = repo.startDemo()
        prepareWelcome(outcome)
        handle(outcome)
        _snack.value = "Mode démo : élève et données fictifs. Connecte-toi pour voir tes vraies informations."
    }

    fun answerQcm(option: QcmOption) {
        _loginUi.value = LoginUi(loading = true)
        viewModelScope.launch {
            try {
                val outcome = repo.answerQcm(option)
                prepareWelcome(outcome)
                handle(outcome)
                _loginUi.update { it.copy(loading = false) }
            } catch (e: Exception) {
                _session.value = Session.LoggedOut
                _loginUi.value = LoginUi(error = e.userMessage())
            }
        }
    }

    fun cancelQcm() {
        _session.value = Session.LoggedOut
        _loginUi.value = LoginUi()
    }

    fun logout() {
        jobs.values.forEach { it.cancel() }
        jobs.clear()
        Notifier.cancel(getApplication())
        stopAi()
        convStore.clear()
        conversations.value = emptyList()
        conversation.value = blankConversation()
        fr.ardoise.app.data.TurboSelf.disconnect(getApplication())
        repo.logout()
        avatarStyles.value = emptyMap()
        customPhotos.value = emptyMap()
        clearData()
        // Forget this profile; if other accounts are saved, open one of them.
        val app = getApplication<Application>()
        val others = Profiles.list(app).filter { it.id != Profiles.active(app) }
        Profiles.remove(app, Profiles.active(app))
        if (others.any { Profiles.hasLogin(app, it.id) }) {
            Profiles.restart(app); return
        }
        _session.value = Session.LoggedOut
    }

    // ---------- Friends (codes + Ardoise server) ----------

    data class FriendsUi(
        val loading: Boolean = false,
        val busy: Boolean = false,
        val error: String? = null,
        val profile: Social.Profile? = null,
        val incoming: List<Social.Request> = emptyList(),
        val outgoing: List<Social.Request> = emptyList(),
        val fetchedAt: Long = 0,
        val shareUploadedAt: Long = 0,
        /** Friends turned on (display name chosen): only then is the timetable published. */
        val setup: Boolean = false,
    )

    val friends = MutableStateFlow<List<Friends.Friend>>(emptyList())
    val friendsUi = MutableStateFlow(FriendsUi())
    /** A code received through an ardoise://ami/ link, waiting for the friends page. */
    val pendingFriendCode = MutableStateFlow<String?>(null)

    private fun socialError(e: Throwable): String = when (e) {
        is SocialException -> e.message ?: "Erreur du serveur Ardoise."
        is IOException -> "Serveur Ardoise injoignable. Vérifie ta connexion Internet."
        else -> e.message ?: "Erreur inattendue"
    }

    private fun applySnapshot(snap: Social.Snapshot?) {
        val app = getApplication<Application>()
        friends.value = snap?.friends.orEmpty()
        friendsUi.update {
            it.copy(
                profile = Social.profile(app), incoming = snap?.incoming.orEmpty(), outgoing = snap?.outgoing.orEmpty(),
                fetchedAt = snap?.fetchedAt ?: 0, shareUploadedAt = Social.shareUploadedAt(app),
                setup = Friends.isSetup(app) && Social.hasAccount(app),
            )
        }
    }

    /** Shows the last known list immediately (offline friendly). */
    fun reloadFriends() = applySnapshot(Social.cachedSnapshot(getApplication()))

    /** Demo mode has no online account (debug builds allow it, to test against a local server). */
    val socialBlockedByDemo: Boolean get() = repo.isDemo && !fr.ardoise.app.BuildConfig.DEBUG
    val socialAvailable: Boolean get() = Social.configured && !socialBlockedByDemo

    /** Downloads friends and requests; also republishes my timetable when it is stale. */
    fun refreshFriends(quiet: Boolean = false) {
        val app = getApplication<Application>()
        if (!socialAvailable || !Social.hasAccount(app)) { reloadFriends(); return }
        if (jobs["friends"]?.isActive == true) return
        if (!quiet) friendsUi.update { it.copy(loading = true, error = null) }
        jobs["friends"] = viewModelScope.launch {
            try {
                applySnapshot(Social.fetchFriends(app))
                friendsUi.update { it.copy(loading = false, error = null) }
                syncWatchSoon()
                publishShare(force = false)
            } catch (e: Exception) {
                reloadFriends()
                friendsUi.update { it.copy(loading = false, error = if (quiet) it.error else socialError(e)) }
            }
        }
    }

    private fun socialAction(success: String? = null, block: suspend () -> Unit) {
        friendsUi.update { it.copy(busy = true, error = null) }
        viewModelScope.launch {
            try {
                block()
                success?.let { _snack.value = it }
                friendsUi.update { it.copy(busy = false) }
            } catch (e: Exception) {
                friendsUi.update { it.copy(busy = false) }
                _snack.value = socialError(e)
            }
            refreshFriends(quiet = true)
        }
    }

    /** First use: creates the anonymous account with the chosen display name. */
    fun setupSocial(name: String, shareClass: Boolean) = socialAction("Ton code d'ami est prêt !") {
        val app = getApplication<Application>()
        Social.ensureAccount(app)
        Social.updateProfile(app, name = name.trim(), className = if (shareClass) student?.className.orEmpty() else "", color = (0..7).random())
        Friends.setSetup(app, true)
        runCatching { Legal.sync(app) }
        pushPrefs()
        publishShare(force = true)
    }

    fun renameSocial(name: String, shareClass: Boolean) = socialAction("Profil mis à jour") {
        Social.updateProfile(getApplication(), name = name.trim(), className = if (shareClass) student?.className.orEmpty() else "")
    }

    fun regenerateCode() = socialAction("Nouveau code créé : l'ancien ne fonctionne plus") { Social.newCode(getApplication()) }

    fun addFriend(text: String) {
        val code = Friends.extractCode(text)
        if (code == null) { _snack.value = "Un code Ardoise contient 8 caractères, par exemple K7P2-9QXM."; return }
        socialAction {
            val (status, p) = Social.sendRequest(getApplication(), code)
            val who = p?.name?.ifBlank { null } ?: "Ton ami·e"
            _snack.value = if (status == "accepted") "🎉 $who et toi êtes maintenant amis !" else "Demande envoyée à $who"
            if (status == "accepted") publishShare(force = true)
        }
    }

    fun acceptRequest(r: Social.Request) = socialAction("🎉 ${r.person.name.ifBlank { "Ton ami·e" }} fait maintenant partie de tes amis") {
        Social.accept(getApplication(), r.id); publishShare(force = true)
    }
    fun declineRequest(r: Social.Request) = socialAction("Demande refusée") { Social.decline(getApplication(), r.id) }
    fun cancelRequest(r: Social.Request) = socialAction("Demande annulée") { Social.cancel(getApplication(), r.id) }
    fun removeFriend(id: String) = socialAction("Ami·e retiré·e") { Social.remove(getApplication(), id); syncWatchSoon() }

    fun setFriendHidden(id: String, hidden: Boolean) {
        Friends.setHidden(getApplication(), id, hidden); reloadFriends(); syncWatchSoon()
    }

    fun handleLink(uri: Uri?) {
        val s = uri?.toString() ?: return
        Friends.extractCode(s)?.let { pendingFriendCode.value = it }
    }

    fun myShare() = Friends.myShare(getApplication())

    fun saveShare(s: Friends.MyShare) {
        val old = myShare()
        Friends.saveShare(getApplication(), s)
        if (old != s) socialAction(if (s.paused && !old.paused) "Partage en pause : tes amis ne voient plus ton emploi du temps" else null) {
            publishShare(force = true)
        }
    }

    /** Uploads my timetable (or removes it when paused). Skipped when nothing changed recently. */
    private suspend fun publishShare(force: Boolean) {
        val app = getApplication<Application>()
        if (!socialAvailable || !Social.hasAccount(app) || !Friends.isSetup(app)) return
        val share = myShare()
        if (share.paused) { if (Social.shareHash(app) != null || force) Social.stopShare(app); return }
        val st = student ?: return
        val today = LocalDate.now()
        withContext(Dispatchers.IO) {
            (0..share.weeks).forEach { w ->
                val m = mondayOf(today).plusWeeks(w.toLong())
                if (repo.cached("tt_${st.id}_$m") == null) runCatching { repo.timetable(st, m) }
            }
        }
        val (payload, expires) = Friends.buildPayload(repo, st, share)
        val fresh = System.currentTimeMillis() - Social.shareUploadedAt(app) < 12 * 3600_000L
        if (!force && fresh && Social.shareHash(app) == payload.hashCode().toString()) return
        Social.uploadShare(app, payload, expires)
        friendsUi.update { it.copy(shareUploadedAt = Social.shareUploadedAt(app)) }
    }

    // ---------- Terms of use & privacy ----------

    val legalPending = MutableStateFlow<List<Legal.Doc>>(emptyList())

    fun checkLegal() { legalPending.value = Legal.pending(getApplication()) }

    /** Gets the latest published versions, then records pending acceptances on the server. */
    fun refreshLegal() {
        val app = getApplication<Application>()
        viewModelScope.launch {
            runCatching { Legal.refresh(app) }
            checkLegal()
            if (!socialBlockedByDemo) runCatching { Social.retrying { Legal.sync(app) } }
        }
    }

    fun acceptLegal(docs: List<Legal.Doc>) {
        val app = getApplication<Application>()
        Legal.accept(app, docs)
        checkLegal()
        if (socialAvailable) viewModelScope.launch {
            // Creates the anonymous account so the acceptance (version + date) is kept on the server.
            runCatching { Social.retrying { Legal.sync(app) } }
                .onFailure { android.util.Log.w("Ardoise", "consent sync deferred: ${it.javaClass.simpleName}") }
            if (Social.hasAccount(app)) { pushPrefs(); refreshFriends(quiet = true) }
        }
    }

    /** Declining the documents: back to the login screen. */
    fun declineLegal() = logout()

    suspend fun consentHistory(): List<Legal.Acceptance> {
        val app = getApplication<Application>()
        return if (socialAvailable && Social.hasAccount(app)) runCatching { Social.consentHistory(app) }.getOrElse { Legal.history(app) }
        else Legal.history(app)
    }

    /** Right to erasure for the server account (friends, shares, preferences, consents). */
    fun deleteSocialAccount(onDone: () -> Unit) = socialAction("Compte Ardoise en ligne supprimé") {
        val app = getApplication<Application>()
        Social.deleteAccount(app)
        Friends.setSetup(app, false)
        applySnapshot(null)
        onDone()
    }

    fun recoveryKey(): String? = Social.recoveryKey(getApplication())

    fun restoreSocial(key: String, onDone: () -> Unit) = socialAction("Compte Ardoise restauré") {
        val app = getApplication<Application>()
        Social.restore(app, key)
        if (Social.profile(app)?.displayName?.isNotBlank() == true) Friends.setSetup(app, true)
        _settings.value = repo.settings.load()
        onDone()
    }

    // ---------- Christmas ----------

    fun setFestiveMode(m: Festive.Mode) { Festive.setMode(getApplication(), m); pushPrefsSoon(); syncWatchSoon() }
    fun setFestiveColors(on: Boolean) { Festive.setColors(getApplication(), on); pushPrefsSoon() }

    // ---------- Preferences saved on the server ----------

    private var prefsJob: Job? = null

    private suspend fun pushPrefs() {
        val app = getApplication<Application>()
        if (!socialAvailable || !Social.hasAccount(app)) return
        runCatching { Social.pushPrefs(app, Social.prefsJson(_settings.value, Festive.mode(app).name, AppIcons.current(app))) }
    }

    private fun pushPrefsSoon() {
        prefsJob?.cancel()
        prefsJob = viewModelScope.launch { kotlinx.coroutines.delay(3000); pushPrefs() }
    }

    // ---------- Parcoursup ----------

    data class AiRun(val text: String = "", val running: Boolean = false, val error: String? = null)

    val psupRuns = MutableStateFlow<Map<String, AiRun>>(emptyMap())
    val psupFavorites = MutableStateFlow<List<Parcoursup.Formation>>(emptyList())
    private val psupJobs = mutableMapOf<String, Job>()
    private var previousYear: GradesData? = null

    fun reloadPsup() {
        val app = getApplication<Application>()
        psupFavorites.value = Parcoursup.favorites(app)
        psupRuns.update { runs ->
            runs + psupFavorites.value.mapNotNull { f -> Parcoursup.analysis(app, f.code)?.let { f.code to AiRun(it) } }
                .filter { it.first !in runs } +
                (Parcoursup.analysis(app, "wishlist")?.let { mapOf("wishlist" to AiRun(it)) }.orEmpty()).filterKeys { it !in runs }
        }
    }

    fun toggleFavorite(f: Parcoursup.Formation) {
        Parcoursup.toggleFavorite(getApplication(), f); reloadPsup()
    }

    fun psupProfile() = Parcoursup.profile(getApplication())
    fun savePsupProfile(p: Parcoursup.Profile) = Parcoursup.saveProfile(getApplication(), p)

    /** Current general average (current period, or the last one with grades). */
    fun currentAverage(): Double? {
        val g = grades.value.data ?: return null
        val p = Averages.currentPeriod(g) ?: return null
        return p.officialGeneral ?: Averages.generalOf(Averages.buildSubjects(p, g.grades))
    }

    fun guessedSpecialties(): List<String> {
        val g = grades.value.data ?: return emptyList()
        return Parcoursup.guessSpecialties(g.periods.flatMap { p -> p.subjects.map { it.name } }.distinct())
    }

    private suspend fun loadPreviousYear() {
        if (previousYear != null) return
        val st = student ?: return
        val acc = (session.value as? Session.Ready)?.account ?: return
        val start = acc.schoolYear.take(4).toIntOrNull() ?: return
        previousYear = runCatching { repo.gradesForYear(st, "${start - 1}-$start").data }.getOrNull()?.takeIf { it.grades.isNotEmpty() || it.periods.isNotEmpty() }
    }

    /** Anonymous school record for Parcoursup: averages, grades, teachers' comments, previous year. */
    private fun dossier(p: Parcoursup.Profile): String = buildString {
        append(schoolContext())
        val g = grades.value.data
        if (g != null) {
            appendLine()
            appendLine("## Appréciations des professeurs (bulletins)")
            g.periods.filter { !it.annual }.forEach { per ->
                val lines = per.subjects.filter { it.appreciation.isNotBlank() }
                if (lines.isEmpty() && per.generalAppreciation.isBlank()) return@forEach
                appendLine("### ${per.name}${per.officialGeneral?.let { " — moyenne ${formatNum(it)}" }.orEmpty()}")
                if (per.generalAppreciation.isNotBlank()) appendLine("Appréciation générale : ${per.generalAppreciation.take(500)}")
                lines.forEach { appendLine("- ${it.name} (${formatNum(it.officialAvg)}) : ${it.appreciation.take(300)}") }
            }
        }
        previousYear?.let { py ->
            appendLine()
            appendLine("## Année précédente")
            py.periods.filter { !it.annual }.forEach { per ->
                val subs = Averages.buildSubjects(per, py.grades)
                val gen = per.officialGeneral ?: Averages.generalOf(subs)
                appendLine("- ${per.name} : moyenne générale ${formatNum(gen)}" + subs.take(14).joinToString(", ", " — ") { "${it.name} ${formatNum(it.shownAvg)}" })
                if (per.generalAppreciation.isNotBlank()) appendLine("  Appréciation : ${per.generalAppreciation.take(300)}")
            }
        }
        appendLine()
        appendLine("## Profil déclaré")
        appendLine("${p.bac.label}. Spécialités : ${p.specialties.joinToString(", ").ifBlank { "non renseignées" }}. Options : ${p.options.ifBlank { "aucune" }}." +
            (if (p.academy.isNotBlank()) " Académie : ${p.academy}." else "") + (if (p.scholarship) " Boursier." else ""))
    }

    private val psupSystem = """Tu es un conseiller d'orientation expert de Parcoursup, bienveillant et honnête, qui parle à un lycéen (tutoie-le).
Tu disposes du dossier scolaire anonymisé de l'élève et des statistiques officielles Open Data Parcoursup.
Règles :
- Appuie-toi UNIQUEMENT sur les données fournies ; cite les chiffres (taux d'accès, mentions des admis, évolution).
- Rappelle que tes conclusions sont des estimations indicatives, jamais une probabilité garantie : Parcoursup examine aussi le projet de formation motivé, les appréciations, la fiche Avenir et les attendus locaux.
- Structure en Markdown avec des titres courts, des listes, un verdict clair. Pas de LaTeX.
- Sois concret : points forts du dossier, points à améliorer d'ici la fin de l'année, conseils pour le projet motivé."""

    fun analyzeFormation(f: Parcoursup.Formation, history: List<Parcoursup.YearStat>, specs: List<Parcoursup.SpecialtyStat>) {
        val p = psupProfile()
        val est = Parcoursup.estimate(f, currentAverage(), p)
        runPsup(f.code) {
            """Analyse la compatibilité de mon dossier avec cette formation.

${Parcoursup.describe(f, history, specs, p.specialties)}
Estimation calculée par l'application (heuristique) : ${est.level.label} — mention estimée d'après ma moyenne : ${est.mentionBand}.

Donne :
1. **Verdict** (sécurisé / réaliste / ambitieux / très ambitieux) en une phrase, en expliquant pourquoi.
2. **Comparaison avec les admis** (mention, type de bac, spécialités, académie).
3. **Points forts** de mon dossier pour cette formation.
4. **Axes d'amélioration** concrets (matières, appréciations, d'ici le conseil de classe).
5. **Conseils pour le projet de formation motivé** (3 idées adaptées).
"""
        }
    }

    fun buildWishList() {
        val favs = psupFavorites.value
        if (favs.isEmpty()) return
        val p = psupProfile()
        val avg = currentAverage()
        runPsup("wishlist") {
            """Aide-moi à construire une liste de vœux Parcoursup équilibrée (jusqu'à 10 vœux).
Voici les formations que j'envisage, avec l'estimation calculée par l'application :
${favs.joinToString("\n") { f ->
                val e = Parcoursup.estimate(f, avg, p)
                "- ${f.name} — ${f.school} (${f.city}) : ${if (f.selective) "sélective" else "non sélective"}, accès ${f.accessRate ?: "?"} %, ${f.capacity ?: "?"} places, admis mention TB+ ${f.pctTBTotal.toInt()} % / B ${f.pctB?.toInt() ?: "?"} % / AB ${f.pctAB?.toInt() ?: "?"} %, bac général ${f.pctGeneral?.toInt() ?: "?"} % → ${e.level.label}"
            }}

Donne :
1. Une **répartition** sécurisés / réalistes / ambitieux et ce qu'il faut corriger.
2. Les vœux à **garder, retirer ou ajouter** (types de formations similaires plus accessibles si besoin).
3. Un **ordre de priorité** argumenté et des conseils pour les sous-vœux.
"""
        }
    }

    private fun runPsup(key: String, prompt: () -> String) {
        val s = _settings.value
        psupJobs[key]?.cancel()
        psupRuns.update { it + (key to AiRun(running = true)) }
        psupJobs[key] = viewModelScope.launch {
            try {
                loadPreviousYear()
                val turns = listOf(
                    ChatTurn("system", psupSystem + "\n\n# Dossier de l'élève\n" + dossier(psupProfile())),
                    ChatTurn("user", prompt()),
                )
                val sb = StringBuilder()
                ai.stream(s.aiUrl, turns, s.aiThinking).collect { d ->
                    sb.append(d.content)
                    psupRuns.update { it + (key to AiRun(splitThinking(sb.toString()).second.trim(), running = true)) }
                }
                val text = splitThinking(sb.toString()).second.trim()
                psupRuns.update { it + (key to AiRun(text)) }
                Parcoursup.saveAnalysis(getApplication(), key, text)
            } catch (e: Exception) {
                if (e is kotlinx.coroutines.CancellationException) throw e
                psupRuns.update { it + (key to AiRun(it[key]?.text.orEmpty(), error = e.userMessage())) }
            }
        }
    }

    fun stopPsup(key: String) { psupJobs[key]?.cancel(); psupRuns.update { it + (key to (it[key] ?: AiRun()).copy(running = false)) } }

    // ---------- Profiles (several accounts) ----------

    fun otherProfiles(): List<Profiles.Profile> {
        val app = getApplication<Application>()
        return Profiles.list(app).filter { it.id != Profiles.active(app) && Profiles.hasLogin(app, it.id) }
    }

    fun switchProfile(id: String) = Profiles.switchTo(getApplication(), id)

    fun addProfile() {
        val app = getApplication<Application>()
        val id = Profiles.create(app)
        Profiles.switchTo(app, id)
    }

    fun removeProfile(id: String) {
        val app = getApplication<Application>()
        if (id == Profiles.active(app)) logout() else { Profiles.remove(app, id); profilesVersion.value++ }
    }

    val profilesVersion = MutableStateFlow(0)

    fun renameProfile(id: String, label: String) {
        Profiles.update(getApplication(), id) { it.copy(label = label.trim()) }
        profilesVersion.value++
    }

    fun setProfilePhoto(id: String, uri: Uri?) {
        val app = getApplication<Application>()
        viewModelScope.launch {
            withContext(Dispatchers.IO) {
                val f = Profiles.photoFile(app, id)
                if (uri == null) { f.delete(); return@withContext }
                runCatching {
                    val bmp = if (Build.VERSION.SDK_INT >= 28) ImageDecoder.decodeBitmap(ImageDecoder.createSource(app.contentResolver, uri)) { d, _, _ ->
                        d.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
                    } else app.contentResolver.openInputStream(uri).use { BitmapFactory.decodeStream(it) }
                    val side = minOf(bmp.width, bmp.height)
                    val crop = Bitmap.createBitmap(bmp, (bmp.width - side) / 2, (bmp.height - side) / 2, side, side)
                    val out = Bitmap.createScaledBitmap(crop, 384, 384, true)
                    f.outputStream().use { out.compress(Bitmap.CompressFormat.JPEG, 88, it) }
                }
            }
            profilesVersion.value++
        }
    }

    private fun clearData() {
        grades.value = Load(); weeks.value = emptyMap(); daysOff.value = emptyMap(); homework.value = Load()
        schoolLife.value = Load(); messages.value = Load(); feed.value = Load()
        messageContent.value = emptyMap(); simulated.value = emptyList()
        documents.value = emptyMap()
    }

    fun selectStudent(index: Int) {
        if (index == _studentIndex.value) return
        _studentIndex.value = index
        repo.settings.selectedStudent = index
        clearData()
        refreshAll()
    }

    // ---------- Settings ----------

    fun updateSettings(transform: (AppSettings) -> AppSettings) {
        val old = _settings.value
        val s = transform(old)
        _settings.value = s
        repo.settings.save(s)
        pushPrefsSoon()
        if (old.notifEnabled != s.notifEnabled || old.notifInterval != s.notifInterval) {
            Notifier.schedule(getApplication(), s)
        }
        if (old.aiUrl != s.aiUrl) checkAi(force = true)
        if (old.liveLesson != s.liveLesson) fr.ardoise.app.data.LiveLesson.update(getApplication())
    }

    fun applyPersonalization(palette: Int, icon: Int) {
        updateSettings { it.copy(accent = palette, dynamicColor = false) }
        if (icon != AppIcons.current(getApplication())) AppIcons.apply(getApplication(), icon)
        pushPrefsSoon()
        _snack.value = "Personnalisation appliquée"
        syncWatchSoon()
    }

    var askedNotificationPermission: Boolean
        get() = repo.settings.askedNotificationPermission
        set(v) { repo.settings.askedNotificationPermission = v }

    fun testNotifications() = Notifier.runNow(getApplication())

    // ---------- Wear OS ----------

    private var wearJob: Job? = null

    /** Debounced push of the summary to the paired watch after data changes. */
    private fun syncWatchSoon() {
        wearJob?.cancel()
        wearJob = viewModelScope.launch {
            kotlinx.coroutines.delay(2500)
            runCatching { fr.ardoise.app.data.LiveLesson.update(getApplication()) }
            val acc = (session.value as? Session.Ready)?.account ?: return@launch
            val st = student ?: return@launch
            if (WearSync.hasWatch(getApplication())) WearSync.push(getApplication(), repo, acc, st)
        }
    }

    // ---------- Deep links from notifications ----------

    val pendingRoute = MutableStateFlow<String?>(null)
    fun openRoute(route: String?) { if (!route.isNullOrBlank()) pendingRoute.value = route }

    // ---------- Avatars ----------

    val avatarStyles = MutableStateFlow<Map<Int, AvatarStyle>>(emptyMap())
    val customPhotos = MutableStateFlow<Map<Int, Bitmap?>>(emptyMap())

    private fun loadAvatars(account: Account) {
        avatarStyles.value = account.students.associate { it.id to repo.avatars.load(it.id) }
        viewModelScope.launch(Dispatchers.IO) {
            val map = account.students.associate { st ->
                val f = repo.avatars.photoFile(st.id)
                st.id to (if (f.exists()) BitmapFactory.decodeFile(f.absolutePath) else null)
            }
            customPhotos.value = map
        }
    }

    fun setAvatarStyle(student: Student, style: AvatarStyle) {
        repo.avatars.save(student.id, style)
        avatarStyles.update { it + (student.id to style) }
    }

    fun setCustomPhoto(student: Student, uri: Uri) {
        viewModelScope.launch {
            val bmp = withContext(Dispatchers.IO) {
                runCatching {
                    val ctx = getApplication<Application>()
                    val src: Bitmap = if (Build.VERSION.SDK_INT >= 28) {
                        ImageDecoder.decodeBitmap(ImageDecoder.createSource(ctx.contentResolver, uri)) { d, info, _ ->
                            val max = maxOf(info.size.width, info.size.height)
                            if (max > 1600) d.setTargetSampleSize(max / 1600 + 1)
                            d.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
                        }
                    } else {
                        ctx.contentResolver.openInputStream(uri)!!.use { BitmapFactory.decodeStream(it) }
                    }
                    val side = minOf(src.width, src.height)
                    val square = Bitmap.createBitmap(src, (src.width - side) / 2, (src.height - side) / 2, side, side)
                    val out = Bitmap.createScaledBitmap(square, 512, 512, true)
                    repo.avatars.photoFile(student.id).outputStream().use { out.compress(Bitmap.CompressFormat.JPEG, 90, it) }
                    out
                }.getOrNull()
            }
            if (bmp == null) {
                _snack.value = "Impossible d'utiliser cette image."
                return@launch
            }
            customPhotos.update { it + (student.id to bmp) }
            setAvatarStyle(student, (avatarStyles.value[student.id] ?: AvatarStyle()).copy(kind = AvatarKind.CUSTOM_PHOTO))
        }
    }

    // ---------- AI assistant ----------

    private val ai = AiClient()
    private val convStore = ConversationStore(app)
    private var aiJob: Job? = null

    val aiStatus = MutableStateFlow<AiStatus>(AiStatus.Unknown)
    val conversation = MutableStateFlow(blankConversation())
    val conversations = MutableStateFlow<List<Conversation>>(emptyList())
    val aiBusy = MutableStateFlow(false)

    private fun blankConversation() = Conversation(
        id = System.currentTimeMillis(), title = "Nouvelle conversation", updated = System.currentTimeMillis(),
        messages = emptyList(), withData = _settings.value.aiIncludeData,
    )

    fun checkAi(force: Boolean = false) {
        if (!force && (aiStatus.value is AiStatus.Online || aiStatus.value == AiStatus.Checking)) return
        aiStatus.value = AiStatus.Checking
        viewModelScope.launch {
            aiStatus.value = try {
                AiStatus.Online(ai.ping(_settings.value.aiUrl))
            } catch (e: Exception) {
                AiStatus.Offline("Serveur IA injoignable")
            }
        }
    }

    fun loadConversations() {
        viewModelScope.launch(Dispatchers.IO) { conversations.value = convStore.list() }
    }

    fun newConversation() {
        stopAi()
        conversation.value = blankConversation()
    }

    fun openConversation(c: Conversation) {
        stopAi()
        conversation.value = c
    }

    fun deleteConversation(id: Long) {
        convStore.delete(id)
        conversations.update { l -> l.filterNot { it.id == id } }
        if (conversation.value.id == id) conversation.value = blankConversation()
    }

    fun stopAi() {
        aiJob?.cancel()
        aiJob = null
        aiBusy.value = false
        conversation.update { c ->
            c.copy(messages = c.messages.map { if (it.streaming) it.copy(streaming = false) else it }
                .filterNot { it.role == "assistant" && it.text.isBlank() && it.thinking.isBlank() && it.error == null })
        }
    }

    private fun schoolContext(): String {
        val st = student
        val monday = mondayOf(LocalDate.now())
        return AiContext.build(
            className = st?.className.orEmpty(),
            grades = grades.value.data,
            homework = homework.value.data.orEmpty(),
            lessons = weeks.value[monday]?.data.orEmpty(),
            life = schoolLife.value.data,
        )
    }

    fun sendAi(text: String, display: String = "") {
        val clean = text.trim()
        if (clean.isEmpty() || aiBusy.value) return
        val now = System.currentTimeMillis()
        val user = AiMessage(now, "user", clean, display = display)
        EasterEggs.secretAnswer(getApplication(), clean)?.let { answer ->
            conversation.update { c ->
                c.copy(
                    messages = c.messages + user + AiMessage(now + 1, "assistant", answer),
                    title = if (c.messages.none { it.role == "user" }) clean.take(60) else c.title,
                    updated = now,
                )
            }
            return
        }
        conversation.update { c ->
            c.copy(
                messages = c.messages + user,
                title = if (c.messages.none { it.role == "user" }) (display.ifBlank { clean }).take(60) else c.title,
                updated = now,
            )
        }
        generate()
    }

    fun regenerate() {
        if (aiBusy.value) return
        conversation.update { c ->
            val lastUser = c.messages.indexOfLast { it.role == "user" }
            if (lastUser < 0) c else c.copy(messages = c.messages.subList(0, lastUser + 1))
        }
        generate()
    }

    private fun generate() {
        val conv = conversation.value
        val s = _settings.value
        val withData = conv.withData && s.aiIncludeData
        val turns = buildList {
            add(ChatTurn("system", AiContext.systemPrompt(if (withData) schoolContext() else null)))
            conv.messages.filter { it.error == null && it.text.isNotBlank() }.forEach { add(ChatTurn(it.role, it.text)) }
        }
        val replyId = System.currentTimeMillis() + 1
        conversation.update { it.copy(messages = it.messages + AiMessage(replyId, "assistant", "", streaming = true)) }
        aiBusy.value = true

        fun updateReply(f: (AiMessage) -> AiMessage) = conversation.update { c ->
            c.copy(messages = c.messages.map { if (it.id == replyId) f(it) else it })
        }

        aiJob = viewModelScope.launch {
            val raw = StringBuilder()
            val reasoning = StringBuilder()
            try {
                ai.stream(s.aiUrl, turns, s.aiThinking).collect { d ->
                    raw.append(d.content)
                    reasoning.append(d.reasoning)
                    val (think, visible) = splitThinking(raw.toString())
                    updateReply { it.copy(text = visible, thinking = (reasoning.toString() + think).trim()) }
                }
                updateReply { it.copy(streaming = false) }
                if (aiStatus.value !is AiStatus.Online) checkAi(force = true)
            } catch (e: kotlinx.coroutines.CancellationException) {
                updateReply { it.copy(streaming = false) }
                throw e
            } catch (e: Exception) {
                aiStatus.value = AiStatus.Offline("Serveur IA injoignable")
                updateReply {
                    it.copy(
                        streaming = false,
                        error = if (e is IOException && e.message?.startsWith("Le serveur") == true) e.message
                        else "Impossible de joindre l'IA. Vérifiez votre connexion ou l'adresse du serveur dans les paramètres.",
                    )
                }
            } finally {
                aiBusy.value = false
                val c = conversation.value.copy(updated = System.currentTimeMillis())
                withContext(Dispatchers.IO) { convStore.save(c) }
                conversations.value = withContext(Dispatchers.IO) { convStore.list() }
            }
        }
    }

    // ---------- Loading ----------

    private fun <T> load(
        key: String,
        state: MutableStateFlow<Load<T>>,
        force: Boolean,
        block: suspend (Student) -> Fetched<T>,
    ) {
        val st = student ?: return
        if (!force && (state.value.data != null || state.value.loading)) return
        jobs[key]?.cancel()
        state.update { it.copy(loading = true, error = null) }
        jobs[key] = viewModelScope.launch {
            try {
                val r = block(st)
                state.value = Load(r.data, offline = r.fromCache, updated = r.time)
                syncWatchSoon()
            } catch (e: Exception) {
                if (e is kotlinx.coroutines.CancellationException) throw e
                state.update { it.copy(loading = false, error = e.userMessage()) }
            }
        }
    }

    // ---------- Report cards and documents ----------

    /** Documents per school year (« 2025-2026 » → list). */
    val documents = MutableStateFlow<Map<String, Load<List<fr.ardoise.app.data.SchoolDoc>>>>(emptyMap())

    /** Current school year first, then the archives. */
    fun documentYears(): List<String> {
        val acc = (session.value as? Session.Ready)?.account ?: return emptyList()
        return fr.ardoise.app.data.SchoolDocs.years(acc.schoolYear)
    }

    fun loadDocuments(year: String, force: Boolean = false) {
        val st = student ?: return
        val current = documents.value[year]
        if (!force && current != null && (current.data != null || current.loading)) return
        documents.update { it + (year to (current ?: Load()).copy(loading = true, error = null)) }
        val key = "docs_$year"
        jobs[key]?.cancel()
        jobs[key] = viewModelScope.launch {
            try {
                val isCurrent = year == documentYears().firstOrNull()
                val r = repo.documents(st, year, isCurrent)
                documents.update { it + (year to Load(r.data, offline = r.fromCache, updated = r.time)) }
            } catch (e: Exception) {
                if (e is kotlinx.coroutines.CancellationException) throw e
                documents.update { it + (year to (it[year] ?: Load()).copy(loading = false, error = e.userMessage())) }
            }
        }
    }

    fun findDocument(key: String): fr.ardoise.app.data.SchoolDoc? =
        documents.value.values.asSequence().flatMap { it.data.orEmpty() }.firstOrNull { it.key == key }

    fun isDocumentSaved(doc: fr.ardoise.app.data.SchoolDoc) = repo.documentFile(doc) != null

    suspend fun openDocument(doc: fr.ardoise.app.data.SchoolDoc): Result<java.io.File> =
        runCatching { repo.openDocument(doc) }.onFailure { if (it is kotlinx.coroutines.CancellationException) throw it }

    fun loadGrades(force: Boolean = false) = load("grades", grades, force) { repo.grades(it) }
    fun loadHomework(force: Boolean = false) = load("hw", homework, force) { repo.homework(it) }
    fun loadSchoolLife(force: Boolean = false) = load("vs", schoolLife, force) { repo.schoolLife(it) }
    fun loadMessages(force: Boolean = false) = load("msg", messages, force) { repo.messages(it) }
    fun loadFeed(force: Boolean = false) = load("feed", feed, force) { repo.homeFeed(it) }

    fun loadWeek(monday: LocalDate, force: Boolean = false) {
        val st = student ?: return
        val current = weeks.value[monday]
        if (!force && current != null && (current.data != null || current.loading)) return
        weeks.update { it + (monday to (current ?: Load()).copy(loading = true, error = null)) }
        val key = "week_$monday"
        jobs[key]?.cancel()
        jobs[key] = viewModelScope.launch {
            try {
                val r = repo.timetable(st, monday)
                weeks.update { it + (monday to Load(r.data, offline = r.fromCache, updated = r.time)) }
                repo.cached("tt_${st.id}_$monday")?.let { raw ->
                    val off = Lesson.daysOff(raw)
                    daysOff.update { m -> m.filterKeys { it < monday || it > monday.plusDays(6) } + off.associateBy { it.date } }
                    // Holidays going on next week: fetch it too, to know when lessons start again.
                    if (off.any { it.date == monday.plusDays(4) } && monday < mondayOf(LocalDate.now()).plusWeeks(3)) loadWeek(monday.plusWeeks(1))
                }
                syncWatchSoon()
            } catch (e: Exception) {
                if (e is kotlinx.coroutines.CancellationException) throw e
                weeks.update { it + (monday to (it[monday] ?: Load()).copy(loading = false, error = e.userMessage())) }
            }
        }
    }

    fun refreshAll() {
        loadGrades(true); loadHomework(true); loadFeed(true)
        val today = LocalDate.now()
        loadWeek(mondayOf(today), true)
        // Weekend: also prefetch next week so "next lesson" works.
        if (today.dayOfWeek >= DayOfWeek.SATURDAY) loadWeek(mondayOf(today).plusWeeks(1), true)
        loadSchoolLife(true); loadMessages(true)
        student?.photo?.let { loadPhoto(it) }
        refreshFriends(quiet = true)
    }

    fun loadPhoto(url: String) {
        if (url.isBlank() || photos.value.containsKey(url)) return
        photos.update { it + (url to null) }
        viewModelScope.launch {
            val bytes = repo.photo(url)
            val bmp = bytes?.let { runCatching { BitmapFactory.decodeByteArray(it, 0, it.size) }.getOrNull() }
            photos.update { it + (url to bmp) }
        }
    }

    fun openMessage(id: Int) {
        val st = student ?: return
        if (messageContent.value[id]?.data != null) return
        messageContent.update { it + (id to Load(loading = true)) }
        viewModelScope.launch {
            try {
                val r = repo.message(st, id)
                messageContent.update { it + (id to Load(r.data, offline = r.fromCache)) }
                messages.update { l -> l.copy(data = l.data?.map { if (it.id == id) it.copy(read = true) else it }) }
            } catch (e: Exception) {
                messageContent.update { it + (id to Load(error = e.userMessage())) }
            }
        }
    }

    fun toggleHomework(hw: Homework) {
        val st = student ?: return
        val target = !hw.done
        homework.update { l -> l.copy(data = l.data?.map { if (it.id == hw.id) it.copy(done = target) else it }) }
        viewModelScope.launch {
            try {
                repo.setHomeworkDone(st, hw.id, target)
            } catch (e: Exception) {
                homework.update { l -> l.copy(data = l.data?.map { if (it.id == hw.id) it.copy(done = !target) else it }) }
                _snack.value = "Impossible de synchroniser : ${e.userMessage()}"
            }
        }
    }

    // ---------- Grade simulator ----------

    fun addSimulated(subject: SubjectView, periodCode: String, value: Double, outOf: Double, coef: Double) {
        simulated.update {
            it + Grade(
                id = "sim_${System.nanoTime()}", title = "Note simulée", subjectCode = subject.code,
                subjectName = subject.name, periodCode = periodCode, type = "Simulation", date = LocalDate.now(),
                value = value, display = formatNum(value), outOf = outOf, coef = coef, classAvg = null,
                classMin = null, classMax = null, significant = true, comment = "", simulated = true,
            )
        }
    }

    fun removeSimulated(id: String) = simulated.update { l -> l.filterNot { it.id == id } }
    fun clearSimulated() { simulated.value = emptyList() }

    init {
        viewModelScope.launch {
            android.util.Log.d("Ardoise", "startup: saved login = ${repo.hasSavedLogin}")
            if (!repo.hasSavedLogin) {
                _session.value = Session.LoggedOut; return@launch
            }
            try {
                handle(repo.autoLogin())
            } catch (e: Exception) {
                _loginUi.value = LoginUi(error = e.userMessage())
                _session.value = Session.LoggedOut
            }
        }
    }
}


fun formatNum(v: Double?, decimals: Int = 2): String {
    if (v == null) return "—"
    val s = String.format(java.util.Locale.FRANCE, "%.${decimals}f", v)
    return if (s.contains(',')) s.trimEnd('0').trimEnd(',') else s
}

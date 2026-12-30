package fr.ardoise.app.data

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.work.*
import fr.ardoise.app.MainActivity
import fr.ardoise.app.R
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.temporal.TemporalAdjusters
import java.util.concurrent.TimeUnit

object Notifier {
    const val EXTRA_ROUTE = "ardoise_route"

    enum class Channel(val id: String, val label: String, val description: String) {
        GRADES("grades", "Nouvelles notes", "Une note vient d'être publiée"),
        HOMEWORK("homework", "Devoirs", "Nouveaux devoirs ajoutés au cahier de textes"),
        MESSAGES("messages", "Messagerie", "Nouveaux messages reçus"),
        SCHOOL_LIFE("schoollife", "Vie scolaire", "Absences, retards et sanctions"),
        TIMETABLE("timetable", "Emploi du temps", "Cours annulés ou modifiés"),
        UPDATES("updates", "Mises à jour", "Nouvelle version d'Ardoise disponible"),
        FRIENDS("friends", "Amis", "Demandes et partages d'emploi du temps"),
        SURPRISES("surprises", "Surprises", "Petites surprises d'Ardoise (cadeau de Noël…)"),
    }

    fun createChannels(context: Context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val nm = context.getSystemService(NotificationManager::class.java)
        Channel.entries.forEach {
            val ch = NotificationChannel(it.id, it.label, NotificationManager.IMPORTANCE_DEFAULT)
            ch.description = it.description
            nm.createNotificationChannel(ch)
        }
    }

    fun canPost(context: Context): Boolean =
        Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED

    fun post(context: Context, channel: Channel, id: Int, title: String, text: String, route: String) {
        if (!canPost(context)) return
        val intent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP
            putExtra(EXTRA_ROUTE, route)
        }
        val pi = PendingIntent.getActivity(
            context, id, intent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val n = NotificationCompat.Builder(context, channel.id)
            .setSmallIcon(R.drawable.ic_notification)
            .setColor(0xFF4F46E5.toInt())
            .setContentTitle(title)
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setAutoCancel(true)
            .setContentIntent(pi)
            .setGroup(channel.id)
            .build()
        try {
            NotificationManagerCompat.from(context).notify(id, n)
        } catch (_: SecurityException) {
        }
    }

    private const val WORK = "ardoise_check"

    fun schedule(context: Context, settings: AppSettings) {
        val wm = WorkManager.getInstance(context)
        if (!settings.notifEnabled) {
            wm.cancelUniqueWork(WORK); return
        }
        val req = PeriodicWorkRequestBuilder<CheckWorker>(settings.notifInterval.toLong().coerceAtLeast(15), TimeUnit.MINUTES)
            .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 10, TimeUnit.MINUTES)
            .build()
        wm.enqueueUniquePeriodicWork(WORK, ExistingPeriodicWorkPolicy.UPDATE, req)
    }

    fun cancel(context: Context) = WorkManager.getInstance(context).cancelUniqueWork(WORK)

    /** Runs the check once right now (used by the "test" button in the settings). */
    fun runNow(context: Context) {
        WorkManager.getInstance(context).enqueue(
            OneTimeWorkRequestBuilder<CheckWorker>()
                .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
                .build()
        )
    }
}

/**
 * Periodically logs in silently, downloads fresh data and compares it with what was cached
 * the last time (by the app or by this worker): anything new triggers a notification.
 */
class CheckWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {

    override suspend fun doWork(): Result {
        val ctx = applicationContext
        val repo = Repository(ctx)
        val s = repo.settings.load()
        if (!s.notifEnabled || !repo.hasSavedLogin || repo.isDemo) return Result.success()
        Notifier.createChannels(ctx)

        val outcome = try {
            repo.autoLogin()
        } catch (e: EdException) {
            return if (e.code == 505) Result.success() else Result.retry()
        } catch (e: Exception) {
            return Result.retry()
        }
        // Double auth required or no network: nothing we can do silently.
        if (outcome !is LoginOutcome.LoggedIn || outcome.offline) return Result.success()
        val account = outcome.account
        val multi = account.students.size > 1

        for (st in account.students) {
            val who = if (multi) "${st.firstName} · " else ""
            runCatching { if (s.notifGrades) checkGrades(repo, st, who) }
            runCatching { if (s.notifHomework) checkHomework(repo, st, who) }
            runCatching { if (s.notifMessages) checkMessages(repo, st, who) }
            runCatching { if (s.notifSchoolLife) checkSchoolLife(repo, st, who) }
            runCatching { if (s.notifTimetable) checkTimetable(repo, st, who) }
        }
        runCatching { checkFriends(repo, account) }
        runCatching { Legal.sync(ctx) }
        runCatching { LiveLesson.update(ctx) }
        runCatching { Gift.schedule(ctx) }
        runCatching { ChristmasMidnight.schedule(ctx) }
        // Keep the watch up to date as well.
        val selected = account.students.getOrNull(repo.settings.selectedStudent) ?: account.students.firstOrNull()
        if (selected != null && WearSync.hasWatch(ctx)) WearSync.push(ctx, repo, account, selected)
        return Result.success()
    }

    private fun nid(key: String) = key.hashCode()

    /** New friend requests / accepted requests, and daily republication of my shared timetable. */
    private suspend fun checkFriends(repo: Repository, account: Account) {
        val ctx = applicationContext
        if (!Social.configured || !Social.hasAccount(ctx) || !Friends.isSetup(ctx)) return
        val before = Social.cachedSnapshot(ctx)
        val snap = Social.fetchFriends(ctx)
        val prefs = ctx.getSharedPreferences("social" + Profiles.suffix(ctx), Context.MODE_PRIVATE)
        val notified = prefs.getStringSet("notified_requests", emptySet()).orEmpty()
        snap.incoming.filter { it.id !in notified }.forEach { r ->
            Notifier.post(
                ctx, Notifier.Channel.FRIENDS, nid("friendreq_${r.id}"),
                "${r.person.name.ifBlank { "Quelqu'un" }} veut devenir ton ami·e",
                "Accepte sa demande pour voir vos cours en commun et vos créneaux libres.", "friends",
            )
        }
        prefs.edit().putStringSet("notified_requests", snap.incoming.map { it.id }.toSet() + notified.intersect(snap.incoming.map { it.id }.toSet())).apply()
        if (before != null) {
            val known = before.friends.map { it.id }.toSet()
            val wasOutgoing = before.outgoing.map { it.person.id }.toSet()
            snap.friends.filter { it.id !in known && it.id in wasOutgoing }.forEach { f ->
                Notifier.post(ctx, Notifier.Channel.FRIENDS, nid("friendok_${f.id}"), "${f.name} a accepté ta demande 🎉", "Vous pouvez maintenant comparer vos emplois du temps.", "friends")
            }
        }
        // Republish my timetable once a day so friends see the coming lessons.
        val share = Friends.myShare(ctx)
        val st = account.students.getOrNull(repo.settings.selectedStudent) ?: account.students.firstOrNull() ?: return
        if (!share.paused && System.currentTimeMillis() - Social.shareUploadedAt(ctx) > 20 * 3600_000L) {
            val monday = LocalDate.now().with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))
            (0..share.weeks).forEach { w ->
                val m = monday.plusWeeks(w.toLong())
                if (repo.cached("tt_${st.id}_$m") == null) runCatching { repo.timetable(st, m) }
            }
            val (payload, expires) = Friends.buildPayload(repo, st, share)
            Social.uploadShare(ctx, payload, expires)
        }
    }

    private suspend fun checkGrades(repo: Repository, st: Student, who: String) {
        val old = repo.cached("grades_${st.id}")?.let { GradesData.parse(it) } ?: run { repo.grades(st); return }
        val fresh = repo.grades(st)
        if (fresh.fromCache) return
        val known = old.grades.map { it.id }.toSet()
        val added = fresh.data.grades.filter { it.id !in known }
        if (added.size > 4) {
            Notifier.post(
                applicationContext, Notifier.Channel.GRADES, nid("grades_${st.id}_bulk"),
                "${who}${added.size} nouvelles notes",
                added.joinToString(", ") { "${it.subjectName.lowercase().replaceFirstChar(Char::titlecase)} ${it.display}/${fmt(it.outOf)}" },
                "tab:GRADES",
            )
        } else added.forEach { g ->
            val subject = g.subjectName.lowercase().replaceFirstChar(Char::titlecase)
            val cls = g.classAvg?.let { " · classe ${fmt(it)}" }.orEmpty()
            Notifier.post(
                applicationContext, Notifier.Channel.GRADES, nid("grade_${g.id}"),
                "${who}Nouvelle note en $subject",
                "${g.display}/${fmt(g.outOf)} — ${g.title}$cls",
                "tab:GRADES",
            )
        }
    }

    private suspend fun checkHomework(repo: Repository, st: Student, who: String) {
        val old = repo.cached("hw_${st.id}")?.let { Homework.parseList(it) } ?: run { repo.homework(st, false); return }
        val fresh = repo.homework(st, withDetails = false)
        if (fresh.fromCache) return
        val known = old.map { it.id }.toSet()
        val added = fresh.data.filter { it.id !in known && !it.done }
        if (added.isEmpty()) return
        val tests = added.filter { it.isTest }
        val title = when {
            tests.isNotEmpty() -> "${who}Contrôle prévu en ${tests.first().subject.lowercase()}"
            added.size == 1 -> "${who}Nouveau devoir en ${added.first().subject.lowercase()}"
            else -> "${who}${added.size} nouveaux devoirs"
        }
        val text = added.joinToString("\n") {
            "• ${it.subject.lowercase().replaceFirstChar(Char::titlecase)} — pour le ${dayLabel(it.due)}${if (it.isTest) " (contrôle)" else ""}"
        }
        Notifier.post(applicationContext, Notifier.Channel.HOMEWORK, nid("hw_${st.id}_${added.first().id}"), title, text, "tab:HOMEWORK")
    }

    private suspend fun checkMessages(repo: Repository, st: Student, who: String) {
        val old = repo.cached("msg_${st.id}")?.let { MessageItem.parseList(it) } ?: run { repo.messages(st); return }
        val fresh = repo.messages(st)
        if (fresh.fromCache) return
        val known = old.map { it.id }.toSet()
        fresh.data.filter { it.id !in known && !it.read }.take(5).forEach { m ->
            Notifier.post(
                applicationContext, Notifier.Channel.MESSAGES, nid("msg_${m.id}"),
                "${who}${m.from}", m.subject, "msg:${m.id}",
            )
        }
    }

    private suspend fun checkSchoolLife(repo: Repository, st: Student, who: String) {
        val old = repo.cached("vs_${st.id}")?.let { SchoolLife.parse(it) } ?: run { repo.schoolLife(st); return }
        val fresh = repo.schoolLife(st)
        if (fresh.fromCache) return
        val knownE = old.events.map { it.kind + it.id }.toSet()
        val knownS = old.sanctions.map { it.id }.toSet()
        fresh.data.events.filter { (it.kind + it.id) !in knownE }.take(3).forEach { e ->
            Notifier.post(
                applicationContext, Notifier.Channel.SCHOOL_LIFE, nid("vs_${e.kind}${e.id}"),
                "${who}${if (e.kind.equals("Retard", true)) "Retard" else "Absence"} enregistré${if (e.kind.equals("Retard", true)) "" else "e"}",
                listOf(e.display, e.reason).filter { it.isNotBlank() }.joinToString(" · "),
                "vie",
            )
        }
        fresh.data.sanctions.filter { it.id !in knownS }.take(3).forEach { sct ->
            Notifier.post(
                applicationContext, Notifier.Channel.SCHOOL_LIFE, nid("sc_${sct.id}"),
                "${who}${if (sct.positive) "Encouragement" else sct.kind.ifBlank { "Sanction" }}",
                listOf(sct.label, sct.reason).filter { it.isNotBlank() }.joinToString(" · "),
                "vie",
            )
        }
    }

    private suspend fun checkTimetable(repo: Repository, st: Student, who: String) {
        val today = LocalDate.now()
        val monday = today.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))
        for (m in listOf(monday, monday.plusWeeks(1))) {
            val key = "tt_${st.id}_$m"
            val old = repo.cached(key)?.let { Lesson.parseList(it) }
            val fresh = repo.timetable(st, m)
            if (old == null || fresh.fromCache) continue
            val wasCancelled = old.filter { it.cancelled }.map { it.id }.toSet()
            fresh.data
                .filter { it.cancelled && it.id !in wasCancelled && it.start.isAfter(LocalDateTime.now()) }
                .take(4)
                .forEach { l ->
                    Notifier.post(
                        applicationContext, Notifier.Channel.TIMETABLE, nid("tt_${l.id}_${l.start}"),
                        "${who}Cours annulé : ${l.subject.lowercase().replaceFirstChar(Char::titlecase)}",
                        "${dayLabel(l.start.toLocalDate())} de ${"%02d:%02d".format(l.start.hour, l.start.minute)} à ${"%02d:%02d".format(l.end.hour, l.end.minute)}",
                        "tab:AGENDA",
                    )
                }
        }
    }

    private fun fmt(v: Double): String =
        if (v % 1.0 == 0.0) v.toInt().toString() else String.format(java.util.Locale.FRANCE, "%.2f", v).trimEnd('0').trimEnd(',')

    private fun dayLabel(d: LocalDate): String {
        val today = LocalDate.now()
        return when (d) {
            today -> "aujourd'hui"
            today.plusDays(1) -> "demain"
            else -> d.format(java.time.format.DateTimeFormatter.ofPattern("EEEE d MMMM", java.util.Locale.FRANCE))
        }
    }
}

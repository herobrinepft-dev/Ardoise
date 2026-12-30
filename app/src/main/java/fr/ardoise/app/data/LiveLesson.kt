package fr.ardoise.app.data

import android.app.AlarmManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.SystemClock
import android.view.View
import android.widget.RemoteViews
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import fr.ardoise.app.MainActivity
import fr.ardoise.app.R
import org.json.JSONObject
import java.time.DayOfWeek
import java.time.Duration
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.temporal.TemporalAdjusters
import java.util.Locale

/**
 * "Cours en direct": the current (or upcoming) lesson with a live countdown, shown without
 * opening the app — as an ongoing notification visible on the lock screen (promoted to a
 * Live Update on Android 16+) and as a home screen widget.
 *
 * Everything is computed from the cached timetable, so it works offline and costs no network.
 * An alarm re-runs [update] at each transition (start/end of a lesson) and every few minutes
 * while a lesson is live to move the progress bar; the countdown itself is a system chronometer.
 */
object LiveLesson {
    const val CHANNEL = "live_lesson"
    private const val NID = 7_4242
    const val ACTION_TICK = "fr.ardoise.app.LIVE_TICK"

    /** How long before a lesson the "upcoming" card appears in the notification. */
    private const val LEAD_MINUTES = 30L
    private const val REFRESH_MINUTES = 5L

    private val HM = DateTimeFormatter.ofPattern("HH:mm")
    private val FR = Locale.FRANCE

    data class State(val current: Lesson?, val next: Lesson?, val after: Lesson?)

    // ---------- Data ----------

    private fun lessons(context: Context): List<Lesson> {
        val cache = DiskCache(context)
        val settings = SettingsStore(context)
        val account = cache.get("account")?.first?.let { runCatching { Account.parse(JSONObject(it)) }.getOrNull() } ?: return emptyList()
        val st = account.students.getOrNull(settings.selectedStudent) ?: account.students.firstOrNull() ?: return emptyList()
        val monday = LocalDate.now().with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))
        return listOf(monday, monday.plusWeeks(1)).flatMap { m ->
            cache.get("tt_${st.id}_$m")?.first
                ?.let { runCatching { Lesson.parseList(JSONObject(it)) }.getOrNull() }
                .orEmpty()
        }.filter { !it.cancelled }.distinctBy { it.id + it.start }.sortedBy { it.start }
    }

    fun state(context: Context, now: LocalDateTime = LocalDateTime.now()): State {
        val all = lessons(context)
        val current = all.firstOrNull { !now.isBefore(it.start) && now.isBefore(it.end) }
        val upcoming = all.filter { it.start.isAfter(now) }
        return State(current, upcoming.getOrNull(0), upcoming.getOrNull(1))
    }

    // ---------- Formatting ----------

    fun emoji(subject: String): String {
        val s = subject.lowercase(FR)
        return when {
            "hist" in s || "géo" in s || "geo" in s -> "🌍"
            "math" in s -> "📐"
            "fran" in s || "litt" in s -> "📖"
            "anglais" in s || "lv1" in s && "ang" in s -> "🇬🇧"
            "espagnol" in s -> "🇪🇸"
            "allemand" in s -> "🇩🇪"
            "italien" in s -> "🇮🇹"
            "physique" in s || "chimie" in s -> "🧪"
            "svt" in s || "vie et de la terre" in s || "bio" in s -> "🧬"
            "eps" in s || "sport" in s || "physique et sport" in s -> "⚽"
            "musi" in s -> "🎵"
            "art" in s || "dessin" in s -> "🎨"
            "techno" in s || "nsi" in s || "numérique" in s || "info" in s || "snt" in s -> "💻"
            "philo" in s -> "💭"
            "ses" in s || "éco" in s || "eco" in s -> "📈"
            "latin" in s || "grec" in s -> "🏛️"
            "emc" in s || "civique" in s -> "⚖️"
            "vie de classe" in s -> "🗣️"
            else -> "📚"
        }
    }

    private fun String.cap() = lowercase(FR).replaceFirstChar { it.titlecase(FR) }

    private fun details(l: Lesson): String =
        listOf(l.room, l.teacher, "${l.start.format(HM)}–${l.end.format(HM)}").filter { it.isNotBlank() }.joinToString(" · ")

    private fun millis(t: LocalDateTime) = t.atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()

    private fun progress(l: Lesson, now: LocalDateTime): Int {
        val total = Duration.between(l.start, l.end).seconds.coerceAtLeast(1)
        return (Duration.between(l.start, now).seconds * 1000 / total).toInt().coerceIn(0, 1000)
    }

    private fun dayLabel(d: LocalDate) = when (d) {
        LocalDate.now() -> ""
        LocalDate.now().plusDays(1) -> "Demain "
        else -> d.format(DateTimeFormatter.ofPattern("EEE d ", FR)).cap()
    }

    // ---------- Entry point ----------

    /** Recomputes the state, refreshes the notification and widgets, and schedules the next tick. */
    fun update(context: Context) {
        val ctx = context.applicationContext
        val now = LocalDateTime.now()
        val st = state(ctx, now)
        val enabled = SettingsStore(ctx).load().liveLesson
        runCatching { updateNotification(ctx, st, now, enabled) }
        runCatching { LiveLessonWidget.updateAll(ctx, st, now) }
        schedule(ctx, st, now)
    }

    /** Shows a sample lesson for two minutes so the user can see what it looks like. */
    fun preview(context: Context) {
        val ctx = context.applicationContext
        val now = LocalDateTime.now()
        fun l(name: String, room: String, prof: String, start: LocalDateTime, end: LocalDateTime) =
            Lesson("demo$name", name, "", prof, room, "", start, end, "", false, false, "", false)
        val cur = l("HISTOIRE-GEOGRAPHIE", "C 018", "Mme Bernard", now.minusMinutes(5), now.plusMinutes(50))
        val nxt = l("MATHEMATIQUES", "A 101", "M. Petit", now.plusMinutes(60), now.plusMinutes(115))
        val st = State(cur, nxt, null)
        runCatching { updateNotification(ctx, st, now, true, previewMs = 120_000) }
        runCatching { LiveLessonWidget.updateAll(ctx, st, now) }
        val am = ctx.getSystemService(AlarmManager::class.java)
        am?.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, System.currentTimeMillis() + 125_000, tickIntent(ctx))
    }

    fun stop(context: Context) {
        NotificationManagerCompat.from(context).cancel(NID)
    }

    // ---------- Notification ----------

    private fun createChannel(context: Context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val ch = NotificationChannel(CHANNEL, "Cours en direct", NotificationManager.IMPORTANCE_DEFAULT).apply {
            description = "Cours actuel et temps restant, sur l'écran verrouillé"
            setSound(null, null)
            enableVibration(false)
            setShowBadge(false)
            lockscreenVisibility = android.app.Notification.VISIBILITY_PUBLIC
        }
        context.getSystemService(NotificationManager::class.java).createNotificationChannel(ch)
    }

    private fun openApp(context: Context): PendingIntent {
        val intent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP
            putExtra(Notifier.EXTRA_ROUTE, "tab:AGENDA")
        }
        return PendingIntent.getActivity(context, NID, intent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
    }

    private fun updateNotification(context: Context, st: State, now: LocalDateTime, enabled: Boolean, previewMs: Long? = null) {
        val nm = NotificationManagerCompat.from(context)
        val upcoming = st.next?.takeIf {
            it.start.toLocalDate() == now.toLocalDate() && Duration.between(now, it.start).toMinutes() <= LEAD_MINUTES
        }
        val lesson = st.current ?: upcoming
        if (!enabled || lesson == null || !Notifier.canPost(context)) {
            nm.cancel(NID); return
        }
        createChannel(context)
        val live = lesson === st.current
        val target = if (live) lesson.end else lesson.start
        val title = "${emoji(lesson.subject)}  ${lesson.subject.cap()}"
        val label = if (live) "Se termine dans" else "Commence dans"
        val following = if (live) st.next?.takeIf { it.start.toLocalDate() == now.toLocalDate() } else null
        val text = buildString {
            append(details(lesson))
            if (following != null) append("\nEnsuite : ${following.subject.cap()} à ${following.start.format(HM)}")
        }

        val b = NotificationCompat.Builder(context, CHANNEL)
            .setSmallIcon(R.drawable.ic_notification)
            .setColor(0xFF4F46E5.toInt())
            .setContentTitle(title)
            .setContentText(details(lesson))
            .setSubText(if (live) "En cours" else "Prochain cours")
            .setWhen(millis(target))
            .setShowWhen(true)
            .setUsesChronometer(true)
            .setChronometerCountDown(true)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setCategory(NotificationCompat.CATEGORY_PROGRESS)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setContentIntent(openApp(context))
            .setTimeoutAfter(previewMs ?: (Duration.between(now, target).toMillis() + 60_000).coerceAtLeast(60_000))
            .setProgress(1000, if (live) progress(lesson, now) else 0, false)

        if (Build.VERSION.SDK_INT >= 36) {
            // Android 16 "Live Updates": promoted ongoing notification shown at the top of the
            // lock screen and as a chip in the status bar. Requires a standard (non custom) style.
            b.setStyle(NotificationCompat.BigTextStyle().bigText(text))
            b.extras.putBoolean("android.requestPromotedOngoing", true)
            b.extras.putString(
                "android.shortCriticalText",
                if (live) "${Duration.between(now, lesson.end).toMinutes().coerceAtLeast(1)} min" else lesson.start.format(HM),
            )
        } else {
            // Card in the style of an iOS Live Activity, rendered with RemoteViews.
            b.setStyle(NotificationCompat.DecoratedCustomViewStyle())
            b.setCustomContentView(cardViews(context, lesson, live, null, now, compact = true, layout = R.layout.live_lesson_notification_small))
            b.setCustomBigContentView(cardViews(context, lesson, live, following, now, compact = false))
        }
        try {
            nm.notify(NID, b.build())
        } catch (_: SecurityException) {
        }
    }

    /** The live-activity-like card, shared by the notification and the widget. */
    fun cardViews(
        context: Context,
        lesson: Lesson,
        live: Boolean,
        following: Lesson?,
        now: LocalDateTime,
        compact: Boolean,
        layout: Int = R.layout.live_lesson_notification,
    ): RemoteViews {
        val rv = RemoteViews(context.packageName, layout)
        val target = if (live) lesson.end else lesson.start
        val remaining = Duration.between(now, target).toMillis()
        rv.setTextViewText(R.id.live_emoji, emoji(lesson.subject))
        rv.setTextViewText(R.id.live_subject, lesson.subject.cap())
        rv.setTextViewText(R.id.live_details, details(lesson))
        val sameDay = target.toLocalDate() == now.toLocalDate()
        if (sameDay && remaining > 0) {
            rv.setTextViewText(R.id.live_label, if (live) "Se termine dans" else "Commence dans")
            rv.setChronometer(R.id.live_timer, SystemClock.elapsedRealtime() + remaining, null, true)
            rv.setChronometerCountDown(R.id.live_timer, true)
            rv.setViewVisibility(R.id.live_timer, View.VISIBLE)
            rv.setViewVisibility(R.id.live_when, View.GONE)
        } else {
            rv.setTextViewText(R.id.live_label, "Prochain cours")
            rv.setTextViewText(R.id.live_when, dayLabel(lesson.start.toLocalDate()) + lesson.start.format(HM))
            rv.setViewVisibility(R.id.live_timer, View.GONE)
            rv.setViewVisibility(R.id.live_when, View.VISIBLE)
        }
        rv.setProgressBar(R.id.live_progress, 1000, if (live) progress(lesson, now) else 0, false)
        rv.setViewVisibility(R.id.live_progress, if (live) View.VISIBLE else View.GONE)
        if (!compact && following != null) {
            rv.setTextViewText(R.id.live_next, "Ensuite · ${emoji(following.subject)} ${following.subject.cap()} à ${following.start.format(HM)}${following.room.takeIf { it.isNotBlank() }?.let { " · $it" }.orEmpty()}")
            rv.setViewVisibility(R.id.live_next, View.VISIBLE)
        } else rv.setViewVisibility(R.id.live_next, View.GONE)
        return rv
    }

    // ---------- Scheduling ----------

    private fun tickIntent(context: Context) = PendingIntent.getBroadcast(
        context, 0, Intent(context, LiveLessonReceiver::class.java).setAction(ACTION_TICK),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
    )

    private fun schedule(context: Context, st: State, now: LocalDateTime) {
        val am = context.getSystemService(AlarmManager::class.java) ?: return
        val candidates = buildList {
            st.current?.let { add(it.end); add(now.plusMinutes(REFRESH_MINUTES)) }
            st.next?.let { add(it.start.minusMinutes(LEAD_MINUTES)); add(it.start) }
        }.filter { it.isAfter(now.plusSeconds(5)) }
        val at = candidates.minOrNull()
        val pi = tickIntent(context)
        if (at == null) {
            am.cancel(pi); return
        }
        val ms = millis(at)
        val exact = Build.VERSION.SDK_INT < Build.VERSION_CODES.S || am.canScheduleExactAlarms()
        if (exact) am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, ms, pi)
        else am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, ms, pi)
    }

    fun canScheduleExact(context: Context): Boolean =
        Build.VERSION.SDK_INT < Build.VERSION_CODES.S ||
            context.getSystemService(AlarmManager::class.java).canScheduleExactAlarms()
}

class LiveLessonReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        LiveLesson.update(context)
        if (intent.action != LiveLesson.ACTION_TICK) runCatching { Gift.schedule(context); ChristmasMidnight.schedule(context) }
    }
}

/** Home screen widget showing the current / next lesson with a live countdown. */
class LiveLessonWidget : AppWidgetProvider() {
    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) {
        LiveLesson.update(context)
    }

    override fun onEnabled(context: Context) = LiveLesson.update(context)

    companion object {
        fun updateAll(context: Context, st: LiveLesson.State, now: LocalDateTime) {
            val manager = AppWidgetManager.getInstance(context)
            val ids = manager.getAppWidgetIds(ComponentName(context, LiveLessonWidget::class.java))
            if (ids.isEmpty()) return
            val lesson = st.current ?: st.next
            val rv = if (lesson == null) {
                RemoteViews(context.packageName, R.layout.live_lesson_widget_empty)
            } else {
                val live = lesson === st.current
                val following = if (live) st.next else st.after
                LiveLesson.cardViews(context, lesson, live, following, now, compact = false, layout = R.layout.live_lesson_widget)
            }
            val intent = Intent(context, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP
                putExtra(Notifier.EXTRA_ROUTE, "tab:AGENDA")
            }
            rv.setOnClickPendingIntent(
                R.id.live_root,
                PendingIntent.getActivity(context, 9_001, intent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE),
            )
            manager.updateAppWidget(ids, rv)
        }
    }
}

package fr.ardoise.app.data

import android.app.AlarmManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import fr.ardoise.app.MainActivity
import fr.ardoise.app.R
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONObject
import java.time.LocalDate

/**
 * "Mode révision": a Pomodoro-style focus timer. Work sessions alternate with short breaks;
 * the timer keeps running when the app is closed (an alarm rings at the end, and an ongoing
 * notification shows the countdown on the lock screen). Minutes are counted per day and per
 * subject to show stats and a streak.
 */
object Focus {
    enum class Phase { IDLE, FOCUS, BREAK }

    data class State(
        val phase: Phase = Phase.IDLE,
        val endsAt: Long = 0,          // epoch ms, while running
        val pausedLeft: Long = 0,      // ms left, while paused
        val total: Long = 0,           // length of the current phase, ms
        val subject: String = "",
        val cycle: Int = 0,            // focus sessions completed in this series
    ) {
        val paused get() = phase != Phase.IDLE && pausedLeft > 0
        fun left(now: Long = System.currentTimeMillis()) = if (paused) pausedLeft else (endsAt - now).coerceAtLeast(0)
    }

    val durations = listOf(15, 25, 45, 50)
    const val SHORT_BREAK = 5
    const val LONG_BREAK = 15

    private val _state = MutableStateFlow(State())
    val state = _state.asStateFlow()
    private val _stats = MutableStateFlow<Map<LocalDate, Int>>(emptyMap())
    /** Focus minutes per day. */
    val stats = _stats.asStateFlow()
    private val _subjects = MutableStateFlow<Map<String, Int>>(emptyMap())
    /** Focus minutes per subject (all time). */
    val subjects = _subjects.asStateFlow()

    private fun prefs(ctx: Context) = ctx.applicationContext.getSharedPreferences("focus" + Profiles.suffix(ctx), Context.MODE_PRIVATE)

    fun focusMinutes(ctx: Context) = prefs(ctx).getInt("length", 25)
    fun setFocusMinutes(ctx: Context, m: Int) = prefs(ctx).edit().putInt("length", m).apply()

    fun load(ctx: Context) {
        val p = prefs(ctx)
        _state.value = State(
            Phase.valueOf(p.getString("phase", "IDLE") ?: "IDLE"), p.getLong("ends", 0), p.getLong("paused", 0),
            p.getLong("total", 0), p.getString("subject", "") ?: "", p.getInt("cycle", 0),
        )
        _stats.value = runCatching {
            val o = JSONObject(p.getString("days", "{}") ?: "{}")
            o.keys().asSequence().associate { LocalDate.parse(it) to o.getInt(it) }
        }.getOrDefault(emptyMap())
        _subjects.value = runCatching {
            val o = JSONObject(p.getString("subjects", "{}") ?: "{}")
            o.keys().asSequence().associate { it to o.getInt(it) }
        }.getOrDefault(emptyMap())
        // The phase may have ended while the app was closed.
        tick(ctx)
    }

    private fun save(ctx: Context, s: State) {
        _state.value = s
        prefs(ctx).edit().putString("phase", s.phase.name).putLong("ends", s.endsAt).putLong("paused", s.pausedLeft)
            .putLong("total", s.total).putString("subject", s.subject).putInt("cycle", s.cycle).apply()
        schedule(ctx, s)
        notifyOngoing(ctx, s)
    }

    fun start(ctx: Context, subject: String) {
        val ms = focusMinutes(ctx) * 60_000L
        save(ctx, State(Phase.FOCUS, System.currentTimeMillis() + ms, 0, ms, subject, _state.value.cycle.takeIf { _state.value.phase != Phase.IDLE } ?: 0))
    }

    fun pause(ctx: Context) {
        val s = _state.value
        if (s.phase == Phase.IDLE || s.paused) return
        save(ctx, s.copy(pausedLeft = s.left().coerceAtLeast(1)))
    }

    fun resume(ctx: Context) {
        val s = _state.value
        if (!s.paused) return
        save(ctx, s.copy(endsAt = System.currentTimeMillis() + s.pausedLeft, pausedLeft = 0))
    }

    /** Stops the series; the minutes already spent focusing still count. */
    fun stop(ctx: Context) {
        val s = _state.value
        if (s.phase == Phase.FOCUS) record(ctx, ((s.total - s.left()) / 60_000L).toInt(), s.subject)
        save(ctx, State())
    }

    /** Ends the current phase now and moves on to the next one. */
    fun skip(ctx: Context) {
        val s = _state.value
        if (s.phase == Phase.IDLE) return
        finish(ctx, s, early = true)
    }

    /** Checks whether the running phase is over (called every second by the screen and by the alarm). */
    fun tick(ctx: Context): Boolean {
        val s = _state.value
        if (s.phase == Phase.IDLE || s.paused || s.left() > 0) return false
        finish(ctx, s, early = false)
        return true
    }

    private fun finish(ctx: Context, s: State, early: Boolean) {
        if (s.phase == Phase.FOCUS) {
            val minutes = if (early) ((s.total - s.left()) / 60_000L).toInt() else (s.total / 60_000L).toInt()
            record(ctx, minutes, s.subject)
            val cycle = s.cycle + 1
            val brk = (if (cycle % 4 == 0) LONG_BREAK else SHORT_BREAK) * 60_000L
            save(ctx, s.copy(phase = Phase.BREAK, endsAt = System.currentTimeMillis() + brk, pausedLeft = 0, total = brk, cycle = cycle))
            if (!early) alert(ctx, "☕ Pause bien méritée !", "Session terminée : $minutes min${if (s.subject.isNotBlank()) " de ${s.subject}" else ""}. Reviens dans ${brk / 60_000} min.")
            if ((_stats.value[LocalDate.now()] ?: 0) >= 100) EasterEggs.find(ctx, EasterEggs.Egg.FOCUS)
        } else {
            val ms = focusMinutes(ctx) * 60_000L
            save(ctx, s.copy(phase = Phase.FOCUS, endsAt = System.currentTimeMillis() + ms, pausedLeft = 0, total = ms))
            if (!early) alert(ctx, "📚 C'est reparti !", "La pause est finie, nouvelle session de ${ms / 60_000} min.")
        }
    }

    private fun record(ctx: Context, minutes: Int, subject: String) {
        if (minutes <= 0) return
        val today = LocalDate.now()
        val days = _stats.value.toMutableMap().apply { this[today] = (this[today] ?: 0) + minutes }
            .filterKeys { !it.isBefore(today.minusDays(400)) }
        _stats.value = days
        val key = subject.ifBlank { "Libre" }
        val subj = _subjects.value.toMutableMap().apply { this[key] = (this[key] ?: 0) + minutes }
        _subjects.value = subj
        prefs(ctx).edit()
            .putString("days", JSONObject(days.mapKeys { it.key.toString() }).toString())
            .putString("subjects", JSONObject(subj).toString())
            .apply()
    }

    /** Consecutive days (ending today or yesterday) with at least 10 minutes of focus. */
    fun streak(days: Map<LocalDate, Int>, today: LocalDate = LocalDate.now()): Int {
        var d = if ((days[today] ?: 0) >= 10) today else today.minusDays(1)
        var n = 0
        while ((days[d] ?: 0) >= 10) { n++; d = d.minusDays(1) }
        return n
    }

    // ---------- Alarm & notifications ----------

    private const val CHANNEL = "focus"
    private const val NID_ONGOING = 7_7001
    private const val NID_ALERT = 7_7002
    const val ACTION = "fr.ardoise.app.FOCUS_END"

    private fun pending(ctx: Context) = PendingIntent.getBroadcast(
        ctx, 7701, Intent(ctx, FocusReceiver::class.java).setAction(ACTION),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
    )

    private fun schedule(ctx: Context, s: State) {
        val am = ctx.getSystemService(AlarmManager::class.java) ?: return
        if (s.phase == Phase.IDLE || s.paused) { am.cancel(pending(ctx)); return }
        val exact = Build.VERSION.SDK_INT < Build.VERSION_CODES.S || am.canScheduleExactAlarms()
        if (exact) am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, s.endsAt, pending(ctx))
        else am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, s.endsAt, pending(ctx))
    }

    private fun channel(ctx: Context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        ctx.getSystemService(NotificationManager::class.java).createNotificationChannel(
            NotificationChannel(CHANNEL, "Mode révision", NotificationManager.IMPORTANCE_HIGH).apply {
                description = "Fin des sessions de révision et des pauses"
            },
        )
    }

    private fun openIntent(ctx: Context) = PendingIntent.getActivity(
        ctx, 7702,
        Intent(ctx, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP
            putExtra(Notifier.EXTRA_ROUTE, "focus")
        },
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
    )

    private fun notifyOngoing(ctx: Context, s: State) {
        val nm = NotificationManagerCompat.from(ctx)
        if (s.phase == Phase.IDLE || !Notifier.canPost(ctx)) { nm.cancel(NID_ONGOING); return }
        channel(ctx)
        val title = if (s.phase == Phase.FOCUS) "📚 Révision${if (s.subject.isNotBlank()) " · ${s.subject}" else ""}" else "☕ Pause"
        val b = NotificationCompat.Builder(ctx, CHANNEL)
            .setSmallIcon(R.drawable.ic_notification)
            .setColor(0xFF4F46E5.toInt())
            .setContentTitle(title)
            .setContentIntent(openIntent(ctx))
            .setOngoing(true)
            .setSilent(true)
            .setOnlyAlertOnce(true)
            .setCategory(NotificationCompat.CATEGORY_STOPWATCH)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
        if (s.paused) {
            b.setContentText("En pause · ${(s.pausedLeft / 60_000L) + 1} min restantes")
        } else {
            b.setContentText(if (s.phase == Phase.FOCUS) "Concentre-toi, on te prévient à la fin" else "Détends-toi un peu")
                .setWhen(s.endsAt).setShowWhen(true).setUsesChronometer(true).setChronometerCountDown(true)
                .setTimeoutAfter((s.endsAt - System.currentTimeMillis()).coerceAtLeast(1000))
        }
        try { nm.notify(NID_ONGOING, b.build()) } catch (_: SecurityException) {}
    }

    private fun alert(ctx: Context, title: String, text: String) {
        if (!Notifier.canPost(ctx)) return
        channel(ctx)
        val n = NotificationCompat.Builder(ctx, CHANNEL)
            .setSmallIcon(R.drawable.ic_notification)
            .setColor(0xFF4F46E5.toInt())
            .setContentTitle(title)
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setAutoCancel(true)
            .setContentIntent(openIntent(ctx))
            .build()
        try { NotificationManagerCompat.from(ctx).notify(NID_ALERT, n) } catch (_: SecurityException) {}
    }
}

class FocusReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        Focus.load(context)
    }
}

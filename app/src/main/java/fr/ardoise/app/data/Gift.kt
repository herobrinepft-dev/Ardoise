package fr.ardoise.app.data

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.time.LocalDateTime
import java.time.ZoneId

/**
 * The Christmas Eve gift: every year on 24 December from 15:00, a wrapped present appears on
 * the screen. It has to be tapped several times to open. Opening it unlocks what is inside
 * (see [GiftContent]) for good, on this device, for every profile.
 *
 * An alarm posts a notification at 15:00 so the gift is not missed when the app is closed.
 */
object Gift {
    /** Taps needed to open the present. */
    const val TAPS = 7

    private fun prefs(ctx: Context) = ctx.applicationContext.getSharedPreferences("global", Context.MODE_PRIVATE)

    /** When the gift of the current season appears (24 December, 15:00). */
    fun unlockAt(now: LocalDateTime = LocalDateTime.now()): LocalDateTime {
        val year = if (now.monthValue == 1) now.year - 1 else now.year
        return LocalDateTime.of(year, 12, 24, 15, 0)
    }

    /** The gift waits until the end of the Christmas season (26 December) to be opened. */
    private fun lastDay(now: LocalDateTime) = unlockAt(now).plusDays(2).withHour(23).withMinute(59)

    private fun season(now: LocalDateTime) = unlockAt(now).year

    fun opened(ctx: Context, now: LocalDateTime = LocalDateTime.now()) = prefs(ctx).getBoolean("gift_opened_${season(now)}", false)

    /** True once any gift has been opened: what it unlocked stays available all year. */
    fun everOpened(ctx: Context) = prefs(ctx).all.keys.any { it.startsWith("gift_opened_") }

    private val _ready = MutableStateFlow(false)
    /** True while the wrapped gift should be on screen. */
    val ready = _ready.asStateFlow()

    private val _unlocked = MutableStateFlow(false)
    /** What the gift contains is available (after it was opened once). */
    val unlocked = _unlocked.asStateFlow()

    fun waiting(ctx: Context, now: LocalDateTime = LocalDateTime.now()): Boolean =
        !now.isBefore(unlockAt(now)) && !now.isAfter(lastDay(now)) && !opened(ctx, now)

    /** Re-evaluates the state; call when the app comes to the foreground and every minute. */
    fun refresh(ctx: Context) {
        _ready.value = waiting(ctx)
        _unlocked.value = everOpened(ctx)
    }

    fun markOpened(ctx: Context) {
        prefs(ctx).edit().putBoolean("gift_opened_${season(LocalDateTime.now())}", true).apply()
        _ready.value = false
        _unlocked.value = true
        androidx.core.app.NotificationManagerCompat.from(ctx).cancel(NID)
    }

    // ---------- Alarm + notification ----------

    private const val NID = 24_1215
    const val ACTION = "fr.ardoise.app.GIFT"

    private fun pending(ctx: Context) = PendingIntent.getBroadcast(
        ctx, 2412, Intent(ctx, GiftReceiver::class.java).setAction(ACTION),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
    )

    /** Schedules the 15:00 alarm of the coming 24 December (no-op once it is past). */
    fun schedule(ctx: Context) {
        val am = ctx.getSystemService(AlarmManager::class.java) ?: return
        val now = LocalDateTime.now()
        var at = unlockAt(now)
        if (!at.isAfter(now)) at = LocalDateTime.of(at.year + 1, 12, 24, 15, 0)
        val ms = at.atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
        val exact = Build.VERSION.SDK_INT < Build.VERSION_CODES.S || am.canScheduleExactAlarms()
        if (exact) am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, ms, pending(ctx))
        else am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, ms, pending(ctx))
    }

    fun onAlarm(ctx: Context) {
        refresh(ctx)
        if (waiting(ctx)) {
            Notifier.createChannels(ctx)
            Notifier.post(
                ctx, Notifier.Channel.SURPRISES, NID,
                "🎁 Un cadeau t'attend !",
                "Quelque chose vient d'apparaître dans Ardoise. Ouvre l'application pour le découvrir…",
                "tab:HOME",
            )
        }
        schedule(ctx)
    }
}

class GiftReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        Gift.onAlarm(context)
    }
}

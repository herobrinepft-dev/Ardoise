package fr.ardoise.app.data

import android.app.AlarmManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import fr.ardoise.app.NoelActivity
import fr.ardoise.app.R
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.Month
import java.time.ZoneId

/**
 * Christmas midnight: on 25 December at 00:00 sharp, Ardoise opens by itself and wishes a
 * merry Christmas with a big animation ([NoelActivity]).
 *
 * An exact alarm fires at midnight. The animation is then started directly when Android allows
 * it ("display over other apps"), and through a full-screen notification otherwise (it lights
 * up a locked phone). If the phone was off, it plays the first time the app is opened on the 25th.
 * Once per year, device-wide.
 */
object ChristmasMidnight {
    private const val NID = 25_0000
    private const val CHANNEL = "noel"
    const val ACTION = "fr.ardoise.app.NOEL"

    private fun prefs(ctx: Context) = ctx.applicationContext.getSharedPreferences("global", Context.MODE_PRIVATE)

    /** The coming (or current) Christmas midnight. */
    fun nextMidnight(now: LocalDateTime = LocalDateTime.now()): LocalDateTime {
        val thisYear = LocalDateTime.of(now.year, 12, 25, 0, 0)
        return if (now.isBefore(thisYear)) thisYear else thisYear.plusYears(1)
    }

    fun isChristmasDay(d: LocalDate = LocalDate.now()) = d.month == Month.DECEMBER && d.dayOfMonth == 25

    fun shown(ctx: Context, year: Int = LocalDate.now().year) = prefs(ctx).getBoolean("noel_shown_$year", false)

    fun markShown(ctx: Context) {
        prefs(ctx).edit().putBoolean("noel_shown_${LocalDate.now().year}", true).apply()
        NotificationManagerCompat.from(ctx).cancel(NID)
    }

    /** True on 25 December while the animation has not been seen yet. */
    fun due(ctx: Context) = isChristmasDay() && !shown(ctx)

    // ---------- Alarm ----------

    private fun pending(ctx: Context) = PendingIntent.getBroadcast(
        ctx, 2500, Intent(ctx, NoelReceiver::class.java).setAction(ACTION),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
    )

    fun schedule(ctx: Context) {
        val am = ctx.getSystemService(AlarmManager::class.java) ?: return
        val ms = nextMidnight().atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
        val exact = Build.VERSION.SDK_INT < Build.VERSION_CODES.S || am.canScheduleExactAlarms()
        if (exact) am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, ms, pending(ctx))
        else am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, ms, pending(ctx))
    }

    fun onAlarm(ctx: Context) {
        // An alarm may arrive a few seconds early or late: accept 23:59 on the 24th too.
        val now = LocalDateTime.now()
        val nearMidnight = isChristmasDay(now.toLocalDate()) ||
            (now.monthValue == 12 && now.dayOfMonth == 24 && now.hour == 23 && now.minute >= 59)
        if (nearMidnight && !shown(ctx, now.year)) {
            launch(ctx)
            notifyFullScreen(ctx)
        }
        schedule(ctx)
    }

    /** Starts the animation. Silently ignored by Android when the app may not open from the background. */
    fun launch(ctx: Context, preview: Boolean = false) {
        runCatching { ctx.startActivity(intent(ctx, preview)) }
    }

    fun intent(ctx: Context, preview: Boolean = false) = Intent(ctx, NoelActivity::class.java)
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        .putExtra(NoelActivity.EXTRA_PREVIEW, preview)

    private fun notifyFullScreen(ctx: Context) {
        if (!Notifier.canPost(ctx)) return
        val nm = ctx.getSystemService(NotificationManager::class.java)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            nm.createNotificationChannel(
                NotificationChannel(CHANNEL, "Minuit de Noël", NotificationManager.IMPORTANCE_HIGH).apply {
                    description = "Le message « Joyeux Noël » à minuit pile, le 25 décembre"
                },
            )
        }
        val pi = PendingIntent.getActivity(ctx, NID, intent(ctx), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        val n = NotificationCompat.Builder(ctx, CHANNEL)
            .setSmallIcon(R.drawable.ic_notification)
            .setColor(0xFFB91C3C.toInt())
            .setContentTitle("🎄 Joyeux Noël !")
            .setContentText("Il est minuit pile… Ardoise a une surprise pour toi 🎅")
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setCategory(NotificationCompat.CATEGORY_EVENT)
            .setContentIntent(pi)
            .setFullScreenIntent(pi, true)
            .setAutoCancel(true)
            .setTimeoutAfter(6 * 60 * 60 * 1000L)
            .build()
        try { NotificationManagerCompat.from(ctx).notify(NID, n) } catch (_: SecurityException) {}
    }

    // ---------- Permissions for opening by itself ----------

    /** "Display over other apps": lets the alarm open the animation while another app is in use. */
    fun canOpenByItself(ctx: Context) = Build.VERSION.SDK_INT < Build.VERSION_CODES.M || Settings.canDrawOverlays(ctx)

    /** Full-screen notifications (Android 14+ may restrict them): light up a locked phone. */
    fun canFullScreen(ctx: Context): Boolean =
        Build.VERSION.SDK_INT < 34 || ctx.getSystemService(NotificationManager::class.java).canUseFullScreenIntent()

    fun missingPermission(ctx: Context) = !canOpenByItself(ctx) || !canFullScreen(ctx) || !Notifier.canPost(ctx)

    private val isXiaomi get() = Build.MANUFACTURER.equals("Xiaomi", true) || Build.BRAND.lowercase() in setOf("xiaomi", "redmi", "poco")

    /** Opens the settings page for the first missing permission. */
    fun openSettings(ctx: Context) {
        val pkg = ctx.packageName
        val candidates = buildList {
            if (!canOpenByItself(ctx)) {
                // On Xiaomi phones, "pop-up windows while running in the background" is on the app's permission page.
                if (isXiaomi) add(Intent("miui.intent.action.APP_PERM_EDITOR").putExtra("extra_pkgname", pkg))
                add(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$pkg")))
            } else if (!canFullScreen(ctx) && Build.VERSION.SDK_INT >= 34) {
                add(Intent(Settings.ACTION_MANAGE_APP_USE_FULL_SCREEN_INTENT, Uri.parse("package:$pkg")))
            }
            add(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$pkg")))
        }
        for (i in candidates) {
            if (runCatching { ctx.startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }.isSuccess) return
        }
    }

    /** The invitation is offered once, in December before Christmas. */
    fun shouldInvite(ctx: Context, d: LocalDate = LocalDate.now()) =
        d.month == Month.DECEMBER && d.dayOfMonth in 1..24 && !prefs(ctx).getBoolean("noel_invite_${d.year}", false) && missingPermission(ctx)

    fun dismissInvite(ctx: Context) {
        prefs(ctx).edit().putBoolean("noel_invite_${LocalDate.now().year}", true).apply()
    }
}

class NoelReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        ChristmasMidnight.onAlarm(context)
    }
}

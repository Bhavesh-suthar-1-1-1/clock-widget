package com.app.dialclock

import android.app.AlarmManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import java.util.Calendar

/**
 * UpdateNotifier — "Update notifications" toggle (v3.15, Atmo-style).
 *
 * When on, a daily 9 AM alarm runs UpdateCheck in the background and posts
 * a notification when a newer release exists. Tapping the notification
 * opens the app, whose launch check shows the update dialog. Turning the
 * toggle off cancels the alarm. A boot receiver re-schedules it after a
 * reboot. Beta toggle is read from the same prefs by the check itself.
 */
object UpdateNotifier {
    private const val PREFS = "dial_prefs"
    private const val KEY_NOTIF = "update_notif_on"
    private const val KEY_BETA = "update_beta"
    private const val KEY_HIDDEN = "hidden_update"
    private const val CHANNEL_ID = "dial_updates"
    private const val REQUEST_CODE = 9401
    private const val NOTIF_ID = 9402

    fun isOn(ctx: Context) = prefs(ctx).getBoolean(KEY_NOTIF, false)
    fun isBeta(ctx: Context) = prefs(ctx).getBoolean(KEY_BETA, false)
    fun setBeta(ctx: Context, on: Boolean) {
        prefs(ctx).edit().putBoolean(KEY_BETA, on).apply()
    }

    fun hiddenVersion(ctx: Context): String? = prefs(ctx).getString(KEY_HIDDEN, null)
    fun hideVersion(ctx: Context, version: String) {
        prefs(ctx).edit().putString(KEY_HIDDEN, version).apply()
    }

    private fun prefs(ctx: Context) =
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun setEnabled(ctx: Context, on: Boolean) {
        prefs(ctx).edit().putBoolean(KEY_NOTIF, on).apply()
        if (on) schedule(ctx) else cancel(ctx)
    }

    fun schedule(ctx: Context) {
        val am = ctx.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        am.setInexactRepeating(
            AlarmManager.RTC_WAKEUP,
            nextNineAm(),
            AlarmManager.INTERVAL_DAY,
            checkPendingIntent(ctx)
        )
    }

    fun cancel(ctx: Context) {
        val am = ctx.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        am.cancel(checkPendingIntent(ctx))
    }

    private fun checkPendingIntent(ctx: Context): PendingIntent {
        val intent = Intent(ctx, UpdateCheckReceiver::class.java)
        return PendingIntent.getBroadcast(
            ctx, REQUEST_CODE, intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    private fun nextNineAm(): Long {
        val c = Calendar.getInstance()
        c.set(Calendar.HOUR_OF_DAY, 9)
        c.set(Calendar.MINUTE, 0)
        c.set(Calendar.SECOND, 0)
        c.set(Calendar.MILLISECOND, 0)
        if (c.timeInMillis <= System.currentTimeMillis()) c.add(Calendar.DAY_OF_YEAR, 1)
        return c.timeInMillis
    }

    fun postUpdateNotification(ctx: Context, release: UpdateCheck.Release) {
        val nm = ctx.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            nm.createNotificationChannel(
                NotificationChannel(
                    CHANNEL_ID, "App updates", NotificationManager.IMPORTANCE_DEFAULT
                )
            )
        }
        val open = Intent(ctx, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val pi = PendingIntent.getActivity(
            ctx, REQUEST_CODE, open,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val notif = Notification.Builder(ctx, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.stat_sys_download)
            .setContentTitle("Dial update available")
            .setContentText("Version ${release.version} is out — tap to update.")
            .setContentIntent(pi)
            .setAutoCancel(true)
            .build()
        try {
            nm.notify(NOTIF_ID, notif)
        } catch (_: SecurityException) {
            // Notification permission not granted — the in-app dialog on next
            // launch still catches it.
        }
    }
}

/** Daily alarm target: check GitHub, notify only when a newer release exists. */
class UpdateCheckReceiver : BroadcastReceiver() {
    override fun onReceive(ctx: Context, intent: Intent) {
        val pending = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                val rel = UpdateCheck.check(ctx, UpdateNotifier.isBeta(ctx))
                if (rel != null && UpdateNotifier.hiddenVersion(ctx) != rel.version) {
                    UpdateNotifier.postUpdateNotification(ctx, rel)
                }
            } catch (_: Exception) {
            } finally {
                pending.finish()
            }
        }
    }
}

/** Re-schedule the daily update check after a reboot, if notifications are on. */
class UpdateBootReceiver : BroadcastReceiver() {
    override fun onReceive(ctx: Context, intent: Intent) {
        if (intent.action == Intent.ACTION_BOOT_COMPLETED && UpdateNotifier.isOn(ctx)) {
            UpdateNotifier.schedule(ctx)
        }
    }
}

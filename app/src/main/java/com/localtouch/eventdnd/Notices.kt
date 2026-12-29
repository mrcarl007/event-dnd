package com.localtouch.eventdnd

import android.Manifest.permission.POST_NOTIFICATIONS
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager.PERMISSION_GRANTED

/**
 * Silent notifications for when this app turns DND on and off, so that other automation, such as
 * Samsung's Routines, can react to them. Routines match on the titles, so don't reword them.
 */
object Notices {
    const val STARTED = "Event DND started"
    const val ENDED = "Event DND ended"

    private const val CHANNEL = "events"
    private const val STARTED_ID = 1
    private const val ENDED_ID = 2
    private const val ENDED_SHOWN_MS = 10 * 60 * 1000L

    fun hasPermission(context: Context) =
        context.checkSelfPermission(POST_NOTIFICATIONS) == PERMISSION_GRANTED

    /** Posts only when DND has changed since last time. Follows DND turned off by hand too. */
    fun update(context: Context) {
        val prefs = Prefs.of(context)
        val manager = context.getSystemService(NotificationManager::class.java)
        val wanted = prefs.getBoolean(Prefs.NOTICES_ENABLED, false) && hasPermission(context)
        val shown = prefs.getBoolean(Prefs.NOTICE_SHOWN, false)
        if (!wanted) {
            if (shown) {
                manager.cancel(STARTED_ID)
                prefs.edit().putBoolean(Prefs.NOTICE_SHOWN, false).apply()
            }
            return
        }
        val on = DndRule(context).isOn
        if (on == shown) return
        prefs.edit().putBoolean(Prefs.NOTICE_SHOWN, on).apply()

        // Not marked silent: that could hide it from automation. The channel has no sound instead.
        manager.createNotificationChannel(
            NotificationChannel(CHANNEL, "Event start and end", NotificationManager.IMPORTANCE_DEFAULT)
                .apply { setSound(null, null) }
        )
        manager.cancel(if (on) ENDED_ID else STARTED_ID)
        if (on) {
            manager.notify(STARTED_ID, build(context, STARTED).setOngoing(true).build())
        } else {
            manager.notify(ENDED_ID, build(context, ENDED).setTimeoutAfter(ENDED_SHOWN_MS).build())
        }
    }

    /** A restart clears notifications, so post again if an event is still on. */
    fun onRestart(context: Context) =
        Prefs.of(context).edit().putBoolean(Prefs.NOTICE_SHOWN, false).apply()

    private fun build(context: Context, title: String) = Notification.Builder(context, CHANNEL)
        .setSmallIcon(R.drawable.ic_foreground)
        .setContentTitle(title)
        .setAutoCancel(true)
        .setContentIntent(
            PendingIntent.getActivity(
                context, 0, Intent(context, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE
            )
        )
}

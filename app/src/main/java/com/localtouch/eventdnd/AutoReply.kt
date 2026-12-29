package com.localtouch.eventdnd

import android.Manifest.permission.READ_CALL_LOG
import android.Manifest.permission.READ_CONTACTS
import android.Manifest.permission.READ_PHONE_STATE
import android.Manifest.permission.SEND_SMS
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.content.pm.PackageManager.PERMISSION_GRANTED
import android.net.Uri
import android.provider.ContactsContract.PhoneLookup
import android.telephony.SmsManager
import android.telephony.SubscriptionManager
import android.text.format.DateFormat
import java.util.Date

/**
 * Texts a contact back when their call isn't answered while this app has DND on.
 * Each person gets at most one text per event.
 */
object AutoReply {
    const val DEFAULT_MESSAGE = "Hey, I'm in a meeting. I'll call you back soon."

    // READ_CALL_LOG is only for the caller's number: Android withholds it otherwise.
    val PERMISSIONS = arrayOf(READ_PHONE_STATE, READ_CALL_LOG, READ_CONTACTS, SEND_SMS)

    /** A call that never reported its end is forgotten after this long. */
    private const val MAX_RING_MS = 5 * 60 * 1000L

    private const val RINGING_NUMBER = "ringing_number"
    private const val RINGING_SINCE = "ringing_since"
    private const val EVENT_END = "event_end"
    private const val LAST_RESULT = "last_result"
    private const val TEXTED = "texted:"

    fun hasPermissions(context: Context) =
        PERMISSIONS.all { context.checkSelfPermission(it) == PERMISSION_GRANTED }

    fun message(context: Context): String =
        Prefs.of(context).getString(Prefs.REPLY_MESSAGE, null)?.trim().orEmpty()
            .ifEmpty { DEFAULT_MESSAGE }

    fun lastResult(context: Context): String? = state(context).getString(LAST_RESULT, null)

    fun onRinging(context: Context, number: String, now: Long = System.currentTimeMillis()) {
        val eventEnd = if (isOn(context)) currentEventEnd(context, now) else null
        if (eventEnd == null) return forgetCall(context)
        state(context).edit()
            .putString(RINGING_NUMBER, number)
            .putLong(RINGING_SINCE, now)
            .putLong(EVENT_END, eventEnd)
            .apply()
    }

    fun onAnswered(context: Context) = forgetCall(context)

    /** The phone went quiet. If a call is still remembered, nobody answered it. */
    fun onIdle(context: Context, now: Long = System.currentTimeMillis()) {
        val state = state(context)
        val number = state.getString(RINGING_NUMBER, null) ?: return
        val since = state.getLong(RINGING_SINCE, 0)
        val eventEnd = state.getLong(EVENT_END, 0)
        forgetCall(context)
        if (now - since !in 0..MAX_RING_MS || !isOn(context)) return

        val caller = findContact(context, number) ?: return
        forgetFinishedEvents(state, now)
        if (state.contains(TEXTED + caller.key)) return
        // Remember first, so that a crash can't lead to a second text.
        state.edit().putLong(TEXTED + caller.key, eventEnd).apply()
        send(context, number, caller.name, now)
    }

    fun onSendFailed(context: Context, name: String) =
        record(context, "Couldn't text $name", System.currentTimeMillis())

    private fun isOn(context: Context): Boolean {
        val prefs = Prefs.of(context)
        return prefs.getBoolean(Prefs.ENABLED, false) &&
            prefs.getBoolean(Prefs.REPLY_ENABLED, false) &&
            hasPermissions(context) &&
            Syncer.hasCalendarAccess(context)
    }

    /** Null unless an event is on and DND really is active, so turning DND off by hand stops texts. */
    private fun currentEventEnd(context: Context, now: Long): Long? {
        if (!DndRule(context).isActive) return null
        return CalendarReader.read(context, now)?.let { Planner.plan(it, now).current?.end }
    }

    private data class Caller(val key: String, val name: String)

    private fun findContact(context: Context, number: String): Caller? {
        val uri = Uri.withAppendedPath(PhoneLookup.CONTENT_FILTER_URI, Uri.encode(number))
        val columns = arrayOf(PhoneLookup.LOOKUP_KEY, PhoneLookup.DISPLAY_NAME)
        return context.contentResolver.query(uri, columns, null, null, null)?.use { c ->
            if (c.moveToFirst()) Caller(c.getString(0), c.getString(1) ?: number) else null
        }
    }

    private fun send(context: Context, number: String, name: String, now: Long) {
        val failed = PendingIntent.getBroadcast(
            context, name.hashCode(),
            Intent(context, CallReceiver::class.java)
                .setAction(CallReceiver.ACTION_SENT)
                .putExtra(CallReceiver.EXTRA_NAME, name),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        record(context, "Texted $name", now)
        try {
            val sms = context.getSystemService(SmsManager::class.java).createForSubscriptionId(textingSim())
            val parts = sms.divideMessage(message(context))
            sms.sendMultipartTextMessage(
                number, null, parts, ArrayList(parts.map { failed }), null,
            )
        } catch (_: RuntimeException) { // for example, no SIM or texting switched off
            record(context, "Couldn't text $name", now)
        }
    }

    /** The SIM chosen for texts, or the phone's main one if it is set to ask every time. */
    private fun textingSim(): Int {
        val chosen = SubscriptionManager.getDefaultSmsSubscriptionId()
        return if (SubscriptionManager.isValidSubscriptionId(chosen)) chosen
        else SubscriptionManager.getDefaultSubscriptionId()
    }

    private fun record(context: Context, result: String, at: Long) {
        val time = DateFormat.getTimeFormat(context).format(Date(at))
        val day = DateFormat.getDateFormat(context).format(Date(at))
        state(context).edit().putString(LAST_RESULT, "$result, $day at $time").apply()
    }

    private fun forgetCall(context: Context) = state(context).edit()
        .remove(RINGING_NUMBER).remove(RINGING_SINCE).remove(EVENT_END).apply()

    private fun forgetFinishedEvents(state: SharedPreferences, now: Long) {
        val edit = state.edit()
        state.all.forEach { (key, end) ->
            if (key.startsWith(TEXTED) && (end as Long) <= now) edit.remove(key)
        }
        edit.apply()
    }

    private fun state(context: Context): SharedPreferences =
        context.getSharedPreferences("auto_reply", Context.MODE_PRIVATE)
}

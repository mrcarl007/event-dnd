package com.localtouch.eventdnd

import android.Manifest.permission.READ_CALENDAR
import android.app.Application
import android.app.NotificationManager
import android.content.ContentProvider
import android.content.ContentValues
import android.content.Intent
import android.database.Cursor
import android.database.MatrixCursor
import android.net.Uri
import android.provider.CalendarContract
import android.provider.ContactsContract
import android.service.notification.Condition
import android.telephony.SmsManager
import android.telephony.TelephonyManager
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.Implementation
import org.robolectric.annotation.Implements
import org.robolectric.shadows.ShadowNotificationManager
import org.robolectric.shadows.ShadowSubscriptionManager

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], shadows = [ShadowRuleState::class])
class AutoReplyTest {
    private val app: Application = RuntimeEnvironment.getApplication()
    private val manager = app.getSystemService(NotificationManager::class.java)
    private val sms = shadowOf(app.getSystemService(SmsManager::class.java).createForSubscriptionId(1))
    private val now = System.currentTimeMillis()
    private val minute = 60_000L
    private val ann = "+15550100"

    @Before fun setUp() {
        ShadowSubscriptionManager.setDefaultSmsSubscriptionId(1)
        FakeCalendar.rows = listOf(listOf("Meeting", now - minute, now + 30 * minute, 0, 0, 1, 1))
        FakeContacts.people = mapOf(ann to "Ann", "+15550101" to "Bob")
        Robolectric.buildContentProvider(FakeCalendar::class.java).create(CalendarContract.AUTHORITY)
        Robolectric.buildContentProvider(FakeContacts::class.java).create(ContactsContract.AUTHORITY)
        shadowOf(app).grantPermissions(READ_CALENDAR, *AutoReply.PERMISSIONS)
        shadowOf(manager).setNotificationPolicyAccessGranted(true)
        Prefs.of(app).edit()
            .putBoolean(Prefs.ENABLED, true).putBoolean(Prefs.REPLY_ENABLED, true).commit()
        Syncer.sync(app, now)
        manager.setInterruptionFilter(NotificationManager.INTERRUPTION_FILTER_PRIORITY)
    }

    private fun phone(state: String, number: String? = null) = CallReceiver().onReceive(
        app,
        Intent(TelephonyManager.ACTION_PHONE_STATE_CHANGED)
            .putExtra(TelephonyManager.EXTRA_STATE, state)
            .apply { if (number != null) putExtra(TelephonyManager.EXTRA_INCOMING_NUMBER, number) },
    )

    /** Android sends each state twice: once with the number and once without. */
    private fun ring(number: String?) {
        phone(TelephonyManager.EXTRA_STATE_RINGING)
        phone(TelephonyManager.EXTRA_STATE_RINGING, number)
    }

    private fun hangUp() = repeat(2) { phone(TelephonyManager.EXTRA_STATE_IDLE) }
    private fun miss(number: String?) { ring(number); hangUp() }
    private fun textedTo(): String? = sms.lastSentMultipartTextMessageParams?.destinationAddress

    @Test fun `texts a contact whose call is missed`() {
        ring(ann)
        assertNull("not while it is still ringing", textedTo())
        hangUp()
        assertEquals(ann, textedTo())
        assertEquals(
            AutoReply.DEFAULT_MESSAGE, sms.lastSentMultipartTextMessageParams.parts.joinToString("")
        )
        assertTrue(AutoReply.lastResult(app)!!.startsWith("Texted Ann"))
    }

    @Test fun `uses the main SIM when none is chosen for texts`() {
        ShadowSubscriptionManager.setDefaultSmsSubscriptionId(-1)
        ShadowSubscriptionManager.setDefaultSubscriptionId(1)
        miss(ann)
        assertEquals(ann, textedTo())
    }

    @Test fun `texts each person once per event`() {
        miss(ann)
        sms.clearLastSentMultipartTextMessageParams()
        miss(ann)
        assertNull(textedTo())
        miss("+15550101")
        assertEquals("+15550101", textedTo())
    }

    @Test fun `texts the same person again in a later event`() {
        miss(ann)
        sms.clearLastSentMultipartTextMessageParams()
        val later = now + 60 * minute
        FakeCalendar.rows = listOf(listOf("Later", later, later + 30 * minute, 0, 0, 1, 1))
        AutoReply.onRinging(app, ann, later + minute)
        AutoReply.onIdle(app, later + minute + 20_000)
        assertEquals(ann, textedTo())
    }

    @Test fun `does not text when the call is answered`() {
        ring(ann)
        phone(TelephonyManager.EXTRA_STATE_OFFHOOK, ann)
        hangUp()
        assertNull(textedTo())
    }

    @Test fun `does not text strangers or hidden numbers`() {
        miss("+15559999")
        miss(null)
        assertNull(textedTo())
    }

    @Test fun `does not text when only this app's DND was turned off by hand`() {
        ShadowRuleState.state = Condition.STATE_FALSE
        miss(ann)
        assertNull(textedTo())
    }

    @Test fun `does not text when DND was turned off by hand`() {
        manager.setInterruptionFilter(NotificationManager.INTERRUPTION_FILTER_ALL)
        miss(ann)
        assertNull(textedTo())
    }

    @Test fun `does not text when no event is on`() {
        FakeCalendar.rows = emptyList()
        miss(ann)
        assertNull(textedTo())
    }

    @Test fun `does not text when switched off or not allowed`() {
        Prefs.of(app).edit().putBoolean(Prefs.REPLY_ENABLED, false).commit()
        miss(ann)
        Prefs.of(app).edit().putBoolean(Prefs.REPLY_ENABLED, true).commit()
        shadowOf(app).denyPermissions(android.Manifest.permission.SEND_SMS)
        miss(ann)
        assertNull(textedTo())
    }

    @Test fun `forgets a call that never reported its end`() {
        AutoReply.onRinging(app, ann, now)
        AutoReply.onIdle(app, now + 10 * minute)
        assertNull(textedTo())
    }

    @Test fun `uses the edited message, or the default if it is blank`() {
        Prefs.of(app).edit().putString(Prefs.REPLY_MESSAGE, " Teaching now ").commit()
        assertEquals("Teaching now", AutoReply.message(app))
        Prefs.of(app).edit().putString(Prefs.REPLY_MESSAGE, " ").commit()
        assertEquals(AutoReply.DEFAULT_MESSAGE, AutoReply.message(app))
    }

    @Test fun `says so when a text fails`() {
        AutoReply.onSendFailed(app, "Ann")
        assertTrue(AutoReply.lastResult(app)!!.startsWith("Couldn't text Ann"))
    }

    @Test fun `opening and leaving the main screen keeps the message`() {
        Robolectric.buildActivity(MainActivity::class.java).setup().pause()
        assertEquals(AutoReply.DEFAULT_MESSAGE, AutoReply.message(app))
    }
}

/** Robolectric doesn't remember whether a DND rule is on, so this does. */
@Implements(NotificationManager::class)
class ShadowRuleState : ShadowNotificationManager() {
    @Implementation fun setAutomaticZenRuleState(id: String, condition: Condition) {
        state = condition.state
    }

    @Implementation fun getAutomaticZenRuleState(id: String): Int = state

    companion object { var state = Condition.STATE_FALSE }
}

class FakeContacts : ContentProvider() {
    override fun onCreate() = true
    override fun query(
        uri: Uri, projection: Array<String>?, selection: String?, args: Array<String>?, sort: String?,
    ): Cursor = MatrixCursor(projection!!).apply {
        people[uri.lastPathSegment]?.let { addRow(listOf("key-$it", it)) }
    }

    override fun getType(uri: Uri): String? = null
    override fun insert(uri: Uri, values: ContentValues?): Uri? = null
    override fun delete(uri: Uri, selection: String?, args: Array<String>?) = 0
    override fun update(uri: Uri, v: ContentValues?, s: String?, a: Array<String>?) = 0

    companion object { var people: Map<String, String> = emptyMap() }
}

package com.localtouch.eventdnd

import android.Manifest.permission.POST_NOTIFICATIONS
import android.Manifest.permission.READ_CALENDAR
import android.app.Application
import android.app.Notification
import android.app.NotificationManager
import android.content.Intent
import android.provider.CalendarContract
import android.service.notification.Condition
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], shadows = [ShadowRuleState::class])
class NoticesTest {
    private val app: Application = RuntimeEnvironment.getApplication()
    private val manager = app.getSystemService(NotificationManager::class.java)
    private val now = System.currentTimeMillis()

    @Before fun setUp() {
        ShadowRuleState.state = Condition.STATE_FALSE
        FakeCalendar.rows = listOf(listOf("Private title", now, now + 5000, 0, 0, 1, 1))
        Robolectric.buildContentProvider(FakeCalendar::class.java).create(CalendarContract.AUTHORITY)
        shadowOf(app).grantPermissions(READ_CALENDAR, POST_NOTIFICATIONS)
        shadowOf(manager).setNotificationPolicyAccessGranted(true)
        Prefs.of(app).edit()
            .putBoolean(Prefs.ENABLED, true).putBoolean(Prefs.NOTICES_ENABLED, true).commit()
    }

    private fun titles() = shadowOf(manager).allNotifications
        .map { it.extras.getString(Notification.EXTRA_TITLE) }

    private fun receive(action: String) = SyncReceiver().onReceive(app, Intent(action))

    @Test fun `announces the start and the end`() {
        Syncer.sync(app, now - 1000)
        assertEquals(emptyList<String>(), titles())
        Syncer.sync(app, now)
        assertEquals(listOf(Notices.STARTED), titles())
        Syncer.sync(app, now + 5000)
        assertEquals(listOf(Notices.ENDED), titles())
    }

    @Test fun `does not post again while nothing changes`() {
        Syncer.sync(app, now)
        manager.cancelAll()
        Syncer.sync(app, now + 1000)
        assertEquals(emptyList<String>(), titles())
    }

    @Test fun `announces the end when DND is turned off by hand`() {
        Syncer.sync(app, now)
        ShadowRuleState.state = Condition.STATE_FALSE
        receive(NotificationManager.ACTION_AUTOMATIC_ZEN_RULE_STATUS_CHANGED)
        assertEquals(listOf(Notices.ENDED), titles())
        assertEquals("DND stays off", Condition.STATE_FALSE, ShadowRuleState.state)
    }

    @Test fun `posts again after a restart during an event`() {
        Syncer.sync(app, now)
        manager.cancelAll()
        receive(Intent.ACTION_BOOT_COMPLETED)
        assertEquals(listOf(Notices.STARTED), titles())
    }

    @Test fun `stays quiet when switched off or not allowed`() {
        Prefs.of(app).edit().putBoolean(Prefs.NOTICES_ENABLED, false).commit()
        Syncer.sync(app, now)
        assertEquals(emptyList<String>(), titles())
        Prefs.of(app).edit().putBoolean(Prefs.NOTICES_ENABLED, true).commit()
        shadowOf(app).denyPermissions(POST_NOTIFICATIONS)
        Syncer.sync(app, now)
        assertEquals(emptyList<String>(), titles())
    }
}

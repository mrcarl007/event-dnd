package com.localtouch.eventdnd

import android.Manifest.permission.POST_NOTIFICATIONS
import android.Manifest.permission.READ_CALENDAR
import android.annotation.SuppressLint
import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.os.PowerManager
import android.text.InputType
import android.provider.Settings
import android.text.format.DateUtils
import android.view.View
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Switch
import android.widget.TextView
import android.widget.Toast
import kotlin.concurrent.thread

class MainActivity : Activity() {
    private lateinit var updateButton: Button
    private lateinit var status: TextView
    private lateinit var calendarButton: Button
    private lateinit var dndButton: Button
    private lateinit var batteryButton: Button
    private lateinit var noticesButton: Button
    private lateinit var replyMessage: EditText
    private lateinit var replyButton: Button
    private lateinit var replyStatus: TextView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val pad = (24 * resources.displayMetrics.density).toInt()
        val column = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(pad, pad, pad, pad)
        }

        column.addView(TextView(this).apply {
            setText(R.string.app_name)
            textSize = 28f
        })
        updateButton = Button(this).apply { visibility = View.GONE }
        column.addView(updateButton)
        @SuppressLint("UseSwitchCompatOrMaterialCode")
        val toggle = Switch(this).apply {
            text = "Turn on DND during events"
            textSize = 18f
            setPadding(0, pad, 0, pad)
            isChecked = Prefs.of(context).getBoolean(Prefs.ENABLED, false)
            setOnCheckedChangeListener { _, on ->
                Prefs.of(context).edit().putBoolean(Prefs.ENABLED, on).apply()
                refresh()
            }
        }
        column.addView(toggle)
        status = TextView(this).apply {
            textSize = 16f
            setPadding(0, 0, 0, pad)
        }
        column.addView(status)

        fun button(label: String, onClick: () -> Unit) = Button(this).apply {
            text = label
            setOnClickListener { onClick() }
            column.addView(this)
        }
        calendarButton = button("Allow calendar access") { requestCalendar() }
        dndButton = button("Allow Do Not Disturb access") {
            startActivity(Intent(Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS))
        }
        batteryButton = button("Allow running in the background") { requestBattery() }

        @SuppressLint("UseSwitchCompatOrMaterialCode")
        val noticesToggle = Switch(this).apply {
            text = "Show a notification when DND starts and ends (for Samsung Routines)"
            textSize = 18f
            setPadding(0, pad, 0, pad / 2)
            isChecked = Prefs.of(context).getBoolean(Prefs.NOTICES_ENABLED, false)
            setOnCheckedChangeListener { _, on ->
                Prefs.of(context).edit().putBoolean(Prefs.NOTICES_ENABLED, on).apply()
                refresh()
                if (on && !Notices.hasPermission(context)) requestNotices()
            }
        }
        column.addView(noticesToggle)
        noticesButton = button("Allow notifications") { requestNotices() }

        @SuppressLint("UseSwitchCompatOrMaterialCode")
        val replyToggle = Switch(this).apply {
            text = "Text contacts back when I miss their call during an event"
            textSize = 18f
            setPadding(0, pad, 0, pad / 2)
            isChecked = Prefs.of(context).getBoolean(Prefs.REPLY_ENABLED, false)
            setOnCheckedChangeListener { _, on ->
                Prefs.of(context).edit().putBoolean(Prefs.REPLY_ENABLED, on).apply()
                refresh()
                if (on && !AutoReply.hasPermissions(context)) requestReply()
            }
        }
        column.addView(replyToggle)
        replyMessage = EditText(this).apply {
            hint = AutoReply.DEFAULT_MESSAGE
            contentDescription = "Message to send"
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE or
                InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
            setText(AutoReply.message(context))
        }
        column.addView(replyMessage)
        replyButton = button("Allow calls, contacts and texts") { requestReply() }
        replyStatus = TextView(this).apply { textSize = 16f }
        column.addView(replyStatus)

        val version = packageManager.getPackageInfo(packageName, 0).versionName.orEmpty()
        column.addView(TextView(this).apply {
            text = "Version $version"
            setPadding(0, pad, 0, 0)
        })

        setContentView(ScrollView(this).apply {
            fitsSystemWindows = true
            addView(column)
        })

        thread {
            val update = UpdateChecker.check(version) ?: return@thread
            runOnUiThread { showUpdate(update) }
        }
    }

    internal fun showUpdate(update: Update) {
        updateButton.text = "Update to version ${update.version}"
        updateButton.setOnClickListener {
            try {
                startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(update.downloadUrl)))
                Toast.makeText(this, "When the download finishes, open it to install.", Toast.LENGTH_LONG).show()
            } catch (_: ActivityNotFoundException) {
                Toast.makeText(this, "No web browser found.", Toast.LENGTH_LONG).show()
            }
        }
        updateButton.visibility = View.VISIBLE
    }

    override fun onResume() {
        super.onResume()
        refresh()
    }

    override fun onPause() {
        super.onPause()
        Prefs.of(this).edit().putString(Prefs.REPLY_MESSAGE, replyMessage.text.toString()).apply()
    }

    override fun onRequestPermissionsResult(
        requestCode: Int, permissions: Array<String>, grantResults: IntArray,
    ) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == NOTICES_REQUEST) {
            if (permissions.isNotEmpty() && !Notices.hasPermission(this) &&
                !shouldShowRequestPermissionRationale(POST_NOTIFICATIONS)
            ) {
                startActivity(
                    Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                        .putExtra(Settings.EXTRA_APP_PACKAGE, packageName)
                )
            }
            refresh()
            return
        }
        if (requestCode == REPLY_REQUEST) {
            // Android blocks these for apps from outside the Play Store until the user allows them.
            if (permissions.isNotEmpty() && !AutoReply.hasPermissions(this) &&
                permissions.none(::shouldShowRequestPermissionRationale)
            ) {
                Toast.makeText(
                    this, "Tap the three dots, then \"Allow restricted settings\". Then open Permissions.",
                    Toast.LENGTH_LONG,
                ).show()
                startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, packageUri()))
            }
            refresh()
            return
        }
        // Once refused for good, Android shows no prompt, so open the app's settings instead.
        if (!Syncer.hasCalendarAccess(this) && !shouldShowRequestPermissionRationale(READ_CALENDAR)) {
            startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, packageUri()))
        }
        refresh()
    }

    private fun refresh() {
        calendarButton.showIf(!Syncer.hasCalendarAccess(this))
        dndButton.showIf(!DndRule(this).hasAccess)
        batteryButton.showIf(
            !getSystemService(PowerManager::class.java).isIgnoringBatteryOptimizations(packageName)
        )
        status.text = describe(Syncer.sync(this))

        noticesButton.showIf(
            Prefs.of(this).getBoolean(Prefs.NOTICES_ENABLED, false) && !Notices.hasPermission(this)
        )

        val replyOn = Prefs.of(this).getBoolean(Prefs.REPLY_ENABLED, false)
        val replyAllowed = AutoReply.hasPermissions(this)
        replyMessage.showIf(replyOn)
        replyButton.showIf(replyOn && !replyAllowed)
        replyStatus.showIf(replyOn)
        replyStatus.text = when {
            !replyAllowed -> "Texts won't be sent until you allow access."
            !Prefs.of(this).getBoolean(Prefs.ENABLED, false) ->
                "Turn on DND during events too, or no texts will be sent."
            else -> AutoReply.lastResult(this) ?: "No texts sent yet."
        }
    }

    private fun describe(status: Status): String = when (status) {
        Status.Off -> "Off"
        Status.NeedsPermission -> "Grant the access below to get started."
        Status.CalendarUnavailable -> "Couldn't read the calendar. Will try again in 15 minutes."
        Status.RuleDisabled ->
            "The \"Calendar events\" rule is switched off in your phone's Do Not Disturb settings."
        is Status.Running -> {
            val (current, upcoming) = status.plan
            when {
                current != null -> "In an event until ${time(current.end)}: ${name(current)}"
                upcoming != null -> "Next: ${name(upcoming)} at ${time(upcoming.begin)}"
                else -> "No events in the next 24 hours."
            }
        }
    }

    private fun name(event: Event) = event.title.ifBlank { "(no title)" }

    private fun time(at: Long) = DateUtils.formatDateTime(
        this, at, DateUtils.FORMAT_SHOW_TIME or DateUtils.FORMAT_SHOW_WEEKDAY
    )

    private fun requestCalendar() = requestPermissions(arrayOf(READ_CALENDAR), CALENDAR_REQUEST)

    private fun requestNotices() =
        requestPermissions(arrayOf(POST_NOTIFICATIONS), NOTICES_REQUEST)

    private fun requestReply() = requestPermissions(AutoReply.PERMISSIONS, REPLY_REQUEST)

    @SuppressLint("BatteryLife") // sideloaded personal app; Play Store policy doesn't apply
    private fun requestBattery() =
        startActivity(Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, packageUri()))

    private fun packageUri() = Uri.fromParts("package", packageName, null)

    private fun View.showIf(show: Boolean) {
        visibility = if (show) View.VISIBLE else View.GONE
    }

    private companion object {
        const val CALENDAR_REQUEST = 1
        const val REPLY_REQUEST = 2
        const val NOTICES_REQUEST = 3
    }
}

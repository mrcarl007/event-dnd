package com.localtouch.eventdnd

import android.app.Activity
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.telephony.TelephonyManager

/** Follows the phone ringing, being answered and going quiet, and hears back about sent texts. */
class CallReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        when (intent.action) {
            TelephonyManager.ACTION_PHONE_STATE_CHANGED -> onPhoneState(context, intent)
            ACTION_SENT -> if (resultCode != Activity.RESULT_OK) {
                AutoReply.onSendFailed(context, intent.getStringExtra(EXTRA_NAME).orEmpty())
            }
        }
    }

    private fun onPhoneState(context: Context, intent: Intent) {
        when (intent.getStringExtra(TelephonyManager.EXTRA_STATE)) {
            TelephonyManager.EXTRA_STATE_RINGING -> {
                // Android reports each call twice, once without the number. Hidden numbers never have one.
                @Suppress("DEPRECATION") // the replacement would take over the phone's call screening
                val number = intent.getStringExtra(TelephonyManager.EXTRA_INCOMING_NUMBER)
                if (!number.isNullOrBlank()) AutoReply.onRinging(context, number)
            }
            TelephonyManager.EXTRA_STATE_OFFHOOK -> AutoReply.onAnswered(context)
            TelephonyManager.EXTRA_STATE_IDLE -> AutoReply.onIdle(context)
        }
    }

    companion object {
        const val ACTION_SENT = "com.localtouch.eventdnd.SENT"
        const val EXTRA_NAME = "name"
    }
}

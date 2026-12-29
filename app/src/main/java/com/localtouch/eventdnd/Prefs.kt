package com.localtouch.eventdnd

import android.content.Context
import android.content.SharedPreferences

object Prefs {
    const val ENABLED = "enabled"
    const val RULE_ID = "rule_id"
    const val NOTICES_ENABLED = "notices_enabled"
    const val NOTICE_SHOWN = "notice_shown"
    const val REPLY_ENABLED = "reply_enabled"
    const val REPLY_MESSAGE = "reply_message"

    fun of(context: Context): SharedPreferences =
        context.getSharedPreferences("settings", Context.MODE_PRIVATE)
}

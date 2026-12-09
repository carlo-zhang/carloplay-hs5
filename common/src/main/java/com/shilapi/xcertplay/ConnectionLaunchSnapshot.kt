package com.shilapi.xcertplay

import android.content.Context
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Small, non-sensitive breadcrumb trail for diagnosing OEM launcher/connection failures. */
internal object ConnectionLaunchSnapshot {
    private const val PREFS = "carlocar_connection_launch"
    private const val KEY_TIME = "time"
    private const val KEY_STAGE = "stage"
    private const val KEY_DETAIL = "detail"

    fun record(context: Context, stage: String, detail: String = "") {
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putLong(KEY_TIME, System.currentTimeMillis())
            .putString(KEY_STAGE, stage)
            .putString(KEY_DETAIL, detail.take(400))
            .apply()
    }

    fun report(context: Context): String {
        val preferences = context.applicationContext
            .getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val timestamp = preferences.getLong(KEY_TIME, 0L)
        val formatted = if (timestamp == 0L) "never" else {
            SimpleDateFormat("yyyy-MM-dd HH:mm:ss.SSS", Locale.US).format(Date(timestamp))
        }
        return "lastConnectStage=${preferences.getString(KEY_STAGE, "none")} " +
            "at=$formatted detail=${preferences.getString(KEY_DETAIL, "").orEmpty()}"
    }
}

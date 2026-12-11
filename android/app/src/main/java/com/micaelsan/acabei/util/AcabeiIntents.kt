package com.micaelsan.acabei.util

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import com.micaelsan.acabei.MainActivity

object AcabeiIntents {
    const val EXTRA_EVENT_ID = "com.micaelsan.acabei.extra.EVENT_ID"

    fun eventIntent(context: Context, eventId: String): Intent {
        return Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra(EXTRA_EVENT_ID, eventId)
        }
    }

    fun eventPendingIntent(context: Context, eventId: String): PendingIntent {
        val intent = eventIntent(context, eventId)
        return PendingIntent.getActivity(
            context,
            eventId.hashCode(),
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }
}

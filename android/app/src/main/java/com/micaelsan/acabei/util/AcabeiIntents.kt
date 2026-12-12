package com.micaelsan.acabei.util

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.net.Uri
import com.micaelsan.acabei.MainActivity

object AcabeiIntents {
    const val EXTRA_EVENT_ID = "com.micaelsan.acabei.extra.EVENT_ID"
    const val EXTRA_OPEN_CHAT = "com.micaelsan.acabei.extra.OPEN_CHAT"

    fun eventIntent(context: Context, eventId: String): Intent {
        return Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra(EXTRA_EVENT_ID, eventId)
        }
    }

    fun chatIntent(context: Context): Intent {
        return Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra(EXTRA_OPEN_CHAT, true)
        }
    }

    fun updatePendingIntent(context: Context, url: String): PendingIntent {
        val intent = Intent(Intent.ACTION_VIEW, Uri.parse(url)).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        return PendingIntent.getActivity(
            context,
            3,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }

    fun chatPendingIntent(context: Context): PendingIntent {
        return PendingIntent.getActivity(
            context,
            2,
            chatIntent(context),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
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

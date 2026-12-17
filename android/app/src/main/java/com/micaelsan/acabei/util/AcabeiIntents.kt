package com.micaelsan.acabei.util

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import com.micaelsan.acabei.MainActivity
import com.micaelsan.acabei.notifications.QuestionActionReceiver

object AcabeiIntents {
    const val EXTRA_EVENT_ID = "com.micaelsan.acabei.extra.EVENT_ID"
    const val EXTRA_OPEN_CHAT = "com.micaelsan.acabei.extra.OPEN_CHAT"
    const val ACTION_QUESTION_OPTION = "com.micaelsan.acabei.action.QUESTION_OPTION"
    const val ACTION_QUESTION_REPLY = "com.micaelsan.acabei.action.QUESTION_REPLY"
    const val EXTRA_QUESTION_ID = "com.micaelsan.acabei.extra.QUESTION_ID"
    const val EXTRA_OPTION_INDEX = "com.micaelsan.acabei.extra.OPTION_INDEX"
    const val KEY_QUESTION_REPLY = "com.micaelsan.acabei.extra.QUESTION_REPLY"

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

    fun questionOptionPendingIntent(
        context: Context,
        questionId: String,
        optionIndex: Int,
    ): PendingIntent {
        val intent = Intent(context, QuestionActionReceiver::class.java).apply {
            action = ACTION_QUESTION_OPTION
            putExtra(EXTRA_QUESTION_ID, questionId)
            putExtra(EXTRA_OPTION_INDEX, optionIndex)
        }
        return PendingIntent.getBroadcast(
            context,
            "qopt:$questionId:$optionIndex".hashCode(),
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }

    fun questionReplyPendingIntent(context: Context, questionId: String): PendingIntent {
        val intent = Intent(context, QuestionActionReceiver::class.java).apply {
            action = ACTION_QUESTION_REPLY
            putExtra(EXTRA_QUESTION_ID, questionId)
        }
        // RemoteInput exige PendingIntent mutável no Android 12+
        val mutable = if (Build.VERSION.SDK_INT >= 31) PendingIntent.FLAG_MUTABLE else 0
        return PendingIntent.getBroadcast(
            context,
            "qreply:$questionId".hashCode(),
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or mutable,
        )
    }
}

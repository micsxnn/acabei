package com.micaelsan.acabei.notifications

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.AudioAttributes
import android.net.Uri
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.app.RemoteInput
import androidx.core.content.ContextCompat
import com.micaelsan.acabei.MainActivity
import com.micaelsan.acabei.R
import com.micaelsan.acabei.data.AcabeiEvent
import com.micaelsan.acabei.data.AcabeiSettings
import com.micaelsan.acabei.data.ChatMessage
import com.micaelsan.acabei.data.Question
import com.micaelsan.acabei.data.UpdateInfo
import com.micaelsan.acabei.data.EventKind
import com.micaelsan.acabei.service.AcabeiService
import com.micaelsan.acabei.util.AcabeiIntents
import java.time.Instant

class NotificationHelper(private val context: Context) {

    fun notify(event: AcabeiEvent, settings: AcabeiSettings) {
        val attention = event.kind == EventKind.Attention
        if (attention && !settings.notifyAttention) return
        if (!attention && !settings.notifyDone) return
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            return
        }

        val channel = if (attention) CHANNEL_ATTENTION else CHANNEL_DONE
        val contentIntent = AcabeiIntents.eventPendingIntent(context, event.id)
        val fallbackText = if (attention) {
            context.getString(R.string.notification_attention_title)
        } else {
            context.getString(R.string.notification_done_title)
        }

        val builder = NotificationCompat.Builder(context, channel)
            .setSmallIcon(R.drawable.ic_stat_acabei)
            .setColor(ContextCompat.getColor(context, R.color.acabei_orange))
            .setContentTitle(event.title.ifBlank { fallbackText })
            .setContentText(event.message.ifBlank { event.project })
            .setStyle(NotificationCompat.BigTextStyle().bigText(event.message.ifBlank { event.project }))
            .setAutoCancel(true)
            .setContentIntent(contentIntent)
            .setCategory(if (attention) NotificationCompat.CATEGORY_REMINDER else NotificationCompat.CATEGORY_STATUS)
            .setPriority(if (attention) NotificationCompat.PRIORITY_HIGH else NotificationCompat.PRIORITY_DEFAULT)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setWhen(parseTime(event.createdAt))
            .setShowWhen(true)
            .setSilent(!settings.sound)

        if (event.project.isNotBlank()) {
            builder.setSubText(event.project)
        }
        if (attention) {
            builder.setTicker(event.title)
            if (settings.sound) builder.setVibrate(longArrayOf(0, 120, 80, 180))
        }

        runCatching {
            NotificationManagerCompat.from(context).notify(event.id, EVENT_NOTIFICATION_ID, builder.build())
        }
    }

    fun notifyUpdate(update: UpdateInfo, settings: AcabeiSettings) {
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            return
        }
        val notes = update.notes.joinToString("\n")
        val builder = NotificationCompat.Builder(context, CHANNEL_UPDATES)
            .setSmallIcon(R.drawable.ic_stat_acabei)
            .setColor(ContextCompat.getColor(context, R.color.acabei_orange))
            .setContentTitle("Acabei ${update.version} disponível")
            .setContentText(update.notes.firstOrNull() ?: "Toque para baixar a nova versão.")
            .setStyle(NotificationCompat.BigTextStyle().bigText(notes))
            .setAutoCancel(true)
            .setContentIntent(AcabeiIntents.updatePendingIntent(context, update.url))
            .setCategory(NotificationCompat.CATEGORY_RECOMMENDATION)
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .setSilent(!settings.sound)
        runCatching {
            NotificationManagerCompat.from(context).notify("update:${update.versionCode}", UPDATE_NOTIFICATION_ID, builder.build())
        }
    }

    fun notifyReply(message: ChatMessage, settings: AcabeiSettings) {
        val reply = message.reply ?: return
        if (!settings.notifyReplies) return
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            return
        }
        val builder = NotificationCompat.Builder(context, CHANNEL_MESSAGES)
            .setSmallIcon(R.drawable.ic_stat_acabei)
            .setColor(ContextCompat.getColor(context, R.color.acabei_orange))
            .setContentTitle("Resposta do agente")
            .setContentText(reply.text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(reply.text))
            .setAutoCancel(true)
            .setContentIntent(AcabeiIntents.chatPendingIntent(context))
            .setCategory(NotificationCompat.CATEGORY_MESSAGE)
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setWhen(parseTime(reply.createdAt))
            .setShowWhen(true)
            .setSilent(!settings.sound)
        runCatching {
            NotificationManagerCompat.from(context).notify("reply:${message.id}", REPLY_NOTIFICATION_ID, builder.build())
        }
    }

    fun notifyQuestion(question: Question, settings: AcabeiSettings, errorMessage: String? = null) {
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            return
        }
        val body = if (errorMessage != null) "$errorMessage\n\n${question.text}" else question.text
        val builder = NotificationCompat.Builder(context, CHANNEL_QUESTIONS)
            .setSmallIcon(R.drawable.ic_stat_acabei)
            .setColor(ContextCompat.getColor(context, R.color.acabei_orange))
            .setContentTitle(if (errorMessage != null) "Não consegui responder" else "O agente pergunta")
            .setContentText(errorMessage ?: question.text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setAutoCancel(true)
            .setContentIntent(AcabeiIntents.chatPendingIntent(context))
            .setCategory(NotificationCompat.CATEGORY_MESSAGE)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setWhen(parseTime(question.createdAt))
            .setShowWhen(true)
            .setSilent(!settings.sound)
        if (question.project.isNotBlank()) builder.setSubText(question.project)
        if (question.status == "pending") {
            val expiresAt = runCatching { Instant.parse(question.expiresAt).toEpochMilli() }.getOrDefault(0L)
            val remaining = expiresAt - System.currentTimeMillis()
            if (remaining > 0) builder.setTimeoutAfter(remaining)
        }
        question.options.take(2).forEachIndexed { index, label ->
            builder.addAction(
                NotificationCompat.Action.Builder(
                    R.drawable.ic_stat_acabei,
                    label,
                    AcabeiIntents.questionOptionPendingIntent(context, question.id, index),
                ).build(),
            )
        }
        val remoteInput = RemoteInput.Builder(AcabeiIntents.KEY_QUESTION_REPLY)
            .setLabel("Responder…")
            .build()
        builder.addAction(
            NotificationCompat.Action.Builder(
                R.drawable.ic_stat_acabei,
                "Responder",
                AcabeiIntents.questionReplyPendingIntent(context, question.id),
            ).addRemoteInput(remoteInput).build(),
        )
        runCatching {
            NotificationManagerCompat.from(context)
                .notify("question:${question.id}", QUESTION_NOTIFICATION_ID, builder.build())
        }
    }

    fun foregroundNotification(settings: AcabeiSettings?, connected: Boolean): Notification {
        val openApp = PendingIntent.getActivity(
            context,
            0,
            Intent(context, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val disconnect = PendingIntent.getService(
            context,
            1,
            Intent(context, AcabeiService::class.java).setAction(AcabeiService.ACTION_DISCONNECT),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val host = settings?.let { com.micaelsan.acabei.util.AcabeiUrls.hostLabel(it.serverUrl) }
        val text = when {
            host.isNullOrBlank() -> context.getString(R.string.service_disconnected)
            connected -> context.getString(R.string.service_text, host)
            else -> context.getString(R.string.service_disconnected)
        }

        return NotificationCompat.Builder(context, CHANNEL_SERVICE)
            .setSmallIcon(R.drawable.ic_stat_acabei)
            .setColor(ContextCompat.getColor(context, R.color.acabei_orange))
            .setContentTitle(context.getString(R.string.service_title))
            .setContentText(text)
            .setContentIntent(openApp)
            .setOngoing(true)
            .setSilent(true)
            .setShowWhen(false)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .addAction(0, context.getString(R.string.action_disconnect), disconnect)
            .build()
    }

    companion object {
        const val CHANNEL_DONE = "done_v2"
        const val CHANNEL_ATTENTION = "attention_v2"
        const val CHANNEL_MESSAGES = "messages_v1"
        const val CHANNEL_UPDATES = "updates_v1"
        const val CHANNEL_QUESTIONS = "questions_v1"
        const val CHANNEL_SERVICE = "service"
        private const val EVENT_NOTIFICATION_ID = 0
        private const val REPLY_NOTIFICATION_ID = 0
        private const val UPDATE_NOTIFICATION_ID = 0
        private const val QUESTION_NOTIFICATION_ID = 0

        fun cancelQuestion(context: Context, questionId: String) {
            NotificationManagerCompat.from(context)
                .cancel("question:$questionId", QUESTION_NOTIFICATION_ID)
        }

        fun cancelReplies(context: Context, messages: List<ChatMessage>) {
            val manager = NotificationManagerCompat.from(context)
            messages.forEach { message -> manager.cancel("reply:${message.id}", REPLY_NOTIFICATION_ID) }
        }

        fun cancelEvents(context: Context, events: List<AcabeiEvent>) {
            val manager = NotificationManagerCompat.from(context)
            events.forEach { event ->
                manager.cancel(event.id, EVENT_NOTIFICATION_ID)
                // compatibilidade com avisos postados antes da tag
                manager.cancel(event.id.hashCode())
            }
        }

        fun createChannels(context: Context) {
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
            val manager = context.getSystemService(NotificationManager::class.java) ?: return
            val audio = AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_NOTIFICATION)
                .build()
            fun sound(resId: Int): Uri = Uri.parse("android.resource://${context.packageName}/$resId")

            val done = NotificationChannel(
                CHANNEL_DONE,
                context.getString(R.string.channel_done),
                NotificationManager.IMPORTANCE_DEFAULT,
            ).apply {
                description = context.getString(R.string.channel_done_desc)
                setShowBadge(true)
                setSound(sound(R.raw.acabei_done), audio)
            }

            val attention = NotificationChannel(
                CHANNEL_ATTENTION,
                context.getString(R.string.channel_attention),
                NotificationManager.IMPORTANCE_HIGH,
            ).apply {
                description = context.getString(R.string.channel_attention_desc)
                enableVibration(true)
                vibrationPattern = longArrayOf(0, 120, 80, 180)
                setShowBadge(true)
                setSound(sound(R.raw.acabei_attention), audio)
            }

            val messages = NotificationChannel(
                CHANNEL_MESSAGES,
                "Mensagens",
                NotificationManager.IMPORTANCE_DEFAULT,
            ).apply {
                description = "Respostas do agente à sua conversa."
                setShowBadge(true)
                setSound(sound(R.raw.acabei_reply), audio)
            }

            val updates = NotificationChannel(
                CHANNEL_UPDATES,
                "Atualizações",
                NotificationManager.IMPORTANCE_DEFAULT,
            ).apply {
                description = "Avisa quando uma versão nova do Acabei está disponível."
                setShowBadge(true)
                setSound(sound(R.raw.acabei_done), audio)
            }

            val questions = NotificationChannel(
                CHANNEL_QUESTIONS,
                context.getString(R.string.channel_questions),
                NotificationManager.IMPORTANCE_HIGH,
            ).apply {
                description = context.getString(R.string.channel_questions_desc)
                enableVibration(true)
                vibrationPattern = longArrayOf(0, 120, 80, 180)
                setShowBadge(true)
                setSound(sound(R.raw.acabei_attention), audio)
            }

            val service = NotificationChannel(
                CHANNEL_SERVICE,
                context.getString(R.string.channel_service),
                NotificationManager.IMPORTANCE_LOW,
            ).apply {
                description = context.getString(R.string.channel_service_desc)
                setShowBadge(false)
                setSound(null, null)
            }

            manager.createNotificationChannels(listOf(done, attention, messages, updates, questions, service))
            // canais antigos sem o chime personalizado
            manager.deleteNotificationChannel("done")
            manager.deleteNotificationChannel("attention")
        }

        private fun parseTime(iso: String): Long {
            return runCatching { Instant.parse(iso).toEpochMilli() }.getOrDefault(System.currentTimeMillis())
        }
    }
}

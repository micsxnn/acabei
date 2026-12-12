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
import android.media.RingtoneManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.micaelsan.acabei.MainActivity
import com.micaelsan.acabei.R
import com.micaelsan.acabei.data.AcabeiEvent
import com.micaelsan.acabei.data.AcabeiSettings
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
        const val CHANNEL_DONE = "done"
        const val CHANNEL_ATTENTION = "attention"
        const val CHANNEL_SERVICE = "service"
        private const val EVENT_NOTIFICATION_ID = 0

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
            val sound = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION)
            val audio = AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_NOTIFICATION)
                .build()

            val done = NotificationChannel(
                CHANNEL_DONE,
                context.getString(R.string.channel_done),
                NotificationManager.IMPORTANCE_DEFAULT,
            ).apply {
                description = context.getString(R.string.channel_done_desc)
                setShowBadge(true)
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
                setSound(sound, audio)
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

            manager.createNotificationChannels(listOf(done, attention, service))
        }

        private fun parseTime(iso: String): Long {
            return runCatching { Instant.parse(iso).toEpochMilli() }.getOrDefault(System.currentTimeMillis())
        }
    }
}

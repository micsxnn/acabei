package com.micaelsan.acabei.service

import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import com.micaelsan.acabei.AcabeiApp
import com.micaelsan.acabei.data.AcabeiRepository
import com.micaelsan.acabei.data.AcabeiSettings
import com.micaelsan.acabei.data.ConnectionState
import com.micaelsan.acabei.notifications.NotificationHelper
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch

class AcabeiService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private lateinit var repository: AcabeiRepository
    private var observingIncoming = false
    private var observingConnection = false
    private var observingReplies = false
    private var observingUpdates = false
    private var observingQuestions = false
    private val notified = LinkedHashSet<String>()
    private val notifiedQuestions = LinkedHashSet<String>()

    override fun onCreate() {
        super.onCreate()
        repository = (application as AcabeiApp).repository
        NotificationHelper.createChannels(this)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_DISCONNECT) {
            repository.disconnect()
            stopForeground(Service.STOP_FOREGROUND_REMOVE)
            stopSelf()
            return START_NOT_STICKY
        }

        startInForeground()
        repository.ensureConnected()

        if (!observingIncoming) {
            observingIncoming = true
            scope.launch {
                repository.incoming.collect { event ->
                    val settings = repository.settings.value ?: return@collect
                    if (notified.size > 100) notified.remove(notified.first())
                    if (notified.add(event.id)) {
                        NotificationHelper(this@AcabeiService).notify(event, settings)
                    }
                }
            }
        }

        if (!observingConnection) {
            observingConnection = true
            scope.launch {
                repository.connection.collectLatest { startInForeground() }
            }
        }

        if (!observingReplies) {
            observingReplies = true
            scope.launch {
                repository.incomingReplies.collect { message ->
                    val settings = repository.settings.value ?: return@collect
                    NotificationHelper(this@AcabeiService).notifyReply(message, settings)
                }
            }
        }

        if (!observingUpdates) {
            observingUpdates = true
            scope.launch {
                repository.incomingUpdates.collect { update ->
                    // settings ainda carregando não pode engolir a notificação
                    val settings = repository.settings.value ?: AcabeiSettings()
                    NotificationHelper(this@AcabeiService).notifyUpdate(update, settings)
                }
            }
            scope.launch {
                while (isActive) {
                    runCatching { repository.checkForUpdate() }
                    delay(6 * 60 * 60 * 1000L)
                }
            }
        }

        if (!observingQuestions) {
            observingQuestions = true
            scope.launch {
                repository.incomingQuestions.collect { question ->
                    if (question.status != "pending") return@collect
                    val settings = repository.settings.value ?: AcabeiSettings()
                    if (notifiedQuestions.size > 100) {
                        notifiedQuestions.remove(notifiedQuestions.first())
                    }
                    if (notifiedQuestions.add(question.id)) {
                        NotificationHelper(this@AcabeiService).notifyQuestion(question, settings)
                    }
                }
            }
            scope.launch {
                repository.questions.collect { questions ->
                    val settings = repository.settings.value ?: AcabeiSettings()
                    for (question in questions) {
                        if (question.status == "pending") {
                            // catch-up: pergunta que já estava no estado antes
                            // do serviço começar a coletar também vira notificação
                            if (notifiedQuestions.size > 100) {
                                notifiedQuestions.remove(notifiedQuestions.first())
                            }
                            if (notifiedQuestions.add(question.id)) {
                                NotificationHelper(this@AcabeiService).notifyQuestion(question, settings)
                            }
                        } else if (notifiedQuestions.remove(question.id)) {
                            NotificationHelper.cancelQuestion(this@AcabeiService, question.id)
                        }
                    }
                }
            }
        }

        return START_STICKY
    }

    private fun startInForeground() {
        val notification = NotificationHelper(this).foregroundNotification(
            settings = repository.settings.value,
            connected = repository.connection.value is ConnectionState.Connected,
        )
        val type = if (Build.VERSION.SDK_INT >= 34) {
            ServiceInfo.FOREGROUND_SERVICE_TYPE_REMOTE_MESSAGING
        } else {
            0
        }
        runCatching {
            ServiceCompat.startForeground(this, NOTIFICATION_ID, notification, type)
        }
    }

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    companion object {
        const val NOTIFICATION_ID = 1001
        const val ACTION_DISCONNECT = "com.micaelsan.acabei.action.DISCONNECT"

        fun start(context: Context) {
            runCatching {
                ContextCompat.startForegroundService(
                    context,
                    Intent(context, AcabeiService::class.java),
                )
            }
        }

        fun stop(context: Context) {
            context.stopService(Intent(context, AcabeiService::class.java))
        }
    }
}

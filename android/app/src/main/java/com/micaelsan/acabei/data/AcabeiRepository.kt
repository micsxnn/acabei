package com.micaelsan.acabei.data

import android.content.Context
import java.time.Instant
import java.util.UUID
import kotlin.random.Random
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import okhttp3.WebSocket
import com.micaelsan.acabei.BuildConfig
import com.micaelsan.acabei.util.Backoff

sealed interface ConnectionState {
    data object Disconnected : ConnectionState
    data object Connecting : ConnectionState
    data object Connected : ConnectionState
    data class Error(val message: String) : ConnectionState
}

class AcabeiRepository(context: Context) {
    private val appContext = context.applicationContext
    private val settingsStore = SettingsStore(appContext)
    private val eventStore = EventStore(appContext)
    private val client = AcabeiClient()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val settingsMutex = Mutex()

    private val _settings = MutableStateFlow<AcabeiSettings?>(null)
    val settings: StateFlow<AcabeiSettings?> = _settings.asStateFlow()

    private val _events = MutableStateFlow<List<AcabeiEvent>>(emptyList())
    val events: StateFlow<List<AcabeiEvent>> = _events.asStateFlow()

    private val _connection = MutableStateFlow<ConnectionState>(ConnectionState.Disconnected)
    val connection: StateFlow<ConnectionState> = _connection.asStateFlow()

    private val _incoming = MutableSharedFlow<AcabeiEvent>(extraBufferCapacity = 16)
    val incoming = _incoming.asSharedFlow()

    private val _messages = MutableStateFlow<List<ChatMessage>>(emptyList())
    val messages: StateFlow<List<ChatMessage>> = _messages.asStateFlow()

    private val _agent = MutableStateFlow<AgentPresence?>(null)
    val agent: StateFlow<AgentPresence?> = _agent.asStateFlow()

    private val _chatSupported = MutableStateFlow(false)
    val chatSupported: StateFlow<Boolean> = _chatSupported.asStateFlow()

    private val _chatSeenAt = MutableStateFlow(0L)
    val chatSeenAt: StateFlow<Long> = _chatSeenAt.asStateFlow()

    private val _incomingReplies = MutableSharedFlow<ChatMessage>(extraBufferCapacity = 16)
    val incomingReplies = _incomingReplies.asSharedFlow()

    private val _update = MutableStateFlow<UpdateInfo?>(null)
    val update: StateFlow<UpdateInfo?> = _update.asStateFlow()

    private val _incomingUpdates = MutableSharedFlow<UpdateInfo>(extraBufferCapacity = 4)
    val incomingUpdates = _incomingUpdates.asSharedFlow()

    private var socket: WebSocket? = null
    private var connectionJob: Job? = null

    init {
        scope.launch {
            settingsStore.settings.collect { _settings.value = it }
        }
        scope.launch {
            settingsStore.settings
                .map { it.serverUrl to it.token }
                .distinctUntilChanged()
                .collect { (url, token) ->
                    if (url.isBlank() || token.isBlank()) {
                        stopConnection()
                        _connection.value = ConnectionState.Disconnected
                    } else {
                        stopConnection()
                        connect()
                    }
                }
        }
        scope.launch {
            eventStore.events.collect { stored ->
                if (_events.value.isEmpty() && stored.isNotEmpty()) _events.value = stored
            }
        }
    }

    fun ensureConnected() {
        if (socket == null && connectionJob?.isActive != true) connect()
    }

    fun connect() {
        if (socket != null || connectionJob?.isActive == true) return
        connectionJob = scope.launch {
            var attempt = 0
            while (isActive) {
                val current = settingsStore.settings.first()
                if (current.serverUrl.isBlank() || current.token.isBlank()) {
                    _connection.value = ConnectionState.Disconnected
                    return@launch
                }

                _connection.value = ConnectionState.Connecting
                val closed = CompletableDeferred<String?>()
                val ws = client.openSocket(
                    settings = current,
                    onOpen = {
                        attempt = 0
                        _connection.value = ConnectionState.Connected
                    },
                    onMessage = ::handleMessage,
                    onClosed = { reason -> closed.complete(reason) },
                )
                socket = ws
                val reason = closed.await()
                socket = null

                if (reason == "auth") {
                    _connection.value = ConnectionState.Error("O hub recusou o token.")
                    return@launch
                }
                if (!isActive) break
                _connection.value = ConnectionState.Disconnected
                delay(Backoff.delayMs(attempt) + Random.nextLong(0, 500))
                attempt += 1
            }
        }
    }

    fun disconnect() {
        stopConnection()
        _connection.value = ConnectionState.Disconnected
    }

    private fun stopConnection() {
        connectionJob?.cancel()
        connectionJob = null
        socket?.close(1000, "desconectado")
        socket = null
    }

    suspend fun refresh() {
        val current = settingsStore.settings.first()
        if (!current.isConfigured) return
        val state = client.fetchState(current)
        val merged = EventMerge.merge(_events.value, state.events)
        _events.value = merged
        eventStore.save(merged)
        _messages.value = mergeMessages(_messages.value, state.messages)
        _agent.value = state.agent
        _chatSupported.value = state.features.contains("messages")
        runCatching { checkForUpdate() }
    }

    suspend fun checkForUpdate() {
        val current = settingsStore.settings.first()
        if (!current.isConfigured) return
        val info = client.fetchUpdate(current)
        if (info == null) {
            _update.value = null
            return
        }
        if (info.versionCode <= BuildConfig.VERSION_CODE) {
            _update.value = null
            return
        }
        _update.value = info
        if (current.lastNotifiedUpdate < info.versionCode) {
            updateSettings { it.copy(lastNotifiedUpdate = info.versionCode) }
            _incomingUpdates.tryEmit(info)
        }
    }

    suspend fun saveSettings(newSettings: AcabeiSettings) {
        settingsMutex.withLock { settingsStore.save(newSettings) }
        if (!newSettings.isConfigured) {
            stopConnection()
            _connection.value = ConnectionState.Disconnected
        } else if (socket == null && connectionJob?.isActive != true) {
            connect()
        }
    }

    suspend fun updateSettings(transform: (AcabeiSettings) -> AcabeiSettings) {
        settingsMutex.withLock {
            val current = settingsStore.settings.first()
            settingsStore.save(transform(current))
        }
    }

    suspend fun clearHistory() {
        val current = settingsStore.settings.first()
        if (current.isConfigured) client.clearEvents(current)
        _events.value = emptyList()
        eventStore.save(emptyList())
    }

    suspend fun sendMessage(text: String, quote: ChatQuote? = null) {
        val current = settingsStore.settings.first()
        if (!current.isConfigured) throw IllegalStateException("hub não configurado")
        val clean = text.trim()
        if (clean.isEmpty()) return
        val clientId = UUID.randomUUID().toString()
        val optimistic = ChatMessage(
            id = clientId,
            clientId = clientId,
            text = clean.take(2000),
            quote = quote?.let { ChatQuote(id = it.id, text = it.text.take(300)) },
            createdAt = Instant.now().toString(),
            status = MessageStatus.Sending,
        )
        _messages.value = (_messages.value + optimistic).sortedBy { it.createdAt }
        try {
            val saved = client.sendMessage(current, clientId, optimistic.text, optimistic.quote)
            replaceOptimistic(clientId, saved)
        } catch (error: Exception) {
            markFailed(clientId)
            throw error
        }
    }

    suspend fun retryMessage(message: ChatMessage) {
        val key = message.clientId ?: message.id
        val current = settingsStore.settings.first()
        if (!current.isConfigured) throw IllegalStateException("hub não configurado")
        _messages.value = _messages.value.map {
            if ((it.clientId ?: it.id) == key) it.copy(status = MessageStatus.Sending) else it
        }
        try {
            val saved = client.sendMessage(current, key, message.text, message.quote)
            replaceOptimistic(key, saved)
        } catch (error: Exception) {
            markFailed(key)
            throw error
        }
    }

    suspend fun clearConversation() {
        val current = settingsStore.settings.first()
        if (current.isConfigured) client.clearMessages(current)
        _messages.value = emptyList()
        _chatSeenAt.value = System.currentTimeMillis()
    }

    fun markChatSeen() {
        _chatSeenAt.value = System.currentTimeMillis()
    }

    private fun replaceOptimistic(clientId: String, saved: ChatMessage) {
        val without = _messages.value.filterNot { (it.clientId ?: it.id) == clientId }
        _messages.value = (without + saved).distinctBy { it.id }.sortedBy { it.createdAt }
    }

    private fun markFailed(clientId: String) {
        _messages.value = _messages.value.map {
            if ((it.clientId ?: it.id) == clientId) it.copy(status = MessageStatus.Failed) else it
        }
    }

    private fun mergeMessages(current: List<ChatMessage>, incoming: List<ChatMessage>): List<ChatMessage> {
        val incomingIds = incoming.map { it.id }.toSet()
        val incomingClients = incoming.mapNotNull { it.clientId }.toSet()
        val localOnly = current.filter {
            it.status in setOf(MessageStatus.Sending, MessageStatus.Failed) &&
                it.id !in incomingIds &&
                (it.clientId == null || it.clientId !in incomingClients)
        }
        return (incoming + localOnly).distinctBy { it.id }.sortedBy { it.createdAt }
    }

    private fun upsertMessage(message: ChatMessage) {
        val key = message.clientId
        val without = _messages.value.filterNot {
            it.id == message.id || (key != null && it.clientId == key)
        }
        _messages.value = (without + message).distinctBy { it.id }.sortedBy { it.createdAt }
    }

    fun markRead(id: String) {
        val current = _settings.value ?: return
        val readAt = Instant.now().toString()
        val updated = EventMerge.markRead(_events.value, id, readAt)
        _events.value = updated
        scope.launch {
            eventStore.save(updated)
            runCatching { client.markRead(current, id) }
        }
    }

    suspend fun sendTest(kind: EventKind) {
        val current = settingsStore.settings.first()
        if (!current.isConfigured) return
        val title = if (kind == EventKind.Attention) "Preciso de você" else "Teste do Acabei"
        val message = if (kind == EventKind.Attention) {
            "O agente precisa de uma decisão sua para continuar."
        } else {
            "Se o celular vibrou, o caminho está ligado."
        }
        val event = client.sendEvent(current, kind, title, message)
        val updated = EventMerge.prepend(_events.value, event)
        _events.value = updated
        eventStore.save(updated)
        _incoming.tryEmit(event)
    }

    private fun handleMessage(message: WsMessage) {
        when (message.type) {
            "snapshot" -> {
                val merged = EventMerge.merge(_events.value, message.events)
                _events.value = merged
                scope.launch { eventStore.save(merged) }
                _messages.value = mergeMessages(_messages.value, message.messages)
                _agent.value = message.agent
                if (message.features.isNotEmpty()) {
                    _chatSupported.value = message.features.contains("messages")
                }
            }
            "event" -> {
                val event = message.event ?: return
                val existed = _events.value.any { it.id == event.id }
                val updated = EventMerge.prepend(_events.value, event)
                _events.value = updated
                scope.launch { eventStore.save(updated) }
                if (!existed) _incoming.tryEmit(event)
            }
            "read" -> {
                val id = message.id ?: return
                val readAt = message.readAt ?: Instant.now().toString()
                val updated = EventMerge.markRead(_events.value, id, readAt)
                _events.value = updated
                scope.launch { eventStore.save(updated) }
            }
            "read-all" -> {
                val updated = EventMerge.markAllRead(_events.value, Instant.now().toString())
                _events.value = updated
                scope.launch { eventStore.save(updated) }
            }
            "message" -> message.message?.let { upsertMessage(it) }
            "message-status" -> {
                val update = message.message
                if (update != null) {
                    upsertMessage(update)
                } else {
                    val id = message.id ?: return
                    val status = MessageStatus.fromWire(message.status)
                    _messages.value = _messages.value.map {
                        if (it.id == id) it.copy(status = status) else it
                    }
                }
            }
            "reply" -> message.message?.let { replyMessage ->
                val hadReply = _messages.value.firstOrNull {
                    it.id == replyMessage.id || (replyMessage.clientId != null && it.clientId == replyMessage.clientId)
                }?.reply != null
                upsertMessage(replyMessage)
                if (!hadReply && replyMessage.reply != null) _incomingReplies.tryEmit(replyMessage)
            }
            "agent" -> _agent.value = message.agent
            "messages-cleared" -> {
                _messages.value = emptyList()
            }
            "clear" -> {
                _events.value = emptyList()
                scope.launch { eventStore.save(emptyList()) }
            }
        }
    }
}

package com.micaelsan.acabei.data

import android.content.Context
import java.time.Instant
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
        val remote = client.fetchEvents(current)
        val merged = EventMerge.merge(_events.value, remote)
        _events.value = merged
        eventStore.save(merged)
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
            "clear" -> {
                _events.value = emptyList()
                scope.launch { eventStore.save(emptyList()) }
            }
        }
    }
}

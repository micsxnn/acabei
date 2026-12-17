package com.micaelsan.acabei.data

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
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
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.WebSocket
import com.micaelsan.acabei.BuildConfig
import com.micaelsan.acabei.util.Backoff
import com.micaelsan.acabei.util.Pairing
import java.util.concurrent.TimeUnit

sealed interface ConnectionState {
    data object Disconnected : ConnectionState
    data object Connecting : ConnectionState
    data class Connected(val remote: Boolean) : ConnectionState
    data class Error(val message: String) : ConnectionState
}

class AcabeiRepository(context: Context) {
    private val appContext = context.applicationContext
    private val settingsStore = SettingsStore(appContext)
    private val eventStore = EventStore(appContext)
    private val updateStore = UpdateStore(appContext)
    private val client = AcabeiClient()
    // verificação de pareamento: falha rápido no caminho que não responde
    // (ex.: QR com endereço de fora e celular longe da LAN)
    private val probeClient = AcabeiClient(
        AcabeiClient.defaultClient().newBuilder()
            .connectTimeout(4, TimeUnit.SECONDS)
            .readTimeout(8, TimeUnit.SECONDS)
            .callTimeout(10, TimeUnit.SECONDS)
            .retryOnConnectionFailure(false)
            .build(),
    )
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

    private val _questions = MutableStateFlow<List<Question>>(emptyList())
    val questions: StateFlow<List<Question>> = _questions.asStateFlow()

    private val _incomingQuestions = MutableSharedFlow<Question>(extraBufferCapacity = 16)
    val incomingQuestions = _incomingQuestions.asSharedFlow()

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

    // estado do acesso de fora conforme o hub relata (ativo, bloqueado, motivo…)
    private val _remote = MutableStateFlow<RemoteInfo?>(null)
    val remote: StateFlow<RemoteInfo?> = _remote.asStateFlow()

    private var socket: WebSocket? = null
    private var connectionJob: Job? = null
    // último endpoint que funcionou; preferido na próxima tentativa
    @Volatile private var activeUrl: String? = null
    // IPv6 global que o hub anuncia (não precisa de mapeamento no roteador)
    @Volatile private var ipv6Url: String? = null
    // memória de falha por endpoint: tenta primeiro o que não falhou recentemente
    private val recentFailures = java.util.concurrent.ConcurrentHashMap<String, Long>()
    // última consulta ao GitHub que deu certo (sem token são 60/hora) e
    // última tentativa: falha não pode travar a checagem por uma hora
    @Volatile private var lastGithubSuccessAt = 0L
    @Volatile private var lastGithubAttemptAt = 0L

    private fun hubPort(url: String): Int =
        runCatching { java.net.URI(url).port }.getOrNull()?.takeIf { it > 0 } ?: 4747

    private fun applyRemoteInfo(info: RemoteInfo) {
        _remote.value = info
        val publicUrl = info.publicUrl?.takeIf { it.isNotBlank() }
        if (publicUrl != null) {
            scope.launch {
                val current = settingsStore.settings.first()
                if (current.publicUrl != publicUrl) {
                    updateSettings { it.copy(publicUrl = publicUrl) }
                }
            }
        }
        val address = info.ipv6.firstOrNull { it.isNotBlank() }?.trim()
        val directIpv6 = address?.let { "http://[$it]:${hubPort(_settings.value?.serverUrl.orEmpty())}" }
        ipv6Url = directIpv6
        // guarda o IPv6 atual do hub para continuar alcançando de fora mesmo
        // depois de reiniciar o app ou trocar de rede
        if (directIpv6 != null) {
            scope.launch {
                val current = settingsStore.settings.first()
                if (current.ipv6Url != directIpv6) {
                    updateSettings { it.copy(ipv6Url = directIpv6) }
                }
            }
        }
    }

    init {
        // atualização conhecida sobrevive ao reinício do app: o card aparece
        // mesmo sem conexão nenhuma, e some se for da versão já instalada
        scope.launch {
            val persisted = updateStore.update.first()
            if (persisted == null) return@launch
            if (UpdateCheck.isVersionNewer(persisted.version, BuildConfig.VERSION_NAME)) {
                _update.value = persisted
            } else {
                updateStore.save(null)
            }
        }
        scope.launch {
            settingsStore.settings.collect { _settings.value = it }
        }
        // checagem de atualização roda na abertura do app, pareado ou não:
        // ela só precisa de internet, não do hub nem do serviço em segundo plano
        scope.launch { runCatching { checkForUpdate() } }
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
        // trocar de Wi-Fi para 4G (ou voltar) cancela o backoff e tenta o
        // próximo caminho na hora, sem esperar o relógio de reconexão
        runCatching {
            val cm = appContext.getSystemService(ConnectivityManager::class.java)
            cm?.registerDefaultNetworkCallback(object : ConnectivityManager.NetworkCallback() {
                override fun onAvailable(network: Network) {
                    scope.launch { reconnectOnNetworkAvailable() }
                }
            })
        }
    }

    private suspend fun reconnectOnNetworkAvailable() {
        val current = settingsStore.settings.first()
        if (!current.isConfigured) return
        if (_connection.value is ConnectionState.Connected && socket != null) return
        synchronized(this) {
            stopConnection()
            _connection.value = ConnectionState.Connecting
            connect()
        }
    }

    @Synchronized
    fun ensureConnected() {
        if (socket == null && connectionJob?.isActive != true) connect()
    }

    @Synchronized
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

                val candidates = endpointCandidates(current)
                var connectedUrl: String? = null
                for (url in candidates) {
                    _connection.value = ConnectionState.Connecting
                    val opened = CompletableDeferred<Boolean>()
                    val closed = CompletableDeferred<String?>()
                    val ws = client.openSocket(
                        settings = current.withEndpoint(url),
                        onOpen = {
                            attempt = 0
                            opened.complete(true)
                            activeUrl = url
                            recentFailures.clear()
                            _connection.value = ConnectionState.Connected(remote = url != current.serverUrl)
                        },
                        onMessage = ::handleMessage,
                        onClosed = { reason -> closed.complete(reason) },
                    )
                    socket = ws

                    // espera abrir (ou falhar rápido): se o caminho está
                    // morto, parte para o próximo candidato na hora
                    val didOpen = withTimeoutOrNull(OPEN_TIMEOUT_MS) {
                        kotlinx.coroutines.selects.select<Boolean> {
                            opened.onAwait { true }
                            closed.onAwait { false }
                        }
                    } ?: false
                    if (!didOpen) {
                        socket = null
                        recentFailures[url] = System.currentTimeMillis()
                        runCatching { ws.cancel() }
                        continue
                    }

                    // abriu: fica vivo até cair
                    val reason = closed.await()
                    socket = null
                    connectedUrl = url

                    if (reason == "auth") {
                        _connection.value = ConnectionState.Error("O hub recusou o token.")
                        return@launch
                    }
                    break
                }

                if (!isActive) break
                if (connectedUrl == null && candidates.isEmpty()) {
                    _connection.value = ConnectionState.Disconnected
                    return@launch
                }
                _connection.value = ConnectionState.Disconnected
                delay(Backoff.delayMs(attempt) + Random.nextLong(0, 500))
                attempt += 1
            }
        }
    }

    // ordem de tentativa: último caminho que funcionou, depois rede local,
    // endereço público do roteador, IPv6 do hub e IPv6 guardado no pareamento
    private fun endpointCandidates(current: AcabeiSettings): List<String> =
        ConnectionPlan.candidates(
            lanUrl = current.serverUrl,
            publicUrl = current.publicUrl,
            announcedIpv6Url = ipv6Url,
            storedIpv6Url = current.ipv6Url,
            activeUrl = activeUrl,
            failures = recentFailures.toMap(),
        )

    private fun AcabeiSettings.withEndpoint(url: String): AcabeiSettings =
        if (url.isBlank() || url == serverUrl) this else copy(serverUrl = url)

    // quando conectado por fora, todas as chamadas HTTP saem pelo caminho vivo
    private suspend fun resolvedSettings(): AcabeiSettings =
        settingsStore.settings.first().withEndpoint(activeUrl.orEmpty())

    companion object {
        private const val OPEN_TIMEOUT_MS = 10_000L
        private const val GITHUB_CHECK_MIN_INTERVAL_MS = 60 * 60 * 1000L
        private const val GITHUB_RETRY_MIN_INTERVAL_MS = 5 * 60 * 1000L
    }

    @Synchronized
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
        // atualização primeiro: ela não depende do hub, então nem a falta de
        // pareamento nem um hub fora do ar podem impedir a checagem
        runCatching { checkForUpdate() }
        val current = resolvedSettings()
        if (!current.isConfigured) return
        val state = client.fetchState(current)
        val merged = EventMerge.merge(_events.value, state.events)
        _events.value = merged
        eventStore.save(merged)
        _messages.value = mergeMessages(_messages.value, state.messages)
        applyQuestions(state.questions)
        _agent.value = state.agent
        _chatSupported.value = state.features.contains("messages")
        state.remote?.let { applyRemoteInfo(it) }
    }

    suspend fun checkForUpdate() {
        // GitHub direto: só precisa de internet, dispensa o hub e o pareamento.
        // Sem token o GitHub aceita 60 consultas/hora — não mais que uma por hora aqui.
        val now = System.currentTimeMillis()
        val mayQueryGithub =
            now - lastGithubSuccessAt >= GITHUB_CHECK_MIN_INTERVAL_MS &&
                now - lastGithubAttemptAt >= GITHUB_RETRY_MIN_INTERVAL_MS
        val fromGithub = if (mayQueryGithub) {
            lastGithubAttemptAt = now
            runCatching { client.fetchGithubRelease() }.getOrNull()
                .also { if (it != null) lastGithubSuccessAt = now }
        } else {
            null
        }
        if (fromGithub != null) {
            applyUpdate(fromGithub)
            return
        }
        // sem internet? o hub ainda pode saber de versão nova (update.json local)
        val current = resolvedSettings()
        if (!current.isConfigured) return
        val fromHub = runCatching { client.fetchUpdate(current) }.getOrNull() ?: return
        applyUpdate(fromHub)
    }

    private suspend fun applyUpdate(info: UpdateInfo) {
        if (!UpdateCheck.isVersionNewer(info.version, BuildConfig.VERSION_NAME)) {
            _update.value = null
            updateStore.save(null)
            return
        }
        _update.value = info
        updateStore.save(info)
        val current = settingsStore.settings.first()
        if (current.lastNotifiedVersion != info.version) {
            updateSettings { it.copy(lastNotifiedVersion = info.version) }
            _incomingUpdates.tryEmit(info)
        }
    }

    // pareia só depois de falar de verdade com o hub (token válido e
    // resposta de estado); a UI mostra conectado ou o motivo do erro
    suspend fun pair(pairing: Pairing): PairingResult {
        val current = settingsStore.settings.first()
        val desired = current.copy(
            serverUrl = pairing.serverUrl,
            token = pairing.token,
            publicUrl = pairing.publicUrl.orEmpty(),
            ipv6Url = pairing.ipv6Url.orEmpty(),
        )
        val endpoints = PairingCheck.endpoints(pairing)
        val failed = mutableListOf<String>()
        var verified: StateResponse? = null
        var verifiedUrl: String? = null
        var lastError: Throwable? = null
        for (url in endpoints) {
            try {
                val state = probeClient.checkHub(desired.copy(serverUrl = url))
                verified = state
                verifiedUrl = url
                break
            } catch (error: Exception) {
                lastError = error
                if (error is HubHttpException && (error.status == 401 || error.status == 403)) break
                failed.add(url)
            }
        }
        val state = verified
        val endpoint = verifiedUrl
        if (state == null || endpoint == null) {
            return PairingResult.Failure(PairingCheck.failureMessage(lastError))
        }

        val merged = EventMerge.merge(_events.value, state.events)
        _events.value = merged
        eventStore.save(merged)
        _messages.value = mergeMessages(_messages.value, state.messages)
        applyQuestions(state.questions)
        _agent.value = state.agent
        _chatSupported.value = state.features.contains("messages")
        state.remote?.let { applyRemoteInfo(it) }

        val announcedIpv6 = state.remote?.ipv6
            ?.firstOrNull { it.isNotBlank() }
            ?.trim()
            ?.let { "http://[$it]:${hubPort(pairing.serverUrl)}" }
        val directIpv6 = announcedIpv6 ?: pairing.ipv6Url?.takeIf { it.isNotBlank() }
        val livePublicUrl = state.remote?.publicUrl?.takeIf { it.isNotBlank() }
        val paired = desired.copy(
            publicUrl = livePublicUrl ?: pairing.publicUrl.orEmpty(),
            ipv6Url = directIpv6.orEmpty(),
        )
        settingsMutex.withLock { settingsStore.save(paired) }
        activeUrl = endpoint
        ipv6Url = directIpv6
        recentFailures.clear()
        failed.forEach { url -> recentFailures[url] = System.currentTimeMillis() }
        if (socket == null && connectionJob?.isActive != true) {
            _connection.value = ConnectionState.Connecting
            connect()
        }
        return PairingResult.Connected(endpoint = endpoint)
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
        val current = resolvedSettings()
        if (current.isConfigured) client.clearEvents(current)
        _events.value = emptyList()
        eventStore.save(emptyList())
    }

    suspend fun sendMessage(text: String, quote: ChatQuote? = null) {
        val current = resolvedSettings()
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
        val current = resolvedSettings()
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
        val current = resolvedSettings()
        if (current.isConfigured) {
            client.clearMessages(current)
            runCatching { client.clearQuestions(current) }
        }
        _messages.value = emptyList()
        _questions.value = _questions.value.filter { it.status == "pending" }
        _chatSeenAt.value = System.currentTimeMillis()
    }

    suspend fun answerQuestion(
        questionId: String,
        text: String? = null,
        optionIndex: Int? = null,
        via: String = "app",
    ): Question {
        val current = resolvedSettings()
        if (!current.isConfigured) throw IllegalStateException("hub não configurado")
        val cleanText = text?.trim()?.takeIf { it.isNotEmpty() }
        if (optionIndex == null && cleanText == null) {
            throw IllegalArgumentException("resposta vazia")
        }
        val answered = client.answerQuestion(
            settings = current,
            questionId = questionId,
            text = cleanText,
            optionIndex = optionIndex,
            via = via,
        )
        upsertQuestion(answered)
        return answered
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

    private fun applyQuestions(incoming: List<Question>) {
        val merged = QuestionMerge.merge(_questions.value, incoming)
        _questions.value = merged
        // o serviço deduplica; só emite o que continua pendente depois do
        // merge (snapshot atrasado não ressuscita pergunta já respondida)
        for (question in QuestionMerge.pendingToNotify(merged, incoming)) {
            _incomingQuestions.tryEmit(question)
        }
    }

    private fun upsertQuestion(question: Question): Question {
        val existing = _questions.value.firstOrNull { it.id == question.id }
        val chosen = if (
            existing != null && existing.status != "pending" && question.status == "pending"
        ) {
            existing
        } else {
            question
        }
        _questions.value = (_questions.value.filterNot { it.id == question.id } + chosen)
            .sortedBy { it.createdAt }
            .takeLast(50)
        return chosen
    }

    // resposta recusada porque a pergunta expirou/sumiu no hub: encerra local
    fun markQuestionTerminal(questionId: String, status: String = "expired") {
        val current = _questions.value.firstOrNull { it.id == questionId } ?: return
        if (current.status == "pending") {
            upsertQuestion(current.copy(status = status, answer = null))
        }
    }

    private fun upsertMessage(message: ChatMessage) {
        val key = message.clientId
        val without = _messages.value.filterNot {
            it.id == message.id || (key != null && it.clientId == key)
        }
        _messages.value = (without + message).distinctBy { it.id }.sortedBy { it.createdAt }
    }

    fun markRead(id: String) {
        val current = _settings.value?.withEndpoint(activeUrl.orEmpty()) ?: return
        val readAt = Instant.now().toString()
        val updated = EventMerge.markRead(_events.value, id, readAt)
        _events.value = updated
        scope.launch {
            eventStore.save(updated)
            runCatching { client.markRead(current, id) }
        }
    }

    suspend fun sendTest(kind: EventKind) {
        val current = resolvedSettings()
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
                applyQuestions(message.questions)
                _agent.value = message.agent
                if (message.features.isNotEmpty()) {
                    _chatSupported.value = message.features.contains("messages")
                }
                message.remote?.let { applyRemoteInfo(it) }
            }
            "remote" -> message.remote?.let { applyRemoteInfo(it) }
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
            "question" -> {
                val question = message.question ?: return
                val current = upsertQuestion(question)
                if (current.status == "pending") _incomingQuestions.tryEmit(current)
            }
            "question-answered", "question-expired" ->
                message.question?.let { upsertQuestion(it) }
            "questions-cleared" -> {
                _questions.value = _questions.value.filter { it.status == "pending" }
            }
            "clear" -> {
                _events.value = emptyList()
                scope.launch { eventStore.save(emptyList()) }
            }
        }
    }
}

package com.micaelsan.acabei.data

import com.micaelsan.acabei.util.AcabeiUrls
import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener

class AcabeiClient(
    private val http: OkHttpClient = defaultClient(),
) {
    private val jsonMediaType = "application/json; charset=utf-8".toMediaType()

    suspend fun fetchEvents(settings: AcabeiSettings): List<AcabeiEvent> = withContext(Dispatchers.IO) {
        val request = request(settings, "/api/events?limit=200").get().build()
        http.newCall(request).execute().use { response ->
            val body = response.requireBody()
            EventJson.decodeEventList(body)
        }
    }

    suspend fun fetchState(settings: AcabeiSettings): StateResponse = withContext(Dispatchers.IO) {
        val request = request(settings, "/api/state").get().build()
        http.newCall(request).execute().use { response ->
            val body = response.requireBody()
            EventJson.decodeState(body) ?: StateResponse()
        }
    }

    // pareamento: exige resposta de estado válida do hub (não aceita
    // portal cativo devolvendo HTML com 200) e respeita o status HTTP
    suspend fun checkHub(settings: AcabeiSettings): StateResponse = withContext(Dispatchers.IO) {
        val request = request(settings, "/api/state").get().build()
        http.newCall(request).execute().use { response ->
            val body = response.requireBody()
            EventJson.decodeState(body) ?: throw IOException("resposta inválida do hub")
        }
    }

    suspend fun fetchUpdate(settings: AcabeiSettings): UpdateInfo? = withContext(Dispatchers.IO) {
        val request = request(settings, "/api/update").get().build()
        http.newCall(request).execute().use { response ->
            if (response.code == 404) return@withContext null
            val body = response.requireBody()
            EventJson.json.decodeFromString(UpdateInfo.serializer(), body)
        }
    }

    // release mais recente direto do GitHub: só precisa de internet, sem o hub
    suspend fun fetchGithubRelease(): UpdateInfo? = withContext(Dispatchers.IO) {
        val request = Request.Builder()
            .url("https://api.github.com/repos/micsxnn/acabei/releases/latest")
            .header("Accept", "application/vnd.github+json")
            .header("User-Agent", "acabei-android")
            .get()
            .build()
        http.newCall(request).execute().use { response ->
            if (!response.isSuccessful) return@withContext null
            val release = EventJson.json.decodeFromString(GithubRelease.serializer(), response.requireBody())
            UpdateCheck.toUpdateInfo(release)
        }
    }

    suspend fun sendMessage(
        settings: AcabeiSettings,
        clientId: String,
        text: String,
        quote: ChatQuote? = null,
    ): ChatMessage = withContext(Dispatchers.IO) {
        val payload = EventJson.json.encodeToString(
            SendMessageRequest.serializer(),
            SendMessageRequest(clientId = clientId, text = text, quote = quote),
        )
        val request = request(settings, "/api/messages")
            .post(payload.toRequestBody(jsonMediaType))
            .build()
        http.newCall(request).execute().use { response ->
            val body = response.requireBody()
            EventJson.json.decodeFromString(MessageResponse.serializer(), body).message
        }
    }

    suspend fun clearMessages(settings: AcabeiSettings) = withContext(Dispatchers.IO) {
        val request = request(settings, "/api/messages").delete().build()
        http.newCall(request).execute().use { response -> response.requireSuccess() }
    }

    suspend fun answerQuestion(
        settings: AcabeiSettings,
        questionId: String,
        text: String? = null,
        optionIndex: Int? = null,
        via: String = "app",
    ): Question = withContext(Dispatchers.IO) {
        val payload = EventJson.encodeAnswer(optionIndex, via, text)
        val encodedId = android.net.Uri.encode(questionId)
        val request = request(settings, "/api/questions/$encodedId/answer")
            .post(payload.toRequestBody(jsonMediaType))
            .build()
        http.newCall(request).execute().use { response ->
            val body = response.requireBody()
            EventJson.decodeQuestionResponse(body)?.question
                ?: throw IOException("resposta inválida do hub")
        }
    }

    suspend fun clearQuestions(settings: AcabeiSettings) = withContext(Dispatchers.IO) {
        val request = request(settings, "/api/questions").delete().build()
        http.newCall(request).execute().use { response -> response.requireSuccess() }
    }

    suspend fun markRead(settings: AcabeiSettings, id: String) = withContext(Dispatchers.IO) {
        val request = request(settings, "/api/events/$id/read")
            .post(ByteArray(0).toRequestBody(null))
            .build()
        http.newCall(request).execute().use { response -> response.requireSuccess() }
    }

    suspend fun clearEvents(settings: AcabeiSettings) = withContext(Dispatchers.IO) {
        val request = request(settings, "/api/events").delete().build()
        http.newCall(request).execute().use { response -> response.requireSuccess() }
    }

    suspend fun sendEvent(
        settings: AcabeiSettings,
        kind: EventKind,
        title: String,
        message: String,
    ): AcabeiEvent = withContext(Dispatchers.IO) {
        val payload = EventJson.encodeCreateEvent(
            CreateEventRequest(
                kind = kind,
                title = title,
                message = message,
                project = "acabei",
                source = settings.deviceName.ifBlank { "android" },
            ),
        )
        val request = request(settings, "/api/events")
            .post(payload.toRequestBody(jsonMediaType))
            .build()
        http.newCall(request).execute().use { response ->
            val body = response.requireBody()
            EventJson.json.decodeFromString(EventResponse.serializer(), body).event
        }
    }

    fun openSocket(
        settings: AcabeiSettings,
        onOpen: () -> Unit,
        onMessage: (WsMessage) -> Unit,
        onClosed: (String?) -> Unit,
    ): WebSocket {
        val request = Request.Builder()
            .url(AcabeiUrls.websocketUrl(settings.serverUrl, settings.token))
            .build()
        return http.newWebSocket(
            request,
            object : WebSocketListener() {
                override fun onOpen(webSocket: WebSocket, response: Response) {
                    onOpen()
                }

                override fun onMessage(webSocket: WebSocket, text: String) {
                    EventJson.decodeWsMessage(text)?.let(onMessage)
                }

                override fun onClosing(webSocket: WebSocket, code: Int, reason: String) {
                    webSocket.close(1000, null)
                    onClosed(if (code == 1008) "auth" else null)
                }

                override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
                    onClosed(null)
                }

                override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                    onClosed(null)
                }
            },
        )
    }

    private fun request(settings: AcabeiSettings, path: String): Request.Builder {
        return Request.Builder()
            .url("${settings.serverUrl.trimEnd('/')}$path")
            .header("Authorization", "Bearer ${settings.token}")
    }

    private fun Response.requireSuccess() {
        if (!isSuccessful) throw HubHttpException(code, "hub respondeu $code")
    }

    private fun Response.requireBody(): String {
        requireSuccess()
        return body?.string().orEmpty()
    }

    companion object {
        fun defaultClient(): OkHttpClient = OkHttpClient.Builder()
            .connectTimeout(8, TimeUnit.SECONDS)
            .readTimeout(20, TimeUnit.SECONDS)
            .writeTimeout(20, TimeUnit.SECONDS)
            .pingInterval(20, TimeUnit.SECONDS)
            .retryOnConnectionFailure(true)
            .build()
    }
}

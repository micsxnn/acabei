package com.micaelsan.acabei.data

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.json.Json

@Serializable
enum class EventKind {
    @SerialName("done")
    Done,

    @SerialName("attention")
    Attention,
}

@Serializable
data class AcabeiEvent(
    val id: String,
    val kind: EventKind,
    val title: String,
    val message: String = "",
    val project: String = "",
    val source: String = "",
    val createdAt: String,
    val readAt: String? = null,
)

@Serializable
data class EventList(
    val events: List<AcabeiEvent> = emptyList(),
)

@Serializable
data class EventResponse(
    val event: AcabeiEvent,
)

@Serializable
data class CreateEventRequest(
    val kind: EventKind,
    val title: String,
    val message: String,
    val project: String = "",
    val source: String = "android",
)

@Serializable
enum class MessageStatus {
    @SerialName("queued")
    Queued,

    @SerialName("claimed")
    Claimed,

    @SerialName("delivered")
    Delivered,

    @SerialName("replied")
    Replied,

    @SerialName("sending")
    Sending,

    @SerialName("failed")
    Failed;

    companion object {
        fun fromWire(value: String?): MessageStatus = when (value) {
            "queued" -> Queued
            "claimed" -> Claimed
            "delivered" -> Delivered
            "replied" -> Replied
            "sending" -> Sending
            "failed" -> Failed
            else -> Queued
        }
    }
}

@Serializable
data class ChatReply(
    val text: String,
    val createdAt: String,
)

@Serializable
data class ChatQuote(
    val id: String? = null,
    val text: String,
)

@Serializable
data class ChatMessage(
    val id: String,
    val clientId: String? = null,
    val text: String,
    val quote: ChatQuote? = null,
    val createdAt: String,
    val status: MessageStatus = MessageStatus.Queued,
    val reply: ChatReply? = null,
)

@Serializable
data class QuestionAnswer(
    val text: String,
    val optionIndex: Int? = null,
    val via: String? = null,
    val createdAt: String = "",
)

@Serializable
data class Question(
    val id: String,
    val text: String,
    val options: List<String> = emptyList(),
    val project: String = "",
    val source: String = "",
    val createdAt: String,
    val expiresAt: String = "",
    val status: String = "pending",
    val answer: QuestionAnswer? = null,
)

@Serializable
data class QuestionsResponse(
    val questions: List<Question> = emptyList(),
)

@Serializable
data class QuestionResponse(
    val question: Question,
    val duplicate: Boolean = false,
)

@Serializable
data class AnswerQuestionRequest(
    val text: String? = null,
    val optionIndex: Int? = null,
    val via: String? = null,
)

@Serializable
data class AgentPresence(
    val agent: String? = null,
    val active: Boolean = false,
    val online: Boolean = false,
    val sessionID: String? = null,
    val project: String? = null,
    val lastSeen: String? = null,
)

@Serializable
data class ServerInfo(
    val version: String? = null,
    val port: Int? = null,
)

@Serializable
data class RemoteInfo(
    val status: String? = null,
    val publicUrl: String? = null,
    val lanUrl: String? = null,
    val wanIp: String? = null,
    val externalPort: Int? = null,
    val ipv6: List<String> = emptyList(),
    val reason: String? = null,
)

@Serializable
data class StateResponse(
    val events: List<AcabeiEvent> = emptyList(),
    val messages: List<ChatMessage> = emptyList(),
    val questions: List<Question> = emptyList(),
    val agent: AgentPresence? = null,
    val features: List<String> = emptyList(),
    val remote: RemoteInfo? = null,
    val server: ServerInfo? = null,
)

@Serializable
data class MessagesResponse(
    val messages: List<ChatMessage> = emptyList(),
)

@Serializable
data class MessageResponse(
    val message: ChatMessage,
)

@Serializable
data class UpdateInfo(
    val version: String,
    val versionCode: Int,
    val notes: List<String> = emptyList(),
    val url: String,
    val publishedAt: String? = null,
)

@Serializable
data class GithubAsset(
    val name: String? = null,
    @SerialName("browser_download_url")
    val browserDownloadUrl: String? = null,
)

@Serializable
data class GithubRelease(
    @SerialName("tag_name")
    val tagName: String? = null,
    @SerialName("html_url")
    val htmlUrl: String? = null,
    @SerialName("published_at")
    val publishedAt: String? = null,
    val body: String? = null,
    val assets: List<GithubAsset> = emptyList(),
)

@Serializable
data class SendMessageRequest(
    val clientId: String,
    val text: String,
    val quote: ChatQuote? = null,
)

@Serializable
data class WsMessage(
    val type: String? = null,
    val events: List<AcabeiEvent> = emptyList(),
    val event: AcabeiEvent? = null,
    val messages: List<ChatMessage> = emptyList(),
    val message: ChatMessage? = null,
    val questions: List<Question> = emptyList(),
    val question: Question? = null,
    val agent: AgentPresence? = null,
    val features: List<String> = emptyList(),
    val remote: RemoteInfo? = null,
    val id: String? = null,
    val status: String? = null,
    val readAt: String? = null,
)

object EventJson {
    val json: Json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
        explicitNulls = false
    }

    fun decodeEvents(text: String?): List<AcabeiEvent> {
        if (text.isNullOrBlank()) return emptyList()
        return runCatching { json.decodeFromString<EventList>(text).events }.getOrDefault(emptyList())
    }

    fun encodeEvents(events: List<AcabeiEvent>): String {
        return json.encodeToString(EventList.serializer(), EventList(events))
    }

    fun decodeUpdate(text: String?): UpdateInfo? {
        if (text.isNullOrBlank()) return null
        return runCatching { json.decodeFromString(UpdateInfo.serializer(), text) }.getOrNull()
    }

    fun decodeWsMessage(text: String): WsMessage? {
        return runCatching { json.decodeFromString<WsMessage>(text) }.getOrNull()
    }

    fun decodeEventList(text: String): List<AcabeiEvent> {
        return runCatching { json.decodeFromString<EventList>(text).events }.getOrDefault(emptyList())
    }

    fun decodeState(text: String): StateResponse? {
        return runCatching { json.decodeFromString<StateResponse>(text) }.getOrNull()
    }

    fun decodeMessage(text: String): ChatMessage? {
        return runCatching { json.decodeFromString<MessageResponse>(text).message }.getOrNull()
    }

    fun decodeQuestionResponse(text: String?): QuestionResponse? {
        if (text.isNullOrBlank()) return null
        return runCatching { json.decodeFromString<QuestionResponse>(text) }.getOrNull()
    }

    fun encodeAnswer(optionIndex: Int?, via: String? = "app", text: String? = null): String {
        return json.encodeToString(
            AnswerQuestionRequest.serializer(),
            AnswerQuestionRequest(text = text, optionIndex = optionIndex, via = via),
        )
    }

    fun encodeCreateEvent(request: CreateEventRequest): String {
        return json.encodeToString(CreateEventRequest.serializer(), request)
    }
}

class HubHttpException(val status: Int, message: String) : java.io.IOException(message)

object QuestionFailure {
    // 409 (expirou) e 404 (não existe mais) não são falha de conexão:
    // a notificação deve sumir, não pedir para tentar de novo.
    fun terminalStatus(error: Throwable): String? = when {
        error is HubHttpException && (error.status == 409 || error.status == 404) -> "expired"
        else -> null
    }
}

object QuestionMerge {
    private const val HISTORY_LIMIT = 50

    fun merge(
        current: List<Question>,
        incoming: List<Question>,
        limit: Int = HISTORY_LIMIT,
    ): List<Question> {
        val localById = current.associateBy { it.id }
        val merged = LinkedHashMap<String, Question>()
        for (remote in incoming) {
            val local = localById[remote.id]
            merged[remote.id] = if (local != null && local.status != "pending" && remote.status == "pending") {
                local
            } else {
                remote
            }
        }
        // snapshot antigo pode não ter a pergunta que acabou de chegar por WS:
        // pendente local que sumiu do incoming continua valendo até resposta/expiração
        for (local in current) {
            if (local.status == "pending" && !merged.containsKey(local.id)) {
                merged[local.id] = local
            }
        }
        return merged.values
            .distinctBy { it.id }
            .sortedBy { it.createdAt }
            .takeLast(limit)
    }

    // só notifica o que continua pendente depois do merge: evento/snapshot
    // atrasado não pode ressuscitar notificação de pergunta já respondida
    fun pendingToNotify(merged: List<Question>, incoming: List<Question>): List<Question> {
        val mergedById = merged.associateBy { it.id }
        return incoming
            .mapNotNull { mergedById[it.id] }
            .filter { it.status == "pending" }
            .distinctBy { it.id }
    }

    fun pending(questions: List<Question>): List<Question> =
        questions.filter { it.status == "pending" }
}

object EventMerge {
    private const val HISTORY_LIMIT = 200

    fun merge(current: List<AcabeiEvent>, incoming: List<AcabeiEvent>): List<AcabeiEvent> {
        val currentById = current.associateBy { it.id }
        val merged = incoming.map { remote ->
            val local = currentById[remote.id]
            if (local?.readAt != null && remote.readAt == null) {
                remote.copy(readAt = local.readAt)
            } else {
                remote
            }
        }
        return merged.sortedByDescending { it.createdAt }.take(HISTORY_LIMIT)
    }

    fun prepend(current: List<AcabeiEvent>, event: AcabeiEvent): List<AcabeiEvent> {
        return (listOf(event) + current.filterNot { it.id == event.id }).take(HISTORY_LIMIT)
    }

    fun markRead(current: List<AcabeiEvent>, id: String, readAt: String): List<AcabeiEvent> {
        return current.map { if (it.id == id) it.copy(readAt = it.readAt ?: readAt) else it }
    }

    fun markAllRead(current: List<AcabeiEvent>, readAt: String): List<AcabeiEvent> {
        return current.map { if (it.readAt == null) it.copy(readAt = readAt) else it }
    }
}

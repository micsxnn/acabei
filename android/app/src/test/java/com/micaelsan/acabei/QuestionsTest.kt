package com.micaelsan.acabei

import com.micaelsan.acabei.data.EventJson
import com.micaelsan.acabei.data.HubHttpException
import com.micaelsan.acabei.data.Question
import com.micaelsan.acabei.data.QuestionAnswer
import com.micaelsan.acabei.data.QuestionFailure
import com.micaelsan.acabei.data.QuestionMerge
import java.io.IOException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class QuestionsTest {
    private fun question(
        id: String,
        createdAt: String,
        status: String = "pending",
        answerText: String? = null,
    ) = Question(
        id = id,
        text = "Pergunta $id",
        options = listOf("A", "B"),
        createdAt = createdAt,
        expiresAt = createdAt,
        status = status,
        answer = answerText?.let { QuestionAnswer(text = it, createdAt = createdAt) },
    )

    @Test
    fun merge_orders_by_created_at_and_keeps_multiple_pending() {
        val merged = QuestionMerge.merge(
            emptyList(),
            listOf(
                question("q2", "2026-12-16T10:00:02Z"),
                question("q1", "2026-12-16T10:00:01Z"),
                question("q3", "2026-12-16T10:00:03Z"),
            ),
        )
        assertEquals(listOf("q1", "q2", "q3"), merged.map { it.id })
        assertEquals(listOf("q1", "q2", "q3"), QuestionMerge.pending(merged).map { it.id })
    }

    @Test
    fun merge_does_not_downgrade_answered_or_expired() {
        val current = listOf(
            question("a", "2026-12-16T10:00:01Z", status = "answered", answerText = "B"),
            question("e", "2026-12-16T10:00:02Z", status = "expired"),
        )
        val stale = listOf(
            question("a", "2026-12-16T10:00:01Z", status = "pending"),
            question("e", "2026-12-16T10:00:02Z", status = "pending"),
        )
        val merged = QuestionMerge.merge(current, stale)
        assertEquals("answered", merged.first { it.id == "a" }.status)
        assertEquals("B", merged.first { it.id == "a" }.answer?.text)
        assertEquals("expired", merged.first { it.id == "e" }.status)
        assertTrue(QuestionMerge.pending(merged).isEmpty())
    }

    @Test
    fun merge_accepts_newer_terminal_and_caps_history() {
        val current = listOf(question("a", "2026-12-16T10:00:01Z"))
        val incoming = listOf(
            question("a", "2026-12-16T10:00:01Z", status = "answered", answerText = "A"),
            question("b", "2026-12-16T10:00:02Z"),
            question("c", "2026-12-16T10:00:03Z"),
        )
        val merged = QuestionMerge.merge(current, incoming, limit = 2)
        assertEquals(listOf("b", "c"), merged.map { it.id })
    }

    @Test
    fun merge_keeps_local_pending_missing_from_a_stale_snapshot() {
        val local = listOf(question("new", "2026-12-16T10:00:05Z"))
        val stale = listOf(question("old", "2026-12-16T10:00:01Z", status = "answered", answerText = "ok"))
        val merged = QuestionMerge.merge(local, stale)
        assertEquals(listOf("old", "new"), merged.map { it.id })
        assertEquals("pending", merged.first { it.id == "new" }.status)
    }

    @Test
    fun stale_pending_from_incoming_is_not_emitted_for_notification() {
        val local = listOf(
            question("a", "2026-12-16T10:00:01Z", status = "answered", answerText = "B"),
            question("e", "2026-12-16T10:00:02Z", status = "expired"),
        )
        val stale = listOf(
            question("a", "2026-12-16T10:00:01Z", status = "pending"),
            question("e", "2026-12-16T10:00:02Z", status = "pending"),
        )
        val merged = QuestionMerge.merge(local, stale)
        assertTrue(QuestionMerge.pendingToNotify(merged, stale).isEmpty())

        val incoming = listOf(question("fresh", "2026-12-16T10:00:03Z", status = "pending"))
        val withFresh = QuestionMerge.merge(local, incoming)
        assertEquals(
            listOf("fresh"),
            QuestionMerge.pendingToNotify(withFresh, incoming).map { it.id },
        )
    }

    @Test
    fun terminal_http_errors_are_classified_separately_from_network_failures() {
        assertEquals("expired", QuestionFailure.terminalStatus(HubHttpException(409, "expirada")))
        assertEquals("expired", QuestionFailure.terminalStatus(HubHttpException(404, "sumiu")))
        assertNull(QuestionFailure.terminalStatus(HubHttpException(500, "erro")))
        assertNull(QuestionFailure.terminalStatus(IOException("sem rede")))
    }

    @Test
    fun decodes_question_ws_events_and_answer_response() {
        val ws = EventJson.decodeWsMessage(
            """{"type":"question","question":{"id":"q1","text":"Qual?","options":["A","B"],"createdAt":"2026-12-16T10:00:00Z","expiresAt":"2026-12-16T10:15:00Z","status":"pending","answer":null}}""",
        )
        assertEquals("question", ws?.type)
        assertEquals("q1", ws?.question?.id)
        assertEquals(listOf("A", "B"), ws?.question?.options)

        val answered = EventJson.decodeQuestionResponse(
            """{"question":{"id":"q1","text":"Qual?","options":["A","B"],"createdAt":"2026-12-16T10:00:00Z","expiresAt":"2026-12-16T10:15:00Z","status":"answered","answer":{"text":"B","optionIndex":1,"via":"notification","createdAt":"2026-12-16T10:00:05Z"}},"duplicate":false}""",
        )
        assertEquals("B", answered?.question?.answer?.text)
        assertEquals(1, answered?.question?.answer?.optionIndex)
        assertEquals(false, answered?.duplicate)

        val snapshot = EventJson.decodeState(
            """{"questions":[{"id":"q2","text":"Outra?","createdAt":"2026-12-16T10:00:00Z","status":"pending"}]}""",
        )
        assertEquals("q2", snapshot?.questions?.firstOrNull()?.id)
        assertTrue(snapshot?.questions?.firstOrNull()?.options?.isEmpty() == true)
    }

    @Test
    fun encodes_answer_without_null_fields() {
        val encoded = EventJson.encodeAnswer(1, "notification")
        assertTrue(encoded.contains("\"optionIndex\":1"))
        assertTrue(encoded.contains("\"via\":\"notification\""))
        assertTrue(!encoded.contains("null"))
        val textOnly = EventJson.encodeAnswer(null, "app", "texto")
        assertTrue(textOnly.contains("\"text\":\"texto\""))
        assertTrue(!textOnly.contains("null"))
        assertNull(QuestionMerge.merge(emptyList(), emptyList()).firstOrNull())
    }
}

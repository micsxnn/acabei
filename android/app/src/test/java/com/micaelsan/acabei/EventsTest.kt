package com.micaelsan.acabei

import com.micaelsan.acabei.data.AcabeiEvent
import com.micaelsan.acabei.data.EventJson
import com.micaelsan.acabei.data.EventKind
import com.micaelsan.acabei.data.EventMerge
import com.micaelsan.acabei.data.MessageStatus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Test

class EventsTest {
    private fun event(
        id: String,
        readAt: String? = null,
        createdAt: String = "2026-12-11T12:00:00.000Z",
    ) = AcabeiEvent(
        id = id,
        kind = EventKind.Done,
        title = "Ação 🔔",
        message = "Acentuação não quebra o JSON.",
        project = "acabei",
        source = "test",
        createdAt = createdAt,
        readAt = readAt,
    )

    @Test
    fun decodes_accented_events_and_ignores_unknown_fields() {
        val json = """
            {"events":[{"id":"1","kind":"attention","title":"Ação 🔔","message":"você",
            "createdAt":"2026-12-11T12:00:00.000Z","readAt":null,"extra":true}]}
        """.trimIndent()
        val events = EventJson.decodeEventList(json)
        assertEquals(1, events.size)
        assertEquals(EventKind.Attention, events[0].kind)
        assertEquals("Ação 🔔", events[0].title)
    }

    @Test
    fun merge_keeps_local_read_state_and_deduplicates() {
        val local = listOf(event("1", readAt = "2026-12-11T12:05:00.000Z"), event("2"))
        val remote = listOf(event("1"), event("3"))
        val merged = EventMerge.merge(local, remote)
        assertEquals(2, merged.size)
        assertEquals("2026-12-11T12:05:00.000Z", merged.first { it.id == "1" }.readAt)
    }

    @Test
    fun prepend_puts_new_event_first_and_does_not_duplicate() {
        val current = listOf(event("1"))
        val once = EventMerge.prepend(current, event("2", createdAt = "2026-12-11T13:00:00.000Z"))
        val twice = EventMerge.prepend(once, event("2", createdAt = "2026-12-11T13:00:00.000Z"))
        assertEquals(listOf("2", "1"), twice.map { it.id })
    }

    @Test
    fun mark_read_and_mark_all() {
        val current = listOf(event("1"), event("2"))
        val one = EventMerge.markRead(current, "1", "2026-12-11T14:00:00.000Z")
        assertNotNull(one.first { it.id == "1" }.readAt)
        val all = EventMerge.markAllRead(one, "2026-12-11T15:00:00.000Z")
        assertEquals(2, all.count { !it.readAt.isNullOrBlank() })
    }

    @Test
    fun storage_round_trips() {
        val text = EventJson.encodeEvents(listOf(event("1")))
        val decoded = EventJson.decodeEvents(text)
        assertEquals("1", decoded.single().id)
    }
}


class ChatModelTest {
    @Test
    fun decodes_state_with_messages_and_agent() {
        val json = """
            {"events":[],"features":["events","messages","sounds"],
             "agent":{"agent":"opencode","active":true,"online":true,"project":"acabei"},
             "messages":[{"id":"m1","clientId":"c1","text":"oi","createdAt":"2026-12-12T12:00:00Z",
             "status":"replied","reply":{"text":"feito","createdAt":"2026-12-12T12:01:00Z"}}]}
        """.trimIndent()
        val state = EventJson.decodeState(json)
        assertEquals(1, state?.messages?.size)
        assertEquals(MessageStatus.Replied, state?.messages?.first()?.status)
        assertEquals("feito", state?.messages?.first()?.reply?.text)
        assertEquals(true, state?.agent?.online == true)
        assertEquals(true, state?.features?.contains("messages") == true)
    }

    @Test
    fun maps_wire_status() {
        assertEquals(MessageStatus.Queued, MessageStatus.fromWire("queued"))
        assertEquals(MessageStatus.Delivered, MessageStatus.fromWire("delivered"))
        assertEquals(MessageStatus.Replied, MessageStatus.fromWire("replied"))
        assertEquals(MessageStatus.Queued, MessageStatus.fromWire("desconhecido"))
    }
}

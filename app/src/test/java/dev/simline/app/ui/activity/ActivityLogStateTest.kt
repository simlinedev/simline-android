package dev.simline.app.ui.activity

import dev.simline.app.ui.activity.ActivityKind.Delivered
import dev.simline.app.ui.activity.ActivityKind.Failed
import dev.simline.app.ui.activity.ActivityKind.Forwarded
import dev.simline.app.ui.activity.ActivityKind.Queued
import dev.simline.app.ui.activity.ActivityKind.Received
import dev.simline.app.ui.activity.ActivityKind.Sending
import dev.simline.app.ui.activity.ActivityKind.Sent
import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.LocalDateTime
import java.time.ZoneId

class ActivityLogStateTest {

    private val zone = ZoneId.of("Africa/Addis_Ababa")
    private fun at(h: Int, m: Int = 0, day: Int = 27) =
        LocalDateTime.of(2026, 11, day, h, m).atZone(zone).toInstant().toEpochMilli()

    private fun item(id: String, kind: ActivityKind, t: Long) = ActivityItem(id, kind, "+251911234567", t)

    private fun ActivityLogState.apply(vararg items: ActivityItem) = items.fold(this) { s, i -> s.record(i, zone) }

    @Test fun `newest event first, one row per message`() {
        val s = ActivityLogState().apply(
            item("a", Queued, at(9)), item("b", Received, at(9, 1)), item("a", Sending, at(9, 2)), item("c", Received, at(9, 3)),
        )
        assertEquals(listOf("c", "a", "b"), s.items.map { it.id })
        assertEquals(Sending, s.items[1].kind)
    }

    @Test fun `keeps only the newest 50`() {
        val s = (1..60).fold(ActivityLogState()) { acc, i -> acc.record(item("m$i", Received, at(9) + i), zone) }
        assertEquals(50, s.items.size)
        assertEquals("m60", s.items.first().id)
        assertEquals("m11", s.items.last().id)
        assertEquals(60, s.received) // counters are not capped
    }

    @Test fun `sent counts once per message, received once per message`() {
        val s = ActivityLogState().apply(
            item("a", Queued, at(9)), item("a", Sending, at(9)), item("a", Sent, at(9)), item("a", Delivered, at(9)),
            item("b", Sending, at(9)), item("b", Failed, at(9)), // never left the radio
            item("c", Sent, at(9)), item("c", Failed, at(9)), // left the radio, then delivery failed
            item("in", Received, at(9)), item("in", Forwarded, at(9)), item("in", Received, at(9)),
        )
        assertEquals(2, s.sent)
        assertEquals(1, s.received)
    }

    @Test fun `counters reset at local midnight`() {
        val s = ActivityLogState().apply(item("a", Sent, at(23, 50)), item("b", Received, at(23, 55)))
        assertEquals(TodayCounts(sent = 1, received = 1, queued = 4), s.countsAt(at(23, 59), zone, queued = 4))
        // After midnight, before anything new happens: zero, but the queue is still the queue.
        assertEquals(TodayCounts(queued = 4), s.countsAt(at(0, 1, day = 28), zone, queued = 4))

        val next = s.apply(item("c", Sent, at(0, 5, day = 28)))
        assertEquals(TodayCounts(sent = 1, received = 0, queued = 0), next.countsAt(at(0, 6, day = 28), zone, queued = 0))
        assertEquals(listOf("c", "b", "a"), next.items.map { it.id }) // the feed itself is not cleared
    }

    @Test fun `relative times`() {
        val now = at(12)
        assertEquals(RelativeTime.Now, RelativeTime.of(now - 59_000, now, zone))
        assertEquals(RelativeTime.MinutesAgo(5), RelativeTime.of(now - 5 * 60_000, now, zone))
        assertEquals(RelativeTime.Today, RelativeTime.of(at(1), now, zone))
        assertEquals(RelativeTime.Yesterday, RelativeTime.of(at(23, day = 26), now, zone))
        assertEquals(RelativeTime.Earlier, RelativeTime.of(at(12, day = 20), now, zone))
    }
}

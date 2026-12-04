package dev.simline.app.sms

/**
 * Something the user may want to see on Home, derived from two persisted [SmsState]s, so it is
 * only ever reported for a change that is already on disk. Carries no message text.
 */
data class SmsActivity(
    /** Outbound message id, or inbound `localId`. */
    val id: String,
    val kind: Kind,
    /** Recipient (outbound) or sender (inbound). */
    val peer: String,
    val simSlot: Int?,
    val parts: Int,
    val errorCode: String?,
    val atMs: Long,
    /** For [Kind.Delivered]: time from hand-off to the radio until the last delivery report. */
    val deliveryMs: Long? = null,
) {
    enum class Kind { Queued, Sending, Sent, Delivered, Failed, Received, Forwarded }

    companion object {
        /**
         * What changed between [before] and [after]. One event per step a message took, in a
         * stable order; a jump straight to `delivered` also reports `sent` (delivery implies it).
         */
        fun between(before: SmsState, after: SmsState, now: Long, slotOf: (Int) -> Int?): List<SmsActivity> {
            val events = mutableListOf<SmsActivity>()
            for (m in after.outbound.values.sortedBy { it.seq }) {
                val prev = before.outbound[m.id]?.takeIf { it.attempt == m.attempt }
                val from = prev?.let(::rank) ?: -1
                val to = rank(m)
                if (to <= from) continue
                fun event(kind: Kind, deliveryMs: Long? = null) = SmsActivity(
                    id = m.id,
                    kind = kind,
                    peer = m.to,
                    simSlot = m.simSlot ?: m.subscriptionId?.let(slotOf),
                    parts = m.parts,
                    errorCode = m.errorCode,
                    atMs = now,
                    deliveryMs = deliveryMs,
                )
                when {
                    m.phase == OutboundPhase.QUEUED -> events += event(Kind.Queued)
                    m.phase == OutboundPhase.RADIO -> events += event(Kind.Sending)
                    m.phase == OutboundPhase.SENT -> events += event(Kind.Sent)
                    m.finalState == SmsEngine.DELIVERED -> {
                        if (from < RANK_SENT) events += event(Kind.Sent)
                        events += event(Kind.Delivered, m.radioAtMs?.let { (now - it).coerceAtLeast(0) })
                    }
                    m.finalState == SmsEngine.FAILED -> events += event(Kind.Failed)
                    // DONE(sent): delivery reports never came; `sent` stays the last word.
                    m.finalState == SmsEngine.SENT -> if (from < RANK_SENT) events += event(Kind.Sent)
                }
            }
            val beforeIds = before.inbound.mapTo(HashSet()) { it.localId }
            val afterIds = after.inbound.mapTo(HashSet()) { it.localId }
            for (i in after.inbound.sortedBy { it.receivedAt }) {
                if (i.localId !in beforeIds) {
                    events += SmsActivity(i.localId, Kind.Received, i.from, i.simSlot, 1, null, now)
                }
            }
            for (i in before.inbound) {
                // Leaves the outbox only on the server's inboundAck.
                if (i.localId !in afterIds) {
                    events += SmsActivity(i.localId, Kind.Forwarded, i.from, i.simSlot, 1, null, now)
                }
            }
            return events
        }

        private const val RANK_SENT = 2

        private fun rank(m: OutboundMessage): Int = when (m.phase) {
            OutboundPhase.QUEUED -> 0
            OutboundPhase.RADIO -> 1
            OutboundPhase.SENT -> RANK_SENT
            OutboundPhase.DONE -> 3
        }
    }
}

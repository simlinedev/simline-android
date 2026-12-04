package dev.simline.app.catchup

import androidx.work.BackoffPolicy
import androidx.work.NetworkType
import dev.simline.app.link.ShortLink
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

/** Background catch-up decisions, scheduling and the one-connection rule. */
class CatchUpTest {

    private class Calls {
        val log = mutableListOf<String>()
    }

    private fun run(
        paired: Boolean = true,
        updateRequired: Boolean = false,
        foreground: Boolean = false,
        connected: Boolean = false,
        nudges: Boolean = true,
        starts: Boolean = false,
        short: ShortLink.Outcome = ShortLink.Outcome.Opened,
        calls: Calls = Calls(),
    ): Pair<CatchUp.Outcome, List<String>> = CatchUp.run(
        paired = paired,
        updateRequired = updateRequired,
        foregroundActive = foreground,
        linkConnected = connected,
        nudge = { calls.log += "nudge"; nudges },
        startService = { calls.log += "start"; starts },
        shortConnect = { calls.log += "short"; short },
    ) to calls.log

    @Test fun `does nothing while the foreground link is healthy`() {
        assertEquals(CatchUp.Outcome.LinkHealthy to emptyList<String>(), run(foreground = true, connected = true))
    }

    @Test fun `nudges a reconnecting foreground link instead of opening a second connection`() {
        assertEquals(CatchUp.Outcome.LinkNudged to listOf("nudge"), run(foreground = true, connected = false))
    }

    @Test fun `restarts the service when Android allows it`() {
        assertEquals(CatchUp.Outcome.ServiceStarted to listOf("start"), run(starts = true))
    }

    @Test fun `otherwise connects briefly, and only a failed connection is retried`() {
        assertEquals(CatchUp.Outcome.CaughtUp to listOf("start", "short"), run())
        val (failed, _) = run(short = ShortLink.Outcome.NoConnection)
        assertEquals(CatchUp.Outcome.Failed, failed)
        assertTrue(CatchUp.shouldRetry(failed))
        assertEquals(CatchUp.Outcome.Busy, run(short = ShortLink.Outcome.Busy).first)
        assertFalse(CatchUp.shouldRetry(CatchUp.Outcome.Busy))
        assertFalse(CatchUp.shouldRetry(CatchUp.Outcome.CaughtUp))
        assertEquals(CatchUp.Outcome.Unauthorized, run(short = ShortLink.Outcome.Unauthorized).first)
    }

    @Test fun `a refused app version never connects, not even briefly (issue 69)`() {
        assertEquals(CatchUp.Outcome.UpdateRequired to emptyList<String>(), run(updateRequired = true))
        assertEquals(CatchUp.Outcome.UpdateRequired to emptyList<String>(), run(updateRequired = true, foreground = true))
        // Refused during the short connection: done, not retried.
        val (refused, _) = run(short = ShortLink.Outcome.UpdateRequired)
        assertEquals(CatchUp.Outcome.UpdateRequired, refused)
        assertFalse(CatchUp.shouldRetry(refused))
    }

    @Test fun `an unpaired phone does nothing`() {
        assertEquals(CatchUp.Outcome.NotPaired to emptyList<String>(), run(paired = false))
    }

    @Test fun `periodic every 15 minutes with a network, exponential backoff from 30 s`() {
        val spec = CatchUp.periodicRequest().workSpec
        assertEquals(TimeUnit.MINUTES.toMillis(15), spec.intervalDuration)
        assertEquals(NetworkType.CONNECTED, spec.constraints.requiredNetworkType)
        assertEquals(BackoffPolicy.EXPONENTIAL, spec.backoffPolicy)
        assertEquals(TimeUnit.SECONDS.toMillis(30), spec.backoffDelayDuration)
        assertTrue(CatchUp.PERIODIC in CatchUp.periodicRequest().tags)
    }

    @Test fun `the doorbell runs once, as soon as a network is available`() {
        val request = CatchUp.doorbellRequest()
        assertFalse(request.workSpec.isPeriodic)
        assertEquals(0, request.workSpec.initialDelay)
        assertEquals(NetworkType.CONNECTED, request.workSpec.constraints.requiredNetworkType)
        assertEquals(BackoffPolicy.EXPONENTIAL, request.workSpec.backoffPolicy)
        assertTrue(CatchUp.DOORBELL in request.tags)
    }
}

class LinkArbiterTest {

    @Test fun `only one short connection at a time`() {
        val arbiter = LinkArbiter()
        val first = LinkArbiter.ShortHandle {}
        val second = LinkArbiter.ShortHandle {}
        assertTrue(arbiter.tryAcquireShort(first))
        assertFalse(arbiter.tryAcquireShort(second))
        arbiter.releaseShort(second) // not the holder: no effect
        assertFalse(arbiter.tryAcquireShort(second))
        arbiter.releaseShort(first)
        assertTrue(arbiter.tryAcquireShort(second))
    }

    @Test fun `no short connection while the foreground link holds it`() {
        val arbiter = LinkArbiter()
        arbiter.acquireForeground()
        assertFalse(arbiter.tryAcquireShort {})
        arbiter.releaseForeground()
        assertTrue(arbiter.tryAcquireShort {})
    }

    @Test fun `the foreground link stops a running short connection before it connects`() {
        val arbiter = LinkArbiter()
        val stopped = AtomicInteger()
        val handle = LinkArbiter.ShortHandle { stopped.incrementAndGet() }
        assertTrue(arbiter.tryAcquireShort(handle))
        arbiter.acquireForeground()
        assertEquals(1, stopped.get())
        assertFalse(arbiter.shortActive)
        assertTrue(arbiter.foregroundActive)
        // The preempted runner releasing late doesn't free the link for anyone else.
        arbiter.releaseShort(handle)
        assertFalse(arbiter.tryAcquireShort {})
    }

    @Test fun `racing callers never hold two connections`() {
        val arbiter = LinkArbiter()
        val holders = AtomicInteger()
        val maxHolders = AtomicInteger()
        val pool = Executors.newFixedThreadPool(8)
        val done = CountDownLatch(400)
        repeat(400) {
            pool.execute {
                val handle = LinkArbiter.ShortHandle {}
                if (arbiter.tryAcquireShort(handle)) {
                    val now = holders.incrementAndGet()
                    maxHolders.accumulateAndGet(now, ::maxOf)
                    holders.decrementAndGet()
                    arbiter.releaseShort(handle)
                }
                done.countDown()
            }
        }
        assertTrue(done.await(10, TimeUnit.SECONDS))
        pool.shutdown()
        assertEquals(1, maxHolders.get())
    }
}

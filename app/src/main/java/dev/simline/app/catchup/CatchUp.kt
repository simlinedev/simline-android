package dev.simline.app.catchup

import android.content.Context
import android.util.Log
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequest
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequest
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import dev.simline.app.link.ShortLink
import java.util.concurrent.TimeUnit

/**
 * Background catch-up: when Android has stopped the foreground service, Simline
 * still checks in on its own instead of waiting for an FCM push.
 *
 * - **Periodic**: every 15 minutes (WorkManager's minimum; Doze defers it to maintenance
 *   windows), only with a network.
 * - **Doorbell**: a one-off run as soon as a network is available, rung when the network comes
 *   back or the service goes away while the phone is paired.
 *
 * Each run ([CatchUpWorker]) does nothing while the foreground link is healthy, nudges it when
 * it is reconnecting, else tries to restart the service and, when Android refuses, opens a short
 * connection ([ShortLink]): `hello`, pending sends, statuses and inbound texts, then it closes.
 * While the server refuses this app version a run does nothing; the schedule stays,
 * so catch-up resumes by itself once the app is updated or "Check again" clears the refusal.
 * A run that can't connect is retried with exponential backoff (30 s, 1 min, 2 min… capped by
 * WorkManager at 5 h). [LinkArbiter] guarantees no two connections overlap.
 */
object CatchUp {

    enum class Outcome {
        NotPaired,
        /** The foreground link is connected: nothing to do. */
        LinkHealthy,
        /** The foreground service is reconnecting: told to try now. */
        LinkNudged,
        /** The foreground service was (re)started and connects by itself. */
        ServiceStarted,
        /** Short connection made: caught up. */
        CaughtUp,
        /** Another short connection (FCM) was running. */
        Busy,
        /** Couldn't connect: retry with backoff. */
        Failed,
        /** Unpaired by the server. */
        Unauthorized,
        /** This app version is refused: no connection until it is updated. */
        UpdateRequired,
    }

    /** What one run does. Pure, so it is unit-tested; [CatchUpWorker] wires it. */
    fun run(
        paired: Boolean,
        /** The server refused this app version: never connect, not even briefly. */
        updateRequired: Boolean,
        foregroundActive: Boolean,
        linkConnected: Boolean,
        nudge: () -> Boolean,
        startService: () -> Boolean,
        shortConnect: () -> ShortLink.Outcome,
    ): Outcome {
        if (!paired) return Outcome.NotPaired
        if (updateRequired) return Outcome.UpdateRequired
        if (foregroundActive) {
            if (linkConnected) return Outcome.LinkHealthy
            if (nudge()) return Outcome.LinkNudged
        }
        if (!foregroundActive && startService()) return Outcome.ServiceStarted
        return when (shortConnect()) {
            ShortLink.Outcome.Opened -> Outcome.CaughtUp
            ShortLink.Outcome.Busy -> Outcome.Busy
            ShortLink.Outcome.NoConnection -> Outcome.Failed
            ShortLink.Outcome.Unauthorized -> Outcome.Unauthorized
            ShortLink.Outcome.UpdateRequired -> Outcome.UpdateRequired
        }
    }

    /** Only a failed connection is retried; everything else is done until the next run. */
    fun shouldRetry(outcome: Outcome): Boolean = outcome == Outcome.Failed

    const val PERIODIC = "simline-catchup"
    const val DOORBELL = "simline-catchup-now"
    const val INTERVAL_MINUTES = 15L
    const val BACKOFF_SECONDS = 30L
    /** A catch-up connection may stay open this long (WorkManager allows 10 minutes). */
    const val WINDOW_MS = 30_000L

    private val networkConstraint: Constraints
        get() = Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()

    fun periodicRequest(): PeriodicWorkRequest =
        PeriodicWorkRequestBuilder<CatchUpWorker>(INTERVAL_MINUTES, TimeUnit.MINUTES)
            .setConstraints(networkConstraint)
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, BACKOFF_SECONDS, TimeUnit.SECONDS)
            .addTag(PERIODIC)
            .build()

    fun doorbellRequest(): OneTimeWorkRequest =
        OneTimeWorkRequestBuilder<CatchUpWorker>()
            .setConstraints(networkConstraint)
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, BACKOFF_SECONDS, TimeUnit.SECONDS)
            .addTag(DOORBELL)
            .build()

    /** While paired: keep the periodic run scheduled (idempotent; keeps its timing). */
    fun schedule(context: Context) = safely {
        WorkManager.getInstance(context).enqueueUniquePeriodicWork(PERIODIC, ExistingPeriodicWorkPolicy.UPDATE, periodicRequest())
    }

    /** Catch up as soon as there is a network. A doorbell already waiting is kept. */
    fun ring(context: Context) = safely {
        WorkManager.getInstance(context).enqueueUniqueWork(DOORBELL, ExistingWorkPolicy.KEEP, doorbellRequest())
    }

    /** Unpaired: nothing to catch up with. */
    fun cancel(context: Context) = safely {
        WorkManager.getInstance(context).apply {
            cancelUniqueWork(PERIODIC)
            cancelUniqueWork(DOORBELL)
        }
    }

    /** WorkManager missing or not initialised (e.g. some test environments) must never crash the app. */
    private inline fun safely(block: () -> Unit) {
        try {
            block()
        } catch (e: Exception) {
            Log.w("CatchUp", "WorkManager unavailable", e)
        }
    }
}

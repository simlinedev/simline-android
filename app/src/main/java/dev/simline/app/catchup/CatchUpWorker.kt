package dev.simline.app.catchup

import android.content.Context
import androidx.work.Worker
import androidx.work.WorkerParameters
import dev.simline.app.SimlineApp
import dev.simline.app.link.GatewayService
import dev.simline.app.link.LinkState
import dev.simline.app.link.ShortLink

/**
 * One background catch-up run (see [CatchUp]). Runs on WorkManager's thread; a short connection
 * blocks it for at most [CatchUp.WINDOW_MS].
 */
class CatchUpWorker(context: Context, params: WorkerParameters) : Worker(context, params) {

    override fun doWork(): Result {
        val app = applicationContext as SimlineApp
        val trigger = if (CatchUp.DOORBELL in tags) "network" else "periodic"
        val outcome = CatchUp.run(
            paired = app.store.isPaired,
            updateRequired = app.updates.required.value != null,
            foregroundActive = app.arbiter.foregroundActive,
            linkConnected = app.linkState.value == LinkState.Connected,
            nudge = GatewayService::nudge,
            startService = { GatewayService.start(applicationContext) },
            shortConnect = { ShortLink.run(app, CatchUp.WINDOW_MS, reason = "catch-up, $trigger") },
        )
        app.diagnostics.record("catchup", "$trigger run (attempt ${runAttemptCount + 1}): $outcome")
        app.catchUpStatus.record(System.currentTimeMillis(), outcome)
        if (outcome == CatchUp.Outcome.NotPaired || outcome == CatchUp.Outcome.Unauthorized) CatchUp.cancel(applicationContext)
        return if (CatchUp.shouldRetry(outcome)) Result.retry() else Result.success()
    }
}

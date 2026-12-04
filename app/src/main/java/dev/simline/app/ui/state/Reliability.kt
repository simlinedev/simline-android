package dev.simline.app.ui.state

import dev.simline.app.ui.health.HealthCheck
import dev.simline.app.ui.health.HealthItem

/** Android may stop Simline in the background. Home shows the worst one with a one-tap fix. */
enum class ReliabilityIssue {
    BackgroundRestricted,
    BatteryOptimised,
    /**
     * The settings look fine, but the server keeps having to wake Simline: the
     * maker's own task killer, auto-start rules or "clear all" stop it.
     */
    KeepsStopping,
}

/**
 * Splits the health checklist into the Home reliability banner (background restriction first,
 * then battery optimisation) and the number of other things left to fix.
 */
fun reliabilityOf(items: List<HealthItem>): Pair<ReliabilityIssue?, Int> {
    val failing = items.filter { !it.ok }.map { it.check }
    val issue = when {
        HealthCheck.BackgroundRestricted in failing -> ReliabilityIssue.BackgroundRestricted
        HealthCheck.Battery in failing -> ReliabilityIssue.BatteryOptimised
        else -> null
    }
    val shown = when (issue) {
        ReliabilityIssue.BackgroundRestricted -> HealthCheck.BackgroundRestricted
        ReliabilityIssue.BatteryOptimised -> HealthCheck.Battery
        ReliabilityIssue.KeepsStopping, null -> null
    }
    return issue to failing.count { it != shown }
}

/** What the Home reliability banner shows; [prominent] puts it right under the connection card. */
data class ReliabilityBanner(val issue: ReliabilityIssue, val prominent: Boolean)

/**
 * The banner for a settings [issue] (or none), made prominent when Android keeps stopping
 * Simline ([frequentDrops]: the server had to wake it several times in 24 h, see `DropLog`).
 * Frequent drops with nothing wrong in the settings still get a banner: the maker's own
 * background rules are to blame.
 */
fun reliabilityBanner(issue: ReliabilityIssue?, frequentDrops: Boolean): ReliabilityBanner? = when {
    issue != null -> ReliabilityBanner(issue, prominent = frequentDrops)
    frequentDrops -> ReliabilityBanner(ReliabilityIssue.KeepsStopping, prominent = true)
    else -> null
}

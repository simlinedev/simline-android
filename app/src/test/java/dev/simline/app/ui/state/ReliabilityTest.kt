package dev.simline.app.ui.state

import dev.simline.app.ui.DeviceFacts
import dev.simline.app.ui.health.healthItems
import org.junit.Assert.assertEquals
import org.junit.Test

class ReliabilityTest {
    private val facts = DeviceFacts(simReady = true, carrier = "Ethio", slotCount = 1, hasDefaultSmsSim = true)

    @Test fun `nothing to fix`() =
        assertEquals(null to 0, reliabilityOf(healthItems(true, true, true, facts, pushWakeAvailable = true)))

    @Test fun `battery optimisation gets the banner and is not counted twice`() =
        assertEquals(ReliabilityIssue.BatteryOptimised to 1, reliabilityOf(healthItems(true, false, false, facts, true)))

    @Test fun `frequent drops make the banner prominent, and show it even when the settings look fine`() {
        assertEquals(null, reliabilityBanner(null, frequentDrops = false))
        assertEquals(ReliabilityBanner(ReliabilityIssue.BatteryOptimised, prominent = false), reliabilityBanner(ReliabilityIssue.BatteryOptimised, false))
        assertEquals(ReliabilityBanner(ReliabilityIssue.BatteryOptimised, prominent = true), reliabilityBanner(ReliabilityIssue.BatteryOptimised, true))
        assertEquals(ReliabilityBanner(ReliabilityIssue.KeepsStopping, prominent = true), reliabilityBanner(null, true))
    }

    @Test fun `background restriction comes first`() =
        assertEquals(
            ReliabilityIssue.BackgroundRestricted to 1,
            reliabilityOf(healthItems(true, true, false, facts, true, backgroundRestricted = true)),
        )
}

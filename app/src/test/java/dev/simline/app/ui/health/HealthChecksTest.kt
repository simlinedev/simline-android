package dev.simline.app.ui.health

import dev.simline.app.R
import dev.simline.app.ui.DeviceFacts
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class HealthChecksTest {

    private val dualSimNoDefault = DeviceFacts(simReady = true, carrier = "Vodafone", slotCount = 2, hasDefaultSmsSim = false)
    private val noSim = DeviceFacts(simReady = false, carrier = "", slotCount = 1, hasDefaultSmsSim = false)

    @Test fun `all five checks in design order`() {
        val items = healthItems(true, true, true, dualSimNoDefault, pushWakeAvailable = true)
        assertEquals(
            listOf(HealthCheck.SmsPermissions, HealthCheck.Notifications, HealthCheck.Battery, HealthCheck.DefaultSmsSim, HealthCheck.PushWake),
            items.map { it.check },
        )
    }

    @Test fun `dual sim without default asks to pick one`() {
        val sim = healthItems(true, true, true, dualSimNoDefault, false).single { it.check == HealthCheck.DefaultSmsSim }
        assertFalse(sim.ok)
        assertTrue(sim.fixable)
        assertEquals(R.string.health_sim_ask, sim.detail)
    }

    @Test fun `no sim is explained, not fixable`() {
        val sim = healthItems(true, true, true, noSim, false).single { it.check == HealthCheck.DefaultSmsSim }
        assertFalse(sim.fixable)
        assertEquals(R.string.health_sim_none, sim.detail)
    }

    @Test fun `missing sms permission is fixable`() {
        val sms = healthItems(false, true, true, dualSimNoDefault, false).first()
        assertFalse(sms.ok)
        assertTrue(sms.fixable)
    }

    @Test fun `background restriction is listed only when it applies`() {
        assertTrue(healthItems(true, true, true, dualSimNoDefault, false).none { it.check == HealthCheck.BackgroundRestricted })
        val items = healthItems(true, true, true, dualSimNoDefault, false, backgroundRestricted = true)
        val row = items.single { it.check == HealthCheck.BackgroundRestricted }
        assertFalse(row.ok)
        assertTrue(row.fixable)
        assertEquals(2, items.indexOf(row))
    }

    @Test fun `oem hints`() {
        assertEquals(Oem.Samsung, Oem.of("samsung"))
        assertEquals(Oem.Xiaomi, Oem.of("Xiaomi"))
        assertEquals(Oem.Other, Oem.of("Google"))
        assertEquals(null, Oem.Other.hint)
    }
}

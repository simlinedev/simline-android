package dev.simline.app.ui.sims

import dev.simline.app.link.Sim
import dev.simline.app.link.SimConfig
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SimsUiStateTest {

    private val phone = listOf(Sim(1, "T-Mobile", isDefault = false, subscriptionId = 2), Sim(0, "Verizon", isDefault = true, subscriptionId = 1))

    @Test
    fun `joins phone SIMs with dashboard settings by slot`() {
        val state = simsUiState(
            phone,
            listOf(
                SimConfig(1, "Personal", null, sendingEnabled = false, isDefaultSender = false),
                SimConfig(0, "Support line", "+12125550142", sendingEnabled = true, isDefaultSender = true),
            ),
            canChooseSim = true,
            androidRelease = "15",
        )
        assertEquals(listOf(0, 1), state.sims.map { it.slot })
        assertEquals(SimRowUi(0, "Verizon", "Support line", "+12125550142", true, true, true), state.sims[0])
        assertEquals(SimRowUi(1, "T-Mobile", "Personal", null, false, false, false), state.sims[1])
        assertTrue(state.settingsKnown)
        assertEquals("Support line", defaultSimLabel(state))
    }

    @Test
    fun `before the first settings every SIM sends and the phone default stands in as default sender`() {
        val state = simsUiState(phone, null, canChooseSim = true, androidRelease = "15")
        assertFalse(state.settingsKnown)
        assertTrue(state.sims.all { it.sendingEnabled })
        assertEquals(listOf(true, false), state.sims.map { it.isDefaultSender })
        assertNull(defaultSimLabel(state)) // Home falls back to the carrier
    }

    @Test
    fun `a SIM the dashboard does not know yet can send and has no name`() {
        val state = simsUiState(phone, listOf(SimConfig(0, " ", null, sendingEnabled = true, isDefaultSender = true)), true, "15")
        assertNull(state.sims[0].label) // blank label = unnamed
        assertTrue(state.sims[1].sendingEnabled)
        assertFalse(state.sims[1].isDefaultSender)
    }

    @Test
    fun `Android 8-9 multi-slot phones are flagged single-SIM`() {
        assertTrue(simsUiState(phone.take(1), null, canChooseSim = false, androidRelease = "9").singleSimOnly)
    }
}

package dev.simline.app.ui.health

import android.content.ComponentName
import android.content.Intent
import android.content.IntentFilter
import android.provider.Settings
import org.robolectric.RuntimeEnvironment
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** Tecno / Infinix / itel guidance: maker matching and the auto-start intent fallback. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class OemGuideTest {

    @Test fun `Transsion brands match case-insensitively`() {
        for (m in listOf("TECNO", "Tecno", "tecno", "Infinix", "INFINIX", "itel", "ITEL", " TECNO ", "INFINIX MOBILITY LIMITED")) {
            assertEquals(m, Oem.Transsion, Oem.of(m))
        }
        for (m in listOf("Google", "itelligent", "Tecnologia", "OPPO", "")) {
            assertEquals(m, Oem.Other, Oem.of(m))
        }
        assertEquals(Oem.Samsung, Oem.of("SAMSUNG"))
        assertEquals(Oem.Xiaomi, Oem.of("Redmi"))
    }

    @Test fun `only Transsion has a step-by-step guide, with the two openable steps first`() {
        val guide = OemGuides.of(Oem.Transsion)
        assertNotNull(guide)
        assertEquals(listOf(GuideAction.BatteryOptimisation, GuideAction.AutoStart, null, null), guide!!.steps.map { it.action })
        assertNotNull(guide.note)
        for (oem in listOf(Oem.Samsung, Oem.Xiaomi, Oem.Other)) assertNull(OemGuides.of(oem))
    }

    @Test fun `picks the first auto-start screen that resolves, else none`() {
        val all = AutoStartScreens.candidates(Oem.Transsion)
        assertEquals(all[0], AutoStartScreens.pick(Oem.Transsion) { true })
        assertEquals(all[1], AutoStartScreens.pick(Oem.Transsion) { it == all[1] })
        assertNull(AutoStartScreens.pick(Oem.Transsion) { false })
        // A lookup that throws counts as "not there".
        assertNull(AutoStartScreens.pick(Oem.Transsion) { throw SecurityException("hidden") })
        assertNull(AutoStartScreens.pick(Oem.Other) { true })
    }

    @Test fun `auto-start intent falls back to the app's details page when Phone Master is absent`() {
        val context = RuntimeEnvironment.getApplication()
        val intent = SettingsIntents.autoStart(context, Oem.Transsion)
        assertEquals(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, intent.action)
        assertEquals("package:${context.packageName}", intent.data.toString())
        assertEquals(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, SettingsIntents.autoStart(context, Oem.Other).action)
    }

    @Test fun `auto-start intent opens Phone Master's screen when it resolves`() {
        val context = RuntimeEnvironment.getApplication()
        val screen = AutoStartScreens.candidates(Oem.Transsion).first()
        val component = ComponentName(screen.pkg, screen.cls)
        shadowOf(context.packageManager).apply {
            addActivityIfNotPresent(component)
            addIntentFilterForActivity(component, IntentFilter(Intent.ACTION_MAIN))
        }
        assertEquals(component, SettingsIntents.autoStart(context, Oem.Transsion).component)
    }
}

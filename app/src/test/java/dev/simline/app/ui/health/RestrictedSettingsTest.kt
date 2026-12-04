package dev.simline.app.ui.health

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** When the "Allow restricted settings" help is shown (never for Play installs). */
class RestrictedSettingsTest {

    @Test fun `install source from the installer and initiator packages`() {
        assertEquals(InstallSource.Play, InstallSource.of("com.android.vending"))
        assertEquals(InstallSource.Play, InstallSource.of("com.google.android.packageinstaller", "com.android.vending"))
        assertEquals(InstallSource.Store("com.sec.android.app.samsungapps"), InstallSource.of("com.sec.android.app.samsungapps"))
        assertEquals(InstallSource.Developer, InstallSource.of("com.android.shell"))
        assertEquals(
            InstallSource.Sideloaded("com.android.chrome"),
            InstallSource.of("com.google.android.packageinstaller", "com.android.chrome"),
        )
        assertEquals(InstallSource.Sideloaded("com.google.android.packageinstaller"), InstallSource.of("com.google.android.packageinstaller"))
        assertEquals(InstallSource.Sideloaded(null), InstallSource.of(null))
    }

    private val sideloaded = InstallSource.Sideloaded("com.android.chrome")

    private fun facts(
        sdk: Int = 34,
        source: InstallSource = sideloaded,
        granted: Boolean = false,
        op: RestrictedOp = RestrictedOp.Unknown,
        deniedWithoutDialog: Boolean = true,
    ) = RestrictedSettings.Facts(sdk, source, granted, op, deniedWithoutDialog)

    @Test fun `shown for a sideloaded APK on Android 13+ when SMS was refused without a dialog`() {
        assertTrue(RestrictedSettings.showHelp(facts()))
        assertTrue(RestrictedSettings.showHelp(facts(sdk = 33)))
    }

    @Test fun `the app-op decides when Android lets us read it`() {
        assertTrue(RestrictedSettings.showHelp(facts(op = RestrictedOp.Restricted, deniedWithoutDialog = false)))
        assertFalse(RestrictedSettings.showHelp(facts(op = RestrictedOp.Allowed)))
    }

    @Test fun `never for Play, other stores or developer installs`() {
        for (source in listOf(InstallSource.Play, InstallSource.Store("com.huawei.appmarket"), InstallSource.Developer)) {
            assertFalse(source.toString(), RestrictedSettings.showHelp(facts(source = source, op = RestrictedOp.Restricted)))
        }
    }

    @Test fun `never before Android 13, once SMS is granted, or before the first refusal`() {
        assertFalse(RestrictedSettings.showHelp(facts(sdk = 32, op = RestrictedOp.Restricted)))
        assertFalse(RestrictedSettings.showHelp(facts(granted = true, op = RestrictedOp.Restricted)))
        assertFalse(RestrictedSettings.showHelp(facts(deniedWithoutDialog = false)))
    }
}

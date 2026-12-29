package com.streamtube.app

import android.content.pm.PackageManager
import androidx.test.core.app.ApplicationProvider
import com.streamtube.app.data.update.AppRelease
import com.streamtube.app.data.update.UpdateState
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** Checks the actual disabled entry points, not just an update preference. */
@RunWith(RobolectricTestRunner::class)
class FdroidRuntimeTest {
    @Suppress("DEPRECATION")
    @Test fun mergedManifestAndDisabledEntryPoints() {
        val app = ApplicationProvider.getApplicationContext<StreamTubeApp>()
        val permissions = app.packageManager.getPackageInfo(app.packageName, PackageManager.GET_PERMISSIONS).requestedPermissions.orEmpty()
        assertEquals(!BuildConfig.FDROID_BUILD, "android.permission.REQUEST_INSTALL_PACKAGES" in permissions)
        if (!BuildConfig.FDROID_BUILD) return
        val updater = app.container.updater
        val before = updater.state.value
        assertEquals(UpdateState.Idle, before)
        val release = AppRelease("99.0.0", "", "fake.apk", "https://example.invalid/fake.apk", 1, "a".repeat(64))
        runBlocking {
            updater.check(manual = true)
            updater.fetch(release)
            updater.install(release)
            assertFalse(app.container.ytdlp.update())
        }
        updater.showDialog(true)
        assertFalse(updater.dialog.value)
        assertEquals(before, updater.state.value)
        assertTrue(app.container.ytdlp.state.value.message.orEmpty().contains("F-Droid"))
    }
}

package com.streamtube.app

import com.streamtube.app.data.update.AppUpdater
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AppUpdaterTest {
    private val sha = "a".repeat(64)
    private fun asset(name: String, repo: String = "me/tube", digest: String? = "sha256:$sha") =
        """{"name":"$name","size":10,"browser_download_url":"https://github.com/$repo/releases/download/v/$name","digest":${digest?.let { "\"$it\"" }}}"""
    private fun release(tag: String, vararg assets: String, extra: String = "") = """{"tag_name":"$tag","body":"## New\n- **Faster**"$extra,"assets":[${assets.joinToString(",")}]}"""
    private fun pick(vararg releases: String, current: String = "1.0.0") = AppUpdater.pick("[${releases.joinToString(",")}]", "me/tube", current, listOf("arm64-v8a", "armeabi-v7a"))

    @Test fun reconnectRetriesFailuresButCoalescesStartup() {
        assertTrue(AppUpdater.due(1000, 0, false, false))
        assertFalse(AppUpdater.due(2500, 1000, true, false))
        assertTrue(AppUpdater.due(2500, 1000, true, true))
        assertTrue(AppUpdater.due(61000, 1000, false, false))
        assertTrue(AppUpdater.reminderActive("3.0.3 2000", "3.0.3", 1999))
        assertFalse(AppUpdater.reminderActive("3.0.3 2000", "3.0.3", 2000))
        assertFalse(AppUpdater.reminderActive("3.0.3 2000", "3.0.4", 1000))
    }

    @Test fun stable303SelectsCorrectDeviceOnlyAfterPublication() {
        val phone = "1-play-3.0.3.apk"
        val tv = "1-play-Android-TV-3.0.3.apk"
        val next = release("v3.0.3", asset(tv), asset(phone))
        for (isTv in listOf(false, true)) {
            fun check(json: String, current: String) = AppUpdater.pick("[$json]", "me/tube", current, listOf("arm64-v8a"), isTv)
            assertEquals(if (isTv) tv else phone, check(next, "3.0.0")?.apkName)
            assertNull(check(next, "3.0.3"))
            assertNull(check(release("v3.0.3", asset(tv), asset(phone), extra = ",\"draft\":true"), "3.0.0"))
        }
    }

    @Test fun onePlayUpgradesExistingInstallations() {
        val phone = "BBM-Tube-3.0.0.apk"
        val tv = "BBM-Tube-Android-TV-3.0.0.apk"
        val next = release("v3.0.0", asset(tv), asset(phone))
        val fallback = release("v2.0.15", asset("BBM-Tube-2.0.15.apk"), asset("BBM-Tube-Android-TV-2.0.15.apk"))
        for (isTv in listOf(false, true)) {
            fun update(current: String) = AppUpdater.pick("[$fallback,$next]", "me/tube", current, listOf("arm64-v8a"), isTv)
            assertEquals(if (isTv) tv else phone, update("2.0.15")?.apkName)
            assertNull(update("3.0.0"))
        }
    }

    @Test fun unifiedReleaseUpgradesPhoneAndBothTvVersionsDirectly() {
        val phone = "BBM-Tube-2.0.15.apk"
        val tv = "BBM-Tube-Android-TV-2.0.15.apk"
        val next = release("v2.0.15", asset(tv), asset(phone))
        val previous = release("v2.0.13", asset("BBM-Tube-Android-TV-2.0.13.apk"))
        assertEquals(phone, pick(previous, next, current = "2.0.12")?.apkName)
        for (current in listOf("2.0.12", "2.0.13")) {
            for (feed in listOf("[$previous,$next]", "[$next]")) {
                assertEquals(tv, AppUpdater.pick(feed, "me/tube", current, listOf("arm64-v8a"), true)?.apkName)
            }
        }
        assertNull(pick(next, current = "2.0.15"))
    }

    @Test fun stableUpgradeTo211() {
        val phone = "BBM-Tube-2.0.11.apk"
        val tv = "BBM-Tube-Android-TV-2.0.11.apk"
        val both = release("v2.0.11", asset(phone), asset(tv))
        val previous = release("v2.0.7+208", asset("BBM-Tube-2.0.7.apk"))
        assertEquals(phone, pick(previous, both, current = "2.0.7")?.apkName)
        assertEquals(tv, AppUpdater.pick("[$previous,$both]", "me/tube", "2.0.7", listOf("arm64-v8a"), true)?.apkName)
        assertEquals(phone, pick(previous, both, current = "2.0.10")?.apkName)
        assertNull(pick(previous, both, current = "2.0.11"))
        assertEquals(0, AppUpdater.compareVersions("2.0.7+208", "2.0.7"))
        val broken = asset("BBM-Tube-2.0.11-arm64-v8a.apk", digest = null)
        assertEquals(phone, pick(release("v2.0.11", broken, asset(phone)))?.apkName)
    }

    @Test fun tenComesAfterNineAndUpdatesDoNotDowngrade() {
        val next = release("v2.10.0", asset("BBM-Tube-2.10.0.apk"))
        assertEquals("2.10.0", pick(next, current = "2.9.9")?.version)
        assertNull(pick(next, current = "2.10.0"))
        assertNull(pick(next, current = "2.11.0"))
    }

    @Test fun picksTheNewestReleaseForThisPhone() {
        val r = pick(
            release("v1.1.0", asset("BBM-Tube-1.1.0.apk")),
            release("v1.10.0", asset("BBM-Tube-1.10.0-x86_64.apk"), asset("BBM-Tube-1.10.0-arm64-v8a.apk"), asset("BBM-Tube-Setup-1.10.0.exe")),
            release("v1.9.0", asset("BBM-Tube-1.9.0.apk")),
        )!!
        assertEquals("1.10.0", r.version)
        assertEquals("BBM-Tube-1.10.0-arm64-v8a.apk", r.apkName)
        assertEquals(listOf("Faster"), AppUpdater.changes(r.notes).map { it.title })
    }

    @Test fun phonesAndTelevisionsEachGetTheirOwnFile() {
        val both = release("v2.0.0", asset("BBM-Tube-2.0.0.apk"), asset("BBM-Tube-Android-TV-2.0.0.apk"))
        val abis = listOf("arm64-v8a", "armeabi-v7a")
        assertEquals("BBM-Tube-2.0.0.apk", AppUpdater.pick("[$both]", "me/tube", "1.0.0", abis)!!.apkName)
        assertEquals("BBM-Tube-Android-TV-2.0.0.apk", AppUpdater.pick("[$both]", "me/tube", "1.0.0", abis, television = true)!!.apkName)
        assertNull("no TV file", AppUpdater.pick("[${release("v2.0.0", asset("BBM-Tube-2.0.0.apk"))}]", "me/tube", "1.0.0", abis, television = true))
    }

    @Test fun leavesOutWhatMustNotBeInstalled() {
        assertNull("the same version", pick(release("v1.0.0", asset("a-1.0.0.apk"))))
        assertNull("a draft", pick(release("v2.0.0", asset("a-2.0.0.apk"), extra = ",\"draft\":true")))
        assertNull("a test version", pick(release("v2.0.0", asset("a-2.0.0.apk"), extra = ",\"prerelease\":true")))
        assertNull("no checksum", pick(release("v2.0.0", asset("a-2.0.0.apk", digest = null))))
        assertNull("another repository's file", pick(release("v2.0.0", asset("a-2.0.0.apk", repo = "evil/tube"))))
        assertNull("a Windows-only release", pick(release("v2.0.0", asset("Setup-2.0.0.exe"))))
        assertNull("another processor", pick(release("v2.0.0", asset("a-2.0.0-x86_64.apk"))))
    }

    @Test fun onlyThisAppWithThisKeyAndNewerIsAccepted() {
        fun check(pkg: String?, code: Long, key: Set<String>) = AppUpdater.problemWith(pkg, code, key, "app.bbm.tube", 100, setOf("k1"))
        assertNull(check("app.bbm.tube", 101, setOf("k1")))
        assertNotNull(check("app.bbm.tube", 100, setOf("k1")))
        assertNotNull(check("app.bbm.tube", 101, setOf("k2")))
        assertNotNull(check("app.bbm.tube", 101, emptySet()))
        assertNotNull(check("other.app", 101, setOf("k1")))
        assertNotNull(check(null, 0, emptySet()))
    }

    /** Android 9 and 10 give no certificate of a file unless the older flag is there as well. */
    @Test fun asksForCertificatesInTheWayEachAndroidUnderstands() {
        @Suppress("DEPRECATION") val old = android.content.pm.PackageManager.GET_SIGNATURES
        for (sdk in 26..37) assertTrue("$sdk", AppUpdater.signerFlags(sdk) and old != 0)
        for (sdk in 28..37) assertTrue("$sdk", AppUpdater.signerFlags(sdk) and android.content.pm.PackageManager.GET_SIGNING_CERTIFICATES != 0)
    }

    @Test fun comesByItselfOnlyWhereItMay() {
        assertTrue(AppUpdater.bySelf("wifi", metered = false)); assertFalse(AppUpdater.bySelf("wifi", metered = true))
        assertTrue(AppUpdater.bySelf("any", metered = true)); assertFalse(AppUpdater.bySelf("ask", metered = false))
    }

    @Test fun readsTheRepositoryHoweverItIsTyped() {
        for (t in listOf("me/tube", " https://github.com/me/tube ", "github.com/me/tube.git", "https://github.com/me/tube/releases")) assertEquals("me/tube", AppUpdater.cleanRepo(t))
        for (t in listOf("", "tube", "https://example.com/me/tube", "me/tu be")) assertNull(t, AppUpdater.cleanRepo(t))
        assertTrue(AppUpdater.compareVersions("v1.2", "1.1.9") > 0)
    }
}

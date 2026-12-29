package com.streamtube.app

import com.streamtube.app.data.update.AppUpdater
import com.streamtube.app.data.update.AppRelease
import com.streamtube.app.data.update.UpdateAttempt
import java.util.UUID
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AppUpdaterTest {
    private val sha = "a".repeat(64)
    private fun asset(name: String, repo: String = "me/tube", digest: String? = "sha256:$sha", urlTag: String = "__RELEASE_TAG__") =
        """{"name":"$name","size":10,"browser_download_url":"https://github.com/$repo/releases/download/$urlTag/$name","digest":${digest?.let { "\"$it\"" }}}"""
    private fun release(tag: String, vararg assets: String, draft: String = "false", prerelease: String = "false") =
        """{"tag_name":"$tag","body":"## New\n- **Faster**","draft":$draft,"prerelease":$prerelease,"assets":[${assets.joinToString(",").replace("__RELEASE_TAG__", tag)}]}"""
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
            assertNull(check(release("v3.0.3", asset(tv), asset(phone), draft = "true"), "3.0.0"))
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
        assertNull("a draft", pick(release("v2.0.0", asset("a-2.0.0.apk"), draft = "true")))
        assertNull("a test version", pick(release("v2.0.0", asset("a-2.0.0.apk"), prerelease = "true")))
        assertNull("no checksum", pick(release("v2.0.0", asset("a-2.0.0.apk", digest = null))))
        assertNull("another repository's file", pick(release("v2.0.0", asset("a-2.0.0.apk", repo = "evil/tube"))))
        assertNull("a Windows-only release", pick(release("v2.0.0", asset("Setup-2.0.0.exe"))))
        assertNull("another processor", pick(release("v2.0.0", asset("a-2.0.0-x86_64.apk"))))
    }

    @Test fun supersededDownloadCannotPublishState() {
        val attempt = UpdateAttempt()
        val afterRestart = UUID.randomUUID()
        val next = UUID.randomUUID()
        assertTrue(attempt.claim(afterRestart))
        attempt.begin(next)
        assertFalse(attempt.claim(afterRestart))
        assertFalse(attempt.isCurrent(afterRestart))
        assertTrue(attempt.claim(next))
        attempt.stop()
        assertFalse(attempt.claim(next))
        attempt.begin(afterRestart)
        assertTrue(attempt.isCurrent(afterRestart))
    }

    @Test fun publicationIsSerialWithReplacementAndStop() {
        val attempt = UpdateAttempt()
        val first = UUID.randomUUID()
        val second = UUID.randomUUID()
        var value = "initial"
        attempt.begin(first) { value = "first" }
        assertTrue(attempt.publish(first) { value = "progress" })
        attempt.begin(second) { value = "second" }
        assertFalse(attempt.publish(first) { value = "stale" })
        assertEquals("second", value)
        assertTrue(attempt.stop { value = "stopped"; true })
        assertFalse(attempt.publish(second) { value = "ready" })
        assertEquals("stopped", value)
    }

    @Test fun replacementCannotInterleaveWithAnInFlightPublication() {
        val attempt = UpdateAttempt()
        val first = UUID.randomUUID()
        val second = UUID.randomUUID()
        val entered = java.util.concurrent.CountDownLatch(1)
        val finish = java.util.concurrent.CountDownLatch(1)
        val replacement = java.util.concurrent.CountDownLatch(1)
        val pool = java.util.concurrent.Executors.newFixedThreadPool(2)
        var value = "initial"
        try {
            attempt.begin(first)
            val publishing = pool.submit<Boolean> {
                attempt.publish(first) {
                    entered.countDown()
                    check(finish.await(5, java.util.concurrent.TimeUnit.SECONDS))
                    value = "old progress"
                }
            }
            assertTrue(entered.await(5, java.util.concurrent.TimeUnit.SECONDS))
            val replacing = pool.submit {
                replacement.countDown()
                attempt.begin(second) { value = "new waiting" }
            }
            assertTrue(replacement.await(5, java.util.concurrent.TimeUnit.SECONDS))
            finish.countDown()
            assertTrue(publishing.get(5, java.util.concurrent.TimeUnit.SECONDS))
            replacing.get(5, java.util.concurrent.TimeUnit.SECONDS)
            assertFalse(attempt.publish(first) { value = "stale ready" })
            assertEquals("new waiting", value)
        } finally {
            finish.countDown()
            pool.shutdownNow()
        }
    }

    @Test fun releaseMustBeExplicitlyStableAndAssetMustBelongToItsTag() {
        val file = asset("1-play-3.0.11.apk")
        val stable = release("v3.0.11", file)
        assertNotNull(pick(stable))
        for (key in listOf("draft", "prerelease")) {
            assertNull(pick(stable.replace(",\"$key\":false", "")))
            for (bad in listOf("null", "\"false\"", "0", "[]", "{}")) {
                assertNull(pick(stable.replace("\"$key\":false", "\"$key\":$bad")))
            }
        }
        assertNull(pick(release("v3.0.11", asset("1-play-3.0.11.apk", urlTag = "v3.0.10"))))
        assertNull(pick(release("v3.0.11", asset("1-play-3.0.11.apk", urlTag = "v3.0.11+other"))))
        assertNotNull(pick(release("v3.0.11+311", file)))
        assertNotNull(pick(release("v3.0.11+311", asset("1-play-3.0.11.apk", urlTag = "v3.0.11%2B311"))))
    }

    @Test fun rejectsTamperedOrAmbiguousReleaseMetadata() {
        val clean = AppRelease("3.0.11", "", "1-play-3.0.11.apk",
            "https://github.com/me/tube/releases/download/v3.0.11/1-play-3.0.11.apk", 100, sha)
        assertTrue(AppUpdater.validRelease(clean, "me/tube"))
        for (url in listOf(
            "http://github.com/me/tube/releases/download/v3.0.11/1-play-3.0.11.apk",
            "https://someone@github.com/me/tube/releases/download/v3.0.11/1-play-3.0.11.apk",
            "https://github.com:444/me/tube/releases/download/v3.0.11/1-play-3.0.11.apk",
            "https://github.com/me/tube/releases/download/v3.0.11/other.apk",
            clean.apkUrl + "?redirect=unknown",
            clean.apkUrl + "#fragment",
            clean.apkUrl.replace("me/tube", "other/tube"),
        )) assertFalse(url, AppUpdater.validRelease(clean.copy(apkUrl = url), "me/tube"))
        assertFalse(AppUpdater.validRelease(clean.copy(sha256 = "../" + sha), "me/tube"))
        assertFalse(AppUpdater.validRelease(clean.copy(apkSize = 0), "me/tube"))
        assertFalse(AppUpdater.validRelease(clean.copy(version = "3.0.11-unknown"), "me/tube"))
        assertNull(pick(release("v3.0.11", asset("1-play-9.9.9.apk"))))
    }

    @Test fun onlyAnExactRangeOfTheAdvertisedAssetCanBeAppended() {
        assertTrue(AppUpdater.validRange("bytes 400-999/1000", 400, 1000))
        for (invalid in listOf(null, "bytes 400-999/1001", "bytes 400-998/1000",
            "bytes 399-999/1000", "bytes 400-999/*", "bytes 400-garbage", "bytes 400-999/1000 malicious",
            "bytes 400-999/9999999999999999999999")) {
            assertFalse(invalid ?: "absent", AppUpdater.validRange(invalid, 400, 1000))
        }
        assertFalse(AppUpdater.validRange("bytes 0-999/1000", 0, 1000))
    }

    @Test fun archiveMustActuallyBeTheVersionAdvertised() {
        assertTrue(AppUpdater.matchesVersion("3.0.11", "3.0.11"))
        assertFalse(AppUpdater.matchesVersion("3.0.10", "3.0.11"))
        assertFalse(AppUpdater.matchesVersion("3.0.12", "3.0.11"))
        assertFalse(AppUpdater.matchesVersion(null, "3.0.11"))
        assertFalse(AppUpdater.matchesVersion("3.0.11-dev", "3.0.11"))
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

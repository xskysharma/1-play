package com.streamtube.app.data.update

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInfo
import android.content.pm.PackageInstaller
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.util.AtomicFile
import androidx.core.app.NotificationCompat
import androidx.core.content.IntentCompat
import androidx.core.content.pm.PackageInfoCompat
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.ForegroundInfo
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import com.streamtube.app.BuildConfig
import com.streamtube.app.MainActivity
import com.streamtube.app.R
import com.streamtube.app.StreamTubeApp
import com.streamtube.app.data.net.Http
import com.streamtube.app.data.notices.Notices
import com.streamtube.app.data.prefs.K
import com.streamtube.app.data.prefs.SettingsRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.longOrNull
import okhttp3.OkHttpClient
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.Request
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.security.MessageDigest
import java.util.UUID
import java.util.concurrent.TimeUnit

/** One thing that is new: a few words, and a line about it if there is one. */
data class Change(val title: String, val text: String)

/** [notes] is the release's text as it stands on GitHub, in Markdown. */
data class AppRelease(val version: String, val notes: String, val apkName: String, val apkUrl: String, val apkSize: Long, val sha256: String)

sealed interface UpdateState {
    data object Idle : UpdateState
    data object Checking : UpdateState
    data object UpToDate : UpdateState
    data class Available(val release: AppRelease) : UpdateState
    /** [waiting] while there is no connection: the download goes on by itself. */
    data class Downloading(val release: AppRelease, val progress: Float, val waiting: Boolean = false) : UpdateState
    /** Here, checked, and waiting for the user to install it. */
    data class Ready(val release: AppRelease) : UpdateState
    data class Installing(val release: AppRelease) : UpdateState
    data class Error(val message: String, val release: AppRelease? = null) : UpdateState
}

/** The version a state is about, if any. */
val UpdateState.about: AppRelease? get() = when (this) {
    is UpdateState.Available -> release
    is UpdateState.Downloading -> release
    is UpdateState.Ready -> release
    is UpdateState.Installing -> release
    is UpdateState.Error -> release
    else -> null
}

/** A replaced or cancelled work request may not change the state of a newer attempt. */
internal class UpdateAttempt {
    private var worker: UUID? = null
    private val stopped = UUID(0, 0)

    // Only short, non-suspending state publications are allowed inside this guard.
    @Synchronized fun begin(id: UUID, publish: () -> Unit = {}) {
        worker = id
        publish()
    }
    @Synchronized fun claim(id: UUID): Boolean {
        if (worker == null) worker = id // process restart with an existing WorkManager request
        return worker == id
    }
    @Synchronized fun stop(publish: () -> Boolean = { true }): Boolean {
        if (!publish()) return false
        worker = stopped
        return true
    }
    @Synchronized fun publish(id: UUID, action: () -> Unit): Boolean {
        if (worker != id) return false
        action()
        return true
    }
    @Synchronized fun isCurrent(id: UUID) = worker == id
}

/**
 * Updates the app from the GitHub releases of the repository picked in Settings › About.
 *
 * The file comes in the background: a [UpdateWorker] fetches it while the user goes on, also after the app was
 * left, and takes up a broken download where it stopped. It is installed only when the user says so, and only when
 * its SHA-256 is the one GitHub gives, it is this very app, it is newer, and it carries the same signature as the
 * app that is running.
 */
class AppUpdater(private val context: Context, private val scope: CoroutineScope, private val settings: SettingsRepository, private val notices: Notices) {
    private val _state = MutableStateFlow<UpdateState>(UpdateState.Idle)
    val state: StateFlow<UpdateState> = _state.asStateFlow()
    private val _dialog = MutableStateFlow(false)
    val dialog: StateFlow<Boolean> = _dialog.asStateFlow()
    // Not in the cache, which Android empties when it likes: a download that stopped halfway is worth keeping.
    private val dir = File(context.noBackupFilesDir, "updates")
    private val staged = Mutex()
    // A replaced WorkManager job can finish its cancellation handler after the new job starts.
    // It must not publish a Ready/Error/Waiting state for the new attempt.
    private val attempt = UpdateAttempt()
    private val keptFile get() = AtomicFile(File(dir, KEPT))

    val repo: String get() = cleanRepo(BuildConfig.UPDATE_REPO).orEmpty()
    private val busy get() = _state.value.let { it is UpdateState.Checking || it is UpdateState.Downloading || it is UpdateState.Installing }

    private val _explicit = MutableStateFlow(false)
    val explicit = _explicit.asStateFlow()
    fun showDialog(on: Boolean) { if (!BuildConfig.FDROID_BUILD) { _explicit.value = on; _dialog.value = on } }

    /** "Later" is an answer: the card comes back tomorrow, or with the next version. */
    fun later() {
        _dialog.value = false
        val version = _state.value.about?.version ?: return
        scope.launch { settings.set(K.updateLater, "$version ${System.currentTimeMillis() + DAY}") }
    }

    private fun putOff(version: String): Boolean {
        val (v, until) = settings.current.updateLater.split(' ').takeIf { it.size == 2 } ?: return false
        return v == version && System.currentTimeMillis() < (until.toLongOrNull() ?: 0)
    }

    /** Waiting for the user to let BBM-Tube install apps, on Android's own page. */
    private var waiting: AppRelease? = null
    /** Android's question about an install that came while the app was away. */
    private var question: Intent? = null
    private var lookedAt = 0L
    /** Android's question is on the screen, or was: it may be left without an answer. */
    private var asked = false
    private fun backToReady() { asked = false; (_state.value as? UpdateState.Installing)?.let { _state.value = UpdateState.Ready(it.release) } }

    private var retry: kotlinx.coroutines.Job? = null
    private var missed = false

    suspend fun reconnected() {
        if (BuildConfig.FDROID_BUILD) return
        // A validated network can arrive while the offline request is still running.
        state.first { it !is UpdateState.Checking }
        automatic(reconnected = true)
    }

    private suspend fun automatic(reconnected: Boolean) {
        if (!settings.current.checkUpdates || repo.isEmpty() || BuildConfig.DEBUG || busy) return
        val now = android.os.SystemClock.elapsedRealtime()
        if (!due(now, lookedAt, reconnected, missed)) return
        lookedAt = now
        check(manual = false)
    }

    private var fdroidCleanupDone = false

    suspend fun opened() {
        if (BuildConfig.FDROID_BUILD) {
            // Retire only the old updater's work and notifications after a GitHub→F-Droid
            // upgrade. Subscription, history and download records are untouched.
            if (!fdroidCleanupDone) {
                WorkManager.getInstance(context).cancelUniqueWork(WORK)
                notices.upToDate()
                notices.installAsked()
                fdroidCleanupDone = true
            }
            return
        }
        question?.let { q ->
            question = null
            notices.installAsked()
            if (_state.value is UpdateState.Installing) { runCatching { context.startActivity(q) }.onFailure { backToReady() }; return }
        }
        // Back here without an answer: the button to install is offered again.
        if (asked) backToReady()
        waiting?.let { r ->
            waiting = null
            if (context.packageManager.canRequestPackageInstalls()) { install(r); return }
        }
        automatic(reconnected = false)
    }

    /** Back from Android's page about installing apps, which on some TVs only lies over this one. */
    fun resumed() {
        if (BuildConfig.FDROID_BUILD) return
        val r = waiting ?: run {
            if (!asked && question == null) scope.launch { automatic(reconnected = false) }
            return
        }
        if (context.packageManager.canRequestPackageInstalls()) { waiting = null; install(r) }
    }

    /** With the app closed: a new version brings a notification, or is fetched, as Settings says. */
    suspend fun lookQuietly() {
        if (BuildConfig.FDROID_BUILD) return
        val s = settings.current
        if (!s.checkUpdates || repo.isEmpty() || BuildConfig.DEBUG || busy) return
        if (System.currentTimeMillis() - s.updateCheckedAt in 0 until DAY / 2) return
        check(manual = false)
    }

    private var lastManual = 0L

    suspend fun check(manual: Boolean) {
        if (BuildConfig.FDROID_BUILD) return
        if (busy) return
        if (manual) {
            val now = android.os.SystemClock.elapsedRealtime()
            if (_state.value is UpdateState.UpToDate && lastManual != 0L && now - lastManual < 4000L) return
            lastManual = now
        }
        if (repo.isEmpty()) { _state.value = UpdateState.Error("Set the update source first"); return }
        val before = _state.value.takeIf { it.about != null } ?: UpdateState.Idle
        _state.value = UpdateState.Checking
        try {
            val found = withContext(Dispatchers.IO) { latest(repo) }
            if (_state.value !is UpdateState.Checking) return
            missed = false
            retry?.cancel()
            retry = null
            settings.set(K.updateCheckedAt, System.currentTimeMillis())
            if (found == null) {
                // WorkManager can still be finishing a previous request after a process restart.
                // Only discard old staging files when no download is using them.
                if (!atWork(assumeActiveOnFailure = true)) withContext(Dispatchers.IO) {
                    staged.withLock {
                        if (_state.value is UpdateState.Checking && !atWork(assumeActiveOnFailure = true)) dir.deleteRecursively()
                    }
                }
                if (_state.compareAndSet(UpdateState.Checking, UpdateState.UpToDate)) notices.upToDate()
                return
            }
            // Left halfway, by a restart of the phone say: do not wait on the staging lock
            // behind a download. The worker will publish Ready after verification.
            if (atWork()) {
                val got = withContext(Dispatchers.IO) { have(found) }
                _state.compareAndSet(UpdateState.Checking, UpdateState.Downloading(found, got, waiting = true))
                return
            }
            val here = withContext(Dispatchers.IO) { staged.withLock { verifiedHere(found) } }
            if (_state.value !is UpdateState.Checking) return
            val s = settings.current
            when {
                here -> { if (_state.compareAndSet(UpdateState.Checking, UpdateState.Ready(found))) notices.update(found.version, ready = true) }
                // On mobile data it is offered instead of waiting unseen for Wi-Fi: "Update" there means now.
                !manual && bySelf(s.updateFetch, metered()) -> { fetch(found, wifiOnly = s.updateFetch == "wifi", asked = false); return }
                else -> { if (_state.compareAndSet(UpdateState.Checking, UpdateState.Available(found))) notices.update(found.version, ready = false) }
            }
            if (manual) showDialog(true)
            else if (!putOff(found.version) && s.updateLater.startsWith("${found.version} ")) {
                settings.set(K.updateLater, "")
            }
        } catch (e: CancellationException) {
            if (_state.value is UpdateState.Checking) _state.value = before
            throw e
        } catch (e: Exception) {
            missed = true
            if (retry?.isActive != true && settings.current.checkUpdates && !BuildConfig.DEBUG) {
                retry = scope.launch {
                    for (wait in listOf(15_000L, 60_000L, 300_000L)) {
                        delay(wait)
                        if (!missed || !settings.current.checkUpdates || !androidx.lifecycle.ProcessLifecycleOwner.get().lifecycle.currentState.isAtLeast(androidx.lifecycle.Lifecycle.State.STARTED)) break
                        if (!busy) scope.launch { check(manual = false) }.join()
                    }
                }
            }
            // Without a connection, a file that is here and checked can still be installed.
            val kept = if (before is UpdateState.Idle) withContext(Dispatchers.IO) { staged.withLock { kept() } } else null
            _state.compareAndSet(UpdateState.Checking, if (kept != null) UpdateState.Ready(kept) else if (manual) UpdateState.Error(e.message ?: "Couldn't check for updates") else if (before == UpdateState.Idle) UpdateState.Error("Couldn’t check for updates. Reconnect to try again.") else before)
        }
    }

    /** Starts the download, or goes on with it, and leaves the user to what they were doing. */
    fun fetch(release: AppRelease, wifiOnly: Boolean = false, asked: Boolean = true) {
        if (BuildConfig.FDROID_BUILD) return
        val now = _state.value
        // One that waits, for Wi-Fi say, starts at once when somebody asks for it.
        if (busy && now !is UpdateState.Checking && !(now is UpdateState.Downloading && now.waiting)) return
        if (!validRelease(release, repo)) { _state.value = UpdateState.Error("Invalid update metadata"); return }
        // Somebody who asks for it now wants to hear when it is here, whatever they said before.
        if (asked && settings.current.updateLater.startsWith("${release.version} ")) scope.launch { settings.set(K.updateLater, "") }
        val work = OneTimeWorkRequestBuilder<UpdateWorker>()
            .setInputData(workDataOf("version" to release.version, "name" to release.apkName, "url" to release.apkUrl, "size" to release.apkSize, "sha" to release.sha256))
            .setConstraints(Constraints.Builder().setRequiredNetworkType(if (wifiOnly) NetworkType.UNMETERED else NetworkType.CONNECTED).build())
            .setBackoffCriteria(BackoffPolicy.LINEAR, 15, TimeUnit.SECONDS)
            .build()
        val initial = UpdateState.Downloading(release, have(release), waiting = true)
        attempt.begin(work.id) { _state.value = initial }
        _dialog.value = false
        val manager = WorkManager.getInstance(context)
        val operation = manager.enqueueUniqueWork(WORK, ExistingWorkPolicy.REPLACE, work)
        scope.launch {
            try {
                withContext(Dispatchers.IO) { operation.result.get() }
                val terminal = manager.getWorkInfosForUniqueWorkFlow(WORK).first { list ->
                    list.none { it.id == work.id && !it.state.isFinished }
                }.firstOrNull { it.id == work.id }
                val current = state.value as? UpdateState.Downloading ?: return@launch
                if (current.release.sha256 == release.sha256 && !atWork()) attempt.publish(work.id) {
                    if (terminal?.state == androidx.work.WorkInfo.State.FAILED) {
                        _state.compareAndSet(current, UpdateState.Error("Could not start the download. Try again.", release))
                    } else if (terminal?.state == androidx.work.WorkInfo.State.CANCELLED) {
                        _state.compareAndSet(current, UpdateState.Available(release))
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                val current = state.value as? UpdateState.Downloading ?: return@launch
                if (current.release.sha256 == release.sha256) attempt.publish(work.id) {
                    _state.compareAndSet(current, UpdateState.Error("Couldn't schedule the download. Try again.", release))
                }
            }
        }
    }

    /** Stops the download; what is here stays for the next time. */
    fun stop() {
        if (!attempt.stop {
                val r = (_state.value as? UpdateState.Downloading)?.release ?: return@stop false
                _state.value = UpdateState.Available(r)
                true
            }) return
        WorkManager.getInstance(context).cancelUniqueWork(WORK)
    }

    private suspend fun atWork(assumeActiveOnFailure: Boolean = false): Boolean = try {
        WorkManager.getInstance(context).getWorkInfosForUniqueWorkFlow(WORK).first().any { !it.state.isFinished }
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) {
        // Treat an uncertain answer as work still being present before deleting staging files.
        assumeActiveOnFailure
    }

    /** The worker's part: the file, whole and checked. An [IOException] is worth another try. */
    internal suspend fun bring(given: AppRelease, worker: UUID, isStopped: () -> Boolean, onProgress: suspend (Float) -> Unit) {
        if (BuildConfig.FDROID_BUILD) return
        // On process restart, the first scheduled worker claims the updater. A worker that
        // was superseded or explicitly stopped in this process cannot claim it again.
        if (!attempt.claim(worker)) throw CancellationException("superseded")
        val stopped = { isStopped() || !attempt.isCurrent(worker) }
        if (stopped()) throw CancellationException("superseded")
        // The worker's copy has no notes; the one the user was shown does.
        val release = _state.value.about?.takeIf { it.sha256 == given.sha256 } ?: given
        require(validRelease(release, repo)) { "Invalid update metadata" }
        fun publish(state: UpdateState) {
            if (!attempt.publish(worker) { _state.value = state }) throw CancellationException("superseded")
        }
        if (compareVersions(given.version, BuildConfig.VERSION_NAME) <= 0) { publish(UpdateState.UpToDate); return }
        withContext(Dispatchers.IO) {
            staged.withLock {
                if (stopped()) throw CancellationException("paused")
                publish(UpdateState.Downloading(release, have(release)))
                check(dir.isDirectory || dir.mkdirs()) { "The update directory couldn't be created" }
                // Keep the previous verified APK and its metadata until the new one is verified.
                // Other partial downloads can go to bound disk usage.
                dir.listFiles()?.filter { it.name.endsWith(".part") && it != part(release) }?.forEach { it.delete() }
                if (!verifiedHere(release)) {
                    val remaining = (release.apkSize - part(release).length()).coerceAtLeast(0)
                    if (dir.usableSpace < remaining + 16L * 1024 * 1024) error("Not enough free space for the update. Free about ${release.apkSize / 1_048_576 + 16} MB and try again")
                    var shown = -1
                    pull(Http.mediaClient, release.apkUrl, release.apkSize, release.sha256, part(release), stopped) { got ->
                        val pct = (got * 100 / release.apkSize).toInt()
                        if (pct != shown) {
                            if (stopped()) throw CancellationException("paused")
                            shown = pct
                            publish(UpdateState.Downloading(release, pct / 100f))
                            onProgress(pct / 100f)
                        }
                    }
                    if (stopped()) throw CancellationException("paused")
                    // Some Android package parsers require an .apk filename. No Ready state or
                    // metadata is published until after the renamed file passes verification.
                    if (!part(release).renameTo(done(release))) error("The update couldn't be saved")
                    verify(done(release), release)
                }
                if (stopped()) throw CancellationException("paused")
                remember(release)
                dir.listFiles()?.filter { it.name.endsWith(".apk") && it != done(release) }?.forEach { it.delete() }
            }
        }
        if (stopped()) throw CancellationException("paused")
        publish(UpdateState.Ready(release))
        if (attempt.isCurrent(worker)) notices.update(release.version, ready = true)
        // The banner observes Ready directly, even after a background download.
    }

    private fun metered() = context.getSystemService(android.net.ConnectivityManager::class.java)?.isActiveNetworkMetered != false

    /** The job ended early: by the user's "Stop", or by Android, which starts it again when it can. */
    internal fun cutOff(worker: UUID) {
        if (!attempt.isCurrent(worker)) return
        held(worker)
        scope.launch {
            delay(1_500)
            val s = _state.value as? UpdateState.Downloading ?: return@launch
            if (s.waiting && !atWork()) attempt.publish(worker) { _state.compareAndSet(s, UpdateState.Available(s.release)) }
        }
    }

    internal fun held(worker: UUID) {
        attempt.publish(worker) {
            val state = _state.value as? UpdateState.Downloading ?: return@publish
            _state.compareAndSet(state, state.copy(waiting = true))
        }
    }

    internal fun failed(e: Exception, given: AppRelease, worker: UUID) {
        attempt.publish(worker) {
            val state = _state.value
            _state.compareAndSet(state, UpdateState.Error(e.message ?: "The update couldn't be downloaded", state.about ?: given))
        }
    }

    /** The checked download, known without asking GitHub. */
    private fun kept(): AppRelease? = runCatching {
        // Bound metadata before reading: a torn or malformed file is not proof of readiness.
        val bytes = keptFile.openRead().use { input ->
            val out = java.io.ByteArrayOutputStream()
            val buf = ByteArray(2048)
            while (out.size() < 16 * 1024) {
                val n = input.read(buf, 0, minOf(buf.size, 16 * 1024 - out.size()))
                if (n < 0) break
                out.write(buf, 0, n)
            }
            out.toByteArray()
        }
        val lines = bytes.toString(Charsets.UTF_8).lines()
        if (lines.size != 5 || bytes.size >= 16 * 1024) return@runCatching null
        val (version, name, url, size, sha) = lines
        AppRelease(version, "", name, url, size.toLong(), sha).takeIf {
            validRelease(it, repo) && compareVersions(version, BuildConfig.VERSION_NAME) > 0 && verifiedHere(it)
        }
    }.getOrNull()

    private fun remember(release: AppRelease) {
        val atomic = keptFile
        val out = atomic.startWrite()
        try {
            out.write(listOf(release.version, release.apkName, release.apkUrl, release.apkSize, release.sha256).joinToString("\n").toByteArray(Charsets.UTF_8))
            atomic.finishWrite(out)
        } catch (e: Exception) {
            atomic.failWrite(out)
            throw e
        }
    }

    private fun part(r: AppRelease) = File(dir, "${r.sha256.take(16)}.part")
    private fun done(r: AppRelease) = File(dir, "${r.sha256.take(16)}.apk")
    private fun isHere(r: AppRelease) = validRelease(r, repo) && done(r).isFile && done(r).length() == r.apkSize

    /** Run only on IO: matching size alone must not advertise a corrupt APK as installable. */
    private fun verifiedHere(r: AppRelease): Boolean {
        if (!validRelease(r, repo)) return false
        val file = done(r)
        if (!isHere(r)) {
            if (file.isFile) file.delete()
            return false
        }
        return try {
            if (sha256(file) != r.sha256) {
                file.delete()
                false
            } else {
                verify(file, r)
                true
            }
        } catch (_: Exception) {
            // The package verifier removes definite signature/package/version mismatches.
            // A transient IO or PackageManager failure need not destroy the staged file.
            false
        }
    }

    private fun have(r: AppRelease) = if (validRelease(r, repo)) (part(r).length().toFloat() / r.apkSize).coerceIn(0f, 1f) else 0f

    fun install(release: AppRelease) {
        if (BuildConfig.FDROID_BUILD) return
        if (busy) return
        waiting = null
        if (!validRelease(release, repo)) { _state.value = UpdateState.Error("Invalid update metadata"); return }
        if (!isHere(release)) { fetch(release); return }
        if (!context.packageManager.canRequestPackageInstalls()) {
            // Android asks once whether BBM-Tube may install apps; the update goes on when the user comes back.
            waiting = release
            runCatching {
                context.startActivity(
                    Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${context.packageName}")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                )
            }.onFailure { waiting = null; _state.value = UpdateState.Error("Allow 1-play to install apps in Android's settings, then try again", release) }
            return
        }
        asked = false
        _state.value = UpdateState.Installing(release)
        scope.launch {
            try {
                withContext(Dispatchers.IO) {
                    staged.withLock {
                        val file = done(release)
                        if (sha256(file) != release.sha256) { file.delete(); error("The update on this device is damaged. Download it again") }
                        verify(file, release)
                        handOver(file)
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _state.value = UpdateState.Error(e.message ?: "The update couldn't be installed", release)
            }
        }
    }

    /** Android wants a yes for the install. It only lets an app that is in front open that question. */
    internal fun ask(q: Intent) {
        if (BuildConfig.FDROID_BUILD) return
        q.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        asked = true
        if (Notices.inFront()) runCatching { context.startActivity(q) }.onFailure { backToReady() } else { question = q; notices.askToInstall(q) }
    }

    /** Android's answer about an install; success restarts the app, so only the rest gets here. */
    internal fun installFailed(message: String?, cancelled: Boolean, id: Int = -1) {
        // The end of an earlier try, let go of for this one.
        if (id != -1 && session != -1 && id != session) return
        question = null
        notices.installAsked()
        asked = false
        val release = _state.value.about
        _state.value = if (cancelled && release != null) UpdateState.Ready(release)
        else UpdateState.Error(message ?: "Android couldn't install the update", release)
    }

    private fun latest(repo: String): AppRelease? {
        val req = Request.Builder().url("https://api.github.com/repos/$repo/releases?per_page=15")
            .header("Accept", "application/vnd.github+json").header("Cache-Control", "no-cache").header("User-Agent", "1-play").build()
        val body = Http.client.newBuilder().followSslRedirects(false).build().newCall(req).execute().use { r ->
            if (!r.request.url.isHttps) error("Insecure update redirect")
            if (r.code == 404) error("There is no public repository called $repo")
            if (!r.isSuccessful) error("GitHub answered with HTTP ${r.code}")
            r.body.string()
        }
        return pick(body, repo, BuildConfig.VERSION_NAME, Build.SUPPORTED_ABIS.toList(), BuildConfig.TELEVISION)
    }

    /** Android refuses a file with another signature too; checking first gives a clear reason. */
    private fun verify(file: File, release: AppRelease) {
        val pm = context.packageManager
        val flags = signerFlags(Build.VERSION.SDK_INT)
        val theirs = pm.getPackageArchiveInfo(file.path, flags)
        val ours = pm.getPackageInfo(context.packageName, flags)
        val problem = problemWith(
            theirs?.packageName, theirs?.let(PackageInfoCompat::getLongVersionCode) ?: 0, theirs?.let(::signers).orEmpty(),
            ours.packageName, PackageInfoCompat.getLongVersionCode(ours), signers(ours),
        )
        if (problem != null) { file.delete(); error(problem) }
        if (!matchesVersion(theirs?.versionName, release.version)) {
            file.delete()
            error("The download's version does not match the advertised update")
        }
    }

    @Suppress("DEPRECATION")
    private fun signers(p: PackageInfo): Set<String> =
        (if (Build.VERSION.SDK_INT >= 28) p.signingInfo?.apkContentsSigners else p.signatures).orEmpty()
            .map { s -> MessageDigest.getInstance("SHA-256").digest(s.toByteArray()).joinToString("") { "%02x".format(it) } }.toSet()

    /** The install Android was asked for last. */
    @Volatile private var session = -1

    private fun handOver(file: File) {
        val installer = context.packageManager.packageInstaller
        // A try whose question was never answered keeps a whole copy of the app: it goes before the next one.
        val before = runCatching { installer.mySessions.filter { it.appPackageName == context.packageName }.map { it.sessionId } }.getOrDefault(emptyList())
        val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL).apply {
            setAppPackageName(context.packageName)
            setSize(file.length())
            // Ask Android to confirm each install, even when the installer is this app.
            if (Build.VERSION.SDK_INT >= 31) setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_REQUIRED)
        }
        val id = installer.createSession(params)
        session = id
        before.forEach { runCatching { installer.abandonSession(it) } }
        try {
            installer.openSession(id).use { session ->
                session.openWrite("bbm-tube", 0, file.length()).use { out ->
                    file.inputStream().use { it.copyTo(out) }
                    session.fsync(out)
                }
                val mutable = if (Build.VERSION.SDK_INT >= 31) PendingIntent.FLAG_MUTABLE else 0
                val done = PendingIntent.getBroadcast(context, id, Intent(context, InstallReceiver::class.java), mutable or PendingIntent.FLAG_UPDATE_CURRENT)
                session.commit(done.intentSender)
            }
        } catch (e: Exception) {
            runCatching { installer.abandonSession(id) }
            throw e
        }
    }

    companion object {
        private const val WORK = "app-update"
        private const val KEPT = "ready.txt"
        private const val DAY = 24 * 60 * 60_000L
        private const val MAX_SIZE = 512L * 1024 * 1024

        /** Whether a new version is fetched without asking: [choice] is Settings' "ask", "wifi" or "any". */
        internal fun due(now: Long, last: Long, reconnected: Boolean, missed: Boolean): Boolean =
            last == 0L || missed || now - last >= (if (reconnected) 10_000L else 60_000L)

        internal fun reminderActive(value: String, version: String, now: Long): Boolean =
            value.substringBefore(' ') == version && (value.substringAfter(' ', "").toLongOrNull() ?: 0L) > now

        internal fun bySelf(choice: String, metered: Boolean) = choice == "any" || choice == "wifi" && !metered

        private val SHA = Regex("[0-9a-f]{64}")
        private val RANGE = Regex("bytes (\\d+)-(\\d+)/(\\d+)")

        internal fun validRelease(r: AppRelease, repo: String): Boolean =
            r.apkSize in 1..MAX_SIZE && SHA.matches(r.sha256) && VERSION.matches(r.version) &&
                r.apkName.endsWith(".apk", ignoreCase = true) && r.apkName.none { it == '/' || it == '\\' || it.isISOControl() } &&
                validAssetUrl(r.apkUrl, repo, r.apkName, version = r.version)

        private fun validAssetUrl(text: String, repo: String, name: String, version: String, expectedTag: String? = null): Boolean {
            val url = text.toHttpUrlOrNull() ?: return false
            val segments = url.pathSegments
            return url.isHttps && url.host == "github.com" && url.port == 443 &&
                url.username.isEmpty() && url.password.isEmpty() && url.query == null && url.fragment == null &&
                repo.isNotEmpty() && segments.size == 6 &&
                "${segments[0]}/${segments[1]}".equals(repo, ignoreCase = true) &&
                segments[2] == "releases" && segments[3] == "download" && segments[5] == name &&
                VERSION.find(segments[4])?.value == version && (expectedTag == null || segments[4] == expectedTag)
        }

        internal fun matchesVersion(actual: String?, advertised: String): Boolean =
            actual != null && VERSION.matches(actual) && VERSION.matches(advertised) && compareVersions(actual, advertised) == 0

        internal fun validRange(header: String?, offset: Long, size: Long): Boolean {
            if (offset !in 1L until size || header == null) return false
            val (from, to, total) = RANGE.matchEntire(header)?.destructured ?: return false
            return from.toLongOrNull() == offset && to.toLongOrNull() == size - 1 && total.toLongOrNull() == size
        }

        private fun hex(d: MessageDigest) = d.digest().joinToString("") { "%02x".format(it) }
        private fun MessageDigest.eat(file: File): MessageDigest = apply { file.inputStream().use { i -> val b = ByteArray(256 * 1024); while (true) { val n = i.read(b); if (n < 0) break; update(b, 0, n) } } }
        internal fun sha256(file: File) = hex(MessageDigest.getInstance("SHA-256").eat(file))

        /**
         * Fetches [url] into [part], from where an earlier try stopped. Ends only with a file of [size] bytes that has
         * the checksum [sha]. An [IOException] means the connection, and the next try goes on; anything else is final.
         */
        internal suspend fun pull(client: OkHttpClient, url: String, size: Long, sha: String, part: File, stopped: () -> Boolean, onProgress: suspend (Long) -> Unit) {
            require(size in 1..MAX_SIZE) { "Invalid update size" }
            require(SHA.matches(sha)) { "Invalid update checksum" }
            require(url.toHttpUrlOrNull()?.isHttps == true) { "Insecure update source" }
            if (stopped()) throw CancellationException("paused")
            if (part.length() > size && !part.delete()) error("The incomplete update couldn't be reset")
            var have = part.length()
            var digest = MessageDigest.getInstance("SHA-256").apply { if (have > 0) eat(part) }
            if (have < size) {
                val ask = Request.Builder().url(url).header("Cache-Control", "no-cache").header("User-Agent", "1-play").header("Accept-Encoding", "identity").apply { if (have > 0) header("Range", "bytes=$have-") }.build()
                client.newBuilder().followSslRedirects(false).build().newCall(ask).execute().use { r ->
                    if (!r.request.url.isHttps) error("Insecure update redirect")
                    if (r.header("Content-Encoding")?.equals("identity", ignoreCase = true) == false)
                        error("Encoded update response is not supported")
                    when {
                        r.code == 206 && validRange(r.header("Content-Range"), have, size) -> Unit
                        // A server that sends everything again: start over.
                        r.code == 200 -> { have = 0; digest = MessageDigest.getInstance("SHA-256") }
                        have > 0 && (r.code == 206 || r.code == 416) -> { part.delete(); throw IOException("The download has to start again") }
                        r.code == 408 || r.code == 429 || r.code >= 500 -> throw IOException("GitHub is busy (HTTP ${r.code})")
                        else -> error("The download failed (HTTP ${r.code})")
                    }
                    val expected = size - have
                    val length = r.body.contentLength()
                    if (length >= 0 && length != expected) {
                        part.delete()
                        error("Update response has an unexpected size")
                    }
                    FileOutputStream(part, have > 0).use { out ->
                        r.body.byteStream().use { input ->
                            val buf = ByteArray(128 * 1024)
                            while (true) {
                                if (stopped()) throw CancellationException("stopped")
                                val n = input.read(buf)
                                if (stopped()) throw CancellationException("stopped")
                                if (n < 0) break
                                if (n > size - have) { part.delete(); error("Update exceeds its expected size") }
                                out.write(buf, 0, n)
                                digest.update(buf, 0, n)
                                have += n
                                onProgress(have)
                            }
                        }
                    }
                }
            }
            if (have < size) throw IOException("The connection was lost")
            if (hex(digest) != sha) { part.delete(); error("The download is damaged: its checksum doesn't match") }
        }

        private val json = Json { ignoreUnknownKeys = true }

        /** "owner/name" from that or from a github.com link; null when it is neither. */
        internal fun cleanRepo(text: String): String? =
            Regex("^(?:https?://)?(?:www\\.)?(?:github\\.com/)?([A-Za-z0-9-]+/[A-Za-z0-9._-]+?)(?:\\.git)?(?:/.*)?$").find(text.trim())?.groupValues?.get(1)

        /** The newest finished release above [current] with an APK for this phone. */
        internal fun pick(body: String, repo: String, current: String, abis: List<String>, television: Boolean = false): AppRelease? =
            json.parseToJsonElement(body).jsonArray.mapNotNull { e ->
                val o = e as? JsonObject ?: return@mapNotNull null
                if (o.isExplicitFalse("draft") && o.isExplicitFalse("prerelease")) apkOf(o, repo, abis, television) else null
            }.filter { compareVersions(it.version, current) > 0 }.maxWithOrNull { a, b -> compareVersions(a.version, b.version) }

        private fun JsonObject.isExplicitFalse(key: String): Boolean =
            (this[key] as? JsonPrimitive)?.let { !it.isString && it.booleanOrNull == false } == true
        private fun JsonObject.text(key: String) = (this[key] as? JsonPrimitive)?.takeIf { it.isString }?.contentOrNull

        private val ABIS = listOf("arm64-v8a", "armeabi-v7a", "x86_64", "x86")

        private fun apkOf(release: JsonObject, repo: String, abis: List<String>, television: Boolean): AppRelease? {
            val tag = release.text("tag_name") ?: return null
            val tagVersion = VERSION.find(tag)?.value ?: return null
            val apks = (release["assets"] as? JsonArray).orEmpty().mapNotNull { it as? JsonObject }.filter { a ->
                val name = a.text("name").orEmpty()
                val made = ABIS.firstOrNull { name.contains(it) }
                ((a["size"] as? JsonPrimitive)?.longOrNull ?: 0L) in 1..MAX_SIZE &&
                    a.text("digest")?.matches(Regex("sha256:[a-fA-F0-9]{64}")) == true &&
                    name.endsWith(".apk", true) && name.contains("Android-TV", true) == television && (made == null || made in abis) &&
                    validAssetUrl(a.text("browser_download_url").orEmpty(), repo, name, tagVersion, tag) &&
                    (VERSION.find(name)?.value?.let { it == tagVersion } != false)
            }
            val a = apks.minByOrNull { x -> abis.indexOfFirst { x.text("name").orEmpty().contains(it) }.let { if (it < 0) 99 else it } } ?: return null
            // GitHub works out this checksum itself for every uploaded file.
            val sha = a.text("digest")?.removePrefix("sha256:")?.lowercase()?.takeIf { it.matches(Regex("[0-9a-f]{64}")) } ?: return null
            val name = a.text("name").orEmpty()
            return AppRelease(
                version = tagVersion,
                notes = release.text("body").orEmpty(),
                apkName = name, apkUrl = a.text("browser_download_url").orEmpty(),
                apkSize = (a["size"] as? JsonPrimitive)?.longOrNull ?: 0, sha256 = sha,
            ).takeIf { validRelease(it, repo) }
        }

        private val VERSION = Regex("\\d+\\.\\d+\\.\\d+")

        internal fun compareVersions(a: String, b: String): Int {
            fun parts(v: String) = v.trim().trimStart('v', 'V').substringBefore('+').substringBefore('-').split('.').map { it.toLongOrNull() ?: 0 }
            val x = parts(a)
            val y = parts(b)
            for (i in 0 until maxOf(x.size, y.size)) {
                val c = x.getOrElse(i) { 0 }.compareTo(y.getOrElse(i) { 0 })
                if (c != 0) return c
            }
            return 0
        }

        /**
         * Android 9 and 10 read the certificates of an APK file only when GET_SIGNATURES is asked for too;
         * without it every update there looked unsigned.
         */
        @Suppress("DEPRECATION")
        internal fun signerFlags(sdk: Int): Int =
            if (sdk >= 28) PackageManager.GET_SIGNING_CERTIFICATES or PackageManager.GET_SIGNATURES else PackageManager.GET_SIGNATURES

        /** Why a downloaded file can't be used, or null when it can. */
        internal fun problemWith(pkg: String?, code: Long, signers: Set<String>, ourPkg: String, ourCode: Long, ourSigners: Set<String>): String? = when {
            pkg == null -> "The download isn't an Android app"
            pkg != ourPkg -> "The download is a different app ($pkg)"
            signers.isEmpty() -> "Android couldn't read the update's signature, so it wasn't installed. Download the file from the release page and open it: your data stays"
            signers != ourSigners -> "The update isn't signed with this app's key, so it wasn't installed"
            code <= ourCode -> "The download isn't newer than this version"
            else -> null
        }

        private val CREDIT = Regex("(developed|maintained|created|made|built|designed|released|published) (and \\w+ )?by|copyright|\u00a9|not affiliated|star(ring)? the repo", RegexOption.IGNORE_CASE)

        /**
         * The changes alone, from the release's Markdown: the points under "What's new", or every point, or the
         * lines as they are. Who made the app, download tables and other parts of the page don't belong here.
         */
        internal fun changes(markdown: String): List<Change> {
            val lines = markdown.lines().map { it.trim() }
            val from = lines.indexOfFirst { it.replace('\u2019', '\'').replace(Regex("^#+ *"), "").startsWith("what's new", true) }
            val level = lines.getOrNull(from)?.takeWhile { it == '#' }?.length ?: 0
            val part = if (from < 0) lines else lines.drop(from + 1).let { rest ->
                if (level == 0) rest.takeWhile { it.isBlank() || point(it) != null } else rest.takeWhile { l -> l.takeWhile { it == '#' }.length.let { it == 0 || it > level } }
            }
            val points = part.mapNotNull(::point).ifEmpty { lines.mapNotNull(::point) }
                .ifEmpty { lines.filterNot { it.isBlank() || it[0] in "#|<>-" } }
            return points.filterNot { CREDIT.containsMatchIn(it) }.map(::change).filter { it.title.isNotBlank() }
        }

        private fun point(line: String): String? = Regex("^[-*\u2022] +(.+)").find(line)?.groupValues?.get(1)

        /** "**Smoother player:** it follows your finger" and "Smoother player. It follows..." are a title and a line under it. */
        private fun change(point: String): Change {
            val plain = point.replace(Regex("<[^>]+>"), "").replace("**", "").replace("`", "").replace(Regex("\\[([^\\]]+)]\\([^)]+\\)"), "$1").trim()
            val cut = Regex("(?<=[^.\\d])[:.] +(?=\\S)").find(plain)?.takeIf { it.range.first in 3..60 }
            return if (cut == null) Change(plain, "") else Change(plain.substring(0, cut.range.first), plain.substring(cut.range.last + 1).replaceFirstChar { it.uppercase() })
        }
    }
}

/** Fetches an app update as a visible job of Android's, which leaving the app doesn't stop. */
class UpdateWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    private val updater = (context.applicationContext as StreamTubeApp).container.updater

    override suspend fun doWork(): Result {
        // A queued self-update from an older GitHub installation must not download anything here.
        if (BuildConfig.FDROID_BUILD) return Result.success()
        val d = inputData
        val release = AppRelease(d.getString("version") ?: return Result.failure(), "", d.getString("name").orEmpty(), d.getString("url") ?: return Result.failure(), d.getLong("size", 0), d.getString("sha") ?: return Result.failure())
        Notices.channels(applicationContext)
        show(release, 0f)
        var last = 0L
        return try {
            updater.bring(release, id, { isStopped }) { p ->
                val now = android.os.SystemClock.elapsedRealtime()
                if (now - last > 700) { last = now; show(release, p) }
            }
            Result.success()
        } catch (e: CancellationException) {
            updater.cutOff(id)
            throw e
        } catch (e: IOException) {
            // Android counts every start, also after Wi-Fi came back or the phone was restarted: no number of them is the last.
            updater.held(id); Result.retry()
        } catch (e: Exception) {
            updater.failed(e, release, id)
            Result.failure()
        }
    }

    private suspend fun show(r: AppRelease, p: Float) {
        val pct = (p * 100 + 0.5f).toInt().coerceIn(0, 100)
        val open = PendingIntent.getActivity(applicationContext, 78, Intent(Intent.ACTION_VIEW, Uri.parse(Notices.CENTRE), applicationContext, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_NEW_TASK), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val n = NotificationCompat.Builder(applicationContext, Notices.PROGRESS).setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(if (pct == 100) "Verifying 1-play ${r.version}" else "Downloading 1-play ${r.version}")
            .setContentText("$pct%  ·  ${r.apkSize * pct / 100 / 1_048_576} of ${r.apkSize / 1_048_576} MB")
            .setProgress(100, pct, pct == 0).setShowWhen(false)
            .setStyle(NotificationCompat.ProgressStyle().setProgress(pct).setProgressIndeterminate(pct == 0))
            .setShortCriticalText("$pct%").setRequestPromotedOngoing(true).setCategory(NotificationCompat.CATEGORY_PROGRESS)
            .setOngoing(true).setOnlyAlertOnce(true).setSilent(true).setContentIntent(open)
            .addAction(0, "Pause", WorkManager.getInstance(applicationContext).createCancelPendingIntent(id)).build()
        // Android may refuse a visible job that starts from the background; the download then runs without one.
        runCatching {
            setForeground(if (Build.VERSION.SDK_INT >= 29) ForegroundInfo(4321, n, android.content.pm.ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC) else ForegroundInfo(4321, n))
        }.onFailure { if (it is CancellationException) throw it }
    }
}

/** Gets Android's answer to an install, and opens its question when it has one. */
class InstallReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val updater = (context.applicationContext as StreamTubeApp).container.updater
        when (val status = intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)) {
            PackageInstaller.STATUS_PENDING_USER_ACTION ->
                IntentCompat.getParcelableExtra(intent, Intent.EXTRA_INTENT, Intent::class.java)
                    ?.let(updater::ask)
            PackageInstaller.STATUS_SUCCESS -> Unit
            else -> updater.installFailed(intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE), status == PackageInstaller.STATUS_FAILURE_ABORTED, intent.getIntExtra(PackageInstaller.EXTRA_SESSION_ID, -1))
        }
    }
}

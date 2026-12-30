package com.maxrave.simpmusic

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.UiModeManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInfo
import android.content.pm.PackageInstaller
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.media.AudioManager
import android.os.Build
import android.os.SystemClock
import android.provider.Settings
import android.widget.Toast
import androidx.core.net.toUri
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.maxrave.logger.Logger
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.Dns
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.lang.ref.WeakReference
import java.net.SocketTimeoutException
import java.net.URI
import java.security.KeyFactory
import java.security.KeyStore
import java.security.MessageDigest
import java.security.Signature
import java.security.cert.CertificateFactory
import java.security.spec.X509EncodedKeySpec
import java.util.Base64
import java.util.concurrent.TimeUnit
import kotlin.coroutines.coroutineContext
import javax.net.ssl.HttpsURLConnection
import javax.net.ssl.SSLContext
import javax.net.ssl.TrustManagerFactory
import javax.net.ssl.X509TrustManager

internal object PersonalUpdate {
    private const val MAX_MANIFEST = 65536
    private const val MAX_APK = 512L * 1024 * 1024
    private const val CHECK_TIMEOUT = 30_000L
    private const val DOWNLOAD_TIMEOUT = 15 * 60_000L
    private const val WORK_NAME = "ag-player-lan-update"
    private const val AVAILABLE = "available-version"
    private const val CONFIRM_NOTIFICATION = 17401
    private const val DISMISSED = "dismissed-version"
    private var updatePanel = WeakReference<UpdatePanel>(null)
    private var readyPanel = WeakReference<UpdatePanel>(null)
    private var foreground = WeakReference<MainActivity>(null)
    private var pendingConfirmation: Intent? = null
    private var pendingReady: Pair<Release, File>? = null
    private var automaticCheck: Job? = null

    private data class Release(val version: Long, val path: String, val size: Long, val sha256: ByteArray, val endpoint: UpdateEndpoint)

    val configured: Boolean get() = !BuildConfig.DEBUG && (BuildConfig.AG_UPDATE_ORIGIN.isNotBlank() || BuildConfig.AG_UPDATE_DISCOVERY)

    fun resumeConfirmation(activity: MainActivity) {
        foreground = WeakReference(activity)
        val confirmation = pendingConfirmation
        if (confirmation != null) {
            if (!safeToInstall(activity)) return
            pendingConfirmation = null
            activity.getSystemService(NotificationManager::class.java).cancel(CONFIRM_NOTIFICATION)
            activity.startActivity(confirmation)
        } else {
            pendingReady?.let { (release, apk) -> finishInstall(activity, release, apk) }
        }
    }

    fun presentConfirmation(context: Context, confirmation: Intent) {
        val activity = foreground.get()?.takeIf { it.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED) }
        if (activity != null && safeToInstall(context)) {
            activity.startActivity(confirmation)
            return
        }
        pendingConfirmation = confirmation
        val notifications = context.getSystemService(NotificationManager::class.java)
        if (notifications.areNotificationsEnabled()) {
            notifications.createNotificationChannel(NotificationChannel(WORK_NAME, context.getString(R.string.ag_update_title), NotificationManager.IMPORTANCE_DEFAULT))
            val action = PendingIntent.getActivity(context, CONFIRM_NOTIFICATION, confirmation, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
            notifications.notify(
                CONFIRM_NOTIFICATION,
                Notification.Builder(context, WORK_NAME)
                    .setSmallIcon(R.drawable.ag_player_monochrome)
                    .setContentTitle(context.getString(R.string.ag_update_confirm))
                    .setContentIntent(action)
                    .setAutoCancel(true)
                    .build(),
            )
        } else {
            pendingConfirmation = confirmation
        }
    }

    fun schedule(context: Context) {
        if (!configured) return
        val work = PeriodicWorkRequestBuilder<PersonalUpdateWorker>(6, TimeUnit.HOURS)
            .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
            .build()
        WorkManager.getInstance(context).enqueueUniquePeriodicWork(WORK_NAME, ExistingPeriodicWorkPolicy.KEEP, work)
    }

    fun cancelSchedule(context: Context) {
        if (configured) WorkManager.getInstance(context).cancelUniqueWork(WORK_NAME)
    }

    private fun state(context: Context) = context.getSharedPreferences(WORK_NAME, Context.MODE_PRIVATE)

    fun recordLatest(context: Context) {
        state(context).edit().putLong(AVAILABLE, latest(context)?.version ?: 0L).apply()
    }

    fun checkOnForeground(activity: MainActivity) {
        if (!configured || automaticCheck?.isActive == true) return
        automaticCheck = activity.lifecycleScope.launch {
            activity.repeatOnLifecycle(Lifecycle.State.RESUMED) {
                var nextCheck = 0L
                while (isActive) {
                    val enabled = withContext(Dispatchers.IO) { activity.viewModel.shouldCheckForUpdate() }
                    val panelVisible = updatePanel.get()?.isShowing == true
                    if (enabled && panelVisible && safeToInstall(activity) && activity.packageManager.canRequestPackageInstalls()) {
                        resumeConfirmation(activity)
                    }
                    if (enabled && !panelVisible && !inCarMode(activity) && SystemClock.elapsedRealtime() >= nextCheck) {
                        nextCheck = SystemClock.elapsedRealtime() + TimeUnit.MINUTES.toMillis(2)
                        try {
                            val release = withContext(Dispatchers.IO) { latest(activity.applicationContext) }
                            state(activity).edit().putLong(AVAILABLE, release?.version ?: 0L).apply()
                            if (release != null && shouldOfferUpdate(
                                    release.version, BuildConfig.VERSION_CODE.toLong(), state(activity).getLong(DISMISSED, 0),
                                )
                            ) {
                                showUpdates(activity, release)
                            }
                        } catch (cancelled: CancellationException) {
                            throw cancelled
                        } catch (failure: Exception) {
                            Logger.w("PersonalUpdate", "Automatic LAN check unavailable (${failure.javaClass.simpleName})")
                        }
                    }
                    delay(TimeUnit.SECONDS.toMillis(5))
                }
            }
        }
    }

    fun showUpdates(activity: MainActivity) = showUpdates(activity, null)

    private fun showUpdates(activity: MainActivity, knownRelease: Release?) {
        if (updatePanel.get()?.isShowing == true) return
        if (!configured) {
            Toast.makeText(activity, R.string.ag_update_unconfigured, Toast.LENGTH_SHORT).show()
            return
        }
        var offeredVersion = knownRelease?.version ?: 0L
        val panel = UpdatePanel(activity) {
            if (offeredVersion > 0) state(activity).edit().putLong(DISMISSED, offeredVersion).apply()
        }
        panel.render(activity.getString(R.string.ag_update_checking), busy = true)
        panel.show()
        updatePanel = WeakReference(panel)
        val ownerObserver = object : DefaultLifecycleObserver {
            override fun onDestroy(owner: LifecycleOwner) {
                panel.dismiss()
                owner.lifecycle.removeObserver(this)
            }
        }
        activity.lifecycle.addObserver(ownerObserver)
        val check = activity.lifecycleScope.launch {
            try {
                val release = knownRelease ?: withContext(Dispatchers.IO) { latest(activity.applicationContext) }
                state(activity).edit().putLong(AVAILABLE, release?.version ?: 0L).apply()
                if (!panel.isShowing) return@launch
                if (release == null) {
                    panel.render(activity.getString(R.string.ag_update_current_version, BuildConfig.VERSION_NAME, BuildConfig.VERSION_CODE))
                } else {
                    offeredVersion = release.version
                    download(activity, panel, release)
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                Logger.w("PersonalUpdate", "LAN update check failed (${failure.javaClass.simpleName})")
                if (!panel.isShowing) return@launch
                val message = if (failure is SocketTimeoutException) R.string.ag_update_timeout else R.string.ag_update_check_failed
                panel.render(activity.getString(message), actionLabel = R.string.ag_update_retry) {
                    panel.dismiss()
                    showUpdates(activity)
                }
            }
        }
        panel.setOnDismissListener {
            check.cancel()
            if (readyPanel.get() === panel) readyPanel.clear()
            activity.lifecycle.removeObserver(ownerObserver)
        }
    }

    private fun endpoint(context: Context): UpdateEndpoint {
        if (BuildConfig.AG_UPDATE_DISCOVERY) {
            try {
                discoverUpdateEndpoint(context)?.let { return it }
            } catch (failure: RuntimeException) {
                Logger.w("PersonalUpdate", "LAN discovery unavailable (${failure.javaClass.simpleName})")
            }
        }
        require(BuildConfig.AG_UPDATE_ORIGIN.isNotBlank()) { "No update server found" }
        return UpdateEndpoint(BuildConfig.AG_UPDATE_ORIGIN)
    }

    private fun latest(context: Context): Release? {
        val endpoint = endpoint(context)
        return try {
            latestAt(endpoint)
        } catch (failure: Exception) {
            val fallback = BuildConfig.AG_UPDATE_ORIGIN
            if (fallback.isBlank() || (endpoint.address == null && fallback == endpoint.origin)) throw failure
            latestAt(UpdateEndpoint(fallback))
        }
    }

    private fun latestAt(endpoint: UpdateEndpoint): Release? {
        return get(endpoint, "/latest.json") { connection ->
            val deadline = SystemClock.elapsedRealtime() + CHECK_TIMEOUT
            val bytes = connection.body.byteStream().use { input ->
                val buffer = ByteArray(4096)
                val output = ByteArrayOutputStream()
                while (true) {
                    require(SystemClock.elapsedRealtime() < deadline)
                    val count = input.read(buffer)
                    if (count == -1) break
                    require(output.size() + count <= MAX_MANIFEST)
                    output.write(buffer, 0, count)
                }
                output.toByteArray()
            }
            val envelope = JSONObject(bytes.decodeToString())
            val decoder = Base64.getDecoder()
            val payload = decoder.decode(envelope.getString("payload"))
            val pinned = decoder.decode(BuildConfig.AG_UPDATE_PUBLIC_KEY)
            val publicKey = KeyFactory.getInstance("RSA").generatePublic(X509EncodedKeySpec(pinned))
            val verifier = Signature.getInstance("SHA256withRSA")
            verifier.initVerify(publicKey)
            verifier.update(payload)
            require(verifier.verify(decoder.decode(envelope.getString("signature"))))

            val manifest = JSONObject(payload.decodeToString())
            require(manifest.getInt("schema") == 1)
            val version = manifest.getLong("version")
            require(version in 1..2_100_000_000L)
            require(version >= BuildConfig.VERSION_CODE) { "Update feed offers an older build" }
            if (version == BuildConfig.VERSION_CODE.toLong()) return@get null
            val artifact = manifest.getJSONObject("artifacts").getJSONObject("android")
            val path = "/releases/$version/android.apk"
            require("/${artifact.getString("path")}" == path)
            val length = artifact.getLong("size")
            require(length in 1..MAX_APK)
            val hash = artifact.getString("sha256")
            require(hash.matches(Regex("[a-f0-9]{64}")))
            Release(version, path, length, hash.chunked(2).map { it.toInt(16).toByte() }.toByteArray(), endpoint)
        }
    }

    private suspend fun download(activity: MainActivity, panel: UpdatePanel, release: Release) {
        panel.render(activity.getString(R.string.ag_update_downloading_build, release.version, 0), percent = 0)
        try {
            val ready = pendingReady?.takeIf { (previous, apk) ->
                previous.version == release.version && previous.size == release.size &&
                    previous.sha256.contentEquals(release.sha256) && apk.isFile
            }?.second
            val apk = ready ?: withContext(Dispatchers.IO) {
                stage(activity.applicationContext, release) { percent ->
                    activity.runOnUiThread {
                        panel.render(
                            if (percent == 100) activity.getString(R.string.ag_update_verifying)
                            else activity.getString(R.string.ag_update_downloading_build, release.version, percent),
                            percent = percent,
                        )
                    }
                }
            }
            if (!panel.isShowing) return
            pendingReady = release to apk
            readyPanel = WeakReference(panel)
            finishInstall(activity, release, apk)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (failure: Exception) {
            Logger.w("PersonalUpdate", "LAN download or verification failed (${failure.javaClass.simpleName})")
            if (!panel.isShowing) return
            panel.render(activity.getString(R.string.ag_update_download_failed), actionLabel = R.string.ag_update_retry) {
                panel.dismiss()
                showUpdates(activity)
            }
        }
    }

    private fun inCarMode(context: Context): Boolean =
        context.getSystemService(UiModeManager::class.java).currentModeType == Configuration.UI_MODE_TYPE_CAR

    private fun safeToInstall(context: Context): Boolean =
        !inCarMode(context) && !context.getSystemService(AudioManager::class.java).isMusicActive

    private fun finishInstall(activity: MainActivity, release: Release, apk: File, requested: Boolean = false) {
        val panel = updatePanel.get() ?: return
        if (readyPanel.get() !== panel) return
        if (!panel.isShowing || !activity.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) return
        if (!activity.packageManager.canRequestPackageInstalls()) {
            panel.render(activity.getString(R.string.ag_update_permission), actionLabel = R.string.ag_update_open_settings) {
                activity.startActivity(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, "package:${activity.packageName}".toUri()))
            }
            return
        }
        if (!requested && !safeToInstall(activity)) {
            panel.render(activity.getString(R.string.ag_update_waiting_playback), actionLabel = R.string.ag_update_install) {
                finishInstall(activity, release, apk, requested = true)
            }
            return
        }
        pendingReady = null
        panel.render(activity.getString(R.string.ag_update_installing), busy = true)
        activity.lifecycleScope.launch {
            try {
                withContext(Dispatchers.IO) { commit(activity.applicationContext, apk, release.size) }
                apk.delete()
                panel.render(activity.getString(R.string.ag_update_installing))
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                pendingReady = release to apk
                panel.render(activity.getString(R.string.ag_update_install_failed), actionLabel = R.string.ag_update_retry) {
                    finishInstall(activity, release, apk, requested = true)
                }
            }
        }
    }

    private suspend fun stage(context: Context, release: Release, onProgress: (Int) -> Unit): File {
        val apk = File(context.cacheDir, "ag-update-${release.version}.apk.part")
        var deletePart = false
        try {
            val scope = coroutineContext
            val deadline = SystemClock.elapsedRealtime() + DOWNLOAD_TIMEOUT
            val existing = apk.takeIf { it.isFile && it.length() in 1 until release.size }?.length() ?: 0L
            if (apk.exists() && existing == 0L) apk.delete()
            get(
                endpoint = release.endpoint,
                path = release.path,
                rangeStart = existing.takeIf { it > 0L },
                allowedStatuses = if (existing > 0L) setOf(HttpsURLConnection.HTTP_OK, HttpsURLConnection.HTTP_PARTIAL) else setOf(HttpsURLConnection.HTTP_OK),
            ) { connection ->
                val resumed = existing > 0L && connection.code == HttpsURLConnection.HTTP_PARTIAL
                val startOffset =
                    if (resumed) {
                        if (!parseContentRangeStart(connection.header("Content-Range"), existing, release.size)) {
                            deletePart = true
                            error("Invalid Content-Range")
                        }
                        existing
                    } else {
                        0L
                    }
                val expectedRemaining = release.size - startOffset
                require(connection.body.contentLength() == -1L || connection.body.contentLength() == expectedRemaining)
                val digest = MessageDigest.getInstance("SHA-256")
                if (resumed) {
                    apk.inputStream().use { prefix ->
                        val buf = ByteArray(64 * 1024)
                        var readTotal = 0L
                        while (readTotal < startOffset) {
                            val n = prefix.read(buf, 0, minOf(buf.size.toLong(), startOffset - readTotal).toInt())
                            if (n <= 0) {
                                deletePart = true
                                error("Partial update file unreadable")
                            }
                            digest.update(buf, 0, n)
                            readTotal += n
                        }
                    }
                }
                connection.body.byteStream().use { input ->
                    FileOutputStream(apk, resumed).use { output ->
                        try {
                            copyVerifiedUpdate(
                                input = input,
                                output = output,
                                size = release.size,
                                expectedHash = release.sha256,
                                checkActive = {
                                    scope.ensureActive()
                                    require(SystemClock.elapsedRealtime() < deadline)
                                },
                                onProgress = onProgress,
                                initialBytes = startOffset,
                                digest = digest,
                            )
                        } catch (failure: IllegalArgumentException) {
                            if (failure.message == "Update checksum mismatch" || failure.message == "Unexpected data after update payload") {
                                deletePart = true
                            }
                            throw failure
                        }
                    }
                }
            }
            @Suppress("DEPRECATION")
            val candidate = context.packageManager.getPackageArchiveInfo(apk.path, signatureFlag()) ?: run {
                deletePart = true
                error("Invalid APK")
            }
            @Suppress("DEPRECATION")
            val installed = context.packageManager.getPackageInfo(context.packageName, signatureFlag())
            if (candidate.packageName != context.packageName || version(candidate) != release.version || release.version <= version(installed) || signers(candidate).isEmpty() || signers(candidate) != signers(installed)) {
                deletePart = true
                throw IllegalArgumentException("APK identity, version, or signer mismatch")
            }
            scope.ensureActive()
            return apk
        } finally {
            if (deletePart) apk.delete()
        }
    }

    private fun commit(context: Context, apk: File, length: Long) {
        val installer = context.packageManager.packageInstaller
        val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL).apply {
            setAppPackageName(context.packageName)
            setSize(length)
            if (Build.VERSION.SDK_INT >= 31) setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_NOT_REQUIRED)
        }
        val sessionId = installer.createSession(params)
        try {
            installer.openSession(sessionId).use { session ->
                session.openWrite("base.apk", 0, length).use { output ->
                    apk.inputStream().use { it.copyTo(output) }
                    session.fsync(output)
                }
                val callback = Intent(context, PersonalInstallResult::class.java).setData("agplayer-install:$sessionId".toUri())
                val flags = if (Build.VERSION.SDK_INT >= 31) PendingIntent.FLAG_MUTABLE else 0
                session.commit(PendingIntent.getBroadcast(context, sessionId, callback, flags).intentSender)
            }
        } catch (failure: Exception) {
            try {
                installer.abandonSession(sessionId)
            } catch (_: Exception) {
                // Best-effort cleanup of abandoned PackageInstaller session.
            }
            throw failure
        }
    }

    @Suppress("DEPRECATION")
    private fun signatureFlag() = if (Build.VERSION.SDK_INT >= 28) PackageManager.GET_SIGNING_CERTIFICATES else PackageManager.GET_SIGNATURES

    @Suppress("DEPRECATION")
    private fun version(info: PackageInfo) = if (Build.VERSION.SDK_INT >= 28) info.longVersionCode else info.versionCode.toLong()

    @Suppress("DEPRECATION")
    private fun signers(info: PackageInfo) = (
        if (Build.VERSION.SDK_INT >= 28) info.signingInfo?.apkContentsSigners else info.signatures
    ).orEmpty().map { Base64.getEncoder().encodeToString(it.toByteArray()) }.toSet()

    private fun <T> get(
        endpoint: UpdateEndpoint,
        path: String,
        rangeStart: Long? = null,
        allowedStatuses: Set<Int> = setOf(HttpsURLConnection.HTTP_OK),
        block: (Response) -> T,
    ): T {
        val client = baseClient.newBuilder().apply {
            endpoint.address?.let { address ->
                dns(object : Dns {
                    override fun lookup(hostname: String) =
                        if (hostname == UPDATE_TLS_HOST) listOf(address) else Dns.SYSTEM.lookup(hostname)
                })
            }
        }.build()
        val request = Request.Builder()
            .url(URI(endpoint.origin).resolve(path).toString())
            .header("Accept-Encoding", "identity")
            .apply {
                if (rangeStart != null && rangeStart > 0L) header("Range", "bytes=$rangeStart-")
            }
            .build()
        client.newCall(request).execute().use { response ->
            require(response.code in allowedStatuses) { "Unexpected HTTP status ${response.code}" }
            return block(response)
        }
    }

    private val baseClient by lazy {
        OkHttpClient.Builder()
            .followRedirects(false)
            .followSslRedirects(false)
            .connectTimeout(4, TimeUnit.SECONDS)
            .readTimeout(15, TimeUnit.SECONDS)
            .callTimeout(15, TimeUnit.MINUTES)
            .apply {
                val encoded = BuildConfig.AG_UPDATE_CA
                if (encoded.isNotBlank()) {
                    val anchor = CertificateFactory.getInstance("X.509")
                        .generateCertificate(Base64.getDecoder().decode(encoded).inputStream())
                    val store = KeyStore.getInstance(KeyStore.getDefaultType()).apply {
                        load(null)
                        setCertificateEntry("ag-player-lan-ca", anchor)
                    }
                    val managers = TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm()).apply { init(store) }
                    val trust = managers.trustManagers.filterIsInstance<X509TrustManager>().single()
                    val tls = SSLContext.getInstance("TLS").apply { init(null, arrayOf(trust), null) }
                    sslSocketFactory(tls.socketFactory, trust)
                }
            }
            .build()
    }
}

class PersonalUpdateWorker(context: Context, parameters: WorkerParameters) : CoroutineWorker(context, parameters) {
    override suspend fun doWork(): Result = withContext(Dispatchers.IO) {
        if (!PersonalUpdate.configured) return@withContext Result.success()
        try {
            PersonalUpdate.recordLatest(applicationContext)
            Result.success()
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (failure: java.io.IOException) {
            Logger.w("PersonalUpdate", "Background LAN update server unavailable (${failure.javaClass.simpleName})")
            if (runAttemptCount < 2) Result.retry() else Result.success()
        } catch (failure: Exception) {
            Logger.w("PersonalUpdate", "Background LAN update check failed (${failure.javaClass.simpleName})")
            Result.success()
        }
    }
}

class PersonalInstallResult : BroadcastReceiver() {
    @Suppress("DEPRECATION")
    override fun onReceive(context: Context, intent: Intent) {
        when (intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)) {
            PackageInstaller.STATUS_PENDING_USER_ACTION -> {
                val confirmation = intent.getParcelableExtra<Intent>(Intent.EXTRA_INTENT) ?: return
                PersonalUpdate.presentConfirmation(context, confirmation)
            }
            PackageInstaller.STATUS_SUCCESS -> Unit
            PackageInstaller.STATUS_FAILURE_ABORTED -> Toast.makeText(context, R.string.ag_update_install_cancelled, Toast.LENGTH_SHORT).show()
            else -> Toast.makeText(context, R.string.ag_update_install_failed, Toast.LENGTH_LONG).show()
        }
    }
}

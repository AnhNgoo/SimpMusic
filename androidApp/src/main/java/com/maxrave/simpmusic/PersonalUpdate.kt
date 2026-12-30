package com.maxrave.simpmusic

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInfo
import android.content.pm.PackageInstaller
import android.content.pm.PackageManager
import android.os.Build
import android.os.SystemClock
import android.provider.Settings
import android.widget.ProgressBar
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.core.net.toUri
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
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
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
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

internal object PersonalUpdate {
    private const val MAX_MANIFEST = 65536
    private const val MAX_APK = 512L * 1024 * 1024
    private const val CHECK_TIMEOUT = 30_000L
    private const val DOWNLOAD_TIMEOUT = 15 * 60_000L
    private const val WORK_NAME = "ag-player-lan-update"
    private const val AVAILABLE = "available-version"
    private const val CONFIRM_NOTIFICATION = 17401
    private var updateDialog = WeakReference<AlertDialog>(null)
    private var foreground = WeakReference<MainActivity>(null)
    private var pendingConfirmation: Intent? = null

    private data class Release(val version: Long, val path: String, val size: Long, val sha256: ByteArray)

    val configured: Boolean get() = !BuildConfig.DEBUG && BuildConfig.AG_UPDATE_ORIGIN.isNotBlank()

    fun resumeConfirmation(activity: MainActivity) {
        foreground = WeakReference(activity)
        val confirmation = pendingConfirmation ?: return
        pendingConfirmation = null
        activity.getSystemService(NotificationManager::class.java).cancel(CONFIRM_NOTIFICATION)
        activity.startActivity(confirmation)
    }

    fun presentConfirmation(context: Context, confirmation: Intent) {
        val activity = foreground.get()?.takeIf { it.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED) }
        if (activity != null) {
            activity.startActivity(confirmation)
            return
        }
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
        state(context).edit().putLong(AVAILABLE, latest()?.version ?: 0L).apply()
    }

    fun showUpdates(activity: MainActivity) {
        if (updateDialog.get()?.isShowing == true) return
        if (!configured) {
            Toast.makeText(activity, R.string.ag_update_unconfigured, Toast.LENGTH_SHORT).show()
            return
        }
        val cachedVersion = state(activity).getLong(AVAILABLE, 0L)
        val dialog = AlertDialog.Builder(activity)
            .setTitle(R.string.ag_update_title)
            .setMessage(
                if (cachedVersion > BuildConfig.VERSION_CODE) {
                    activity.getString(R.string.ag_update_rechecking, cachedVersion)
                } else {
                    activity.getString(R.string.ag_update_checking)
                },
            )
            .setNegativeButton(android.R.string.cancel, null)
            .show()
        updateDialog = WeakReference(dialog)
        val check = activity.lifecycleScope.launch {
            try {
                val release = withContext(Dispatchers.IO) { latest() }
                state(activity).edit().putLong(AVAILABLE, release?.version ?: 0L).apply()
                if (!dialog.isShowing) return@launch
                dialog.dismiss()
                val result = AlertDialog.Builder(activity).setTitle(R.string.ag_update_title)
                if (release == null) {
                    result.setMessage(
                        activity.getString(R.string.ag_update_current_version, BuildConfig.VERSION_NAME, BuildConfig.VERSION_CODE),
                    ).setPositiveButton(android.R.string.ok, null)
                } else {
                    result.setMessage(
                        activity.getString(R.string.ag_update_available_versions, BuildConfig.VERSION_NAME, BuildConfig.VERSION_CODE, release.version),
                    )
                        .setNegativeButton(android.R.string.cancel, null)
                        .setPositiveButton(R.string.ag_update_install) { _, _ -> install(activity, release) }
                }
                updateDialog = WeakReference(result.show())
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                Logger.w("PersonalUpdate", "LAN update check failed (${failure.javaClass.simpleName})")
                if (!dialog.isShowing) return@launch
                dialog.dismiss()
                val message = if (failure is SocketTimeoutException) R.string.ag_update_timeout else R.string.ag_update_check_failed
                showRetry(activity, message) { showUpdates(activity) }
            }
        }
        dialog.setOnDismissListener { check.cancel() }
    }

    private fun showRetry(activity: MainActivity, message: Int, retry: () -> Unit) {
        updateDialog = WeakReference(
            AlertDialog.Builder(activity)
                .setTitle(R.string.ag_update_title)
                .setMessage(message)
                .setNegativeButton(android.R.string.cancel, null)
                .setPositiveButton(R.string.ag_update_retry) { dialog, _ ->
                    dialog.dismiss()
                    retry()
                }
                .show(),
        )
    }

    private fun latest(): Release? = get("/latest.json") { connection ->
        val deadline = SystemClock.elapsedRealtime() + CHECK_TIMEOUT
        val bytes = connection.inputStream.use { input ->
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
        Release(version, path, length, hash.chunked(2).map { it.toInt(16).toByte() }.toByteArray())
    }

    private fun install(activity: MainActivity, release: Release) {
        if (!activity.packageManager.canRequestPackageInstalls()) {
            updateDialog = WeakReference(
                AlertDialog.Builder(activity)
                    .setTitle(R.string.ag_update_title)
                    .setMessage(R.string.ag_update_permission)
                    .setNegativeButton(android.R.string.cancel, null)
                    .setPositiveButton(R.string.ag_update_open_settings) { _, _ ->
                        activity.startActivity(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, "package:${activity.packageName}".toUri()))
                    }
                    .show(),
            )
            return
        }
        val progress = ProgressBar(activity, null, android.R.attr.progressBarStyleHorizontal)
        val dialog = AlertDialog.Builder(activity)
            .setTitle(R.string.ag_update_title)
            .setMessage(activity.getString(R.string.ag_update_downloading, 0))
            .setView(progress)
            .setNegativeButton(android.R.string.cancel, null)
            .show()
        updateDialog = WeakReference(dialog)
        val download = activity.lifecycleScope.launch {
            try {
                withContext(Dispatchers.IO) {
                    stage(activity.applicationContext, release) { percent ->
                        progress.post {
                            progress.progress = percent
                            dialog.setMessage(
                                if (percent == 100) activity.getString(R.string.ag_update_verifying)
                                else activity.getString(R.string.ag_update_downloading, percent),
                            )
                        }
                    }
                }
                dialog.dismiss()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                Logger.w("PersonalUpdate", "LAN download or verification failed (${failure.javaClass.simpleName})")
                if (!dialog.isShowing) return@launch
                dialog.dismiss()
                showRetry(activity, R.string.ag_update_download_failed) { showUpdates(activity) }
            }
        }
        dialog.setOnDismissListener { download.cancel() }
    }

    private suspend fun stage(context: Context, release: Release, onProgress: (Int) -> Unit) {
        val apk = File(context.cacheDir, "ag-update-${release.version}.apk.part")
        var deletePart = false
        try {
            val scope = coroutineContext
            val deadline = SystemClock.elapsedRealtime() + DOWNLOAD_TIMEOUT
            val existing = apk.takeIf { it.isFile && it.length() in 1 until release.size }?.length() ?: 0L
            if (apk.exists() && existing == 0L) apk.delete()
            get(
                path = release.path,
                rangeStart = existing.takeIf { it > 0L },
                allowedStatuses = if (existing > 0L) setOf(HttpsURLConnection.HTTP_OK, HttpsURLConnection.HTTP_PARTIAL) else setOf(HttpsURLConnection.HTTP_OK),
            ) { connection ->
                val resumed = existing > 0L && connection.responseCode == HttpsURLConnection.HTTP_PARTIAL
                val startOffset =
                    if (resumed) {
                        if (!parseContentRangeStart(connection.getHeaderField("Content-Range"), existing, release.size)) {
                            deletePart = true
                            error("Invalid Content-Range")
                        }
                        existing
                    } else {
                        0L
                    }
                val expectedRemaining = release.size - startOffset
                require(connection.contentLengthLong == -1L || connection.contentLengthLong == expectedRemaining)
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
                connection.inputStream.use { input ->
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
            commit(context, apk, release.size)
            deletePart = true
        } finally {
            if (deletePart) apk.delete()
        }
    }

    private fun commit(context: Context, apk: File, length: Long) {
        val installer = context.packageManager.packageInstaller
        val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL).apply {
            setAppPackageName(context.packageName)
            setSize(length)
            if (Build.VERSION.SDK_INT >= 31) setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_REQUIRED)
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
        path: String,
        rangeStart: Long? = null,
        allowedStatuses: Set<Int> = setOf(HttpsURLConnection.HTTP_OK),
        block: (HttpsURLConnection) -> T,
    ): T {
        val url = URI(BuildConfig.AG_UPDATE_ORIGIN).resolve(path).toURL()
        val connection = (url.openConnection() as HttpsURLConnection).apply {
            instanceFollowRedirects = false
            connectTimeout = 4000
            readTimeout = 15000
            setRequestProperty("Accept-Encoding", "identity")
            if (rangeStart != null && rangeStart > 0L) {
                setRequestProperty("Range", "bytes=$rangeStart-")
            }
            privateTls?.let { sslSocketFactory = it.socketFactory }
        }
        try {
            require(connection.responseCode in allowedStatuses) { "Unexpected HTTP status ${connection.responseCode}" }
            return block(connection)
        } finally {
            connection.disconnect()
        }
    }

    private val privateTls by lazy {
        val encoded = BuildConfig.AG_UPDATE_CA.takeIf { it.isNotBlank() } ?: return@lazy null
        val anchor = CertificateFactory.getInstance("X.509")
            .generateCertificate(Base64.getDecoder().decode(encoded).inputStream())
        val store = KeyStore.getInstance(KeyStore.getDefaultType()).apply {
            load(null)
            setCertificateEntry("ag-player-lan-ca", anchor)
        }
        val managers = TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm()).apply { init(store) }
        SSLContext.getInstance("TLS").apply { init(null, managers.trustManagers, null) }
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

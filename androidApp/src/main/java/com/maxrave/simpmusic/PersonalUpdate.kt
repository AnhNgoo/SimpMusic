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
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.File
import java.lang.ref.WeakReference
import java.net.URI
import java.security.KeyFactory
import java.security.KeyStore
import java.security.MessageDigest
import java.security.Signature
import java.security.cert.CertificateFactory
import java.security.spec.X509EncodedKeySpec
import java.util.Base64
import java.util.concurrent.TimeUnit
import javax.net.ssl.HttpsURLConnection
import javax.net.ssl.SSLContext
import javax.net.ssl.TrustManagerFactory

internal object PersonalUpdate {
    private const val MAX_MANIFEST = 65536
    private const val MAX_APK = 512L * 1024 * 1024
    private const val CHECK_INTERVAL = 60 * 60_000L
    private const val WORK_NAME = "ag-player-lan-update"
    private const val AVAILABLE = "available-version"
    private const val CONFIRM_NOTIFICATION = 17401
    private var nextCheck = 0L
    private var checking = false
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
            notifications.createNotificationChannel(NotificationChannel(WORK_NAME, "AG Player updates", NotificationManager.IMPORTANCE_DEFAULT))
            val action = PendingIntent.getActivity(context, CONFIRM_NOTIFICATION, confirmation, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
            notifications.notify(
                CONFIRM_NOTIFICATION,
                Notification.Builder(context, WORK_NAME)
                    .setSmallIcon(R.drawable.ag_player_monochrome)
                    .setContentTitle("Confirm the AG Player update")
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

    fun checkOnForeground(activity: MainActivity, requested: Boolean = false) {
        if (!configured) {
            if (requested) Toast.makeText(activity, "LAN updates are not configured for this build", Toast.LENGTH_SHORT).show()
            return
        }
        if (checking) return
        val discovered = state(activity).getLong(AVAILABLE, 0L) > BuildConfig.VERSION_CODE
        if (!requested && !discovered && SystemClock.elapsedRealtime() < nextCheck) return
        checking = true
        nextCheck = SystemClock.elapsedRealtime() + CHECK_INTERVAL
        activity.lifecycleScope.launch {
            try {
                val release = withContext(Dispatchers.IO) { latest() }
                state(activity).edit().remove(AVAILABLE).apply()
                if (release == null) {
                    if (requested) Toast.makeText(activity, "AG Player is up to date", Toast.LENGTH_SHORT).show()
                    return@launch
                }
                if (!activity.lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) return@launch
                AlertDialog.Builder(activity)
                    .setTitle("AG Player update")
                    .setMessage("Install build ${release.version} from your LAN update server?")
                    .setNegativeButton(android.R.string.cancel, null)
                    .setPositiveButton("Continue") { _, _ -> install(activity, release) }
                    .show()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                Logger.w("PersonalUpdate", "LAN update check failed (${failure.javaClass.simpleName})")
                if (requested) Toast.makeText(activity, "AG Player update server unavailable", Toast.LENGTH_SHORT).show()
            } finally {
                checking = false
            }
        }
    }

    private fun latest(): Release? = get("/latest.json") { connection ->
        val bytes = connection.inputStream.use { input ->
            val buffer = ByteArray(4096)
            val output = ByteArrayOutputStream()
            while (true) {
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
        if (version <= BuildConfig.VERSION_CODE) return@get null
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
            nextCheck = 0
            activity.startActivity(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, "package:${activity.packageName}".toUri()))
            return
        }
        activity.lifecycleScope.launch {
            runCatching {
                withContext(Dispatchers.IO) { stage(activity.applicationContext, release) }
            }.onFailure {
                if (it is CancellationException) throw it
                Toast.makeText(activity, "AG Player could not verify or stage the update", Toast.LENGTH_LONG).show()
            }
        }
    }

    private fun stage(context: Context, release: Release) {
        val apk = File.createTempFile("ag-update-", ".apk", context.cacheDir)
        try {
            val digest = MessageDigest.getInstance("SHA-256")
            get(release.path) { connection ->
                require(connection.contentLengthLong == -1L || connection.contentLengthLong == release.size)
                val buffer = ByteArray(64 * 1024)
                connection.inputStream.use { input ->
                    apk.outputStream().use { output ->
                        var remaining = release.size
                        while (remaining > 0) {
                            val count = input.read(buffer, 0, minOf(buffer.size.toLong(), remaining).toInt())
                            require(count > 0)
                            output.write(buffer, 0, count)
                            digest.update(buffer, 0, count)
                            remaining -= count
                        }
                        require(input.read() == -1)
                    }
                }
            }
            require(MessageDigest.isEqual(digest.digest(), release.sha256))
            @Suppress("DEPRECATION")
            val candidate = context.packageManager.getPackageArchiveInfo(apk.path, signatureFlag()) ?: error("Invalid APK")
            @Suppress("DEPRECATION")
            val installed = context.packageManager.getPackageInfo(context.packageName, signatureFlag())
            require(candidate.packageName == context.packageName && version(candidate) == release.version && release.version > version(installed))
            require(signers(candidate).isNotEmpty() && signers(candidate) == signers(installed))
            commit(context, apk, release.size)
        } finally {
            apk.delete()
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
            runCatching { installer.abandonSession(sessionId) }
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

    private fun <T> get(path: String, block: (HttpsURLConnection) -> T): T {
        val url = URI(BuildConfig.AG_UPDATE_ORIGIN).resolve(path).toURL()
        val connection = (url.openConnection() as HttpsURLConnection).apply {
            instanceFollowRedirects = false
            connectTimeout = 4000
            readTimeout = 15000
            setRequestProperty("Accept-Encoding", "identity")
            privateTls?.let { sslSocketFactory = it.socketFactory }
        }
        try {
            require(connection.responseCode == HttpsURLConnection.HTTP_OK)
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
            else -> Toast.makeText(context, "AG Player update was not installed", Toast.LENGTH_LONG).show()
        }
    }
}

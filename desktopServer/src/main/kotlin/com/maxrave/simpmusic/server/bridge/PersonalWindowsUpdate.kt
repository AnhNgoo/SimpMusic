/*
 * SimpMusic - https://github.com/maxrave-dev/SimpMusic
 * Copyright (C) 2023-present maxrave-dev and contributors
 *
 * Licensed under the GNU General Public License v3.0 with additional terms
 * under section 7 (see the LICENSE file). In short:
 * - Do not use this code in closed-source or non-GPL software. Any software
 *   that includes it and is distributed must be released, with its full
 *   source code, under the GPL v3.
 * - Keep this notice intact and show "Based on SimpMusic by maxrave-dev"
 *   in the app's About or Credits screen.
 * - Give modified versions a different name, application ID and icon, and do
 *   not use the SimpMusic name or logo.
 * - Do not use this code to train, fine-tune or evaluate AI models.
 *
 * Violations will be reported, including DMCA takedown notices to the
 * hosting service or app store.
 */

package com.maxrave.simpmusic.server.bridge

import java.net.SocketTimeoutException
import java.net.URI
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption
import java.nio.file.StandardOpenOption
import java.security.KeyFactory
import java.security.KeyStore
import java.security.MessageDigest
import java.security.Signature
import java.security.cert.CertificateFactory
import java.security.spec.X509EncodedKeySpec
import java.util.Base64
import java.util.concurrent.TimeUnit
import java.util.zip.ZipFile
import javax.net.ssl.HttpsURLConnection
import javax.net.ssl.SSLContext
import javax.net.ssl.TrustManagerFactory
import javax.xml.XMLConstants
import javax.xml.parsers.DocumentBuilderFactory
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull

@Serializable
internal data class WindowsUpdateConfig(
    val origin: String,
    val publicKey: String,
    val publisher: String,
    val signerSha256: String,
    val currentVersion: String,
    val tlsCa: String = "",
) {
    fun validate() {
        val uri = URI(origin)
        require(uri.scheme == "https" && uri.host != null && uri.userInfo == null && uri.rawPath.isNullOrEmpty() && uri.rawQuery == null && uri.rawFragment == null)
        require(origin.isNotBlank() && origin.all { it.code in 33..126 } && !origin.contains('\\') && !origin.contains('%'))
        require(uri.port == -1 || uri.port in 1..65535)
        require(publisher == "CN=AG Player" && signerSha256.matches(Regex("[a-f0-9]{64}")))
        windowsVersion(currentVersion)
        val key = KeyFactory.getInstance("RSA").generatePublic(X509EncodedKeySpec(Base64.getDecoder().decode(publicKey)))
        require((key as java.security.interfaces.RSAPublicKey).modulus.bitLength() >= 2048)
    }
}

internal data class VerifiedWindowsRelease(val version: String, val path: String, val size: Long, val sha256: String)

private const val MAX_MANIFEST = 65536
private const val MAX_PACKAGE = 1024L * 1024L * 1024L
private const val PACKAGE_NS = "http://schemas.microsoft.com/appx/manifest/foundation/windows10"
private class CurrentWindowsRelease : IllegalArgumentException()

private fun windowsVersion(value: String): List<Int> {
    require(value.matches(Regex("(?:0|[1-9][0-9]{0,4})(?:\\.(?:0|[1-9][0-9]{0,4})){3}")))
    return value.split('.').map(String::toInt).also { require(it[0] > 0 && it.all { n -> n <= 65535 }) }
}

private fun compareWindowsVersions(left: String, right: String): Int {
    val current = windowsVersion(right)
    return windowsVersion(left).zip(current).firstOrNull { (a, b) -> a != b }?.let { (a, b) -> a.compareTo(b) } ?: 0
}

internal fun parseWindowsContentRangeStart(header: String?, expectedStart: Long, expectedTotal: Long): Boolean {
    if (header == null || expectedStart <= 0L || expectedTotal <= expectedStart) return false
    val match = Regex("^bytes (\\d+)-(\\d+)/(\\d+)$").matchEntire(header.trim()) ?: return false
    val start = match.groupValues[1].toLongOrNull() ?: return false
    val end = match.groupValues[2].toLongOrNull() ?: return false
    val total = match.groupValues[3].toLongOrNull() ?: return false
    return start == expectedStart && end == expectedTotal - 1L && total == expectedTotal
}

internal fun verifyWindowsUpdate(envelope: ByteArray, config: WindowsUpdateConfig): VerifiedWindowsRelease {
    config.validate()
    require(envelope.size in 1..MAX_MANIFEST)
    val outer = Json.parseToJsonElement(envelope.decodeToString()).jsonObject
    val decoder = Base64.getDecoder()
    val payload = decoder.decode(outer.getValue("payload").jsonPrimitive.content)
    val signature = decoder.decode(outer.getValue("signature").jsonPrimitive.content)
    val key = KeyFactory.getInstance("RSA").generatePublic(X509EncodedKeySpec(decoder.decode(config.publicKey)))
    val verifier = Signature.getInstance("SHA256withRSA").apply { initVerify(key); update(payload) }
    require(verifier.verify(signature))
    val manifest = Json.parseToJsonElement(payload.decodeToString()).jsonObject
    require(manifest.getValue("schema").jsonPrimitive.longOrNull == 1L)
    val release = manifest.getValue("version").jsonPrimitive.longOrNull
    require(release != null && release in 1..2_100_000_000L)
    val windows = manifest.getValue("windows").jsonObject
    require(windows.getValue("name").jsonPrimitive.content == "AgPlayer")
    require(windows.getValue("publisher").jsonPrimitive.content == config.publisher)
    require(windows.getValue("architecture").jsonPrimitive.content == "x64")
    require(windows.getValue("base_url").jsonPrimitive.content == config.origin)
    val version = windows.getValue("version").jsonPrimitive.content
    val compared = compareWindowsVersions(version, config.currentVersion)
    require(compared >= 0)
    val artifact = manifest.getValue("artifacts").jsonObject.getValue("windows").jsonObject
    val path = "/releases/$release/windows.msix"
    require(artifact.getValue("path").jsonPrimitive.content == path.removePrefix("/"))
    val size = artifact.getValue("size").jsonPrimitive.longOrNull
    require(size != null && size in 1..MAX_PACKAGE)
    val sha256 = artifact.getValue("sha256").jsonPrimitive.content
    require(sha256.matches(Regex("[a-f0-9]{64}")))
    if (compared == 0) throw CurrentWindowsRelease()
    return VerifiedWindowsRelease(version, path, size, sha256)
}

internal fun verifyWindowsArtifact(path: Path, release: VerifiedWindowsRelease) {
    require(Files.size(path) == release.size)
    val digest = MessageDigest.getInstance("SHA-256")
    Files.newInputStream(path).use { input ->
        val buffer = ByteArray(64 * 1024)
        while (true) {
            val count = input.read(buffer)
            if (count == -1) break
            digest.update(buffer, 0, count)
        }
    }
    require(MessageDigest.isEqual(digest.digest(), release.sha256.chunked(2).map { it.toInt(16).toByte() }.toByteArray()))
}

@Serializable
internal data class PersonalUpdateDto(
    val phase: String = "idle",
    val currentVersion: String = "",
    val availableVersion: String? = null,
    val downloaded: Long = 0,
    val total: Long = 0,
    val installerPath: String? = null,
    val error: String? = null,
)

/** The signed package carries public pins beside its server jar. Checks never start installation. */
internal object PersonalWindowsUpdate {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    @Volatile private var state = PersonalUpdateDto()
    private var working = false
    private var activeJob: Job? = null
    private var offered: VerifiedWindowsRelease? = null
    private var checkedConfig: WindowsUpdateConfig? = null

    fun status() = state

    @Synchronized
    fun cancel(): PersonalUpdateDto {
        if (state.phase == "installing") return state
        val job = activeJob
        if (job != null && job.isActive) {
            job.cancel()
            activeJob = null
            working = false
            state = state.copy(phase = "cancelled", error = null)
        }
        return state
    }

    @Synchronized
    fun install(): PersonalUpdateDto {
        if (working || state.phase != "ready") return state
        val config = checkedConfig ?: return state
        val release = offered ?: return state
        val candidate = state.installerPath?.let(Path::of) ?: return state
        working = true
        state = state.copy(phase = "installing", error = null)
        activeJob = scope.launch {
            try {
                verifyWindowsArtifact(candidate, release)
                verifyMsixIdentity(candidate, config, release)
                verifyMsixSigner(candidate, config)
                val companion = Path.of(PersonalWindowsUpdate::class.java.protectionDomain.codeSource.location.toURI())
                stageWindowsUpdate(candidate, companion, config, release)
                state = state.copy(phase = "staged")
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                // The verified local package remains available for the standard App Installer fallback.
                state = state.copy(phase = "ready", error = "install_failed")
            } finally {
                synchronized(this@PersonalWindowsUpdate) {
                    working = false
                    activeJob = null
                }
            }
        }
        return state
    }

    @Synchronized
    fun check(): PersonalUpdateDto {
        if (working) return state
        working = true
        offered = null
        checkedConfig = null
        state = PersonalUpdateDto(phase = "checking")
        activeJob = scope.launch {
            try {
                val config = configuration()
                state = state.copy(currentVersion = config.currentVersion)
                val envelope = fetch(config, "/latest.json") { it.inputStream.use { input -> input.readNBytes(MAX_MANIFEST + 1) } }
                val release = verifyWindowsUpdate(envelope, config)
                checkedConfig = config
                offered = release
                state = PersonalUpdateDto("available", config.currentVersion, release.version, total = release.size)
            } catch (_: CurrentWindowsRelease) {
                state = state.copy(phase = "current")
            } catch (_: java.nio.file.NoSuchFileException) {
                state = state.copy(phase = "error", error = "not_configured")
            } catch (cancelled: CancellationException) {
                state = state.copy(phase = "cancelled", error = null)
                throw cancelled
            } catch (_: SocketTimeoutException) {
                state = state.copy(phase = "error", error = "timeout")
            } catch (_: java.io.IOException) {
                state = state.copy(phase = "error", error = "network_error")
            } catch (_: Exception) {
                state = state.copy(phase = "error", error = "invalid_feed")
            } finally {
                synchronized(this@PersonalWindowsUpdate) {
                    working = false
                    activeJob = null
                }
            }
        }
        return state
    }

    @Synchronized
    fun download(): PersonalUpdateDto {
        if (working) return state
        val config = checkedConfig ?: return check()
        val release = offered ?: return check()
        working = true
        state = state.copy(phase = "downloading", downloaded = 0, installerPath = null, error = null)
        activeJob = scope.launch {
            var part: Path? = null
            var deletePart = false
            try {
                val directory = Path.of(System.getProperty("user.home"), ".ag-player", "updates")
                Files.createDirectories(directory)
                val partPath = directory.resolve(".download-${release.version}.msix.part")
                part = partPath
                val existing = if (Files.isRegularFile(partPath)) Files.size(partPath).takeIf { it in 1 until release.size } ?: 0L else 0L
                if (Files.exists(partPath) && existing == 0L) Files.deleteIfExists(partPath)
                fetch(
                    config = config,
                    path = release.path,
                    rangeStart = existing.takeIf { it > 0L },
                    allowedStatuses = if (existing > 0L) setOf(HttpsURLConnection.HTTP_OK, HttpsURLConnection.HTTP_PARTIAL) else setOf(HttpsURLConnection.HTTP_OK),
                ) { connection ->
                    val resumed = existing > 0L && connection.responseCode == HttpsURLConnection.HTTP_PARTIAL
                    val startOffset =
                        if (resumed) {
                            if (!parseWindowsContentRangeStart(connection.getHeaderField("Content-Range"), existing, release.size)) {
                                deletePart = true
                                error("Invalid Content-Range")
                            }
                            existing
                        } else {
                            0L
                        }
                    val remainingExpected = release.size - startOffset
                    require(connection.contentLengthLong == -1L || connection.contentLengthLong == remainingExpected)
                    state = state.copy(downloaded = startOffset)
                    val openOptions =
                        if (resumed) {
                            arrayOf(StandardOpenOption.WRITE, StandardOpenOption.APPEND)
                        } else {
                            arrayOf(StandardOpenOption.CREATE, StandardOpenOption.WRITE, StandardOpenOption.TRUNCATE_EXISTING)
                        }
                    connection.inputStream.use { input ->
                        Files.newOutputStream(partPath, *openOptions).use { output ->
                            val buffer = ByteArray(64 * 1024)
                            var remaining = remainingExpected
                            while (remaining > 0) {
                                coroutineContext.ensureActive()
                                val count = input.read(buffer, 0, minOf(buffer.size.toLong(), remaining).toInt())
                                require(count > 0)
                                output.write(buffer, 0, count)
                                remaining -= count
                                state = state.copy(downloaded = release.size - remaining)
                            }
                            coroutineContext.ensureActive()
                            require(input.read() == -1)
                        }
                    }
                }
                state = state.copy(phase = "verifying")
                try {
                    verifyWindowsArtifact(partPath, release)
                    verifyMsixIdentity(partPath, config, release)
                    verifyMsixSigner(partPath, config)
                } catch (bad: Exception) {
                    deletePart = true
                    throw bad
                }
                val target = directory.resolve("AGPlayer-${release.version}.msix")
                Files.move(partPath, target, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE)
                deletePart = true
                // Keep the HTTPS App Installer descriptor alongside the verified local MSIX for feed reference,
                // and launch the verified local MSIX directly so App Installer does not re-download 160 MB.
                val descriptor = directory.resolve("AGPlayer-${release.version}.appinstaller")
                Files.writeString(descriptor, windowsInstallerDescriptor(config, release))
                state = state.copy(phase = "ready", installerPath = target.toString())
            } catch (cancelled: CancellationException) {
                state = state.copy(phase = "cancelled", error = null)
                throw cancelled
            } catch (_: SocketTimeoutException) {
                state = state.copy(phase = "error", error = "timeout")
            } catch (_: java.io.IOException) {
                state = state.copy(phase = "error", error = "network_error")
            } catch (_: Exception) {
                state = state.copy(phase = "error", error = "invalid_package")
            } finally {
                if (deletePart) part?.let { runCatching { Files.deleteIfExists(it) } }
                synchronized(this@PersonalWindowsUpdate) {
                    working = false
                    activeJob = null
                }
            }
        }
        return state
    }

    private fun configuration(): WindowsUpdateConfig {
        val custom = System.getProperty("agplayer.update.config")
        val path = if (custom != null) Path.of(custom) else {
            Path.of(PersonalWindowsUpdate::class.java.protectionDomain.codeSource.location.toURI()).parent.resolve("ag-player-update.json")
        }
        require(Files.size(path) <= 16384)
        return Json.decodeFromString<WindowsUpdateConfig>(Files.readString(path)).also { it.validate() }
    }

    private fun <T> fetch(
        config: WindowsUpdateConfig,
        path: String,
        rangeStart: Long? = null,
        allowedStatuses: Set<Int> = setOf(HttpsURLConnection.HTTP_OK),
        use: (HttpsURLConnection) -> T,
    ): T {
        val connection = URI(config.origin + path).toURL().openConnection() as HttpsURLConnection
        connection.instanceFollowRedirects = false
        connection.connectTimeout = 5000
        connection.readTimeout = 15000
        connection.setRequestProperty("Accept-Encoding", "identity")
        if (rangeStart != null && rangeStart > 0L) {
            connection.setRequestProperty("Range", "bytes=$rangeStart-")
        }
        if (config.tlsCa.isNotEmpty()) {
            val certificate = CertificateFactory.getInstance("X.509").generateCertificate(Base64.getDecoder().decode(config.tlsCa).inputStream())
            val store = KeyStore.getInstance(KeyStore.getDefaultType()).apply { load(null); setCertificateEntry("lan-ca", certificate) }
            val managers = TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm()).apply { init(store) }
            connection.sslSocketFactory = SSLContext.getInstance("TLS").apply { init(null, managers.trustManagers, null) }.socketFactory
        }
        return try {
            if (connection.responseCode !in allowedStatuses) throw java.io.IOException("Update server did not return a complete response")
            use(connection)
        } finally {
            connection.disconnect()
        }
    }
}

internal val WINDOWS_DEFERRED_INSTALL_SCRIPT = """
    ${'$'}ErrorActionPreference='Stop'
    ${'$'}ProgressPreference='SilentlyContinue'
    ${'$'}packages=@(Get-AppxPackage -Name AgPlayer | Where-Object {
      ${'$'}_.Publisher -eq 'CN=AG Player' -and ${'$'}_.PackageFamilyName -eq 'AgPlayer_1n33vm7x64c2y'
    })
    if (${'$'}packages.Count -ne 1) { throw 'AG Player package is not registered for this user' }
    ${'$'}package=${'$'}packages[0]
    if (${'$'}package.Version.ToString() -ne ${'$'}env:AG_PLAYER_CURRENT_VERSION) { throw 'Installed version changed' }
    if ([Version]${'$'}env:AG_PLAYER_TARGET_VERSION -le [Version]${'$'}package.Version) { throw 'Update must be newer' }
    ${'$'}root=[IO.Path]::GetFullPath(${'$'}package.InstallLocation).TrimEnd('\')+'\'
    ${'$'}companion=[IO.Path]::GetFullPath(${'$'}env:AG_PLAYER_COMPANION)
    if (!${'$'}companion.StartsWith(${'$'}root,[StringComparison]::OrdinalIgnoreCase)) { throw 'Updater is outside the installed package' }
    Add-AppxPackage -Path ${'$'}env:AG_PLAYER_MSIX -DeferRegistrationWhenPackagesAreInUse -ErrorAction Stop | Out-Null
    'staged'
""".trimIndent()

internal fun stageWindowsUpdate(path: Path, companion: Path, config: WindowsUpdateConfig, release: VerifiedWindowsRelease) {
    require(System.getProperty("os.name").startsWith("Windows"))
    val command = Path.of(System.getenv("SystemRoot"), "System32", "WindowsPowerShell", "v1.0", "powershell.exe")
    val process = ProcessBuilder(command.toString(), "-NoProfile", "-NonInteractive", "-Command", WINDOWS_DEFERRED_INSTALL_SCRIPT).apply {
        environment()["AG_PLAYER_MSIX"] = path.toAbsolutePath().toString()
        environment()["AG_PLAYER_COMPANION"] = companion.toAbsolutePath().toString()
        environment()["AG_PLAYER_CURRENT_VERSION"] = config.currentVersion
        environment()["AG_PLAYER_TARGET_VERSION"] = release.version
        redirectErrorStream(true)
    }.start()
    try {
        require(process.waitFor(120, TimeUnit.SECONDS))
        val output = process.inputStream.use { it.readNBytes(16385) }
        require(process.exitValue() == 0 && output.size <= 16384 && output.decodeToString().trim() == "staged")
    } finally {
        if (process.isAlive) process.destroyForcibly()
    }
}

internal fun verifyMsixIdentity(path: Path, config: WindowsUpdateConfig, release: VerifiedWindowsRelease) {
    ZipFile(path.toFile()).use { archive ->
        val names = archive.entries().asSequence().map { it.name }.toList()
        require(names.count { it == "AppxManifest.xml" } == 1 && names.count { it == "AppxSignature.p7x" } == 1)
        val manifest = archive.getEntry("AppxManifest.xml") ?: error("Package manifest missing")
        require(manifest.size in 1..1024 * 1024)
        require(archive.getEntry("AppxSignature.p7x")?.size?.let { it > 0 } == true)
        val factory = DocumentBuilderFactory.newInstance().apply {
            isNamespaceAware = true
            setFeature("http://apache.org/xml/features/disallow-doctype-decl", true)
            setAttribute(XMLConstants.ACCESS_EXTERNAL_DTD, "")
            setAttribute(XMLConstants.ACCESS_EXTERNAL_SCHEMA, "")
        }
        val bytes = archive.getInputStream(manifest).use { it.readNBytes(1024 * 1024 + 1) }
        require(bytes.size <= 1024 * 1024)
        val xml = factory.newDocumentBuilder().parse(bytes.inputStream())
        require(xml.documentElement.namespaceURI == PACKAGE_NS && xml.documentElement.localName == "Package")
        val identities = xml.documentElement.getElementsByTagNameNS(PACKAGE_NS, "Identity")
        require(identities.length == 1)
        val identity = identities.item(0).attributes
        require(identity.getNamedItem("Name").nodeValue == "AgPlayer")
        require(identity.getNamedItem("Publisher").nodeValue == config.publisher)
        require(identity.getNamedItem("ProcessorArchitecture").nodeValue == "x64")
        require(identity.getNamedItem("Version").nodeValue == release.version)
    }
}

internal fun verifyMsixSigner(path: Path, config: WindowsUpdateConfig) {
    require(System.getProperty("os.name").startsWith("Windows"))
    // The pinned manifest authenticates all package bytes. Validate the embedded CMS signer here;
    // App Installer additionally enforces Windows package trust and block-map integrity at installation.
    // Get-AuthenticodeSignature does not reliably handle MSIX on supported Windows versions.
    val script = """
        ${'$'}ErrorActionPreference='Stop'
        Add-Type -AssemblyName System.Security
        Add-Type -AssemblyName System.IO.Compression.FileSystem
        ${'$'}zip=[IO.Compression.ZipFile]::OpenRead(${'$'}env:AG_PLAYER_MSIX)
        try {
          ${'$'}entry=${'$'}zip.GetEntry('AppxSignature.p7x')
          if (${'$'}entry.Length -lt 5 -or ${'$'}entry.Length -gt 1048576) { throw 'Invalid signature size' }
          ${'$'}stream=${'$'}entry.Open(); ${'$'}memory=New-Object IO.MemoryStream
          try { ${'$'}stream.CopyTo(${'$'}memory); ${'$'}bytes=${'$'}memory.ToArray() } finally { ${'$'}stream.Dispose(); ${'$'}memory.Dispose() }
          if ([Text.Encoding]::ASCII.GetString(${'$'}bytes,0,4) -ne 'PKCX') { throw 'Invalid signature header' }
          ${'$'}cms=New-Object Security.Cryptography.Pkcs.SignedCms
          ${'$'}cms.Decode([byte[]]${'$'}bytes[4..(${'$'}bytes.Length-1)])
          ${'$'}cms.CheckSignature(${'$'}true)
          if (${'$'}cms.SignerInfos.Count -ne 1) { throw 'Ambiguous signer' }
          [pscustomobject]@{valid=${'$'}true;certificate=[Convert]::ToBase64String(${'$'}cms.SignerInfos[0].Certificate.RawData)} | ConvertTo-Json -Compress
        } finally { ${'$'}zip.Dispose() }
    """.trimIndent()
    val command = Path.of(System.getenv("SystemRoot"), "System32", "WindowsPowerShell", "v1.0", "powershell.exe")
    val process = ProcessBuilder(command.toString(), "-NoProfile", "-NonInteractive", "-Command", script).apply {
        environment()["AG_PLAYER_MSIX"] = path.toAbsolutePath().toString()
        redirectErrorStream(true)
    }.start()
    try {
        require(process.waitFor(30, TimeUnit.SECONDS))
        val output = process.inputStream.use { it.readNBytes(16385) }
        require(process.exitValue() == 0 && output.size <= 16384)
        val result = Json.parseToJsonElement(output.decodeToString()).jsonObject
        require(result.getValue("valid").jsonPrimitive.content == "true")
        val certificate = Base64.getDecoder().decode(result.getValue("certificate").jsonPrimitive.content)
        val actual = MessageDigest.getInstance("SHA-256").digest(certificate).joinToString("") { "%02x".format(it) }
        require(actual == config.signerSha256)
    } finally {
        if (process.isAlive) process.destroyForcibly()
    }
}

internal fun windowsInstallerDescriptor(config: WindowsUpdateConfig, release: VerifiedWindowsRelease): String {
    config.validate()
    require(release.path.matches(Regex("/releases/[1-9][0-9]*/windows\\.msix")))
    windowsVersion(release.version)
    return """<?xml version="1.0" encoding="utf-8"?>
<AppInstaller xmlns="http://schemas.microsoft.com/appx/appinstaller/2021" Version="${release.version}" Uri="${config.origin}/ag-player.appinstaller">
  <MainPackage Name="AgPlayer" Publisher="${config.publisher}" Version="${release.version}" ProcessorArchitecture="x64" Uri="${config.origin}${release.path}" />
</AppInstaller>
"""
}

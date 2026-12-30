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

import java.nio.file.Files
import java.security.KeyPairGenerator
import java.security.Signature
import java.util.Base64
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class PersonalWindowsUpdateTest {
    @Test
    fun installationRequiresAReadyVerifiedRelease() {
        val before = PersonalWindowsUpdate.status()
        val after = PersonalWindowsUpdate.install()
        assertEquals(before, after)
    }

    @Test
    fun quietInstallationIsDeferredAndScopedToCurrentInstalledPackage() {
        org.junit.Assert.assertTrue(WINDOWS_DEFERRED_INSTALL_SCRIPT.contains("-DeferRegistrationWhenPackagesAreInUse"))
        org.junit.Assert.assertTrue(WINDOWS_DEFERRED_INSTALL_SCRIPT.contains("AG_PLAYER_COMPANION"))
        org.junit.Assert.assertTrue(WINDOWS_DEFERRED_INSTALL_SCRIPT.contains("AG_PLAYER_CURRENT_VERSION"))
        org.junit.Assert.assertFalse(WINDOWS_DEFERRED_INSTALL_SCRIPT.contains("-Force"))
        org.junit.Assert.assertFalse(WINDOWS_DEFERRED_INSTALL_SCRIPT.contains("-AllUsers"))
        org.junit.Assert.assertFalse(WINDOWS_DEFERRED_INSTALL_SCRIPT.contains("RunAs"))
    }
    private val keys = KeyPairGenerator.getInstance("RSA").apply { initialize(2048) }.generateKeyPair()
    private val config = WindowsUpdateConfig(
        origin = "https://ag-player.test:8443",
        publicKey = Base64.getEncoder().encodeToString(keys.public.encoded),
        publisher = "CN=AG Player",
        signerSha256 = "a".repeat(64),
        currentVersion = "2.9.0.1",
    )

    private fun manifest(version: String = "2.9.0.2", name: String = "AgPlayer", release: Int = 67) = buildJsonObject {
        put("schema", 1)
        put("version", release)
        put("windows", buildJsonObject {
            put("name", name)
            put("publisher", "CN=AG Player")
            put("architecture", "x64")
            put("base_url", config.origin)
            put("version", version)
        })
        put("artifacts", buildJsonObject {
            put("windows", buildJsonObject {
                put("path", "releases/$release/windows.msix")
                put("size", 8)
                put("sha256", "b".repeat(64))
            })
        })
    }

    private fun sign(payload: JsonObject): ByteArray {
        val bytes = payload.toString().toByteArray()
        val signer = Signature.getInstance("SHA256withRSA").apply { initSign(keys.private); update(bytes) }
        return buildJsonObject {
            put("payload", Base64.getEncoder().encodeToString(bytes))
            put("signature", Base64.getEncoder().encodeToString(signer.sign()))
        }.toString().toByteArray()
    }

    @Test
    fun onlySignedNewerPersonalPackagesAreOffered() {
        val result = verifyWindowsUpdate(sign(manifest()), config)
        assertEquals("2.9.0.2", result.version)
        assertEquals("/releases/67/windows.msix", result.path)
        assertEquals(8L, result.size)
    }

    @Test
    fun wrongSignatureAndPackageAreRejected() {
        val signed = Json.parseToJsonElement(sign(manifest()).decodeToString()) as JsonObject
        val tampered = JsonObject(signed + ("payload" to JsonPrimitive(Base64.getEncoder().encodeToString(manifest("2.9.0.3").toString().toByteArray()))))
        assertThrows(IllegalArgumentException::class.java) { verifyWindowsUpdate(tampered.toString().toByteArray(), config) }
        assertThrows(IllegalArgumentException::class.java) { verifyWindowsUpdate(sign(manifest(name = "Simpmusic")), config) }
    }

    @Test
    fun downgradeAndRedirectedChannelAreRejected() {
        for (version in listOf("2.9.0.1", "2.9.0.0", "2.09.0.2", "2.9.65536.0")) {
            assertThrows(IllegalArgumentException::class.java) { verifyWindowsUpdate(sign(manifest(version)), config) }
        }
        val changed = JsonObject(manifest() + ("windows" to JsonObject((manifest()["windows"] as JsonObject) + ("base_url" to JsonPrimitive("https://elsewhere.test")))))
        assertThrows(IllegalArgumentException::class.java) { verifyWindowsUpdate(sign(changed), config) }
    }

    @Test
    fun channelConfigRequiresHttpsAndSigningPins() {
        for (origin in listOf("http://ag-player.test", "https://ag-player.test/a", "https://a@ag-player.test", "https://ag-player.test?x=1")) {
            assertThrows(IllegalArgumentException::class.java) { config.copy(origin = origin).validate() }
        }
        assertThrows(IllegalArgumentException::class.java) { config.copy(signerSha256 = "").validate() }
        assertThrows(IllegalArgumentException::class.java) { config.copy(publisher = "CN=Simpmusic").validate() }
    }

    @Test
    fun artifactVerifierRejectsChangedBytesAndPartialDownloads() {
        val file = Files.createTempFile("ag-player-test", ".msix")
        try {
            Files.write(file, "changed!".toByteArray())
            assertThrows(IllegalArgumentException::class.java) { verifyWindowsArtifact(file, verifyWindowsUpdate(sign(manifest()), config)) }
            Files.write(file, byteArrayOf(1))
            assertThrows(IllegalArgumentException::class.java) { verifyWindowsArtifact(file, verifyWindowsUpdate(sign(manifest()), config)) }
        } finally {
            Files.deleteIfExists(file)
        }
    }

    @Test
    fun installerHandoffHasOnlyPinnedHttpsUrisAndNoAutomaticInstallation() {
        val xml = windowsInstallerDescriptor(config, verifyWindowsUpdate(sign(manifest()), config))
        val factory = javax.xml.parsers.DocumentBuilderFactory.newInstance().apply { isNamespaceAware = true }
        val root = factory.newDocumentBuilder().parse(xml.byteInputStream()).documentElement
        assertEquals("http://schemas.microsoft.com/appx/appinstaller/2021", root.namespaceURI)
        assertEquals(config.origin + "/ag-player.appinstaller", root.getAttribute("Uri"))
        assertEquals("2.9.0.2", root.getAttribute("Version"))
        assertEquals(0, root.getElementsByTagName("UpdateSettings").length)
        val main = root.getElementsByTagNameNS(root.namespaceURI, "MainPackage").item(0) as org.w3c.dom.Element
        assertEquals(config.origin + "/releases/67/windows.msix", main.getAttribute("Uri"))
        assertEquals("AgPlayer", main.getAttribute("Name"))
    }

    @Test
    fun contentRangeHeaderMustMatchRequestedOffsetAndTotal() {
        org.junit.Assert.assertTrue(parseWindowsContentRangeStart("bytes 100-999/1000", 100L, 1000L))
        org.junit.Assert.assertFalse(parseWindowsContentRangeStart(null, 100L, 1000L))
        org.junit.Assert.assertFalse(parseWindowsContentRangeStart("bytes 99-999/1000", 100L, 1000L))
        org.junit.Assert.assertFalse(parseWindowsContentRangeStart("bytes 100-998/1000", 100L, 1000L))
        org.junit.Assert.assertFalse(parseWindowsContentRangeStart("bytes 100-999/1001", 100L, 1000L))
        org.junit.Assert.assertFalse(parseWindowsContentRangeStart("bytes */1000", 100L, 1000L))
    }

    @Test
    fun cancelWhenIdleLeavesStateUnchanged() {
        val before = PersonalWindowsUpdate.status()
        val after = PersonalWindowsUpdate.cancel()
        assertEquals(before.phase, after.phase)
    }

    @Test
    fun exactCandidateSignerIsPinnedWhenFixtureProvided() {
        val candidate = System.getenv("AG_PLAYER_TEST_MSIX")
        org.junit.Assume.assumeTrue("Release fixture is supplied by Windows QA", candidate != null)
        val pin = System.getenv("AG_PLAYER_TEST_SIGNER") ?: error("Signer pin fixture missing")
        val path = java.nio.file.Path.of(candidate!!)
        verifyMsixSigner(path, config.copy(signerSha256 = pin))
        assertThrows(IllegalArgumentException::class.java) { verifyMsixSigner(path, config) }
    }

    @Test
    fun packageIdentityMustMatchPersonalAppAndNewVersion() {
        val file = Files.createTempFile("ag-player-identity-test", ".msix")
        val release = verifyWindowsUpdate(sign(manifest()), config)
        try {
            for (identity in listOf("Name=\"Simpmusic\" Version=\"2.9.0.2\"", "Name=\"AgPlayer\" Version=\"2.9.0.1\"", "Name=\"AgPlayer\" Version=\"2.9.0.2\"")) {
                java.util.zip.ZipOutputStream(Files.newOutputStream(file)).use { zip ->
                    zip.putNextEntry(java.util.zip.ZipEntry("AppxManifest.xml"))
                    zip.write("""<Package xmlns="http://schemas.microsoft.com/appx/manifest/foundation/windows10"><Identity $identity Publisher="CN=AG Player" ProcessorArchitecture="x64" /></Package>""".toByteArray())
                    zip.closeEntry()
                    zip.putNextEntry(java.util.zip.ZipEntry("AppxSignature.p7x"))
                    zip.write(byteArrayOf(1))
                    zip.closeEntry()
                }
                if (identity.contains("Simpmusic") || identity.contains("2.9.0.1")) {
                    assertThrows(IllegalArgumentException::class.java) { verifyMsixIdentity(file, config, release) }
                } else {
                    verifyMsixIdentity(file, config, release)
                }
            }
        } finally {
            Files.deleteIfExists(file)
        }
    }

    @Test
    fun missingChannelReportsConfigurationErrorRatherThanUpToDate() {
        val previous = System.getProperty("agplayer.update.config")
        val directory = Files.createTempDirectory("ag-player-config-test")
        try {
            System.setProperty("agplayer.update.config", directory.resolve("missing.json").toString())
            PersonalWindowsUpdate.check()
            val deadline = System.nanoTime() + java.util.concurrent.TimeUnit.SECONDS.toNanos(5)
            while (PersonalWindowsUpdate.status().phase == "checking" && System.nanoTime() < deadline) Thread.sleep(10)
            val state = PersonalWindowsUpdate.status()
            assertEquals("error", state.phase)
            assertEquals("not_configured", state.error)
            assertEquals(null, state.installerPath)
            assertEquals(0L, state.downloaded)
        } finally {
            if (previous == null) System.clearProperty("agplayer.update.config") else System.setProperty("agplayer.update.config", previous)
            Files.deleteIfExists(directory)
        }
    }
}

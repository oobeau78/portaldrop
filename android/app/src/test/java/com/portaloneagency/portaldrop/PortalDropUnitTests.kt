package com.portaloneagency.portaldrop

import com.portaloneagency.portaldrop.automation.OtpExtractor
import com.portaloneagency.portaldrop.automation.ScreenshotCandidate
import com.portaloneagency.portaldrop.automation.ScreenshotFilter
import com.portaloneagency.portaldrop.core.CryptoBox
import com.portaloneagency.portaldrop.core.HandoffKind
import com.portaloneagency.portaldrop.core.PairedMac
import com.portaloneagency.portaldrop.core.QuickSnapRecovery
import com.portaloneagency.portaldrop.core.TargetMode
import com.portaloneagency.portaldrop.core.TransportChannel
import com.portaloneagency.portaldrop.core.WireEnvelope
import com.portaloneagency.portaldrop.transport.HandoffSender
import com.portaloneagency.portaldrop.transport.LocalEndpoint
import com.portaloneagency.portaldrop.transport.TransportAdapter
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Base64

class PortalDropUnitTests {

    @Test
    fun decryptsSharedCrossPlatformTestVector() {
        val key = Base64.getDecoder().decode("QkJCQkJCQkJCQkJCQkJCQkJCQkJCQkJCQkJCQkJCQkI=")
        val plain = CryptoBox.decrypt(
            nonceB64 = "AQIDBAUGBwgJCgsM",
            ciphertextB64 = "gcIUdXxD4LL5eObS4lQGqBC9wmGzpg==",
            key = key
        )
        assertEquals("482910", String(plain, Charsets.UTF_8))
    }

    @Test
    fun roundTripEncryptDecrypt() {
        val key = ByteArray(32) { it.toByte() }
        val payload = "https://portaloneagency.com".toByteArray(Charsets.UTF_8)
        val enc = CryptoBox.encrypt(payload, key)
        val dec = CryptoBox.decrypt(enc.nonceB64, enc.ciphertextB64, key)
        assertEquals("https://portaloneagency.com", String(dec, Charsets.UTF_8))
    }

    @Test
    fun otpExtractorHandlesRealCodesAndRejectsFalsePositives() {
        assertEquals("482910", OtpExtractor.extract("Google", "Your verification code is 482910"))
        assertEquals("731904", OtpExtractor.extract("Bank Alert", "Use OTP 731-904 to sign in"))
        assertEquals("904218", OtpExtractor.extract("Stripe", "Security code: 904 218"))
        assertNull(OtpExtractor.extract("Receipt", "You paid $1250.00 for your order"))
        assertNull(OtpExtractor.extract("Mom", "Call me at 601-555-0199 tonight"))
        assertNull(OtpExtractor.extract("Calendar", "Annual code review in 2026"))
    }

    @Test
    fun screenshotFilterSkipsPendingOldAndDuplicateFiles() {
        val filter = ScreenshotFilter(maxAgeSeconds = 15)
        val now = 1_700_000_100L
        val valid = ScreenshotCandidate("content://media/1", "Pictures/Screenshots/", "Screenshot_1.png", 50000, false, now - 2)
        val pending = valid.copy(isPending = true)
        val old = valid.copy(uriString = "content://media/2", dateAddedSec = now - 60)
        val cameraPhoto = valid.copy(uriString = "content://media/3", relativePath = "DCIM/Camera/", displayName = "IMG_01.jpg")

        assertFalse(filter.shouldProcess(pending, now))
        assertFalse(filter.shouldProcess(old, now))
        assertFalse(filter.shouldProcess(cameraPhoto, now))
        assertTrue(filter.shouldProcess(valid, now))
        assertFalse(filter.shouldProcess(valid, now)) // duplicate
    }

    @Test
    fun hybridSenderFallsBackToRelayAndIsolatesMultiMacInboxes() {
        val homeMac = PairedMac("pair-home", "mac-h", "Home Mac", "QkJCQkJCQkJCQkJCQkJCQkJCQkJCQkJCQkJCQkJCQkI=", "https://example.firebaseio.com", "k")
        val workMac = PairedMac("pair-work", "mac-w", "Work Mac", "QkJCQkJCQkJCQkJCQkJCQkJCQkJCQkJCQkJCQkJCQkI=", "https://example.firebaseio.com", "k")

        val relaySentTo = mutableListOf<String>()
        val fakeAdapter = object : TransportAdapter {
            override fun localEndpointFor(pairHash: String): LocalEndpoint? =
                if (pairHash == homeMac.pairHash) LocalEndpoint("192.168.1.50", 9999, pairHash) else null

            override fun postLocal(endpoint: LocalEndpoint, envelope: WireEnvelope): Boolean = false // simulate local timeout
            override fun pushRelay(mac: PairedMac, envelope: WireEnvelope) {
                relaySentTo.add(mac.pairId)
            }
        }

        val sender = HandoffSender("android-1", fakeAdapter)
        val targets = sender.resolveTargets(listOf(homeMac, workMac), TargetMode.SPECIFIC, workMac.pairId)
        assertEquals(listOf("pair-work"), targets.map { it.pairId })

        val results = sender.send(targets, HandoffKind.OTP, "482910".toByteArray())
        assertEquals(1, results.size)
        assertEquals(TransportChannel.CLOUD_RELAY, results.first().channel)
        assertEquals(listOf("pair-work"), relaySentTo)
    }

    @Test
    fun freeTierBlocksCloudRelayFallbackWhenLocalUnavailable() {
        val homeMac = PairedMac("pair-home", "mac-h", "Home Mac", "QkJCQkJCQkJCQkJCQkJCQkJCQkJCQkJCQkJCQkJCQkI=", "https://example.firebaseio.com", "k")
        val relaySentTo = mutableListOf<String>()
        var localSucceeds = false
        val fakeAdapter = object : TransportAdapter {
            override fun localEndpointFor(pairHash: String): LocalEndpoint? =
                if (localSucceeds) LocalEndpoint("192.168.1.50", 9999, pairHash) else null
            override fun postLocal(endpoint: LocalEndpoint, envelope: WireEnvelope): Boolean = localSucceeds
            override fun pushRelay(mac: PairedMac, envelope: WireEnvelope) {
                relaySentTo.add(mac.pairId)
            }
        }

        val sender = HandoffSender("android-1", fakeAdapter)
        val blocked = sender.send(listOf(homeMac), HandoffKind.TEXT, "hello".toByteArray(), allowCloudRelay = false)
        assertFalse(blocked.first().success)
        assertTrue(blocked.first().error?.contains("Cloud Relay") == true)
        assertTrue(relaySentTo.isEmpty())

        localSucceeds = true
        val localOk = sender.send(listOf(homeMac), HandoffKind.TEXT, "hello".toByteArray(), allowCloudRelay = false)
        assertTrue(localOk.first().success)
        assertEquals(TransportChannel.LOCAL_WIFI, localOk.first().channel)
    }

    @Test
    fun freeTierUsesDirectLanHintWhenMdnsMulticastIsBlocked() {
        val winPc = PairedMac(
            pairId = "pair-windows-1234",
            macId = "win-1",
            macName = "Office PC",
            pairingKeyB64 = "QkJCQkJCQkJCQkJCQkJCQkJCQkJCQkJCQkJCQkJCQkI=",
            rtdbUrl = "https://portaldrop-relay-default-rtdb.firebaseio.com",
            firebaseApiKey = "api-key",
            localHost = "192.168.1.88",
            localPort = 47892
        )
        var postedTo: LocalEndpoint? = null
        val fakeAdapter = object : TransportAdapter {
            override fun localEndpointFor(pairHash: String): LocalEndpoint? = null // mDNS blocked by Windows Firewall
            override fun postLocal(endpoint: LocalEndpoint, envelope: WireEnvelope): Boolean {
                postedTo = endpoint
                return true
            }
            override fun pushRelay(mac: PairedMac, envelope: WireEnvelope) {
                error("Should not use Cloud Relay")
            }
        }

        val sender = HandoffSender("android-1", fakeAdapter)
        val outcomes = sender.send(listOf(winPc), HandoffKind.TEXT, "hello pc".toByteArray(), allowCloudRelay = false)
        assertTrue(outcomes.first().success)
        assertEquals(TransportChannel.LOCAL_WIFI, outcomes.first().channel)
        assertEquals("192.168.1.88", postedTo?.host)
        assertEquals(47892, postedTo?.port)
    }

    @Test
    fun qrParserRejectsMaliciousSsrfUrlsAndInvalidKeys() {
        val validJson = """
            {
              "protocolVersion": 1,
              "pairId": "68fb6624-91c4-4b1b-a80b-8e0a9af2d9d4",
              "macId": "mac-1234",
              "macName": "Beau MacBook",
              "pairingKeyB64": "QkJCQkJCQkJCQkJCQkJCQkJCQkJCQkJCQkJCQkJCQkI=",
              "rtdbUrl": "https://portaldrop-relay-default-rtdb.firebaseio.com",
              "firebaseApiKey": "AIzaSyTest",
              "localHost": "192.168.1.42",
              "localPort": 47892
            }
        """.trimIndent()
        val parsed = PairedMac.fromQrJson(validJson)
        assertNotNull(parsed)
        assertEquals("192.168.1.42", parsed?.localHost)
        assertEquals(47892, parsed?.localPort)

        // Reject cleartext HTTP / internal LAN SSRF URLs in rtdbUrl
        val ssrfJson = validJson.replace("https://portaldrop-relay-default-rtdb.firebaseio.com", "http://192.168.1.1/admin")
        assertNull(PairedMac.fromQrJson(ssrfJson))

        val attackerDomainJson = validJson.replace("https://portaldrop-relay-default-rtdb.firebaseio.com", "https://evil.example.com")
        assertNull(PairedMac.fromQrJson(attackerDomainJson))

        // Reject non-32-byte AES key
        val shortKeyJson = validJson.replace("QkJCQkJCQkJCQkJCQkJCQkJCQkJCQkJCQkJCQkJCQkI=", "YWJjZA==")
        assertNull(PairedMac.fromQrJson(shortKeyJson))
    }

    @Test
    fun localEndpointFormatsIpv4AndBracketsIpv6Cleanly() {
        assertEquals("http://192.168.1.20:51234", LocalEndpoint("192.168.1.20", 51234, "abc").toHttpBaseUrl())
        assertEquals("http://[2601:640:4000::12]:51234", LocalEndpoint("2601:640:4000::12%wlan0", 51234, "abc").toHttpBaseUrl())
    }

    @Test
    fun quickSnapRecoveryResolvesPathsAndValidatesImages() {
        val inMemory = java.io.File("/tmp/in-memory.jpg")
        assertEquals(
            inMemory,
            QuickSnapRecovery.resolveFile(inMemory, "/tmp/saved.jpg", "/tmp/persisted.jpg")
        )
        assertEquals(
            "/tmp/saved.jpg",
            QuickSnapRecovery.resolveFile(null, "/tmp/saved.jpg", "/tmp/persisted.jpg")?.path
        )
        assertEquals(
            "/tmp/persisted.jpg",
            QuickSnapRecovery.resolveFile(null, "  ", "/tmp/persisted.jpg")?.path
        )
        assertNull(QuickSnapRecovery.resolveFile(null, null, ""))

        val tempDir = java.nio.file.Files.createTempDirectory("quicksnap-test").toFile()
        try {
            val missing = java.io.File(tempDir, "missing.jpg")
            assertFalse(QuickSnapRecovery.isReadableNonEmptyImage(null))
            assertFalse(QuickSnapRecovery.isReadableNonEmptyImage(missing))

            val emptyFile = java.io.File(tempDir, "empty.jpg").apply { createNewFile() }
            assertFalse(QuickSnapRecovery.isReadableNonEmptyImage(emptyFile))

            val validFile = java.io.File(tempDir, "valid.jpg").apply { writeBytes(byteArrayOf(0xFF.toByte(), 0xD8.toByte())) }
            assertTrue(QuickSnapRecovery.isReadableNonEmptyImage(validFile))
        } finally {
            tempDir.deleteRecursively()
        }
    }

    @Test
    fun shareReceiverFormatsBulkAndSingleToasts() {
        val cls = com.portaloneagency.portaldrop.share.ShareReceiverActivity.Companion
        assertEquals("Sent to computer ✓", cls.formatResultToast(1, 1, 1, null))
        assertEquals("Network down", cls.formatResultToast(1, 1, 0, "Network down"))
        assertEquals("PortalDrop send failed", cls.formatResultToast(1, 1, 0, null))
        assertEquals("Sent 3 photos to computer ✓", cls.formatResultToast(3, 3, 3, null))
        assertEquals(
            "Sent 15 of 18 photos (max 15) ✓",
            cls.formatResultToast(18, 15, 15, null)
        )
        assertEquals("Sent 2 of 5 photos", cls.formatResultToast(5, 5, 2, "Timeout"))
        assertEquals("Timeout", cls.formatResultToast(4, 4, 0, "Timeout"))
        assertEquals("PortalDrop send failed", cls.formatResultToast(4, 4, 0, null))
    }
}

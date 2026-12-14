package com.portaloneagency.portaldrop

import com.portaloneagency.portaldrop.automation.OtpExtractor
import com.portaloneagency.portaldrop.automation.ScreenshotCandidate
import com.portaloneagency.portaldrop.automation.ScreenshotFilter
import com.portaloneagency.portaldrop.core.CryptoBox
import com.portaloneagency.portaldrop.core.HandoffKind
import com.portaloneagency.portaldrop.core.PairedMac
import com.portaloneagency.portaldrop.core.TargetMode
import com.portaloneagency.portaldrop.core.TransportChannel
import com.portaloneagency.portaldrop.core.WireEnvelope
import com.portaloneagency.portaldrop.transport.HandoffSender
import com.portaloneagency.portaldrop.transport.LocalEndpoint
import com.portaloneagency.portaldrop.transport.TransportAdapter
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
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
}

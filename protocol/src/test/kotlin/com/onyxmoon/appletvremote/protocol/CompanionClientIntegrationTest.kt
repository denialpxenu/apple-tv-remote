package com.onyxmoon.appletvremote.protocol

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class CompanionClientIntegrationTest {
    @Test
    fun pairsWithFourDigitPinPreservingLeadingZeroAndReconnectsEncrypted() = runBlocking {
        FakeAppleTvServer(expectedPin = "0482", deviceName = "Living Room ATV").use { server ->
            server.start()

            // Wrong PIN must reject
            val badClient = CompanionClient("127.0.0.1", server.port)
            badClient.startPairing()
            var rejected = false
            try {
                badClient.finishPairing(pin = "1111", displayName = "Pixel 9 Pro")
            } catch (_: HapAuthenticationException) {
                rejected = true
            } finally {
                badClient.disconnect()
            }
            assertTrue("Wrong PIN must fail Pair-Setup", rejected)

            // Correct PIN with leading zero succeeds and returns durable credentials
            val pairClient = CompanionClient("127.0.0.1", server.port)
            pairClient.startPairing()
            val creds = pairClient.finishPairing(pin = "0482", displayName = "Pixel 9 Pro")
            pairClient.disconnect()

            // Reconnect using saved credentials (Pair-Verify, zero PIN prompt)
            val client = CompanionClient("127.0.0.1", server.port)
            client.connect(creds)
            try {
                // Verify tvOS 18+/26+ startup sequence completed
                assertTrue(server.receivedIdentifiers.containsAll(listOf("_systemInfo", "_touchStart", "_sessionStart", "TVRCSessionStart", "_tiStart")))

                // Exercise all 19 HID buttons (tap, double-tap, hold)
                for (cmd in HidCommand.entries) {
                    client.pressButton(cmd, InputAction.SingleTap)
                }
                client.pressButton(HidCommand.Home, InputAction.DoubleTap)
                client.pressButton(HidCommand.Home, InputAction.Hold)
                assertTrue(server.hidCommands.map { it.first }.containsAll(HidCommand.entries))

                // Touchpad gesture clamping
                client.sendTouch(500, 500, TouchAction.Press)
                client.sendTouch(1500, -50, TouchAction.Hold)
                client.sendTouch(500, 200, TouchAction.Release)
                // Synchronous round-trip guarantees FIFO delivery of prior fire-and-forget events
                client.fetchAttentionState()
                assertEquals(3, server.touchEvents.size)
                assertEquals(1000, server.touchEvents[1].x)
                assertEquals(0, server.touchEvents[1].y)

                // Media controls: Skip -10s / +10s & Captions
                client.skipBy(-10.0)
                client.skipBy(10.0)
                client.toggleCaptions(true)
                assertTrue(server.mediaCommands.any { it.first == MediaControlCommand.SkipBy && it.second["_skpS"] == -10.0 })
                assertTrue(server.mediaCommands.any { it.first == MediaControlCommand.SkipBy && it.second["_skpS"] == 10.0 })
                assertTrue(server.mediaCommands.any { it.first == MediaControlCommand.SetCaptionSettings })

                // Android Keyboard (RTI)
                assertEquals("Initial Search", client.getCurrentText())
                client.clearText()
                client.fetchAttentionState()
                assertEquals("", server.rtiText)
                client.inputText("Onyx Moon")
                client.fetchAttentionState()
                assertEquals("Onyx Moon", server.rtiText)

                // Siri push-to-talk + _siA Opus audio streaming
                client.startSiri()
                client.sendSiriAudio(listOf(byteArrayOf(0x48, 0x01, 0x02), byteArrayOf(0x48, 0x03, 0x04)), rmsLevel = 0.65f)
                client.stopSiri()
                assertEquals(1, server.siriAudioPackets.size)
                assertEquals(2, server.siriAudioPackets[0].frameSizes.size)

                // Power state + App listing/launching
                assertEquals(SystemStatus.Awake, client.fetchAttentionState())
                client.pressButton(HidCommand.Sleep, InputAction.SingleTap)
                assertEquals(SystemStatus.Asleep, client.fetchAttentionState())
                client.pressButton(HidCommand.Wake, InputAction.SingleTap)
                assertEquals(SystemStatus.Awake, client.fetchAttentionState())

                val apps = client.fetchLaunchableApps()
                assertTrue(apps.any { it.bundleId == "com.netflix.Netflix" })
                client.launchApp("com.netflix.Netflix")
                assertEquals("com.netflix.Netflix", server.launchedApps.last())
            } finally {
                client.disconnect()
            }
        }
    }
}

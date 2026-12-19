package com.onyxmoon.appletvremote

import com.onyxmoon.appletvremote.data.InMemoryCredentialStore
import com.onyxmoon.appletvremote.discovery.AppleTvDiscoverySource
import com.onyxmoon.appletvremote.protocol.AppleTvDevice
import com.onyxmoon.appletvremote.protocol.FakeAppleTvServer
import com.onyxmoon.appletvremote.protocol.HidCommand
import com.onyxmoon.appletvremote.protocol.InputAction
import com.onyxmoon.appletvremote.protocol.MediaControlCommand
import com.onyxmoon.appletvremote.protocol.SystemStatus
import com.onyxmoon.appletvremote.siri.SiriAudioStreamer
import com.onyxmoon.appletvremote.ui.RemoteController
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

private class FakeDiscoverySource(initial: List<AppleTvDevice>) : AppleTvDiscoverySource {
    private val flow = MutableStateFlow(initial)
    override val devices: StateFlow<List<AppleTvDevice>> = flow
    override fun start() {}
    override fun stop() {}
    override fun refresh() {}
    override fun addManualDevice(name: String, host: String, port: Int): AppleTvDevice {
        val d = AppleTvDevice(id = "manual:$host:$port", name = name, host = host, port = port, isManual = true)
        flow.value = flow.value + d
        return d
    }
    override fun removeDevice(id: String) {
        flow.value = flow.value.filterNot { it.id == id }
    }
}

private class FakeSiriStreamer : SiriAudioStreamer {
    var startedCount = 0
    var stoppedCount = 0
    override fun start(
        onFrames: (frames: List<ByteArray>, rmsLevel: Float) -> Unit,
        onError: (String) -> Unit,
    ) {
        startedCount++
        onFrames(listOf(byteArrayOf(0x48, 0x11, 0x22), byteArrayOf(0x48, 0x33, 0x44)), 0.55f)
    }

    override fun stop() {
        stoppedCount++
    }
}

class RemoteControllerTest {
    @Test
    fun dropdownSelectionTriggersPinAuthPersistsCredentialsAndSwitchesDevices() = runBlocking {
        FakeAppleTvServer(expectedPin = "2468", deviceName = "Living Room", deviceId = "atv-living").use { living ->
            FakeAppleTvServer(expectedPin = "9012", deviceName = "Bedroom", deviceId = "atv-bedroom").use { bedroom ->
                living.start()
                bedroom.start()

                val d1 = AppleTvDevice("atv-living", "Living Room", "127.0.0.1", living.port)
                val d2 = AppleTvDevice("atv-bedroom", "Bedroom", "127.0.0.1", bedroom.port)
                val credStore = InMemoryCredentialStore()
                val discovery = FakeDiscoverySource(listOf(d1, d2))
                val siri = FakeSiriStreamer()

                val controller = RemoteController(discovery, credStore, siri, ioDispatcher = Dispatchers.IO)
                try {
                    assertEquals(2, controller.uiState.value.devices.size)

                    // Selecting unpaired Living Room prompts for 4-digit PIN
                    controller.selectDeviceSync(d1)
                    assertNotNull("Expected PIN prompt for unpaired Apple TV", controller.uiState.value.pairingDevice)
                    assertEquals("atv-living", controller.uiState.value.pairingDevice?.id)

                    // Wrong PIN shows error and keeps dialog open
                    controller.submitPinSync("0000")
                    assertNotNull(controller.uiState.value.pairingError)
                    assertNotNull(controller.uiState.value.pairingDevice)
                    assertNull(credStore.load("atv-living"))

                    // Correct PIN completes Pair-Setup, saves credentials, and connects encrypted
                    controller.submitPinSync("2468")
                    assertNull(controller.uiState.value.pairingDevice)
                    assertTrue(controller.uiState.value.isConnected)
                    assertNotNull(credStore.load("atv-living"))
                    assertEquals(SystemStatus.Awake, controller.uiState.value.powerState)

                    // Perform remote actions: directional, TV double-tap, Skip +10s, Volume key, Keyboard, Siri
                    controller.sendButtonSync(HidCommand.Right, InputAction.SingleTap)
                    controller.sendButtonSync(HidCommand.Home, InputAction.DoubleTap)
                    controller.skipBySync(10.0)
                    assertTrue(controller.handleHardwareVolumeKeySync(volumeUp = true))
                    controller.sendKeyboardTextSync("Blade Runner")
                    controller.startSiriPushToTalkSync()
                    controller.stopSiriPushToTalkSync()

                    assertTrue(living.hidCommands.any { it.first == HidCommand.Right })
                    assertTrue(living.hidCommands.any { it.first == HidCommand.VolumeUp })
                    assertTrue(living.mediaCommands.any { it.first == MediaControlCommand.SkipBy })
                    assertTrue(living.rtiText.endsWith("Blade Runner"))
                    assertEquals(1, siri.startedCount)
                    assertEquals(1, siri.stoppedCount)
                    assertTrue(living.siriAudioPackets.isNotEmpty())

                    // Switch dropdown to unpaired Bedroom -> disconnects Living Room & prompts PIN for Bedroom
                    controller.selectDeviceSync(d2)
                    assertEquals("atv-bedroom", controller.uiState.value.pairingDevice?.id)
                    controller.submitPinSync("9012")
                    assertTrue(controller.uiState.value.isConnected)
                    assertEquals("atv-bedroom", controller.uiState.value.selectedDevice?.id)
                } finally {
                    controller.close()
                }

                // Simulated app restart: new controller with same CredentialStore reconnects Living Room WITHOUT PIN!
                val restarted = RemoteController(discovery, credStore, siri, ioDispatcher = Dispatchers.IO)
                try {
                    restarted.selectDeviceSync(d1)
                    assertNull("Already paired device must not prompt for PIN on restart", restarted.uiState.value.pairingDevice)
                    assertTrue(restarted.uiState.value.isConnected)
                    assertEquals("atv-living", restarted.uiState.value.selectedDevice?.id)
                } finally {
                    restarted.close()
                }
            }
        }
    }
}

package com.onyxmoon.appletvremote.ui

import com.onyxmoon.appletvremote.data.CredentialStore
import com.onyxmoon.appletvremote.discovery.AppleTvDiscoverySource
import com.onyxmoon.appletvremote.discovery.NsdDiscoverySource
import com.onyxmoon.appletvremote.protocol.AppleTvApp
import com.onyxmoon.appletvremote.protocol.AppleTvDevice
import com.onyxmoon.appletvremote.protocol.CompanionClient
import com.onyxmoon.appletvremote.protocol.FakeAppleTvServer
import com.onyxmoon.appletvremote.protocol.HapAuthenticationException
import com.onyxmoon.appletvremote.protocol.HidCommand
import com.onyxmoon.appletvremote.protocol.InputAction
import com.onyxmoon.appletvremote.protocol.MediaControlCommand
import com.onyxmoon.appletvremote.protocol.SystemStatus
import com.onyxmoon.appletvremote.protocol.TouchAction
import com.onyxmoon.appletvremote.siri.SiriAudioStreamer
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.io.Closeable

data class RemoteUiState(
    val devices: List<AppleTvDevice> = emptyList(),
    val selectedDevice: AppleTvDevice? = null,
    val isConnecting: Boolean = false,
    val isConnected: Boolean = false,
    val powerState: SystemStatus = SystemStatus.Unknown,
    val pairingDevice: AppleTvDevice? = null,
    val pairingError: String? = null,
    val isPairingBusy: Boolean = false,
    val captionsEnabled: Boolean = false,
    val isMuted: Boolean = false,
    val keyboardFocused: Boolean = false,
    val keyboardRemoteText: String = "",
    val isSiriActive: Boolean = false,
    val siriLevel: Float = 0f,
    val apps: List<AppleTvApp> = emptyList(),
    val simulatorEnabled: Boolean = false,
    val simulatorPin: String = "4829",
    val statusMessage: String = "Select an Apple TV on Wi-Fi",
)

/**
 * Core remote-control state machine & coordinator.
 * Pure Kotlin (no Android framework calls) so it is 100% unit-testable against real [FakeAppleTvServer] TCP sockets.
 */
class RemoteController(
    private val discovery: AppleTvDiscoverySource,
    private val credentialStore: CredentialStore,
    private val siriStreamer: SiriAudioStreamer,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
    private val clientDisplayName: String = "Onyx Moon Remote",
) : Closeable {
    private val scope = CoroutineScope(SupervisorJob() + ioDispatcher)
    private val opLock = Mutex()

    private val _uiState = MutableStateFlow(
        RemoteUiState(devices = applyPairedBadges(discovery.devices.value))
    )
    val uiState: StateFlow<RemoteUiState> = _uiState.asStateFlow()

    private var activeClient: CompanionClient? = null
    private var pairingClient: CompanionClient? = null
    private var localSimulator: FakeAppleTvServer? = null
    @Volatile
    private var lastSiriSendJob: kotlinx.coroutines.Job? = null

    init {
        discovery.start()
        scope.launch {
            discovery.devices.collect { list ->
                val badged = applyPairedBadges(list)
                _uiState.update { state ->
                    val updatedSelected = state.selectedDevice?.let { sel -> badged.firstOrNull { it.id == sel.id } ?: sel }
                    state.copy(devices = badged, selectedDevice = updatedSelected)
                }
            }
        }
    }

    fun refreshDevices() {
        discovery.refresh()
        _uiState.update { it.copy(statusMessage = "Scanning Wi-Fi for Apple TVs…") }
    }

    fun addManualDevice(name: String, host: String, port: Int = 49153) {
        val dev = discovery.addManualDevice(name, host, port)
        selectDevice(dev)
    }

    fun toggleLocalSimulator() {
        scope.launch {
            if (localSimulator != null) {
                val sim = localSimulator
                localSimulator = null
                discovery.removeDevice("manual:127.0.0.1:${sim?.port}")
                sim?.close()
                _uiState.update { it.copy(simulatorEnabled = false, statusMessage = "Local Apple TV simulator stopped") }
            } else {
                val pin = _uiState.value.simulatorPin
                val sim = FakeAppleTvServer(expectedPin = pin, deviceName = "Demo Apple TV 4K")
                sim.start()
                localSimulator = sim
                val dev = discovery.addManualDevice("Demo Apple TV 4K (PIN $pin)", "127.0.0.1", sim.port)
                _uiState.update {
                    it.copy(
                        simulatorEnabled = true,
                        statusMessage = "Local simulator running on port ${sim.port} (PIN $pin)",
                    )
                }
                selectDeviceSync(dev)
            }
        }
    }

    fun selectDevice(device: AppleTvDevice) {
        scope.launch { selectDeviceSync(device) }
    }

    suspend fun selectDeviceSync(device: AppleTvDevice) = opLock.withLock {
        stopSiriInternal()
        disconnectActiveClient()
        cancelPairingClient()

        _uiState.update {
            it.copy(
                selectedDevice = device,
                isConnecting = true,
                isConnected = false,
                pairingDevice = null,
                pairingError = null,
                powerState = SystemStatus.Unknown,
                apps = emptyList(),
                statusMessage = "Connecting to ${device.name}…",
            )
        }

        val savedCreds = credentialStore.load(device.id)
        if (savedCreds != null) {
            try {
                connectWithCredentialsLocked(device, savedCreds)
                return@withLock
            } catch (ex: HapAuthenticationException) {
                credentialStore.remove(device.id)
                refreshBadges()
                // Fall through to PIN Pair-Setup because Apple TV forgot or rotated pairing
            } catch (ex: Throwable) {
                _uiState.update {
                    it.copy(
                        isConnecting = false,
                        isConnected = false,
                        statusMessage = "Could not connect to ${device.name}: ${ex.message ?: "network error"}",
                    )
                }
                return@withLock
            }
        }

        // Start Pair-Setup so Apple TV displays the 4-digit PIN on screen
        try {
            val client = CompanionClient(device.host, device.port, clientName = clientDisplayName)
            client.startPairing()
            pairingClient = client
            _uiState.update {
                it.copy(
                    isConnecting = false,
                    pairingDevice = device,
                    pairingError = null,
                    statusMessage = "Enter the 4-digit PIN shown on ${device.name}",
                )
            }
        } catch (ex: Throwable) {
            _uiState.update {
                it.copy(
                    isConnecting = false,
                    pairingDevice = null,
                    statusMessage = "Could not start pairing with ${device.name}: ${ex.message ?: "unreachable"}",
                )
            }
        }
    }

    fun submitPin(pin: String) {
        scope.launch { submitPinSync(pin) }
    }

    suspend fun submitPinSync(pin: String) = opLock.withLock {
        val device = _uiState.value.pairingDevice ?: return@withLock
        val cleanPin = pin.trim()
        if (cleanPin.length != 4 || !cleanPin.all { it.isDigit() }) {
            _uiState.update { it.copy(pairingError = "Enter all 4 digits shown on your Apple TV.") }
            return@withLock
        }

        _uiState.update { it.copy(isPairingBusy = true, pairingError = null) }
        try {
            val pClient = pairingClient ?: CompanionClient(device.host, device.port, clientName = clientDisplayName).also {
                it.startPairing()
                pairingClient = it
            }
            val creds = pClient.finishPairing(cleanPin, displayName = clientDisplayName)
            pClient.disconnect()
            pairingClient = null

            credentialStore.save(device.id, creds)
            refreshBadges()
            connectWithCredentialsLocked(device.copy(isPaired = true), creds)
        } catch (ex: HapAuthenticationException) {
            // Restart Pair-Setup cleanly so the user can retry the PIN immediately
            cancelPairingClient()
            runCatching {
                val retryClient = CompanionClient(device.host, device.port, clientName = clientDisplayName)
                retryClient.startPairing()
                pairingClient = retryClient
            }
            _uiState.update {
                it.copy(
                    isPairingBusy = false,
                    pairingError = "Incorrect PIN or pairing rejected. Check the TV screen and try again.",
                )
            }
        } catch (ex: Throwable) {
            cancelPairingClient()
            _uiState.update {
                it.copy(
                    isPairingBusy = false,
                    pairingError = ex.message ?: "Pairing failed",
                )
            }
        }
    }

    fun cancelPairing() {
        scope.launch {
            opLock.withLock {
                cancelPairingClient()
                _uiState.update {
                    it.copy(
                        pairingDevice = null,
                        pairingError = null,
                        isPairingBusy = false,
                        statusMessage = "Pairing canceled",
                    )
                }
            }
        }
    }

    fun forgetSelectedDevice() {
        scope.launch {
            opLock.withLock {
                val dev = _uiState.value.selectedDevice ?: return@withLock
                stopSiriInternal()
                disconnectActiveClient()
                credentialStore.remove(dev.id)
                refreshBadges()
                _uiState.update {
                    it.copy(
                        isConnected = false,
                        powerState = SystemStatus.Unknown,
                        apps = emptyList(),
                        statusMessage = "Unpaired ${dev.name}. Select it again to pair.",
                    )
                }
            }
        }
    }

    fun sendButton(command: HidCommand, action: InputAction = InputAction.SingleTap) {
        scope.launch { sendButtonSync(command, action) }
    }

    suspend fun sendButtonSync(command: HidCommand, action: InputAction = InputAction.SingleTap) {
        val client = activeClient ?: return
        runCatching {
            client.pressButton(command, action)
            if (command == HidCommand.Sleep || command == HidCommand.Wake) {
                val status = runCatching { client.fetchAttentionState() }.getOrDefault(SystemStatus.Unknown)
                _uiState.update { it.copy(powerState = status) }
            }
        }.onFailure { ex ->
            _uiState.update { it.copy(statusMessage = "Command failed: ${ex.message ?: "disconnected"}") }
        }
    }

    fun togglePower() {
        val next = if (_uiState.value.powerState == SystemStatus.Asleep) HidCommand.Wake else HidCommand.Sleep
        sendButton(next, InputAction.SingleTap)
    }

    fun sendTouch(x: Int, y: Int, action: TouchAction) {
        scope.launch {
            activeClient?.let { runCatching { it.sendTouch(x, y, action) } }
        }
    }

    fun skipBy(seconds: Double) {
        scope.launch { skipBySync(seconds) }
    }

    suspend fun skipBySync(seconds: Double) {
        val client = activeClient ?: return
        runCatching { client.skipBy(seconds) }
    }

    fun toggleCaptions() {
        scope.launch {
            val client = activeClient ?: return@launch
            val next = !_uiState.value.captionsEnabled
            runCatching {
                client.toggleCaptions(next)
                _uiState.update {
                    it.copy(
                        captionsEnabled = next,
                        statusMessage = if (next) "Captions enabled" else "Captions disabled",
                    )
                }
            }
        }
    }

    fun toggleMute() {
        scope.launch {
            val client = activeClient ?: return@launch
            val nextMuted = !_uiState.value.isMuted
            runCatching {
                client.sendMediaControl(MediaControlCommand.SetVolume, mapOf("_vol" to if (nextMuted) 0.0 else 0.5))
                _uiState.update { it.copy(isMuted = nextMuted) }
            }
        }
    }

    fun handleHardwareVolumeKey(volumeUp: Boolean): Boolean {
        if (!_uiState.value.isConnected) return false
        sendButton(if (volumeUp) HidCommand.VolumeUp else HidCommand.VolumeDown, InputAction.SingleTap)
        return true
    }

    suspend fun handleHardwareVolumeKeySync(volumeUp: Boolean): Boolean {
        if (!_uiState.value.isConnected) return false
        sendButtonSync(if (volumeUp) HidCommand.VolumeUp else HidCommand.VolumeDown, InputAction.SingleTap)
        return true
    }

    fun refreshKeyboardText() {
        scope.launch {
            val client = activeClient ?: return@launch
            runCatching {
                val text = client.getCurrentText()
                _uiState.update { it.copy(keyboardRemoteText = text) }
            }
        }
    }

    fun sendKeyboardText(text: String) {
        scope.launch { sendKeyboardTextSync(text) }
    }

    suspend fun sendKeyboardTextSync(text: String) {
        val client = activeClient ?: return
        runCatching {
            client.inputText(text)
            val updated = runCatching { client.getCurrentText() }.getOrDefault(_uiState.value.keyboardRemoteText + text)
            _uiState.update { it.copy(keyboardRemoteText = updated, statusMessage = "Text sent to Apple TV") }
        }.onFailure { ex ->
            _uiState.update { it.copy(statusMessage = ex.message ?: "Focus a text field on Apple TV first") }
        }
    }

    fun clearKeyboardText() {
        scope.launch {
            val client = activeClient ?: return@launch
            runCatching {
                client.clearText()
                _uiState.update { it.copy(keyboardRemoteText = "", statusMessage = "Cleared Apple TV text field") }
            }
        }
    }

    fun startSiriPushToTalk() {
        scope.launch { startSiriPushToTalkSync() }
    }

    suspend fun startSiriPushToTalkSync() {
        val client = activeClient ?: return
        if (_uiState.value.isSiriActive) return
        _uiState.update { it.copy(isSiriActive = true, siriLevel = 0.05f, statusMessage = "Listening for Siri…") }
        runCatching { client.startSiri() }
        siriStreamer.start(
            onFrames = { frames, rms ->
                _uiState.update { it.copy(siriLevel = rms) }
                val prev = lastSiriSendJob
                lastSiriSendJob = scope.launch {
                    prev?.join()
                    runCatching { client.sendSiriAudio(frames, rms) }
                }
            },
            onError = { err ->
                _uiState.update { it.copy(isSiriActive = false, siriLevel = 0f, statusMessage = "Siri mic: $err") }
            },
        )
    }

    fun stopSiriPushToTalk() {
        scope.launch { stopSiriPushToTalkSync() }
    }

    suspend fun stopSiriPushToTalkSync() {
        stopSiriInternal()
        lastSiriSendJob?.join()
        lastSiriSendJob = null
        activeClient?.let { runCatching { it.stopSiri() } }
    }

    fun refreshApps() {
        scope.launch {
            val client = activeClient ?: return@launch
            runCatching {
                val list = client.fetchLaunchableApps()
                _uiState.update { it.copy(apps = list) }
            }
        }
    }

    fun launchApp(bundleId: String, name: String) {
        scope.launch {
            val client = activeClient ?: return@launch
            runCatching {
                client.launchApp(bundleId)
                _uiState.update { it.copy(statusMessage = "Launched $name") }
            }
        }
    }

    private suspend fun connectWithCredentialsLocked(device: AppleTvDevice, creds: com.onyxmoon.appletvremote.protocol.HapCredentials) {
        val client = CompanionClient(device.host, device.port, clientName = clientDisplayName)
        client.onKeyboardFocusChanged = { focused, text ->
            _uiState.update { it.copy(keyboardFocused = focused, keyboardRemoteText = text) }
        }
        client.onDisconnected = {
            if (activeClient === client) {
                activeClient = null
                _uiState.update { it.copy(isConnected = false, statusMessage = "Disconnected from ${device.name}") }
            }
        }
        client.connect(creds)
        activeClient = client

        val power = runCatching { client.fetchAttentionState() }.getOrDefault(SystemStatus.Awake)
        val apps = runCatching { client.fetchLaunchableApps() }.getOrDefault(emptyList())
        _uiState.update {
            it.copy(
                selectedDevice = device.copy(isPaired = true),
                isConnecting = false,
                isConnected = true,
                pairingDevice = null,
                pairingError = null,
                isPairingBusy = false,
                powerState = power,
                apps = apps,
                statusMessage = "Connected to ${device.name}",
            )
        }
    }

    private fun stopSiriInternal() {
        if (_uiState.value.isSiriActive) {
            siriStreamer.stop()
            _uiState.update { it.copy(isSiriActive = false, siriLevel = 0f, statusMessage = "Siri sent") }
        }
    }

    private fun disconnectActiveClient() {
        activeClient?.disconnect()
        activeClient = null
    }

    private fun cancelPairingClient() {
        pairingClient?.disconnect()
        pairingClient = null
    }

    private fun refreshBadges() {
        (discovery as? NsdDiscoverySource)?.refreshPairedBadges()
        _uiState.update { it.copy(devices = applyPairedBadges(it.devices)) }
    }

    private fun applyPairedBadges(list: List<AppleTvDevice>): List<AppleTvDevice> {
        val paired = credentialStore.pairedDeviceIds()
        return list.map { it.copy(isPaired = it.id in paired) }
    }

    override fun close() {
        stopSiriInternal()
        disconnectActiveClient()
        cancelPairingClient()
        discovery.stop()
        localSimulator?.close()
        localSimulator = null
        scope.cancel()
    }
}

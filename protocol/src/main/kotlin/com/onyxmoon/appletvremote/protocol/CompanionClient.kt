package com.onyxmoon.appletvremote.protocol

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.net.InetSocketAddress
import java.net.Socket
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger
import kotlin.random.Random

class CompanionProtocolException(message: String, cause: Throwable? = null) : Exception(message, cause)

/**
 * Full Companion Link (`_companion-link._tcp`) client for Apple TV HD / 4K (tvOS 15–18+ / 26+).
 */
class CompanionClient(
    val host: String,
    val port: Int,
    private val clientName: String = "Onyx Moon Remote",
    private val clientModel: String = "Android",
) {
    var onKeyboardFocusChanged: ((focused: Boolean, currentText: String) -> Unit)? = null
    var onDisconnected: ((Throwable?) -> Unit)? = null

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var socket: Socket? = null
    private var outStream: BufferedOutputStream? = null
    private var readerJob: Job? = null
    private val codec = CompanionFrameCodec()

    private val nextXid = AtomicInteger(Random.nextInt(1000, 32000))
    private val pendingAuth = ConcurrentHashMap<CompanionFrameType, CompletableDeferred<Map<Any, Any?>>>()
    private val pendingResponses = ConcurrentHashMap<Long, CompletableDeferred<Map<Any, Any?>>>()

    private var activePairingAuth: HapClientAuth? = null
    private var activePairingM2: ByteArray? = null
    private var baseTimestampNanos: Long = System.nanoTime()
    private var sessionId: Long = 0L

    @Volatile
    var isConnected: Boolean = false
        private set

    suspend fun startPairing() {
        openSocket()
        val auth = HapClientAuth()
        activePairingAuth = auth
        val m1 = auth.createPairSetupM1()
        val resp = exchangeAuth(
            CompanionFrameType.PS_Start,
            linkedMapOf("_pd" to m1, "_pwTy" to 1L),
        )
        val pd = resp["_pd"] as? ByteArray ?: throw HapAuthenticationException("Missing _pd in Pair-Setup M2")
        val tlv = Tlv8Codec.read(pd)
        Tlv8Codec.errorCode(tlv)?.let { throw HapAuthenticationException("Apple TV rejected Pair-Setup start: $it") }
        activePairingM2 = pd
    }

    suspend fun finishPairing(pin: String, displayName: String = clientName): HapCredentials {
        val auth = activePairingAuth ?: throw HapAuthenticationException("Pairing not started")
        val m2 = activePairingM2 ?: throw HapAuthenticationException("Missing Pair-Setup M2 state")
        val m3 = auth.handlePairSetupM2AndCreateM3(m2, pin.trim())
        val resp4 = exchangeAuth(
            CompanionFrameType.PS_Next,
            linkedMapOf("_pd" to m3, "_pwTy" to 1L),
        )
        val pd4 = resp4["_pd"] as? ByteArray ?: throw HapAuthenticationException("Missing _pd in Pair-Setup M4")
        val m5 = auth.handlePairSetupM4AndCreateM5(pd4, displayName = displayName)
        val resp6 = exchangeAuth(
            CompanionFrameType.PS_Next,
            linkedMapOf("_pd" to m5, "_pwTy" to 1L),
        )
        val pd6 = resp6["_pd"] as? ByteArray ?: throw HapAuthenticationException("Missing _pd in Pair-Setup M6")
        val creds = auth.handlePairSetupM6(pd6)
        activePairingAuth = null
        activePairingM2 = null
        return creds
    }

    suspend fun connect(credentials: HapCredentials) {
        openSocket()
        val verifier = HapPairVerifyClient(credentials)
        val m1 = verifier.createM1()
        val resp2 = exchangeAuth(
            CompanionFrameType.PV_Start,
            linkedMapOf("_pd" to m1, "_auTy" to 4L),
        )
        val pd2 = resp2["_pd"] as? ByteArray ?: throw HapAuthenticationException("Missing _pd in Pair-Verify M2")
        val m3 = verifier.handleM2AndCreateM3(pd2)
        val resp4 = exchangeAuth(
            CompanionFrameType.PV_Next,
            linkedMapOf("_pd" to m3),
        )
        val pd4 = resp4["_pd"] as? ByteArray ?: throw HapAuthenticationException("Missing _pd in Pair-Verify M4")
        val keys = verifier.finishM4(pd4)
        codec.enableEncryption(keys.clientToServerKey, keys.serverToClientKey)
        isConnected = true

        // Standard tvOS 15–18+ / 26+ Companion session bring-up sequence
        sendSystemInfo(credentials)
        sendTouchStart()
        sendSessionStart()
        sendTvRcSessionStart()
        sendTextInputStart()
        sendEvent("_interest", linkedMapOf("_regEvents" to listOf("_iMC")))
    }

    fun disconnect() {
        isConnected = false
        readerJob?.cancel()
        readerJob = null
        try {
            socket?.close()
        } catch (_: Exception) {
        }
        socket = null
        outStream = null
        for (d in pendingAuth.values) d.cancel()
        pendingAuth.clear()
        for (d in pendingResponses.values) d.cancel()
        pendingResponses.clear()
        scope.cancel()
    }

    suspend fun pressButton(command: HidCommand, action: InputAction = InputAction.SingleTap) {
        when (action) {
            InputAction.SingleTap -> {
                sendHid(true, command)
                delay(25)
                sendHid(false, command)
            }
            InputAction.DoubleTap -> {
                repeat(2) { idx ->
                    sendHid(true, command)
                    delay(25)
                    sendHid(false, command)
                    if (idx == 0) delay(90)
                }
            }
            InputAction.Hold -> {
                sendHid(true, command)
                delay(750)
                sendHid(false, command)
            }
        }
    }

    suspend fun sendHid(down: Boolean, command: HidCommand) {
        sendCommand(
            "_hidC",
            linkedMapOf(
                "_hBtS" to if (down) 1L else 2L,
                "_hidC" to command.code.toLong(),
            ),
        )
    }

    suspend fun sendTouch(x: Int, y: Int, action: TouchAction) {
        val cx = x.coerceIn(0, 1000).toLong()
        val cy = y.coerceIn(0, 1000).toLong()
        sendEvent(
            "_hidT",
            linkedMapOf(
                "_ns" to (System.nanoTime() - baseTimestampNanos),
                "_tFg" to 1L,
                "_cx" to cx,
                "_tPh" to action.code.toLong(),
                "_cy" to cy,
            ),
        )
    }

    suspend fun skipBy(seconds: Double) {
        sendMediaControl(MediaControlCommand.SkipBy, mapOf("_skpS" to seconds))
    }

    suspend fun toggleCaptions(enabled: Boolean) {
        sendMediaControl(MediaControlCommand.SetCaptionSettings, mapOf("_capOn" to enabled))
    }

    suspend fun sendMediaControl(
        command: MediaControlCommand,
        extra: Map<String, Any?> = emptyMap(),
    ): Map<Any, Any?> {
        val content = linkedMapOf<Any, Any?>("_mcc" to command.code.toLong())
        for ((k, v) in extra) content[k] = v
        return sendCommand("_mcc", content)
    }

    suspend fun getCurrentText(): String {
        val state = restartTextInputSession() ?: return ""
        return state.currentText
    }

    suspend fun inputText(text: String) {
        if (text.isEmpty()) return
        val state = restartTextInputSession()
            ?: throw CompanionProtocolException("No text field is currently focused on Apple TV")
        sendEvent(
            "_tiC",
            linkedMapOf(
                "_tiV" to 1L,
                "_tiD" to BinaryPlistRti.buildInsertTextPayload(state.sessionUuid, text),
            ),
        )
    }

    suspend fun clearText() {
        val state = restartTextInputSession()
            ?: throw CompanionProtocolException("No text field is currently focused on Apple TV")
        sendEvent(
            "_tiC",
            linkedMapOf(
                "_tiV" to 1L,
                "_tiD" to BinaryPlistRti.buildClearTextPayload(state.sessionUuid),
            ),
        )
    }

    suspend fun startSiri() {
        sendHid(true, HidCommand.Siri)
    }

    suspend fun sendSiriAudio(opusFrames: List<ByteArray>, rmsLevel: Float) {
        if (opusFrames.isEmpty()) return
        sendEvent("_siA", SiriAudioPacket.buildContent(opusFrames, rmsLevel))
    }

    suspend fun stopSiri() {
        sendHid(false, HidCommand.Siri)
    }

    suspend fun fetchAttentionState(): SystemStatus {
        val resp = sendCommand("FetchAttentionState", linkedMapOf())
        @Suppress("UNCHECKED_CAST")
        val content = resp["_c"] as? Map<Any, Any?> ?: throw CompanionProtocolException("Missing FetchAttentionState content")
        val raw = (content["state"] as? Number)?.toInt() ?: return SystemStatus.Unknown
        return SystemStatus.fromCode(raw)
    }

    suspend fun fetchLaunchableApps(): List<AppleTvApp> {
        val resp = sendCommand("FetchLaunchableApplicationsEvent", linkedMapOf())
        @Suppress("UNCHECKED_CAST")
        val content = resp["_c"] as? Map<Any, Any?> ?: return emptyList()
        return content.entries
            .mapNotNull { (k, v) ->
                val bundle = k as? String ?: return@mapNotNull null
                val name = v as? String ?: return@mapNotNull null
                AppleTvApp(bundle, name)
            }
            .sortedBy { it.name.lowercase() }
    }

    suspend fun launchApp(bundleId: String) {
        sendCommand("_launchApp", linkedMapOf("_bundleID" to bundleId))
    }

    private suspend fun restartTextInputSession(): RtiSessionState? {
        runCatching { sendCommand("_tiStop", linkedMapOf()) }
        val resp = sendCommand("_tiStart", linkedMapOf())
        @Suppress("UNCHECKED_CAST")
        val content = resp["_c"] as? Map<Any, Any?> ?: return null
        val tiData = content["_tiD"] as? ByteArray ?: return null
        return runCatching { BinaryPlistRti.parseSessionState(tiData) }.getOrNull()
    }

    private suspend fun sendSystemInfo(creds: HapCredentials) {
        val clientIdStr = creds.clientId.decodeToString()
        sendCommand(
            "_systemInfo",
            linkedMapOf(
                "_bf" to 0L,
                "_cf" to 512L,
                "_clFl" to 128L,
                "_i" to clientIdStr.replace("-", "").take(12).lowercase(),
                "_idsID" to clientIdStr,
                "_pubID" to clientIdStr,
                "_sf" to 256L,
                "_sv" to "170.18",
                "model" to clientModel,
                "name" to clientName,
            ),
        )
    }

    private suspend fun sendTouchStart() {
        baseTimestampNanos = System.nanoTime()
        sendCommand("_touchStart", linkedMapOf("_height" to 1000.0, "_tFl" to 0L, "_width" to 1000.0))
    }

    private suspend fun sendSessionStart() {
        val localSid = Random.nextInt(1, Int.MAX_VALUE).toLong()
        val resp = sendCommand(
            "_sessionStart",
            linkedMapOf("_srvT" to "com.apple.tvremoteservices", "_sid" to localSid),
        )
        @Suppress("UNCHECKED_CAST")
        val content = resp["_c"] as? Map<Any, Any?>
        val remoteSid = (content?.get("_sid") as? Number)?.toLong() ?: 0L
        sessionId = (remoteSid shl 32) or (localSid and 0xFFFFFFFFL)
    }

    private suspend fun sendTvRcSessionStart() {
        runCatching {
            sendCommand("TVRCSessionStart", linkedMapOf("ProtocolVersionKey" to "1.2"))
        }
    }

    private suspend fun sendTextInputStart() {
        runCatching {
            val resp = sendCommand("_tiStart", linkedMapOf())
            @Suppress("UNCHECKED_CAST")
            val content = resp["_c"] as? Map<Any, Any?>
            val tiData = content?.get("_tiD") as? ByteArray
            if (tiData != null) {
                runCatching { BinaryPlistRti.parseSessionState(tiData) }.getOrNull()?.let {
                    onKeyboardFocusChanged?.invoke(true, it.currentText)
                }
            }
        }
    }

    private suspend fun openSocket() = withContext(Dispatchers.IO) {
        if (socket != null) return@withContext
        val s = Socket()
        s.tcpNoDelay = true
        s.connect(InetSocketAddress(host, port), 5000)
        socket = s
        outStream = BufferedOutputStream(s.getOutputStream())
        val input = BufferedInputStream(s.getInputStream())
        readerJob = scope.launch {
            try {
                while (isActive) {
                    val frame = codec.readFrame(input)
                    handleIncomingFrame(frame)
                }
            } catch (ex: Throwable) {
                isConnected = false
                for (d in pendingAuth.values) d.completeExceptionally(ex)
                for (d in pendingResponses.values) d.completeExceptionally(ex)
                onDisconnected?.invoke(ex)
            }
        }
    }

    private fun handleIncomingFrame(frame: CompanionFrame) {
        val decoded = OpackCodec.unpack(frame.payload).first
        @Suppress("UNCHECKED_CAST")
        val dict = decoded as? Map<Any, Any?> ?: return
        when (frame.type) {
            CompanionFrameType.PS_Start,
            CompanionFrameType.PS_Next,
            CompanionFrameType.PV_Start,
            CompanionFrameType.PV_Next,
            -> {
                pendingAuth.remove(frame.type)?.complete(dict)
            }
            CompanionFrameType.U_OPACK,
            CompanionFrameType.E_OPACK,
            CompanionFrameType.P_OPACK,
            -> {
                val msgType = (dict["_t"] as? Number)?.toInt()
                if (msgType == 3) { // Response
                    val xid = (dict["_x"] as? Number)?.toLong() ?: return
                    pendingResponses.remove(xid)?.complete(dict)
                } else if (msgType == 1) { // Event
                    val id = dict["_i"] as? String ?: return
                    @Suppress("UNCHECKED_CAST")
                    val content = dict["_c"] as? Map<Any, Any?> ?: emptyMap()
                    if (id == "_tiStarted") {
                        val tiData = content["_tiD"] as? ByteArray
                        val text = tiData?.let { runCatching { BinaryPlistRti.parseSessionState(it).currentText }.getOrNull() } ?: ""
                        onKeyboardFocusChanged?.invoke(true, text)
                    } else if (id == "_tiStopped") {
                        onKeyboardFocusChanged?.invoke(false, "")
                    }
                }
            }
            else -> Unit
        }
    }

    private suspend fun exchangeAuth(
        frameType: CompanionFrameType,
        data: MutableMap<Any, Any?>,
        timeoutMs: Long = 8000L,
    ): Map<Any, Any?> {
        val waitType = when (frameType) {
            CompanionFrameType.PS_Start -> CompanionFrameType.PS_Next
            CompanionFrameType.PV_Start -> CompanionFrameType.PV_Next
            else -> frameType
        }
        val deferred = CompletableDeferred<Map<Any, Any?>>()
        pendingAuth[waitType] = deferred
        sendOpack(frameType, data)
        return withTimeout(timeoutMs) { deferred.await() }
    }

    private suspend fun sendCommand(
        identifier: String,
        content: Map<Any, Any?>,
        timeoutMs: Long = 5000L,
    ): Map<Any, Any?> {
        val xid = nextXid.getAndIncrement().toLong()
        val deferred = CompletableDeferred<Map<Any, Any?>>()
        pendingResponses[xid] = deferred
        sendOpack(
            CompanionFrameType.E_OPACK,
            linkedMapOf(
                "_i" to identifier,
                "_t" to 2L,
                "_c" to content,
                "_x" to xid,
            ),
        )
        val resp = withTimeout(timeoutMs) { deferred.await() }
        if (resp.containsKey("_em")) {
            throw CompanionProtocolException("Command $identifier failed: ${resp["_em"]}")
        }
        return resp
    }

    private suspend fun sendEvent(identifier: String, content: Map<Any, Any?>) {
        val xid = nextXid.getAndIncrement().toLong()
        sendOpack(
            CompanionFrameType.E_OPACK,
            linkedMapOf(
                "_i" to identifier,
                "_t" to 1L,
                "_c" to content,
                "_x" to xid,
            ),
        )
    }

    private suspend fun sendOpack(frameType: CompanionFrameType, data: Map<Any, Any?>) = withContext(Dispatchers.IO) {
        val out = outStream ?: throw CompanionProtocolException("Not connected")
        codec.writeFrame(out, frameType, OpackCodec.pack(data))
    }
}

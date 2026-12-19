package com.onyxmoon.appletvremote.protocol

import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.Closeable
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.Executors

data class RecordedTouch(val x: Int, val y: Int, val action: TouchAction)
data class RecordedSiriAudio(val rawOpus: ByteArray, val rmsLevel: Double, val frameSizes: List<Int>)

/**
 * Real loopback TCP server simulating an Apple TV 4K Companion Link appliance.
 * Runs the full SRP-6a Pair-Setup, X25519+Ed25519 Pair-Verify, ChaCha20-Poly1305 encrypted OPACK session,
 * HID buttons, touch surface, media controls, RTI keyboard, Siri `_siA` audio, power state, and apps.
 */
class FakeAppleTvServer(
    val expectedPin: String = "1234",
    val deviceName: String = "Simulator Apple TV",
    val deviceId: String = "sim-atv-001",
    private val bindPort: Int = 0,
) : Closeable {
    private val auth = HapServerAuth(expectedPin, deviceId.encodeToByteArray())
    private val executor = Executors.newCachedThreadPool()
    private var serverSocket: ServerSocket? = null
    @Volatile
    private var running = false

    val port: Int
        get() = serverSocket?.localPort ?: error("Server not started")

    val receivedIdentifiers = CopyOnWriteArrayList<String>()
    val hidCommands = CopyOnWriteArrayList<Pair<HidCommand, Boolean>>()
    val touchEvents = CopyOnWriteArrayList<RecordedTouch>()
    val mediaCommands = CopyOnWriteArrayList<Pair<MediaControlCommand, Map<Any, Any?>>>()
    val siriAudioPackets = CopyOnWriteArrayList<RecordedSiriAudio>()
    val launchedApps = CopyOnWriteArrayList<String>()

    @Volatile
    var rtiText: String = "Initial Search"
    private val rtiSessionUuid = "0123456789abcdef".encodeToByteArray()

    @Volatile
    var powerState: SystemStatus = SystemStatus.Awake

    var installedApps: Map<String, String> = linkedMapOf(
        "com.apple.TVWatchList" to "Apple TV",
        "com.netflix.Netflix" to "Netflix",
        "com.google.ios.youtube" to "YouTube",
        "com.disney.disneyplus" to "Disney+",
        "com.hulu.plus" to "Hulu",
    )

    fun start() {
        val ss = ServerSocket(bindPort, 8, InetAddress.getByName("127.0.0.1"))
        serverSocket = ss
        running = true
        executor.submit {
            while (running) {
                val client = try {
                    ss.accept()
                } catch (_: Exception) {
                    break
                }
                executor.submit { handleClient(client) }
            }
        }
    }

    private fun handleClient(socket: Socket) {
        val codec = CompanionFrameCodec()
        var pairSetupStep = 0
        socket.use { s ->
            val input = BufferedInputStream(s.getInputStream())
            val output = BufferedOutputStream(s.getOutputStream())
            while (running) {
                val frame = try {
                    codec.readFrame(input)
                } catch (_: Exception) {
                    break
                }
                @Suppress("UNCHECKED_CAST")
                val msg = OpackCodec.unpack(frame.payload).first as? Map<Any, Any?> ?: continue
                when (frame.type) {
                    CompanionFrameType.PS_Start -> {
                        pairSetupStep = 1
                        val pd = msg["_pd"] as ByteArray
                        val m2 = auth.handlePairSetupM1(pd)
                        codec.writeFrame(output, CompanionFrameType.PS_Next, OpackCodec.pack(mapOf("_pd" to m2)))
                    }
                    CompanionFrameType.PS_Next -> {
                        val pd = msg["_pd"] as ByteArray
                        val seq = Tlv8Codec.read(pd)[TlvTag.SeqNo]?.firstOrNull()?.toInt() ?: 0
                        val reply = when {
                            seq == 3 || pairSetupStep == 1 -> {
                                pairSetupStep = 3
                                auth.handlePairSetupM3(pd)
                            }
                            else -> {
                                pairSetupStep = 5
                                auth.handlePairSetupM5(pd)
                            }
                        }
                        codec.writeFrame(output, CompanionFrameType.PS_Next, OpackCodec.pack(mapOf("_pd" to reply)))
                    }
                    CompanionFrameType.PV_Start -> {
                        val pd = msg["_pd"] as ByteArray
                        val m2 = auth.handlePairVerifyM1(pd)
                        codec.writeFrame(output, CompanionFrameType.PV_Next, OpackCodec.pack(mapOf("_pd" to m2)))
                    }
                    CompanionFrameType.PV_Next -> {
                        val pd = msg["_pd"] as ByteArray
                        val m4 = auth.handlePairVerifyM3(pd)
                        codec.writeFrame(output, CompanionFrameType.PV_Next, OpackCodec.pack(mapOf("_pd" to m4)))
                        if (Tlv8Codec.errorCode(Tlv8Codec.read(m4)) == null) {
                            val keys = auth.deriveTransportKeys()
                            codec.enableEncryption(keys.serverToClientKey, keys.clientToServerKey)
                        }
                    }
                    CompanionFrameType.E_OPACK,
                    CompanionFrameType.U_OPACK,
                    -> handleOpackMessage(msg, output, codec)
                    else -> Unit
                }
            }
        }
    }

    private fun handleOpackMessage(msg: Map<Any, Any?>, output: BufferedOutputStream, codec: CompanionFrameCodec) {
        val id = msg["_i"] as? String ?: return
        val xid = (msg["_x"] as? Number)?.toLong() ?: 0L
        val msgType = (msg["_t"] as? Number)?.toInt() ?: 0
        @Suppress("UNCHECKED_CAST")
        val content = msg["_c"] as? Map<Any, Any?> ?: emptyMap()
        receivedIdentifiers.add(id)

        val responseContent: Map<Any, Any?> = when (id) {
            "_sessionStart" -> linkedMapOf("_sid" to 0x123456L)
            "_hidC" -> {
                val cmd = HidCommand.fromCode((content["_hidC"] as? Number)?.toInt() ?: -1)
                val down = (content["_hBtS"] as? Number)?.toInt() == 1
                if (cmd != null) {
                    hidCommands.add(cmd to down)
                    if (!down && cmd == HidCommand.Sleep) powerState = SystemStatus.Asleep
                    if (!down && cmd == HidCommand.Wake) powerState = SystemStatus.Awake
                }
                emptyMap()
            }
            "_hidT" -> {
                val x = (content["_cx"] as? Number)?.toInt() ?: 0
                val y = (content["_cy"] as? Number)?.toInt() ?: 0
                val act = TouchAction.fromCode((content["_tPh"] as? Number)?.toInt() ?: -1) ?: TouchAction.Press
                touchEvents.add(RecordedTouch(x, y, act))
                emptyMap()
            }
            "_mcc" -> {
                val mcc = MediaControlCommand.fromCode((content["_mcc"] as? Number)?.toInt() ?: -1)
                if (mcc != null) mediaCommands.add(mcc to content)
                emptyMap()
            }
            "_tiStart" -> linkedMapOf(
                "_tiD" to BinaryPlistRti.buildSessionStatePayload(rtiSessionUuid, rtiText),
            )
            "_tiC" -> {
                val tiData = content["_tiD"] as? ByteArray
                if (tiData != null) {
                    val op = BinaryPlistRti.parseTextOperations(tiData)
                    if (op.textToAssert != null) rtiText = op.textToAssert
                    if (op.insertionText != null) rtiText += op.insertionText
                }
                emptyMap()
            }
            "_siA" -> {
                val raw = content[3L] as? ByteArray ?: ByteArray(0)
                val rms = (content[4L] as? Number)?.toDouble() ?: 0.0
                @Suppress("UNCHECKED_CAST")
                val frames = (content[5L] as? List<Map<Any, Any?>>).orEmpty()
                val sizes = frames.mapNotNull { (it[1L] as? Number)?.toInt() }
                siriAudioPackets.add(RecordedSiriAudio(raw, rms, sizes))
                emptyMap()
            }
            "FetchAttentionState" -> linkedMapOf("state" to powerState.code.toLong())
            "FetchLaunchableApplicationsEvent" -> installedApps.toMap()
            "_launchApp" -> {
                (content["_bundleID"] as? String)?.let { launchedApps.add(it) }
                emptyMap()
            }
            else -> emptyMap()
        }

        if (msgType == 2) { // Request -> send Response
            val reply = linkedMapOf<Any, Any?>(
                "_t" to 3L,
                "_x" to xid,
                "_c" to responseContent,
            )
            codec.writeFrame(output, CompanionFrameType.E_OPACK, OpackCodec.pack(reply))
        }
    }

    override fun close() {
        running = false
        try {
            serverSocket?.close()
        } catch (_: Exception) {
        }
        executor.shutdownNow()
    }
}

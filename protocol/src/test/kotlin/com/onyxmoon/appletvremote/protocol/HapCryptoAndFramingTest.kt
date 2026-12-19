package com.onyxmoon.appletvremote.protocol

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream

class HapCryptoAndFramingTest {
    @Test
    fun srpPairSetupAndPairVerifySucceedWithMatchingPinAndFailOnWrongPin() {
        val server = HapServerAuth("4829", "atv-test-id".encodeToByteArray())
        val client = HapClientAuth()

        // Pair-Setup M1 -> M2 -> M3 -> M4 -> M5 -> M6
        val m1 = client.createPairSetupM1()
        val m2 = server.handlePairSetupM1(m1)
        val m3 = client.handlePairSetupM2AndCreateM3(m2, pin = "4829")
        val m4 = server.handlePairSetupM3(m3)
        val m5 = client.handlePairSetupM4AndCreateM5(m4, displayName = "Pixel 9 Pro")
        val m6 = server.handlePairSetupM5(m5)
        val creds = client.handlePairSetupM6(m6)

        assertEquals("atv-test-id", creds.atvId.decodeToString())
        assertEquals(32, creds.atvLtpk.size)
        assertEquals(32, creds.clientLtsk.size)

        // Wrong PIN must fail authentication on M3/M4
        val badServer = HapServerAuth("4829", "atv-test-id".encodeToByteArray())
        val badClient = HapClientAuth()
        val bm2 = badServer.handlePairSetupM1(badClient.createPairSetupM1())
        val bm3 = badClient.handlePairSetupM2AndCreateM3(bm2, pin = "0000")
        assertThrows(HapAuthenticationException::class.java) {
            val bm4 = badServer.handlePairSetupM3(bm3)
            badClient.handlePairSetupM4AndCreateM5(bm4, displayName = "Pixel 9 Pro")
        }

        // Pair-Verify M1 -> M2 -> M3 -> M4 derives identical transport keys
        val pvClient = HapPairVerifyClient(creds)
        val pvM1 = pvClient.createM1()
        val pvM2 = server.handlePairVerifyM1(pvM1)
        val pvM3 = pvClient.handleM2AndCreateM3(pvM2)
        val pvM4 = server.handlePairVerifyM3(pvM3)
        val clientKeys = pvClient.finishM4(pvM4)
        val serverKeys = server.deriveTransportKeys()

        assertArrayEquals(clientKeys.clientToServerKey, serverKeys.clientToServerKey)
        assertArrayEquals(clientKeys.serverToClientKey, serverKeys.serverToClientKey)
    }

    @Test
    fun companionFramingEncryptsDecryptsWithAadAndRejectsTampering() {
        val kOut = ByteArray(32) { (it + 1).toByte() }
        val kIn = ByteArray(32) { (it + 65).toByte() }

        val wire = ByteArrayOutputStream()
        val sender = CompanionFrameCodec().apply { enableEncryption(kOut, kIn) }
        val receiver = CompanionFrameCodec().apply { enableEncryption(kIn, kOut) }

        val plain1 = OpackCodec.pack(mapOf("_i" to "_hidC", "_t" to 2L))
        val plain2 = OpackCodec.pack(mapOf("_i" to "_siA", "_t" to 1L))
        sender.writeFrame(wire, CompanionFrameType.E_OPACK, plain1)
        sender.writeFrame(wire, CompanionFrameType.E_OPACK, plain2)

        val bytes = wire.toByteArray()
        val input = ByteArrayInputStream(bytes)
        val f1 = receiver.readFrame(input)
        val f2 = receiver.readFrame(input)
        assertEquals(CompanionFrameType.E_OPACK, f1.type)
        assertArrayEquals(plain1, f1.payload)
        assertArrayEquals(plain2, f2.payload)

        // Tamper 1 byte of frame header (AAD) -> Poly1305 verification MUST fail
        val tampered = bytes.copyOf()
        tampered[0] = CompanionFrameType.U_OPACK.code.toByte()
        val freshReceiver = CompanionFrameCodec().apply { enableEncryption(kIn, kOut) }
        assertThrows(Exception::class.java) {
            freshReceiver.readFrame(ByteArrayInputStream(tampered))
        }
    }
}

package com.onyxmoon.appletvremote.protocol

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class BinaryPlistRtiTest {
    @Test
    fun buildsAndParsesRtiInsertAndClearTextPayloads() {
        val uuidBytes = ByteArray(16) { (it + 1).toByte() }
        val insertPlist = BinaryPlistRti.buildInsertTextPayload(uuidBytes, "Dune Part Two")
        // Must be Apple binary plist ("bplist00")
        assertTrue(insertPlist.sliceArray(0 until 8).decodeToString() == "bplist00")

        val parsedInsert = BinaryPlistRti.parseTextOperations(insertPlist)
        assertArrayEquals(uuidBytes, parsedInsert.sessionUuid)
        assertEquals("Dune Part Two", parsedInsert.insertionText)
        assertEquals(null, parsedInsert.textToAssert)

        val clearPlist = BinaryPlistRti.buildClearTextPayload(uuidBytes)
        val parsedClear = BinaryPlistRti.parseTextOperations(clearPlist)
        assertArrayEquals(uuidBytes, parsedClear.sessionUuid)
        assertEquals("", parsedClear.textToAssert)

        val sessionPlist = BinaryPlistRti.buildSessionStatePayload(uuidBytes, "Existing query")
        val session = BinaryPlistRti.parseSessionState(sessionPlist)
        assertArrayEquals(uuidBytes, session.sessionUuid)
        assertEquals("Existing query", session.currentText)
    }
}

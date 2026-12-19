package com.onyxmoon.appletvremote.data

import com.onyxmoon.appletvremote.protocol.HapCredentials

interface CredentialStore {
    fun save(deviceId: String, credentials: HapCredentials)
    fun load(deviceId: String): HapCredentials?
    fun remove(deviceId: String)
    fun pairedDeviceIds(): Set<String>
}

class InMemoryCredentialStore : CredentialStore {
    private val map = linkedMapOf<String, HapCredentials>()
    override fun save(deviceId: String, credentials: HapCredentials) { map[deviceId] = credentials }
    override fun load(deviceId: String): HapCredentials? = map[deviceId]
    override fun remove(deviceId: String) { map.remove(deviceId) }
    override fun pairedDeviceIds(): Set<String> = map.keys.toSet()
}

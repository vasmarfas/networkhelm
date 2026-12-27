package com.vasmarfas.networkhelm.app

import eu.anifantakis.lib.ksafe.KSafe
import eu.anifantakis.lib.ksafe.KSafeProtectionInfo

internal const val MODEL_PROFILES = "assistant-profiles-v1"
internal const val PLAN_SECRETS = "assistant-oauth/"

interface Secrets {
    val protection: KSafeProtectionInfo? get() = null

    suspend fun get(key: String): String?

    suspend fun put(key: String, value: String)

    suspend fun delete(key: String)
}

class MemorySecrets : Secrets {
    private val values = HashMap<String, String>()

    override suspend fun get(key: String) = values[key]

    override suspend fun put(key: String, value: String) {
        values[key] = value
    }

    override suspend fun delete(key: String) {
        values.remove(key)
    }
}

class KSafeSecrets(private val store: KSafe) : Secrets {
    override val protection: KSafeProtectionInfo get() = store.protectionInfo

    override suspend fun get(key: String) = store.secret(key)

    override suspend fun put(key: String, value: String) = store.put(key, value)

    override suspend fun delete(key: String) = store.delete(key)
}

// KSafe gives the same null for a value it never had and for one it cannot decrypt, as behind a locked keyring: the second taken for
// the first would leave the store with the next save of its router
internal suspend fun KSafe.secret(key: String): String? {
    val value = get<String?>(key, null)
    check(value != null || getKeyInfo(key) == null) { "the protected store of this device is locked or its key is on another computer: unlock it and start the app again" }
    return value
}

fun passwordKey(address: String, user: String) = "password/$address/$user"

fun sshKeyKey(address: String, user: String) = "ssh-key/$address/$user"

fun sshPassphraseKey(address: String, user: String) = "ssh-passphrase/$address/$user"

fun snmpPrivacyKey(address: String, user: String) = "snmp-privacy/$address/$user"

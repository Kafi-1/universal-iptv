package com.universal.iptv.core.vault

/**
 * Secret storage for provider credentials (Xtream passwords, portal MACs,
 * API keys, local playlist contents). Secrets never enter the SQL database
 * and are never logged.
 */
interface CredentialVault {
    fun put(key: String, value: String)
    fun get(key: String): String?
    fun remove(key: String)
    fun clear()
}

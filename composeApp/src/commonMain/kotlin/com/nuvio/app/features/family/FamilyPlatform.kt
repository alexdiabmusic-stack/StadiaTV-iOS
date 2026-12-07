package com.nuvio.app.features.family

/**
 * Protected storage for this device's household credentials (device id and secret), the offline PIN verifier and the last
 * synced family state. The Keychain on iOS (this device only, never backed up), Keystore-encrypted storage on Android. Parent
 * session tokens are never written anywhere: they live in memory for their 10 minutes.
 */
internal expect object FamilySecureStore {
    fun read(key: String): String?
    fun write(key: String, value: String?)
}

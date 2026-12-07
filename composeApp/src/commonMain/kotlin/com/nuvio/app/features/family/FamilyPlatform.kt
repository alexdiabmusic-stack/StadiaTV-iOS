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

/**
 * Whether the system may start picture in picture by itself when the app goes to the background (iOS does this for the
 * playing video). Turned off while a profile whose rules forbid picture in picture is playing.
 */
internal expect fun familySetAutomaticPictureInPicture(allowed: Boolean)

/**
 * Tells the native tab bar (iOS) which tabs the active profile's rules hide, by their Kotlin names. Android draws its bars in
 * Compose, which reads [FamilyTabs.hidden] directly, so there this does nothing.
 */
internal expect fun familyPublishHiddenTabs(names: List<String>)

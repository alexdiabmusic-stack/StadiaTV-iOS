package com.nuvio.app.features.family

import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.alloc
import kotlinx.cinterop.get
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.ptr
import kotlinx.cinterop.refTo
import kotlinx.cinterop.reinterpret
import kotlinx.cinterop.value
import platform.CoreFoundation.*
import platform.Security.*

@OptIn(ExperimentalForeignApi::class)
internal actual object FamilySecureStore {
    actual fun read(key: String): String? = query(key) { query ->
        CFDictionarySetValue(query, kSecReturnData, kCFBooleanTrue)
        CFDictionarySetValue(query, kSecMatchLimit, kSecMatchLimitOne)
        memScoped {
            val result = alloc<CFTypeRefVar>()
            val status = SecItemCopyMatching(query, result.ptr)
            if (status == errSecItemNotFound) return@memScoped null
            check(status == errSecSuccess) { "Unable to read the family settings (OSStatus $status)" }
            val data: CFDataRef = result.value?.reinterpret() ?: return@memScoped null
            try {
                val bytes = CFDataGetBytePtr(data) ?: return@memScoped null
                ByteArray(CFDataGetLength(data).toInt()) { bytes[it].toByte() }.decodeToString()
            } finally {
                CFRelease(data)
            }
        }
    }

    actual fun write(key: String, value: String?) = query(key) { query ->
        if (value == null) {
            val status = SecItemDelete(query)
            check(status == errSecSuccess || status == errSecItemNotFound) { "Unable to remove the family settings (OSStatus $status)" }
        } else {
            val bytes = value.encodeToByteArray().toUByteArray()
            require(bytes.isNotEmpty())
            val data = CFDataCreate(null, bytes.refTo(0), bytes.size.toLong()) ?: error("Unable to encode the family settings")
            val attributes = dictionary()
            try {
                CFDictionarySetValue(attributes, kSecValueData, data)
                val update = SecItemUpdate(query, attributes)
                if (update == errSecItemNotFound) {
                    CFDictionarySetValue(query, kSecValueData, data)
                    // Stays on this device: never part of a backup or another device's Keychain. Readable after the first unlock so a
                    // background sync can sign in.
                    CFDictionarySetValue(query, kSecAttrAccessible, kSecAttrAccessibleAfterFirstUnlockThisDeviceOnly)
                    val added = SecItemAdd(query, null)
                    check(added == errSecSuccess) { "Unable to save the family settings (OSStatus $added)" }
                } else {
                    check(update == errSecSuccess) { "Unable to update the family settings (OSStatus $update)" }
                }
            } finally {
                CFRelease(attributes)
                CFRelease(data)
            }
        }
    }

    private fun dictionary(): CFMutableDictionaryRef =
        CFDictionaryCreateMutable(null, 0L, kCFTypeDictionaryKeyCallBacks.ptr, kCFTypeDictionaryValueCallBacks.ptr) ?: error("Unable to create the Keychain query")

    private inline fun <T> query(key: String, block: (CFMutableDictionaryRef) -> T): T {
        val service = CFStringCreateWithCString(null, "com.nuvio.media.family", kCFStringEncodingUTF8) ?: error("Unable to encode the Keychain service")
        val account = CFStringCreateWithCString(null, "family.$key", kCFStringEncodingUTF8) ?: error("Unable to encode the Keychain account")
        val query = dictionary()
        try {
            CFDictionarySetValue(query, kSecClass, kSecClassGenericPassword)
            CFDictionarySetValue(query, kSecAttrService, service)
            CFDictionarySetValue(query, kSecAttrAccount, account)
            return block(query)
        } finally {
            CFRelease(query); CFRelease(account); CFRelease(service)
        }
    }
}


/** Read by the Swift picture-in-picture controller, which watches for changes (`PlayerPictureInPictureController`). */
internal actual fun familySetAutomaticPictureInPicture(allowed: Boolean) {
    platform.Foundation.NSUserDefaults.standardUserDefaults.setBool(allowed, forKey = "bannertv_family_auto_pip_allowed")
}

internal actual fun familyPublishHiddenTabs(names: List<String>) {
    val defaults = platform.Foundation.NSUserDefaults.standardUserDefaults
    val value = names.sorted().joinToString(",")
    if (defaults.stringForKey("BannerFamilyHiddenTabs") == value) return
    defaults.setObject(value, forKey = "BannerFamilyHiddenTabs")
    platform.Foundation.NSNotificationCenter.defaultCenter.postNotificationName("BannerFamilyHiddenTabsDidChange", `object` = null)
}

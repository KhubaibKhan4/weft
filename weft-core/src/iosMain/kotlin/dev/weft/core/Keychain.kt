@file:OptIn(ExperimentalForeignApi::class, BetaInteropApi::class)

package dev.weft.core

import kotlinx.cinterop.*
import platform.CoreFoundation.*
import platform.Foundation.*
import platform.Security.*

/**
 * Storage in the iPhone's keychain. Values can be read after the first unlock and never leave this device. The keychain outlives an uninstall, so
 * clear it on the first launch if a new installation should start signed out.
 */
public class KeychainStorage(private val service: String = "dev.weft") : Storage {
    private fun <T> query(key: String, vararg more: Pair<CFStringRef?, CFTypeRef?>, work: (CFDictionaryRef?) -> T): T {
        val name = CFBridgingRetain(service); val account = CFBridgingRetain(key)
        val all = CFDictionaryCreateMutable(null, 0, kCFTypeDictionaryKeyCallBacks.ptr, kCFTypeDictionaryValueCallBacks.ptr)
        try {
            CFDictionaryAddValue(all, kSecClass, kSecClassGenericPassword); CFDictionaryAddValue(all, kSecAttrService, name); CFDictionaryAddValue(all, kSecAttrAccount, account)
            more.forEach { (k, v) -> CFDictionaryAddValue(all, k, v) }; return work(all)
        } finally { CFRelease(all); CFBridgingRelease(name); CFBridgingRelease(account) }
    }
    override suspend fun read(key: String): String? = memScoped {
        val found = alloc<CFTypeRefVar>()
        val status = query(key, kSecReturnData to kCFBooleanTrue, kSecMatchLimit to kSecMatchLimitOne) { SecItemCopyMatching(it, found.ptr) }
        if (status == errSecItemNotFound) null else if (status != errSecSuccess) throw WeftException("The keychain answered $status")
        else (CFBridgingRelease(found.value) as? NSData)?.let { NSString.create(it, NSUTF8StringEncoding) as String? }
    }
    override suspend fun write(key: String, value: String?) {
        val gone = query(key) { SecItemDelete(it) }; if (gone != errSecSuccess && gone != errSecItemNotFound) throw WeftException("The keychain answered $gone")
        if (value == null) return
        val data = CFBridgingRetain((value as NSString).dataUsingEncoding(NSUTF8StringEncoding))
        try { val status = query(key, kSecValueData to data, kSecAttrAccessible to kSecAttrAccessibleAfterFirstUnlockThisDeviceOnly) { SecItemAdd(it, null) }; if (status != errSecSuccess) throw WeftException("The keychain answered $status") } finally { CFBridgingRelease(data) }
    }
}

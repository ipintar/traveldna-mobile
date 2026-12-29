@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)
package com.traveldna.app.auth

import kotlinx.cinterop.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import platform.CoreFoundation.*
import platform.Security.*

class IosSessionStorage(private val projectUrl: String) : SessionStorage {
    // Values remain owned by this scope until the Security call returns; no ObjC bridging of CF pointer keys.
    private fun <T> query(action: (CFMutableDictionaryRef) -> T): T {
        val dictionary = checkNotNull(CFDictionaryCreateMutable(null, 0, null, null))
        val service = checkNotNull(CFStringCreateWithCString(null, "com.traveldna.auth", kCFStringEncodingUTF8))
        val account = checkNotNull(CFStringCreateWithCString(null, projectUrl.trimEnd('/'), kCFStringEncodingUTF8))
        return try {
            CFDictionaryAddValue(dictionary, kSecClass, kSecClassGenericPassword)
            CFDictionaryAddValue(dictionary, kSecAttrService, service)
            CFDictionaryAddValue(dictionary, kSecAttrAccount, account)
            action(dictionary)
        } finally { CFRelease(dictionary); CFRelease(service); CFRelease(account) }
    }

    override suspend fun read(): String? = withContext(Dispatchers.IO) {
        query { dictionary ->
            CFDictionaryAddValue(dictionary, kSecReturnData, kCFBooleanTrue)
            CFDictionaryAddValue(dictionary, kSecMatchLimit, kSecMatchLimitOne)
            memScoped {
                val result = alloc<CFTypeRefVar>()
                val status = SecItemCopyMatching(dictionary, result.ptr)
                if (status == errSecItemNotFound) return@memScoped null
                check(status == errSecSuccess) { "Could not read the secure session" }
                val data = result.value as CFDataRef
                try {
                    val length = CFDataGetLength(data).toInt()
                    check(length in 1..65536)
                    CFDataGetBytePtr(data)?.reinterpret<ByteVar>()?.readBytes(length)?.decodeToString()
                } finally { CFRelease(data) }
            }
        }
    }

    override suspend fun write(value: String) = withContext(Dispatchers.IO) {
        val bytes = value.encodeToByteArray()
        require(bytes.size in 1..65536)
        bytes.usePinned { pinned ->
            val data = checkNotNull(CFDataCreate(null, pinned.addressOf(0).reinterpret<UByteVar>(), bytes.size.toLong()))
            val attributes = checkNotNull(CFDictionaryCreateMutable(null, 0, null, null))
            try {
                CFDictionaryAddValue(attributes, kSecValueData, data)
                query { key ->
                    val status = SecItemUpdate(key, attributes)
                    if (status == errSecItemNotFound) {
                        CFDictionaryAddValue(key, kSecValueData, data)
                        CFDictionaryAddValue(key, kSecAttrAccessible, kSecAttrAccessibleAfterFirstUnlockThisDeviceOnly)
                        check(SecItemAdd(key, null) == errSecSuccess) { "Could not save the secure session" }
                    } else check(status == errSecSuccess) { "Could not save the secure session" }
                }
            } finally { CFRelease(attributes); CFRelease(data) }
        }
    }

    override suspend fun clear() = withContext(Dispatchers.IO) {
        query {
            val status = SecItemDelete(it)
            check(status == errSecSuccess || status == errSecItemNotFound) { "Could not clear the secure session" }
        }
    }
}

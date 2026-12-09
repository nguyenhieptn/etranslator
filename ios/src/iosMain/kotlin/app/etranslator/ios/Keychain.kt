@file:OptIn(ExperimentalForeignApi::class, ExperimentalUnsignedTypes::class)

package app.etranslator.ios

import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.alloc
import kotlinx.cinterop.convert
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.ptr
import kotlinx.cinterop.readBytes
import kotlinx.cinterop.reinterpret
import kotlinx.cinterop.usePinned
import kotlinx.cinterop.value
import platform.CoreFoundation.CFDataCreate
import platform.CoreFoundation.CFDataGetBytePtr
import platform.CoreFoundation.CFDataGetLength
import platform.CoreFoundation.CFDataRef
import platform.CoreFoundation.CFDictionaryAddValue
import platform.CoreFoundation.CFDictionaryCreateMutable
import platform.CoreFoundation.CFMutableDictionaryRef
import platform.CoreFoundation.CFRelease
import platform.CoreFoundation.CFStringCreateWithCString
import platform.CoreFoundation.CFTypeRef
import platform.CoreFoundation.CFTypeRefVar
import platform.CoreFoundation.kCFBooleanTrue
import platform.CoreFoundation.kCFStringEncodingUTF8
import platform.CoreFoundation.kCFTypeDictionaryKeyCallBacks
import platform.CoreFoundation.kCFTypeDictionaryValueCallBacks
import platform.Security.SecItemAdd
import platform.Security.SecItemCopyMatching
import platform.Security.SecItemDelete
import platform.Security.errSecItemNotFound
import platform.Security.errSecSuccess
import platform.Security.kSecAttrAccessible
import platform.Security.kSecAttrAccessibleAfterFirstUnlockThisDeviceOnly
import platform.Security.kSecAttrAccount
import platform.Security.kSecAttrService
import platform.Security.kSecClass
import platform.Security.kSecClassGenericPassword
import platform.Security.kSecMatchLimit
import platform.Security.kSecMatchLimitOne
import platform.Security.kSecReturnData
import platform.Security.kSecValueData

/**
 * Token thiết bị của tài khoản expanda lưu trong Keychain của iOS (tương đương Android Keystore), chỉ trên máy này.
 * Truy vấn dựng bằng CFDictionary thuần: qua NSMutableDictionary thì SecItemCopyMatching trả -50 (errSecParam),
 * nhiều khả năng vì Kotlin/Native đổi giá trị true thành KotlinBoolean chứ không phải CFBoolean.
 */
object Keychain {
    private const val SERVICE = "app.etranslator"
    private const val ACCOUNT = "device-token"

    /** Lý do lần đọc/ghi gần nhất thất bại (ghi nhật ký được: không chứa key). */
    var lastProblem = ""
        private set

    fun load(): String? = memScoped {
        val result = alloc<CFTypeRefVar>()
        val status = withQuery(kSecReturnData to kCFBooleanTrue, kSecMatchLimit to kSecMatchLimitOne) {
            SecItemCopyMatching(it, result.ptr)
        }
        if (status != errSecSuccess) {
            lastProblem = if (status == errSecItemNotFound) "not found" else "SecItemCopyMatching status $status"
            return null
        }
        val data: CFDataRef = result.value?.reinterpret() ?: return null
        val bytes = CFDataGetBytePtr(data)?.readBytes(CFDataGetLength(data).toInt())
        CFRelease(data)
        val text = bytes?.decodeToString()?.trim()
        lastProblem = if (text.isNullOrEmpty()) "empty" else ""
        text?.takeIf { it.isNotEmpty() }
    }

    fun save(key: String): Boolean {
        delete()
        val bytes = key.trim().encodeToByteArray().asUByteArray()
        val data = bytes.usePinned { CFDataCreate(null, it.addressOf(0), bytes.size.convert()) }
        val status = withQuery(
            kSecValueData to data,
            kSecAttrAccessible to kSecAttrAccessibleAfterFirstUnlockThisDeviceOnly,
        ) { SecItemAdd(it, null) }
        CFRelease(data)
        lastProblem = if (status == errSecSuccess) "" else "SecItemAdd status $status"
        return status == errSecSuccess
    }

    fun delete() {
        withQuery { SecItemDelete(it) }
    }

    /** Truy vấn cơ bản (lớp, dịch vụ, tài khoản) cộng [extra]; giải phóng sau khi gọi [block]. */
    private inline fun <T> withQuery(vararg extra: Pair<CFTypeRef?, CFTypeRef?>, block: (CFMutableDictionaryRef?) -> T): T {
        val dict = CFDictionaryCreateMutable(null, 0, kCFTypeDictionaryKeyCallBacks.ptr, kCFTypeDictionaryValueCallBacks.ptr)
        val service = CFStringCreateWithCString(null, SERVICE, kCFStringEncodingUTF8)
        val account = CFStringCreateWithCString(null, ACCOUNT, kCFStringEncodingUTF8)
        try {
            CFDictionaryAddValue(dict, kSecClass, kSecClassGenericPassword)
            CFDictionaryAddValue(dict, kSecAttrService, service)
            CFDictionaryAddValue(dict, kSecAttrAccount, account)
            extra.forEach { (k, v) -> CFDictionaryAddValue(dict, k, v) }
            return block(dict)
        } finally {
            CFRelease(service)
            CFRelease(account)
            CFRelease(dict)
        }
    }
}

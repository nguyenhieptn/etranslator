@file:OptIn(ExperimentalForeignApi::class, BetaInteropApi::class)

package app.etranslator.ios

import app.etranslator.account.Account
import app.etranslator.account.AccountApi
import app.etranslator.account.KtorCall
import app.etranslator.account.SERVER_URL
import app.etranslator.account.SecretStore
import app.etranslator.data.GlossaryStore
import app.etranslator.data.KeyValue
import app.etranslator.data.SettingsStore
import app.etranslator.platform.Log
import kotlinx.cinterop.BetaInteropApi
import kotlinx.cinterop.ExperimentalForeignApi
import platform.Foundation.NSDocumentDirectory
import platform.Foundation.NSFileManager
import platform.Foundation.NSProcessInfo
import platform.Foundation.NSString
import platform.Foundation.NSURL
import platform.Foundation.NSUTF8StringEncoding
import platform.Foundation.NSUserDefaults
import platform.Foundation.NSUserDomainMask
import platform.Foundation.create
import platform.Foundation.stringWithContentsOfFile
import platform.Foundation.writeToFile
import platform.UIKit.UIDevice

/** Nơi lưu của các lớp dùng chung (shared) trên iOS: NSUserDefaults, Keychain, Documents/glossary.json. */
class DefaultsKeyValue : KeyValue {
    private val prefs = NSUserDefaults.standardUserDefaults
    override fun string(key: String): String? = prefs.stringForKey(key)
    override fun bool(key: String): Boolean? = if (prefs.objectForKey(key) != null) prefs.boolForKey(key) else null
    override fun put(key: String, value: String?) =
        if (value == null) prefs.removeObjectForKey(key) else prefs.setObject(value, forKey = key)
    override fun put(key: String, value: Boolean) = prefs.setBool(value, forKey = key)
}

fun iosSettings() = SettingsStore(DefaultsKeyValue())

fun iosGlossary(): GlossaryStore {
    val dir = NSFileManager.defaultManager.URLsForDirectory(NSDocumentDirectory, NSUserDomainMask).first() as NSURL
    val path = "${dir.path}/glossary.json"
    return GlossaryStore(
        read = { NSString.stringWithContentsOfFile(path, encoding = NSUTF8StringEncoding, error = null) },
        write = {
            if (!NSString.create(string = it).writeToFile(path, atomically = true, encoding = NSUTF8StringEncoding, error = null)) {
                Log.log("glossary", "save failed")
            }
        },
    )
}

/** Chỉ trên Simulator: SIMCTL_CHILD_EXPANDA_SERVER=http://localhost:... để thử với máy chủ chạy trên máy Mac. */
private fun testServer(): String? = NSProcessInfo.processInfo.environment.let { env ->
    if (env["SIMULATOR_UDID"] != null) env["EXPANDA_SERVER"] as? String else null
}

/** Tài khoản expanda (cùng máy chủ với Android): token thiết bị trong Keychain, phần còn lại trong NSUserDefaults. */
fun iosAccount() = Account(
    api = AccountApi(KtorCall(), testServer() ?: SERVER_URL),
    kv = DefaultsKeyValue(),
    token = object : SecretStore {
        override fun load() = Keychain.load()
        override fun save(secret: String) {
            if (!Keychain.save(secret)) Log.log("account", "keychain: ${Keychain.lastProblem}")
        }
        override fun delete() = Keychain.delete()
    },
    device = "Apple ${UIDevice.currentDevice.model} iOS ${UIDevice.currentDevice.systemVersion}".take(80),
)

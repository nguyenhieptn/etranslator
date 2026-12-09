package app.etranslator.platform

import platform.Foundation.NSRecursiveLock

actual class Lock actual constructor() {
    private val l = NSRecursiveLock()
    actual fun lock() = l.lock()
    actual fun unlock() = l.unlock()
}

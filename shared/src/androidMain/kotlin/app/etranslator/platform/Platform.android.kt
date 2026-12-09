package app.etranslator.platform

import java.util.concurrent.locks.ReentrantLock

actual class Lock actual constructor() {
    private val l = ReentrantLock()
    actual fun lock() = l.lock()
    actual fun unlock() = l.unlock()
}

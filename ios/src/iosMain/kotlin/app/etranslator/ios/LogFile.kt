package app.etranslator.ios

import kotlinx.cinterop.BetaInteropApi
import kotlinx.cinterop.ExperimentalForeignApi
import platform.Foundation.NSDate
import platform.Foundation.NSDateFormatter
import platform.Foundation.NSDocumentDirectory
import platform.Foundation.NSFileHandle
import platform.Foundation.NSFileManager
import platform.Foundation.NSString
import platform.Foundation.NSURL
import platform.Foundation.NSUTF8StringEncoding
import platform.Foundation.NSUserDomainMask
import platform.Foundation.closeFile
import platform.Foundation.create
import platform.Foundation.dataUsingEncoding
import platform.Foundation.fileHandleForWritingAtPath
import platform.Foundation.seekToEndOfFile
import platform.Foundation.writeData
import platform.darwin.dispatch_async
import platform.darwin.dispatch_queue_create

/**
 * Nhật ký sự kiện kỹ thuật: Documents/events.log (đầy 1 MB đổi thành events.1.log). Lấy về Mac: `ios/run.sh log`.
 * KHÔNG ghi nội dung câu nói/bản dịch hay key.
 */
@OptIn(ExperimentalForeignApi::class, BetaInteropApi::class)
object LogFile {
    private val queue = dispatch_queue_create("expanda.log", null)
    private val formatter = NSDateFormatter().apply { dateFormat = "yyyy-MM-dd HH:mm:ss.SSS" }
    private val dir: String by lazy {
        val url = NSFileManager.defaultManager.URLsForDirectory(NSDocumentDirectory, NSUserDomainMask).first() as NSURL
        url.path!!
    }

    fun stamp(): String = formatter.stringFromDate(NSDate())

    fun append(line: String) {
        println(line)
        dispatch_async(queue) {
            val fm = NSFileManager.defaultManager
            val path = "$dir/events.log"
            if (!fm.fileExistsAtPath(path)) fm.createFileAtPath(path, contents = null, attributes = null)
            val h = NSFileHandle.fileHandleForWritingAtPath(path) ?: return@dispatch_async
            val size = h.seekToEndOfFile()
            NSString.create(string = "$line\n").dataUsingEncoding(NSUTF8StringEncoding)?.let { h.writeData(it) }
            h.closeFile()
            if (size > 1_000_000u) {
                val old = "$dir/events.1.log"
                fm.removeItemAtPath(old, error = null)
                fm.moveItemAtPath(path, toPath = old, error = null)
            }
        }
    }
}

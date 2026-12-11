package app.etranslator.audio

import kotlin.concurrent.Volatile
import kotlin.math.sqrt

/**
 * VAD phía máy của micro (dùng chung Android + iOS): chỉ cho đi khối 100 ms khi có tiếng nói, kèm ~[PRE_ROLL_CHUNKS]
 * khối trước và [hangoverMs] sau; mỗi khi hết tiếng nói gọi [onPause] với số ms có tiếng nói trong đoạn vừa gửi.
 * [detector] != null: nhận biết giọng người (Silero); null: theo âm lượng so với ồn nền.
 * Gọi [feed] trên một luồng (luồng thu micro).
 */
class SpeechSegmenter(
    private val hangoverMs: Long,
    private val detector: ((ByteArray) -> Boolean)?,
    private val clock: () -> Long,
    private val onChunk: (ByteArray) -> Unit,
    private val onPause: (speechMs: Int) -> Unit,
    /** Báo khi bắt đầu (true) / thôi (false) gửi tiếng nói. */
    private val onActivity: (Boolean) -> Unit = {},
) {
    private val preRoll = ArrayDeque<ByteArray>()
    private var noise = 200.0
    private var lastSpeechAt = 0L
    private var speechChunks = 0
    private var sending = false

    /** Lần cuối nghe thấy tiếng nói (theo [clock], ms); 0 = chưa. */
    @Volatile var lastSpeech = 0L
        private set

    /** Một khối PCM16 mono 16 kHz (100 ms). */
    fun feed(buf: ByteArray) {
        val level = rms16(buf)
        val loud = level > maxOf(noise * 2.5, 120.0)
        val speech = detector?.invoke(buf) ?: loud
        // Nền ồn: tụt nhanh, và chỉ tăng chậm khi KHÔNG có tiếng nói (để câu dài không bị cắt).
        if (level < noise) noise = noise * 0.9 + level * 0.1
        else if (!loud) noise = noise * 0.98 + level * 0.02
        val now = clock()
        if (speech) {
            lastSpeechAt = now
            lastSpeech = now
            speechChunks++
        }
        if (now - lastSpeechAt <= hangoverMs) {
            if (!sending) onActivity(true)
            sending = true
            while (preRoll.isNotEmpty()) onChunk(preRoll.removeFirst())
            onChunk(buf)
        } else {
            if (sending) {
                sending = false
                onActivity(false)
                onPause(speechChunks * 100)
                speechChunks = 0
            }
            preRoll.addLast(buf)
            if (preRoll.size > PRE_ROLL_CHUNKS) preRoll.removeFirst()
        }
    }

    /** Bỏ phần đệm và kết thúc đoạn đang gửi mà không báo [onPause] (khi đổi chiều/micro). */
    fun clear() {
        preRoll.clear()
        if (sending) onActivity(false)
        sending = false
        speechChunks = 0
        lastSpeechAt = 0L
    }

    companion object {
        const val PRE_ROLL_CHUNKS = 6 // Silero cần ~0,3 s mới báo có tiếng nói

        /** RMS của PCM16 little-endian (thang mẫu 16 bit). */
        fun rms16(pcm: ByteArray): Double {
            val n = pcm.size / 2
            if (n == 0) return 0.0
            var sum = 0.0
            var i = 0
            while (i + 1 < pcm.size) {
                val s = ((pcm[i].toInt() and 0xff) or (pcm[i + 1].toInt() shl 8)).toShort().toDouble()
                sum += s * s
                i += 2
            }
            return sqrt(sum / n)
        }
    }
}

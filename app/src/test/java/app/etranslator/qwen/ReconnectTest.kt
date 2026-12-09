package app.etranslator.qwen

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.assertFalse
import org.junit.Test

class ReconnectTest {
    @Test
    fun firstConnectFailuresBackOffExponentiallyUpTo30s() {
        val b = Backoff()
        val waits = List(7) { b.delayAfter(healthy = false, rateLimited = false) }
        assertEquals(listOf(1_000L, 2_000L, 4_000L, 8_000L, 16_000L, 30_000L, 30_000L), waits)
    }

    @Test
    fun healthyConnectionReconnectsAtOnceThenBacksOff() {
        val b = Backoff()
        repeat(4) { b.delayAfter(healthy = false, rateLimited = false) } // đã lùi tới 16 s
        assertEquals(0L, b.delayAfter(healthy = true, rateLimited = false))
        // Nối lại ngay mà vẫn hỏng: quay về chờ 1 s, 2 s...
        assertEquals(1_000L, b.delayAfter(healthy = false, rateLimited = false))
        assertEquals(2_000L, b.delayAfter(healthy = false, rateLimited = false))
    }

    @Test
    fun rateLimitWaitsAtLeast10s() {
        val b = Backoff()
        assertEquals(10_000L, b.delayAfter(healthy = false, rateLimited = true))
        assertEquals(20_000L, b.delayAfter(healthy = false, rateLimited = true))
        assertEquals(30_000L, b.delayAfter(healthy = false, rateLimited = true))
    }

    @Test
    fun backlogKeepsNewestChunksInOrder() {
        var now = 0L
        val backlog = AudioBacklog(maxChunks = 3, maxAgeMs = 1_000, clock = { now })
        (1..5).forEach { backlog.add(byteArrayOf(it.toByte())) }
        assertEquals(listOf(3, 4, 5), backlog.drain().map { it[0].toInt() })
        assertEquals(emptyList<Int>(), backlog.drain().map { it[0].toInt() })
    }

    @Test
    fun backlogDropsStaleChunks() {
        var now = 0L
        val backlog = AudioBacklog(maxChunks = 10, maxAgeMs = 1_000, clock = { now })
        backlog.add(byteArrayOf(1))
        now = 600
        backlog.add(byteArrayOf(2))
        now = 1_500 // khối 1 đã 1,5 s tuổi, khối 2 mới 0,9 s
        assertEquals(listOf(2), backlog.drain().map { it[0].toInt() })
    }

    @Test
    fun routineClosesAreRecognizedButRateLimitIsNot() {
        assertTrue(isRoutineClose("Your session was closed because no response was generated for 900 seconds."))
        assertTrue(isRoutineClose("response_idle_timeout: Your session was closed"))
        assertTrue(isRoutineClose("COMMON_ERROR: model repeat output happened"))
        assertTrue(isRoutineClose("Response stream timeout (timeout_seconds=60, elapsed_ms=89358)"))
        assertTrue(isRoutineClose("no semantic result after merged audio exceeded 30s"))
        assertFalse(isRoutineClose("Requests rate limit exceeded, please try again later."))
        assertFalse(isRoutineClose(""))
    }
}

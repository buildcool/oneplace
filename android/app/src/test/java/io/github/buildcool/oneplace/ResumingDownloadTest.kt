package io.github.buildcool.oneplace

import io.github.buildcool.oneplace.engine.Net
import java.io.File
import java.io.IOException
import java.net.InetAddress
import java.net.ServerSocket
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.concurrent.thread
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

/** App updates over a connection that keeps dropping. */
class ResumingDownloadTest {
    private val data = ByteArray(500_000) { (it * 31 % 251).toByte() }
    private val size = data.size.toLong()
    private val file = File.createTempFile("resume", ".apk").apply { delete() }
    private val ranges = CopyOnWriteArrayList<String?>()
    private val server = ServerSocket(0, 50, InetAddress.getByName("127.0.0.1"))
    private val url = "http://127.0.0.1:${server.localPort}/app.apk"

    /** [send] says how many bytes request number n gets before the line is cut; null = no answer at all. */
    private fun serve(status: Int = 200, ranged: Boolean = true, send: (Int) -> Int?) = thread(isDaemon = true) {
        runCatching {
            while (true) server.accept().use { s ->
                val head = generateSequence(s.getInputStream().bufferedReader()::readLine).takeWhile { it.isNotEmpty() }.toList()
                val range = head.firstOrNull { it.startsWith("Range:", true) }?.substringAfter("bytes=")
                ranges += range
                val count = send(ranges.size) ?: return@use
                val from = if (ranged) range?.substringBefore('-')?.toInt() ?: 0 else 0
                val code = if (status == 200 && ranged && range != null) 206 else status
                val out = s.getOutputStream()
                out.write("HTTP/1.1 $code X\r\nContent-Length: ${data.size - from}\r\nConnection: close\r\n\r\n".toByteArray())
                out.write(data, from, minOf(count, data.size - from))
                out.flush()
            }
        }
    }

    @After
    fun close() {
        server.close()
        file.delete()
    }

    private fun get(tries: Int = 3) = Net.downloadResuming(url, file, size, tries, pauseMs = 1)

    @Test
    fun goesOnWhereItStopped() {
        serve { n -> if (n == 1) null else 100_000 }
        get()
        assertArrayEquals(data, file.readBytes())
        // distinct: Java may repeat an unanswered request by itself.
        assertEquals(listOf(null, "100000-", "200000-", "300000-", "400000-"), ranges.distinct())
    }

    @Test
    fun aLaterTryKeepsTheBytes() {
        var online = false
        serve { n -> if (n == 1) 200_000 else if (online) data.size else null }
        assertThrows(IOException::class.java) { get() }
        assertEquals(200_000L, file.length())
        online = true
        get()
        assertArrayEquals(data, file.readBytes())
        assertEquals("200000-", ranges.last())
        val asked = ranges.size
        get()
        assertEquals("a complete file is not downloaded again", asked, ranges.size)
    }

    @Test
    fun serverWithoutRangesStartsOver() {
        file.writeBytes(ByteArray(1000) { 9 })
        serve(ranged = false) { data.size }
        get()
        assertArrayEquals(data, file.readBytes())
    }

    @Test
    fun missingFileIsNotRetried() {
        serve(status = 404) { 0 }
        assertEquals("HTTP 404", assertThrows(IOException::class.java) { get() }.message)
        assertEquals(1, ranges.size)
    }
}

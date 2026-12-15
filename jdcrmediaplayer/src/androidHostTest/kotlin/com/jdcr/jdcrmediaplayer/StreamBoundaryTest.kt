package com.jdcr.jdcrmediaplayer

import com.jdcr.jdcrmediaplayer.datasource.*
import com.jdcr.jdcrmediaplayer.define.JdcrMediaMimeType
import com.jdcr.jdcrmediaplayer.util.JdcrStreamFileCache
import java.io.File
import java.util.concurrent.*
import kotlin.test.*

class StreamBoundaryTest {
    @Test fun closingEmptyStreamWakesReader() {
        val stream = JdcrAudioStreamBuffer(JdcrAudioStreamSourceFormat.BINARY)
        val executor = Executors.newSingleThreadExecutor()
        val started = CountDownLatch(1)
        try {
            val result = executor.submit<Int> {
                started.countDown()
                stream.read(ByteArray(1), 0, 1)
            }
            assertTrue(started.await(2, TimeUnit.SECONDS))
            stream.close()
            assertEquals(-1, result.get(2, TimeUnit.SECONDS))
        } finally {
            executor.shutdownNow()
        }
    }

    @Test fun overflowSignalsFailureInsteadOfPlayingTruncatedData() {
        val stream = JdcrAudioStreamBuffer(JdcrAudioStreamSourceFormat.BINARY)
        stream.append(ByteArray(16 * 1024 * 1024 + 1))
        assertFailsWith<IllegalStateException> { stream.read(ByteArray(1), 0, 1) }
    }

    @Test fun cancelledWriterDoesNotReturnOlderCachedMedia() {
        val dir = kotlin.io.path.createTempDirectory().toFile()
        try {
            val old = File(dir, "ready.mp3").apply { writeText("old") }
            val partial = File(dir, "new.tmp")
            val writer = JdcrStreamFileCache.Writer("key", JdcrMediaMimeType.Encoded.MP3, partial, old)
            writer.writeBytes(byteArrayOf(1))
            writer.cancel()
            assertNull(writer.finish())
            assertFalse(partial.exists())
            assertEquals("old", old.readText())
        } finally {
            dir.deleteRecursively()
        }
    }
}

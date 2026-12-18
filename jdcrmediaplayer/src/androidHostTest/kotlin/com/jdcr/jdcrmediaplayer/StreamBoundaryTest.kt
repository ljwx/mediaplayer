package com.jdcr.jdcrmediaplayer

import com.jdcr.jdcrmediaplayer.datasource.*
import com.jdcr.jdcrmediaplayer.define.JdcrMediaMimeType
import com.jdcr.jdcrmediaplayer.util.JdcrStreamFileCache
import com.jdcr.jdcrmediaplayer.stream.JdcrAudioStreamPlayer.StreamState
import com.jdcr.jdcrmediaplayer.stream.playPcm
import kotlinx.coroutines.runBlocking
import java.io.File
import java.util.concurrent.*
import kotlin.test.*

class StreamBoundaryTest {
    @Test fun pcmCompletionIncludesRelease() = runBlocking {
        var releases = 0
        assertSame(StreamState.Ended, playPcm({}) { releases++ })
        assertEquals(1, releases)
        val failed = playPcm({}) { error("release failed") }
        assertEquals(StreamState.Error(-1, "release failed"), failed)
        val playback = IllegalStateException("write failed")
        val both = playPcm({ throw playback }) { error("cleanup failed") }
        assertEquals(StreamState.Error(-1, "write failed"), both)
        assertEquals("cleanup failed", playback.suppressedExceptions.single().message)
    }

    @Test fun pcmCancellationAndFatalErrorsEscapeAfterRelease() = runBlocking {
        val cancel = CancellationException("stop")
        assertSame(cancel, assertFailsWith<CancellationException> {
            playPcm({ throw cancel }) { error("release failed") }
        })
        assertEquals("release failed", cancel.suppressedExceptions.single().message)
        val fatal = AssertionError("fatal")
        assertSame(fatal, assertFailsWith<AssertionError> {
            playPcm({ throw fatal }) { error("release failed") }
        })
        assertSame(fatal, assertFailsWith<AssertionError> {
            playPcm({ error("play failed") }) { throw fatal }
        })
    }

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

    @Test fun emptyWritePreservesPreviousCache() = checkUncommitted { writer ->
        assertNull(writer.finish())
    }

    @Test fun cancelledWriterDoesNotReturnOlderCachedMedia() = checkUncommitted { writer ->
        writer.writeBytes(byteArrayOf(1))
        writer.cancel()
    }

    @Test fun failedRenameRemovesPartialFile() = checkUncommitted("missing/new.mp3") { writer ->
        writer.writeBytes(byteArrayOf(1))
    }

    private fun checkUncommitted(target: String = "ready.mp3", action: (JdcrStreamFileCache.Writer) -> Unit) {
        val dir = kotlin.io.path.createTempDirectory().toFile()
        try {
            val old = File(dir, "ready.mp3").apply { writeText("old") }
            val partial = File(dir, "new.tmp")
            val writer = JdcrStreamFileCache.Writer("key", JdcrMediaMimeType.Encoded.MP3, partial, File(dir, target))
            action(writer)
            assertNull(writer.finish())
            assertFalse(partial.exists())
            assertEquals("old", old.readText())
        } finally {
            dir.deleteRecursively()
        }
    }
}

@file:OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)

package com.jdcr.jdcrmediaplayer

import com.jdcr.jdcrmediaplayer.datasource.*
import com.jdcr.jdcrmediaplayer.stream.*
import com.jdcr.jdcrmediaplayer.stream.JdcrAudioStreamPlayer.StreamState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.test.*
import kotlin.test.*

class AudioStreamTest {
    private val dispatcher = StandardTestDispatcher()
    private val outputs = mutableListOf<FakeOutput>()
    private lateinit var player: JdcrAudioStreamPlayer

    @BeforeTest fun setup() {
        Dispatchers.setMain(dispatcher)
        player = JdcrAudioStreamPlayer(JdcrStreamSpec()) { buffer, event ->
            FakeOutput(buffer, event).also(outputs::add)
        }
    }

    @AfterTest fun cleanup() {
        player.release()
        dispatcher.scheduler.runCurrent()
        Dispatchers.resetMain()
    }

    @Test fun inputBeforeOpenSurvivesUntilEnd() = runTest {
        player.append("AQID")
        player.endOfStream()
        player.play()
        player.open()
        runCurrent()
        val first = outputs.single()
        assertEquals(StreamState.Playing, player.state.value)
        assertContentEquals(byteArrayOf(1,2,3), first.buffer.take())
        assertNull(first.buffer.take())
        player.pause()
        runCurrent()
        assertEquals(StreamState.Buffering, player.state.value)
    }

    @Test fun replacedSessionCannotReportIntoNewSession() = runTest {
        player.open()
        player.open()
        runCurrent()
        assertEquals(1, outputs.first().releases)
        outputs.first().report(StreamState.Error(1, "late"))
        assertEquals(StreamState.Buffering, player.state.value)
        player.stop()
        runCurrent()
        outputs.last().report(StreamState.Playing)
        assertEquals(StreamState.Ended, player.state.value)
        player.open()
        player.release()
        player.release()
        player.open()
        runCurrent()
        assertEquals(3, outputs.size)
        assertTrue(outputs.all { it.releases == 1 })
        assertEquals(StreamState.Idle, player.state.value)
    }

    @Test fun controlAndCleanupFailureKeepOriginalErrorAndAllowReopen() = runTest {
        player.open()
        runCurrent()
        val old = outputs.single()
        val failure = IllegalStateException("play failed")
        old.controlFailure = failure
        old.failOnRelease = true
        player.play()
        runCurrent()

        assertEquals(StreamState.Error(-1, "play failed"), player.state.value)
        assertEquals("release failed", failure.suppressedExceptions.single().message)
        assertEquals(1, old.releases)
        assertNull(old.buffer.take())

        player.appendBytes(byteArrayOf(7))
        player.open()
        runCurrent()
        old.report(StreamState.Ended)
        assertEquals(StreamState.Playing, player.state.value)
        assertContentEquals(byteArrayOf(7), outputs.last().buffer.take())
        assertEquals(1, old.releases)
    }

    @Test fun releaseFailureDoesNotAllowReopening() = runTest {
        player.open()
        runCurrent()
        val output = outputs.single()
        output.failOnRelease = true
        player.release()
        runCurrent()
        val error = assertIs<StreamState.Error>(player.state.value)
        assertEquals("release failed", error.msg)
        output.report(StreamState.Playing)
        player.appendBytes(byteArrayOf(1))
        player.open()
        player.release()
        runCurrent()
        assertSame(error, player.state.value)
        assertEquals(1, outputs.size)
        assertEquals(1, output.releases)
    }

    @Test fun pcm16ReassemblesStereoAcrossUnalignedChunks() = runTest {
        val buffer = JdcrAudioStreamBuffer(JdcrAudioStreamSourceFormat.BINARY)
        val expected = ByteArray(120) { it.toByte() }
        expected.toList().chunked(3).forEach { buffer.append(it.toByteArray()) }
        buffer.streamEnd()
        val result = mutableListOf<Byte>()
        buffer.readPcmFrames(2) {
            assertEquals(0, it.size % 4)
            result.addAll(it.toList())
        }
        assertContentEquals(expected, result.toByteArray())
    }

    @Test fun pcmTailAndBadChannelCountAreErrors() = runTest {
        val buffer = JdcrAudioStreamBuffer(JdcrAudioStreamSourceFormat.BINARY)
        buffer.append(byteArrayOf(1))
        buffer.streamEnd()
        assertFailsWith<IllegalArgumentException> { buffer.readPcmFrames(3) {} }
        assertFailsWith<IllegalStateException> { buffer.readPcmFrames(1) {} }
    }

    private class FakeOutput(
        val buffer: JdcrAudioStreamBuffer,
        val report: (StreamState) -> Unit,
    ) : AudioOutput {
        var releases = 0
        var failOnRelease = false
        var controlFailure: Exception? = null
        override fun start(play: Boolean) = requestPlayback(play)
        override fun requestPlayback(play: Boolean) {
            controlFailure?.let { throw it }
            report(if (play) StreamState.Playing else StreamState.Buffering)
        }
        override fun release() {
            releases++
            check(!failOnRelease) { "release failed" }
        }
    }
}

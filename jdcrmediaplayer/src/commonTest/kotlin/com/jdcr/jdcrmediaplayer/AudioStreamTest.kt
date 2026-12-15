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
        override fun start(play: Boolean) = requestPlayback(play)
        override fun requestPlayback(play: Boolean) = report(if (play) StreamState.Playing else StreamState.Buffering)
        override fun release() { releases++ }
    }
}

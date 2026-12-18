package com.jdcr.jdcrmediaplayer

import com.jdcr.jdcrmediaplayer.datasource.*
import com.jdcr.jdcrmediaplayer.define.*
import com.jdcr.jdcrmediaplayer.define.JdcrMediaSourceData.File
import com.jdcr.jdcrmediaplayer.stream.*
import kotlin.test.*

class PlaybackRulesTest {
    private val a = File("a", "https://example.test/a")
    private val b = File("b", "https://example.test/b")

    @Test fun defaultTakesPriorityAndOrdinaryClipsMustOptInToRemoval() {
        val loop = File.ContinuedMediaSource(loopLastDefault = true)
        assertEquals(EndAction.Keep, a.endAction())
        assertEquals(EndAction.Keep, a.copy(continuedSource = loop).endAction())
        val remove = loop.copy(playEndAutoRemove = true)
        assertEquals(EndAction.RemoveAndLoop, a.copy(continuedSource = remove).endAction())
        assertEquals(EndAction.Remove, a.copy(continuedSource = remove.copy(loopLastDefault = false)).endAction())
        assertEquals(EndAction.LoopDefault, a.copy(continuedSource = remove.copy(isDefaultSource = true)).endAction())
    }

    @Test fun queuePreservesSourceOnInsertAndRemove() {
        val q = PlaybackQueue()
        q.replace(listOf(a, b), 1)
        q.insert(a, 0)
        assertSame(b, q.current)
        assertFalse(q.remove(0))
        assertEquals(1, q.index)
        assertTrue(q.remove(1))
        assertSame(a, q.current)
        assertFalse(q.remove(2))
        assertTrue(q.remove(0))
        assertNull(q.current)
        assertFalse(q.step(1))
    }

    @Test fun invalidIndexLeavesPreviousQueueIntact() {
        val q = PlaybackQueue()
        q.replace(listOf(a), null)
        assertFailsWith<IllegalArgumentException> { q.replace(listOf(b), 2) }
        assertSame(a, q.current)
    }

    @Test fun manualAndAutomaticRepeat() {
        val q = PlaybackQueue()
        q.replace(listOf(a, b), 0)
        assertFalse(q.step(-1))
        q.repeat = JdcrPlayerRepeatMode.RepeatOne
        assertTrue(q.step(1, automatic = true))
        assertSame(a, q.current)
        assertTrue(q.step(1))
        assertSame(b, q.current)
        q.repeat = JdcrPlayerRepeatMode.RepeatAll
        assertTrue(q.step(1, automatic = true))
        assertSame(a, q.current)
        q.step(-1)
        assertSame(b, q.current)
    }

    @Test fun scanDoesNotSeekInLiveContentOrPastEnd() {
        assertEquals(4f, nativeSpeed(4f))
        assertEquals(1f, nativeSpeed(8f))
        assertNull(scanTarget(100, 0, 16f))
        assertNull(scanTarget(100, 5000, 4f))
        assertEquals(7100L, scanTarget(100, 10000, 8f))
        assertEquals(10000L, scanTarget(100, 10000, 32f))
        assertNull(scanTarget(10000, 10000, 32f))
    }

    @Test fun overlappingSubtitlesAndBackwardSeek() {
        val subtitles = Subtitles.parse("1\r\n00:00:01,000 --> 00:00:04,000\r\n第一行\r\n第二行\r\n\r\n2\r\n00:00:02,500 --> 00:00:05,000\r\n重叠")
        assertNull(subtitles.textAt(999))
        assertEquals("第一行\n第二行\n重叠", subtitles.textAt(2500))
        assertEquals("重叠", subtitles.textAt(4000))
        assertNull(subtitles.textAt(5000))
        assertEquals("第一行\n第二行", subtitles.textAt(1000))
    }

    @Test fun webVttSettingsAndInvalidTimes() {
        val subtitles = Subtitles.parse("\uFEFFWEBVTT\n\n00:03.500 --> 00:01.000\nbad\n\n00:01.000 --> 00:04.000 align:center\nhello")
        assertEquals("hello", subtitles.textAt(1800))
        assertNull(subtitles.textAt(4000))
    }

    @Test fun encodedInput() {
        assertContentEquals(byteArrayOf(97, 98), ChunkTransport.decode("data:audio/mp3;base64,YW I", JdcrChunkTransport.BASE64))
        assertContentEquals(byteArrayOf(97, 98), ChunkTransport.decode("6162", JdcrChunkTransport.HEX))
        assertFailsWith<IllegalArgumentException> { ChunkTransport.decode("123", JdcrChunkTransport.HEX) }
    }

    @Test fun streamDrainsBeforeEofAndOwnsBytes() {
        val stream = JdcrAudioStreamBuffer(JdcrAudioStreamSourceFormat.BASE64)
        val chunk = byteArrayOf(1, 2)
        stream.append(chunk)
        chunk.fill(0)
        stream.append("Aw==")
        stream.streamEnd()
        stream.append(byteArrayOf(4))
        val result = ByteArray(3)
        assertEquals(0, stream.read(result, 0, 0))
        repeat(3) { assertEquals(1, stream.read(result, it, 1)) }
        assertContentEquals(byteArrayOf(1, 2, 3), result)
        assertEquals(-1, stream.read(result, 0, 1))
    }

    @Test fun closeDropsQueuedChunks() {
        val buffer = JdcrAudioStreamBuffer(JdcrAudioStreamSourceFormat.BINARY)
        buffer.append("audio")
        buffer.close()
        assertEquals(-1, buffer.read(ByteArray(4), 0, 4))
    }
}

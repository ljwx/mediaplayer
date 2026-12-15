@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package com.jdcr.jdcrmediaplayer

import com.jdcr.jdcrmediaplayer.stream.*
import kotlinx.cinterop.*
import kotlin.test.*

class AppleAudioParserTest {
    @Test fun wavCanStartBeforeEndOfInput() {
        val data = "524946462480000057415645666d74201000000001000100803e0000007d0000020010006461746100800000".hexToByteArray() + ByteArray(32768)
        AppleAudioParser(JdcrAudioFormat.WAV).use { parser ->
            var first = -1
            var total = 0
            for (offset in data.indices step 257) {
                for (packet in parser.parse(data, offset, minOf(257, data.size - offset))) {
                    if (first < 0) first = offset
                    total += packet.bytes.size
                }
            }
            assertTrue(first in 0 until data.size / 2)
            assertEquals(32768, total)
            parser.description().useContents {
                assertEquals(16000.0, mSampleRate)
                assertEquals(1u, mChannelsPerFrame)
            }
        }
    }

    @Test fun unsupportedCodecRejected() {
        assertFailsWith<IllegalStateException> { AppleAudioParser(JdcrAudioFormat.OGG) }
    }
}

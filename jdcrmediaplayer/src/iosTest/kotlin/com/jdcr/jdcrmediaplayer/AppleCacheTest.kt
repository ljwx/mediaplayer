package com.jdcr.jdcrmediaplayer

import com.jdcr.jdcrmediaplayer.define.JdcrMediaMimeType.Encoded.MP3
import com.jdcr.jdcrmediaplayer.util.JdcrStreamFileCache
import kotlin.test.*
import platform.Foundation.NSUUID
import platform.Foundation.NSData
import platform.Foundation.dataWithContentsOfFile

class AppleCacheTest {
    private val cache = JdcrStreamFileCache(NSUUID().UUIDString, maxBytes = 5)
    @AfterTest fun cleanup() { cache.clearAll() }

    @Test fun partialAndCancelledReplacementsAreInvisible() {
        cache.openWriter("../../a", MP3).use {
            it.writeBase64Chunk("AQID")
            assertNull(cache.sourceOf("../../a", MP3))
            val completed = it.finish()
            assertNotNull(completed)
            assertEquals(completed, it.finish())
        }
        cache.openWriter("../../a", MP3).use { it.writeBytes(byteArrayOf(0)) }
        val file = cache.fileOf("../../a", MP3)
        assertEquals(3uL, NSData.dataWithContentsOfFile(file)?.length)
        assertNotNull(cache.sourceOf("../../a", MP3))
        cache.openWriter("../../a", MP3).use {
            it.writeBytes(byteArrayOf(4))
            assertNotNull(it.finish())
        }
        assertEquals(1uL, NSData.dataWithContentsOfFile(file)?.length)
    }

    @Test fun sizeLimitAndEviction() {
        fun write(id: String) = cache.openWriter(id, MP3).use {
            it.writeBytes(byteArrayOf(1, 2, 3))
            it.finish()
        }
        write("a")
        write("b")
        assertNull(cache.sourceOf("a", MP3))
        assertFailsWith<IllegalStateException> {
            cache.openWriter("b", MP3).use { it.writeBytes(ByteArray(6)) }
        }
        assertNotNull(cache.sourceOf("b", MP3))
        assertEquals(1, cache.clearAll())
    }

    @Test fun clearingInvalidatesInFlightWriter() {
        cache.openWriter("a", MP3).use {
            it.writeBytes(byteArrayOf(1))
            cache.clearAll()
            assertNull(it.finish())
        }
        assertNull(cache.sourceOf("a", MP3))
    }
}

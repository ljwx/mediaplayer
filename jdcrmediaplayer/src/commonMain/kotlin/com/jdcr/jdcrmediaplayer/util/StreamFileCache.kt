package com.jdcr.jdcrmediaplayer.util

import com.jdcr.jdcrmediaplayer.define.JdcrMediaMimeType
import com.jdcr.jdcrmediaplayer.define.JdcrMediaSourceData
import com.jdcr.jdcrmediaplayer.stream.ChunkTransport
import com.jdcr.jdcrmediaplayer.stream.JdcrChunkTransport

/** 磁盘操作放在工作线程。一个 writer 由单个生产者顺序写入。 */
interface StreamFileCache {
    fun sourceOf(id: String, mimeType: JdcrMediaMimeType): JdcrMediaSourceData.File?
    fun openWriter(id: String, mimeType: JdcrMediaMimeType): StreamCacheWriter
    fun clearAll(): Int
}

interface StreamCacheWriter : AutoCloseable {
    fun writeBytes(bytes: ByteArray)
    fun writeBase64Chunk(base64: String) = writeBytes(ChunkTransport.decode(base64, JdcrChunkTransport.BASE64))
    fun finish(): JdcrMediaSourceData.File?
    fun cancel()
    override fun close() = cancel()
}

internal val JdcrMediaMimeType.extension: String
    get() = when (this) {
        JdcrMediaMimeType.Encoded.MP3 -> "mp3"
        JdcrMediaMimeType.Encoded.AAC -> "aac"
        JdcrMediaMimeType.Encoded.WAV -> "wav"
        JdcrMediaMimeType.Encoded.OGG -> "ogg"
        JdcrMediaMimeType.Encoded.MP4 -> "mp4"
        JdcrMediaMimeType.PCM -> "pcm"
    }

package com.jdcr.jdcrmediaplayer.stream

import kotlin.io.encoding.Base64

object ChunkTransport {
    fun decode(chunk: String, transport: JdcrChunkTransport): ByteArray = when (transport) {
        JdcrChunkTransport.BINARY -> chunk.encodeToByteArray()
        JdcrChunkTransport.HEX -> chunk.trim().hexToByteArray()
        JdcrChunkTransport.BASE64 -> Base64.withPadding(Base64.PaddingOption.ABSENT_OPTIONAL)
            .decode(chunk.substringAfter("base64,").filterNot(Char::isWhitespace))
    }
}

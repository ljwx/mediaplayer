package com.jdcr.jdcrmediaplayer.stream

import com.jdcr.jdcrmediaplayer.datasource.JdcrAudioStreamBuffer

/** PCM16 小端交错采样。网络分片可落在一个采样或左右声道之间。 */
internal suspend fun JdcrAudioStreamBuffer.readPcmFrames(channels: Int, write: suspend (ByteArray) -> Unit) {
    require(channels in 1..2)
    val frameSize = channels * 2
    var carry = byteArrayOf()
    while (true) {
        val chunk = take() ?: break
        val data = if (carry.isEmpty()) chunk else carry + chunk
        val end = data.size - data.size % frameSize
        if (end > 0) write(if (end == data.size) data else data.copyOf(end))
        carry = data.copyOfRange(end, data.size)
    }
    check(carry.isEmpty()) { "PCM 末尾帧不完整" }
}

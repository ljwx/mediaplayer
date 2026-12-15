package com.jdcr.jdcrmediaplayer.datasource

import com.jdcr.jdcrmediaplayer.stream.ChunkTransport
import com.jdcr.jdcrmediaplayer.stream.JdcrChunkTransport
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.CancellationException

/** 单消费者。正常结束排空已接收的数据，取消则立即唤醒读端。 */
class JdcrAudioStreamBuffer(val sourceFormat: JdcrAudioStreamSourceFormat) {
    private val chunks = Channel<ByteArray>(Channel.UNLIMITED)
    private val pending = MutableStateFlow(0)
    private val closed = MutableStateFlow(false)
    private val discarded = MutableStateFlow(false)
    private var current = ByteArray(0)
    private var offset = 0

    fun append(data: String) = append(ChunkTransport.decode(data, JdcrChunkTransport.valueOf(sourceFormat.name)))

    fun append(data: ByteArray) {
        if (data.isEmpty() || closed.value) return
        while (true) {
            val size = pending.value
            if (data.size > 16 * 1024 * 1024 - size) {
                closed.value = true
                chunks.close(IllegalStateException("流式音频积压超过 16 MiB"))
                return
            }
            if (pending.compareAndSet(size, size + data.size)) break
        }
        if (chunks.trySend(data.copyOf()).isFailure) consumed(data.size)
    }

    private fun consumed(size: Int) = pending.update { it - size }

    fun streamEnd() {
        closed.value = true
        chunks.close()
    }
    fun close() {
        discarded.value = true
        closed.value = true
        chunks.cancel()
    }

    internal suspend fun take(): ByteArray? {
        val result = chunks.receiveCatching()
        val error = result.exceptionOrNull()
        if (error != null && error !is CancellationException) throw error
        return result.getOrNull()?.also { consumed(it.size) }
    }

    /** 仅供阻塞式解码器工作线程调用。 */
    fun read(target: ByteArray, offset: Int, length: Int): Int {
        if (length == 0) return 0
        if (discarded.value) return -1
        if (this.offset == current.size) {
            current = runBlocking { take() } ?: return -1
            this.offset = 0
        }
        val count = minOf(length, current.size - this.offset)
        current.copyInto(target, offset, this.offset, this.offset + count)
        this.offset += count
        return count
    }
}

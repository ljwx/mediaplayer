@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package com.jdcr.jdcrmediaplayer.stream

import kotlinx.cinterop.*
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import platform.AudioToolbox.*
import platform.CoreAudioTypes.*
import platform.darwin.dispatch_queue_create
import platform.posix.memcpy

/** 主线程负责队列操作。回收回调独立调度，避免同步销毁等待主线程自身。 */
internal class AppleAudioQueue : AutoCloseable {
    private var queue: AudioQueueRef? = null
    private val available = Channel<AudioQueueBufferRef?>(4).apply { repeat(4) { trySend(null) } }
    private var started = false

    fun configure(format: CValue<AudioStreamBasicDescription>, cookie: ByteArray?) = memScoped {
        val out = alloc<AudioQueueRefVar>()
        val returned = available
        val callbacks = dispatch_queue_create("com.jdcr.media.audio.return", null)
        checkAudio(AudioQueueNewOutputWithDispatchQueue(out.ptr, format, 0u, callbacks) { _, buffer ->
            returned.trySend(buffer)
        }, "创建音频队列")
        queue = out.value
        cookie?.usePinned {
            checkAudio(AudioQueueSetProperty(queue, kAudioQueueProperty_MagicCookie, it.addressOf(0), cookie.size.toUInt()), "设置解码参数")
        }
    }

    fun play() {
        if (queue == null || started) return
        checkAudio(AudioQueueStart(queue, null), "启动音频队列")
        started = true
    }

    fun pause() {
        if (!started) return
        checkAudio(AudioQueuePause(queue), "暂停音频队列")
        started = false
    }

    fun volume(value: Float) {
        if (queue != null) checkAudio(AudioQueueSetParameter(queue, kAudioQueueParam_Volume, value), "设置音量")
    }

    suspend fun enqueue(packets: AudioPackets) {
        available.receive()?.let { checkAudio(AudioQueueFreeBuffer(queue, it), "释放音频缓冲") }
        memScoped {
            val bytes = packets.bytes
            val slot = alloc<AudioQueueBufferRefVar>()
            checkAudio(AudioQueueAllocateBuffer(queue, bytes.size.toUInt(), slot.ptr), "分配音频缓冲")
            val buffer = requireNotNull(slot.value)
            bytes.usePinned { memcpy(buffer.pointed.mAudioData, it.addressOf(0), bytes.size.convert()) }
            buffer.pointed.mAudioDataByteSize = bytes.size.toUInt()
            val info = packets.descriptions
            val descriptions = if (info.isEmpty()) null else allocArray<AudioStreamPacketDescription>(info.size) {
                index -> info[index].place(ptr)
            }
            checkAudio(AudioQueueEnqueueBuffer(queue, buffer, info.size.toUInt(), descriptions), "写入音频队列")
        }
    }

    suspend fun drain() {
        repeat(4) { available.receive() }
        checkAudio(AudioQueueStop(queue, false), "排空音频队列")
        while (running()) delay(10)
    }

    private fun running() = memScoped {
        val flag = alloc<UIntVar>()
        val size = alloc<UIntVar> { value = sizeOf<UIntVar>().toUInt() }
        checkAudio(AudioQueueGetProperty(queue, kAudioQueueProperty_IsRunning, flag.ptr, size.ptr), "读取输出状态")
        flag.value != 0u
    }

    override fun close() {
        val current = queue ?: return
        queue = null
        available.close()
        AudioQueueDispose(current, true)
    }
}

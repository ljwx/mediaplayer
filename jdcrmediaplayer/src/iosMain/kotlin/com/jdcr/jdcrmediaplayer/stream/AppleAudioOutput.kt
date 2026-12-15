@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package com.jdcr.jdcrmediaplayer.stream

import com.jdcr.jdcrmediaplayer.datasource.JdcrAudioStreamBuffer
import com.jdcr.jdcrmediaplayer.stream.JdcrAudioStreamPlayer.StreamState
import kotlinx.cinterop.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import platform.CoreAudioTypes.*

fun JdcrAudioStreamPlayer(spec: JdcrStreamSpec = JdcrStreamSpec()): JdcrAudioStreamPlayer =
    JdcrAudioStreamPlayer(spec) { buffer, report -> AppleAudioOutput(spec, buffer, report) }

internal class AppleAudioOutput(
    private val spec: JdcrStreamSpec,
    private val buffer: JdcrAudioStreamBuffer,
    private val report: (StreamState) -> Unit,
) : AudioOutput {
    private val scope = MainScope()
    private val playing = MutableStateFlow(false)
    private val queue = AppleAudioQueue()
    private var hasPackets = false
    private var finished = false
    private var volume = 1f

    fun setVolume(value: Float) {
        volume = value
        queue.volume(value)
    }

    override fun start(play: Boolean) {
        playing.value = play
        scope.launch {
            try {
                if (spec.format.isRawPcm) consumePcm() else consumeEncoded()
                check(hasPackets) { "没有完整的音频数据" }
                playing.first { it }
                queue.drain()
                finished = true
                report(StreamState.Ended)
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (failure: Exception) {
                finished = true
                report(StreamState.Error(-1, failure.message ?: "流播放失败"))
            } finally {
                queue.close()
            }
        }
    }

    override fun requestPlayback(play: Boolean) {
        if (finished) return
        playing.value = play
        if (!hasPackets) return
        try {
            if (play) queue.play() else queue.pause()
        } catch (failure: IllegalStateException) {
            release()
            report(StreamState.Error(-1, failure.message ?: "切换播放状态失败"))
            return
        }
        report(if (play) StreamState.Playing else StreamState.Buffering)
    }

    private suspend fun write(packets: AudioPackets) {
        playing.first { it }
        currentCoroutineContext().ensureActive()
        queue.enqueue(packets)
        if (!hasPackets) {
            hasPackets = true
            queue.volume(volume)
            queue.play()
            report(StreamState.Playing)
        }
    }

    private suspend fun consumeEncoded() {
        AppleAudioParser(spec.format).use { parser ->
            while (true) {
                val data = buffer.take() ?: break
                for (offset in data.indices step 8192) {
                    val packets = withContext(Dispatchers.Default) {
                        parser.parse(data, offset, minOf(8192, data.size - offset))
                    }
                    for (packet in packets) {
                        if (!hasPackets) queue.configure(parser.description(), parser.cookie())
                        write(packet)
                    }
                }
            }
        }
    }

    private suspend fun consumePcm() {
        require(spec.channels in 1..2 && spec.sampleRate > 0)
        val frameSize = spec.channels * 2
        queue.configure(cValue<AudioStreamBasicDescription> {
            mFormatID = kAudioFormatLinearPCM
            mFormatFlags = kLinearPCMFormatFlagIsSignedInteger or kLinearPCMFormatFlagIsPacked
            mSampleRate = spec.sampleRate.toDouble()
            mChannelsPerFrame = spec.channels.toUInt()
            mBitsPerChannel = 16u
            mFramesPerPacket = 1u
            mBytesPerFrame = frameSize.toUInt()
            mBytesPerPacket = frameSize.toUInt()
        }, null)
        val block = (spec.sampleRate / 20).coerceIn(1, 8192) * frameSize
        buffer.readPcmFrames(spec.channels) { bytes ->
            for (offset in bytes.indices step block) {
                write(AudioPackets(bytes.copyOfRange(offset, minOf(offset + block, bytes.size))))
            }
        }
    }

    override fun release() {
        finished = true
        scope.cancel()
        queue.close()
    }
}

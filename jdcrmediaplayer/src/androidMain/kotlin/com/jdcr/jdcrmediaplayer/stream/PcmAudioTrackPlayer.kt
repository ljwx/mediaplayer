package com.jdcr.jdcrmediaplayer.stream

import android.media.AudioFormat
import android.media.AudioTrack
import com.jdcr.jdcrmediaplayer.datasource.JdcrAudioStreamBuffer
import com.jdcr.jdcrmediaplayer.stream.JdcrAudioStreamPlayer.StreamState
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*

/** 只有一个写入者。非阻塞写保证暂停和取消不必等待 AudioTrack 排空。 */
internal class PcmAudioTrackPlayer(
    private val spec: JdcrStreamSpec,
    private val buffer: JdcrAudioStreamBuffer,
    private val report: (StreamState) -> Unit,
) {
    private val playing = MutableStateFlow(false)
    private val scope = MainScope()
    private var started = false
    private var track: AudioTrack? = null

    fun requestPlayback(play: Boolean) {
        playing.value = play
        if (play) track?.play() else track?.pause()
        if (track != null) report(if (play && started) StreamState.Playing else StreamState.Buffering)
    }

    fun start(play: Boolean) {
        require(spec.channels in 1..2)
        val mask = if (spec.channels == 1) AudioFormat.CHANNEL_OUT_MONO else AudioFormat.CHANNEL_OUT_STEREO
        val min = AudioTrack.getMinBufferSize(spec.sampleRate, mask, AudioFormat.ENCODING_PCM_16BIT)
        require(min > 0)
        val output = AudioTrack.Builder()
            .setAudioFormat(AudioFormat.Builder().setSampleRate(spec.sampleRate).setChannelMask(mask)
                .setEncoding(AudioFormat.ENCODING_PCM_16BIT).build())
            .setBufferSizeInBytes(min * 4).build()
        track = output
        scope.launch(start = CoroutineStart.UNDISPATCHED) {
            try {
                requestPlayback(play)
                withContext(Dispatchers.IO) { drain(output) }
                report(StreamState.Ended)
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (failure: Exception) {
                report(StreamState.Error(-1, failure.message ?: "PCM 播放失败"))
            } finally {
                track = null
                output.release()
            }
        }
    }

    private suspend fun drain(output: AudioTrack) {
        val frame = spec.channels * 2
        var carry = ByteArray(0)
        var frames = 0L
        while (true) {
            val chunk = buffer.take() ?: break
            val data = if (carry.isEmpty()) chunk else carry + chunk
            val end = data.size - data.size % frame
            var offset = 0
            while (offset < end) {
                currentCoroutineContext().ensureActive()
                playing.first { it }
                val count = output.write(data, offset, end - offset, AudioTrack.WRITE_NON_BLOCKING)
                check(count >= 0) { "PCM 写入错误 $count" }
                if (count == 0) delay(5) else {
                    if (frames == 0L) withContext(Dispatchers.Main) {
                        started = true
                        if (playing.value) report(StreamState.Playing)
                    }
                    offset += count
                    frames += count / frame
                }
            }
            carry = data.copyOfRange(end, data.size)
        }
        check(carry.isEmpty()) { "PCM 末尾帧不完整" }
        while ((output.playbackHeadPosition.toLong() and 0xffffffffL) < frames) delay(10)
    }

    fun release() { scope.cancel() }
}

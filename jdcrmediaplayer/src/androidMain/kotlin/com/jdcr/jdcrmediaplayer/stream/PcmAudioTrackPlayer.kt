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
) : AudioOutput {
    private val playing = MutableStateFlow(false)
    private val scope = MainScope()
    private var started = false
    private var track: AudioTrack? = null

    override fun requestPlayback(play: Boolean) {
        playing.value = play
        if (play) track?.play() else track?.pause()
        if (track != null) report(if (play && started) StreamState.Playing else StreamState.Buffering)
    }

    override fun start(play: Boolean) {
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
            val result = playPcm(
                playback = {
                    requestPlayback(play)
                    withContext(Dispatchers.IO) { drain(output) }
                },
                release = {
                    track = null
                    output.release()
                },
            )
            report(result)
        }
    }

    private suspend fun drain(output: AudioTrack) {
        val frame = spec.channels * 2
        var frames = 0L
        buffer.readPcmFrames(spec.channels) { data ->
            val end = data.size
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
        }
        while ((output.playbackHeadPosition.toLong() and 0xffffffffL) < frames) delay(10)
    }

    override fun release() { scope.cancel() }
}

/** 单次播放只上报一个终态，释放失败不能覆盖播放失败或取消。 */
internal suspend fun playPcm(playback: suspend () -> Unit, release: () -> Unit): StreamState {
    var failure: Throwable? = null
    try {
        playback()
    } catch (cause: Throwable) {
        failure = cause
        if (cause !is Exception || cause is CancellationException) throw cause
    } finally {
        try {
            release()
        } catch (cleanup: Exception) {
            val original = failure
            if (original == null) {
                if (cleanup is CancellationException) throw cleanup
                failure = cleanup
            } else {
                original.addSuppressed(cleanup)
            }
        }
    }
    return failure?.let { StreamState.Error(-1, it.message ?: "PCM 播放失败") } ?: StreamState.Ended
}

package com.jdcr.jdcrmediaplayer.stream

import android.content.Context
import android.os.Handler
import android.os.Looper
import androidx.core.net.toUri
import androidx.media3.common.*
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.ProgressiveMediaSource
import com.jdcr.jdcrmediaplayer.datasource.*
import com.jdcr.jdcrmediaplayer.util.JdcrPlayerLog
import kotlinx.coroutines.flow.*

/** open 前后共用同一条输入管道。控制操作按主线程顺序执行，输入可来自任意线程。 */
class JdcrAudioStreamPlayer(context: Context, private val spec: JdcrStreamSpec = JdcrStreamSpec()) {
    sealed class StreamState {
        object Idle : StreamState()
        object Buffering : StreamState()
        object Playing : StreamState()
        object Ended : StreamState()
        data class Error(val code: Int, val msg: String) : StreamState()
    }

    private val app = context.applicationContext
    private val handler = Handler(Looper.getMainLooper())
    private val status = MutableStateFlow<StreamState>(StreamState.Idle)
    val state = status.asStateFlow()
    private var exo: ExoPlayer? = null
    private var pcm: PcmAudioTrackPlayer? = null
    private var playRequested = false
    @Volatile private var input: JdcrAudioStreamBuffer? = newBuffer()

    private fun newBuffer() = JdcrAudioStreamBuffer(JdcrAudioStreamSourceFormat.BINARY)
    private fun control(action: () -> Unit) {
        if (Looper.myLooper() == Looper.getMainLooper()) action() else handler.post(action)
    }

    fun open() = control {
        if (input == null) return@control
        if (exo != null || pcm != null) clear(newBuffer())
        val buffer = input ?: return@control
        status.value = StreamState.Buffering
        try {
            if (spec.format.isRawPcm) {
                pcm = PcmAudioTrackPlayer(spec, buffer) { result ->
                    if (input === buffer) status.value = result
                }.also { it.start(playRequested) }
            } else openEncoded(buffer)
        } catch (failure: RuntimeException) {
            clear(newBuffer())
            status.value = StreamState.Error(-1, failure.message ?: "初始化失败")
        }
    }

    private fun openEncoded(buffer: JdcrAudioStreamBuffer) {
        val uri = "jdcr-stream://audio".toUri()
        val factory = JdcrAudioStreamDataSource.Factory(buffer, uri)
        val item = MediaItem.Builder().setUri(uri).setMimeType(spec.format.mimeType).build()
        val attributes = AudioAttributes.Builder().setUsage(C.USAGE_MEDIA)
            .setContentType(C.AUDIO_CONTENT_TYPE_SPEECH).build()
        val player = ExoPlayer.Builder(app).setAudioAttributes(attributes, spec.handleAudioFocus).build()
        exo = player
        player.addListener(listener)
        player.setMediaSource(ProgressiveMediaSource.Factory(factory).createMediaSource(item))
        player.playWhenReady = playRequested
        player.prepare()
    }

    fun append(chunk: String) {
        val target = input ?: return
        try {
            target.append(ChunkTransport.decode(chunk, spec.transport))
        } catch (failure: IllegalArgumentException) {
            JdcrPlayerLog.w("分片解码失败，已忽略", failure)
        }
    }

    fun appendBytes(bytes: ByteArray) { input?.append(bytes) }
    fun endOfStream() { input?.streamEnd() }
    fun play() = requestPlayback(true)
    fun pause() = requestPlayback(false)
    private fun requestPlayback(play: Boolean) = control {
        if (input == null) return@control
        playRequested = play
        exo?.playWhenReady = play
        pcm?.requestPlayback(play)
    }

    fun stop() = control {
        if (input != null) {
            clear(newBuffer())
            playRequested = false
            status.value = StreamState.Ended
        }
    }

    fun release() = control {
        clear(null)
        status.value = StreamState.Idle
    }

    private fun clear(next: JdcrAudioStreamBuffer?) {
        val old = input
        input = next
        old?.close()
        pcm?.release()
        pcm = null
        exo?.removeListener(listener)
        exo?.release()
        exo = null
    }

    private val listener = object : Player.Listener {
        override fun onEvents(player: Player, events: Player.Events) {
            if (player !== exo) return
            val error = player.playerError
            status.value = when {
                error != null -> StreamState.Error(error.errorCode, error.message ?: "播放失败")
                player.playbackState == Player.STATE_ENDED -> StreamState.Ended
                player.isPlaying -> StreamState.Playing
                else -> StreamState.Buffering
            }
        }
    }
}

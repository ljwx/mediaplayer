package com.jdcr.jdcrmediaplayer.stream

import com.jdcr.jdcrmediaplayer.datasource.JdcrAudioStreamBuffer
import com.jdcr.jdcrmediaplayer.datasource.JdcrAudioStreamSourceFormat
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*

internal interface AudioOutput {
    fun start(play: Boolean)
    fun requestPlayback(play: Boolean)
    fun release()
}

internal typealias OutputFactory = (JdcrAudioStreamBuffer, (JdcrAudioStreamPlayer.StreamState) -> Unit) -> AudioOutput

/** 控制在主线程串行处理，来自网络的分片可从任意线程喂入。 */
class JdcrAudioStreamPlayer internal constructor(
    private val spec: JdcrStreamSpec,
    private val create: OutputFactory,
) {
    sealed class StreamState {
        object Idle : StreamState()
        object Buffering : StreamState()
        object Playing : StreamState()
        object Ended : StreamState()
        data class Error(val code: Int, val msg: String) : StreamState()
    }

    private val scope = MainScope()
    private val status = MutableStateFlow<StreamState>(StreamState.Idle)
    val state = status.asStateFlow()
    private var output: AudioOutput? = null
    private var playRequested = false
    private val input = MutableStateFlow<JdcrAudioStreamBuffer?>(newBuffer())

    private fun newBuffer() = JdcrAudioStreamBuffer(JdcrAudioStreamSourceFormat.BINARY)
    private fun control(action: () -> Unit) {
        scope.launch(Dispatchers.Main.immediate) {
            if (input.value == null) return@launch
            try {
                action()
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (failure: Exception) {
                recover(failure)
            }
        }
    }

    private fun recover(failure: Exception) {
        // release 已将输入置空。只有可复用的会话才需要准备下一次输入。
        if (input.value != null) {
            try {
                clear(newBuffer())
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (cleanup: Exception) {
                failure.addSuppressed(cleanup)
            }
        }
        status.value = StreamState.Error(-1, failure.message ?: "音频输出失败")
    }

    fun open() = control {
        if (output != null) clear(newBuffer())
        start(input.value ?: return@control)
    }

    private fun start(buffer: JdcrAudioStreamBuffer) {
        val next = create(buffer) { event ->
            if (input.value === buffer) status.value = event
        }
        output = next
        status.value = StreamState.Buffering
        if (output === next) next.start(playRequested)
    }

    fun append(chunk: String) {
        val target = input.value ?: return
        val bytes = try {
            ChunkTransport.decode(chunk, spec.transport)
        } catch (_: IllegalArgumentException) {
            return
        }
        target.append(bytes)
    }

    fun appendBytes(bytes: ByteArray) { input.value?.append(bytes) }
    fun endOfStream() { input.value?.streamEnd() }
    fun play() = requestPlayback(true)
    fun pause() = requestPlayback(false)

    private fun requestPlayback(play: Boolean) = control {
        playRequested = play
        output?.requestPlayback(play)
    }

    fun stop() = control {
        clear(newBuffer())
        playRequested = false
        status.value = StreamState.Ended
    }

    fun release() = control {
        try {
            clear(null)
            status.value = StreamState.Idle
        } finally {
            scope.cancel()
        }
    }

    private fun clear(next: JdcrAudioStreamBuffer?) {
        val old = input.value
        input.value = next
        old?.close()
        val previous = output
        output = null
        previous?.release()
    }
}

package com.jdcr.jdcrmediaplayer.stream

import com.jdcr.jdcrmediaplayer.define.*
import com.jdcr.jdcrmediaplayer.stream.JdcrAudioStreamPlayer.StreamState

/** 播放列表中的一次性输入沿用独立播放器的缓冲与音频管道。 */
internal class StreamPlayback(
    source: JdcrMediaSourceData.Stream,
    report: (StreamState) -> Unit,
) {
    private val format = JdcrAudioFormat.entries.firstOrNull { it.mimeType == source.mimeType.mimeType }
        ?: error("不支持的分片类型 ${source.mimeType.mimeType}")
    private val input = source.streamBuffer
    private val output = AppleAudioOutput(JdcrStreamSpec(format = format), input, report)
    fun start(play: Boolean) = output.start(play)
    fun play() = output.requestPlayback(true)
    fun pause() = output.requestPlayback(false)
    fun volume(value: Float) = output.setVolume(value)
    fun release() {
        input.close()
        output.release()
    }
}

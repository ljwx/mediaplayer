package com.jdcr.jdcrmediaplayer.define

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow

interface MediaPlayerCore {
    fun addMediaSource(mediaSource: JdcrMediaSourceData, index: Int? = null)
    fun setCurrentSource(source: JdcrMediaSourceData)
    fun removeMediaSource(mediaSource: JdcrMediaSourceData)
    fun removeMediaSource(index: Int)
    fun getCurrentMediaSource(): JdcrMediaSourceData?
    fun prepare()
    fun isReady(): Boolean
    fun setRepeatMode(repeatMode: JdcrPlayerRepeatMode)
    fun seekToMs(positionMs: Long)
    fun setVolume(volume: Float)
    fun getState(): JdcrPlayerState
    fun isPlaying(): Boolean
    fun getDuration(): Long
    fun getCurrentPosition(): Long
    fun getBufferedPosition(): Long
    fun getRepeatMode(): JdcrPlayerRepeatMode
}

interface MediaPlayerState {
    fun getStateFlow(): StateFlow<JdcrPlayerState>
    fun getProgressFlow(): Flow<Long>
}

/** 控制命令在主线程调用，进度和时长均以毫秒表示。 */
interface Playback : MediaPlayer {
    fun setDefaultSource(default: JdcrMediaSourceData?)
    fun setPlayList(mediaSources: List<JdcrMediaSourceData>, index: Int? = null)
    fun addPlayList(mediaSources: List<JdcrMediaSourceData>)
    fun cleanPlayList()
    fun getCurrentIndex(): Int
    fun next()
    fun previous()
    fun seekItemIndex(index: Int)
    fun seekItemLast()
    fun getPlayListSize(): Int
    fun getCurrentIndexFlow(): Flow<Int>

    val speed: StateFlow<Float>
    fun setPlaybackSpeed(speed: Float)
    val playWhenReady: Boolean
    /** 按语言优先选择内嵌字幕，null 关闭。 */
    fun selectSubtitle(language: String?)
}

interface MediaPlayer : MediaPlayerCore, MediaPlayerState {
    fun start()
    fun resume()
    fun pause()
    fun stop()
    fun reset()
    fun destroy()
}

package com.jdcr.jdcrmediaplayer.define

import com.google.android.exoplayer2.source.MediaSourceFactory
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow

interface MediaPlayerCore {

    fun getMediaSourceFactory(): MediaSourceFactory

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

interface MediaPlayerOther {

    fun setDefaultSource(default: JdcrMediaSourceData?)

    fun captureStart()

    fun captureEnd()

}

interface MediaPlayer : MediaPlayerCore, MediaPlayerState {

    fun start()

    fun resume()

    fun pause()

    fun stop()

    fun release()

    fun destroy()

}

interface JdcrPlayer : MediaPlayer, MediaPlayerOther {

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

}
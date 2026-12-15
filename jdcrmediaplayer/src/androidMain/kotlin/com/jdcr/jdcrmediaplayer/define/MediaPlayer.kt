package com.jdcr.jdcrmediaplayer.define

import androidx.media3.exoplayer.source.MediaSource

interface MediaPlayerOther {
    fun setDefaultSource(default: JdcrMediaSourceData?)
    fun captureStart()
    fun captureEnd()
}

interface JdcrPlayer : Playback, MediaPlayerOther {
    fun getMediaSourceFactory(): MediaSource.Factory
}

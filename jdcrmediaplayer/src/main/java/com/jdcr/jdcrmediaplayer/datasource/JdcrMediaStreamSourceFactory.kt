package com.jdcr.jdcrmediaplayer.datasource

import androidx.core.net.toUri
import com.google.android.exoplayer2.MediaItem
import com.google.android.exoplayer2.source.DefaultMediaSourceFactory
import com.google.android.exoplayer2.source.MediaSource
import com.google.android.exoplayer2.source.MediaSourceFactory
import com.google.android.exoplayer2.source.ProgressiveMediaSource
import com.jdcr.jdcrmediaplayer.define.JDCR_AUDIO_STREAM_URI
import com.jdcr.jdcrmediaplayer.define.JdcrMediaSourceData
import com.jdcr.jdcrmediaplayer.util.JdcrPlayerLog

class JdcrMediaStreamSourceFactory(
    private val delegate: DefaultMediaSourceFactory
) : MediaSourceFactory by delegate {

    override fun createMediaSource(mediaItem: MediaItem): MediaSource {
        val stream = mediaItem.localConfiguration?.tag as? JdcrMediaSourceData.Stream
            ?: return delegate.createMediaSource(mediaItem)

        val uriS =
            if (stream.uri.isNullOrEmpty()) "$JDCR_AUDIO_STREAM_URI/${stream.id}" else stream.uri
        val uri = uriS.toUri().buildUpon().build()
        val streamMediaItem = mediaItem
            .buildUpon()
            .setMediaId(stream.id)
            .setUri(uri)
            .setMimeType(stream.mimeType.mimeType)
            .setTag(stream)
            .build()

        val dataSourceFactory = JdcrAudioStreamDataSource.Factory(stream.streamBuffer, uri)
        JdcrPlayerLog.i("走chunk流式播放: $uri")
        return ProgressiveMediaSource.Factory(dataSourceFactory).createMediaSource(streamMediaItem)
    }
}
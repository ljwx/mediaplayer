package com.jdcr.jdcrmediaplayer.datasource

import androidx.core.net.toUri
import androidx.media3.common.MediaItem
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.exoplayer.source.MediaSource
import androidx.media3.exoplayer.source.ProgressiveMediaSource
import com.jdcr.jdcrmediaplayer.define.JDCR_AUDIO_STREAM_URI
import com.jdcr.jdcrmediaplayer.define.JdcrMediaSourceData

class JdcrMediaStreamSourceFactory(
    private val delegate: DefaultMediaSourceFactory
) : MediaSource.Factory by delegate {

    override fun createMediaSource(mediaItem: MediaItem): MediaSource {
        val stream = mediaItem.localConfiguration?.tag as? JdcrMediaSourceData.Stream
            ?: return delegate.createMediaSource(mediaItem)

        val uriS =
            if (stream.uri.isEmpty()) "$JDCR_AUDIO_STREAM_URI/${stream.id}" else stream.uri
        val uri = uriS.toUri()
        val streamMediaItem = mediaItem
            .buildUpon()
            .setMediaId(stream.id)
            .setUri(uri)
            .setMimeType(stream.mimeType.mimeType)
            .setTag(stream)
            .build()

        val dataSourceFactory = JdcrAudioStreamDataSource.Factory(stream.streamBuffer, uri)
        return ProgressiveMediaSource.Factory(dataSourceFactory).createMediaSource(streamMediaItem)
    }
}
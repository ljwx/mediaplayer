package com.jdcr.jdcrmediaplayer.define

import com.google.android.exoplayer2.util.MimeTypes
import com.jdcr.jdcrmediaplayer.datasource.JdcrAudioStreamBuffer

sealed class JdcrMediaMimeType(val mimeType: String) {

    sealed class Encoded(mimeType: String) : JdcrMediaMimeType(mimeType) {
        object MP3 : Encoded(MimeTypes.AUDIO_MPEG)
        object AAC : Encoded(MimeTypes.AUDIO_AAC)
        object WAV : Encoded(MimeTypes.AUDIO_WAV)
        object OGG : Encoded(MimeTypes.AUDIO_OGG)

        object MP4 : Encoded(MimeTypes.VIDEO_MPEG)
    }

    object PCM : JdcrMediaMimeType("audio/pcm") //待定

}

sealed interface JdcrMediaSourceData {

    open val id: String
    open val uri: String
    open val mimeType: JdcrMediaMimeType?

    data class Stream(
        override val id: String,
        override val uri: String,
        override val mimeType: JdcrMediaMimeType = JdcrMediaMimeType.Encoded.MP3,
        val streamBuffer: JdcrAudioStreamBuffer
    ) : JdcrMediaSourceData

    data class File(
        override val id: String,
        override val uri: String,
        override val mimeType: JdcrMediaMimeType?,
        val title: String? = null,
        val durationMs: Long? = null,
        val continuedSource: ContinuedMediaSource? = null,
    ) : JdcrMediaSourceData {
        data class ContinuedMediaSource(
            val isDefaultSource: Boolean? = null,
            val block: Boolean? = null,
            val mute: Boolean? = null,
            val loopLastDefault: Boolean? = null,
            val playEndAutoRemove: Boolean? = null,
            val volumePercent: Float? = null
        )
    }
}
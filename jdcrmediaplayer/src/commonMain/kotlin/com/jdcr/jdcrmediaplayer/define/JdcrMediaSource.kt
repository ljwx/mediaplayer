package com.jdcr.jdcrmediaplayer.define

import com.jdcr.jdcrmediaplayer.datasource.JdcrAudioStreamBuffer

sealed class JdcrMediaMimeType(val mimeType: String) {

    sealed class Encoded(mimeType: String) : JdcrMediaMimeType(mimeType) {
        object MP3 : Encoded("audio/mpeg")
        object AAC : Encoded("audio/aac")
        object WAV : Encoded("audio/wav")
        object OGG : Encoded("audio/ogg")

        object MP4 : Encoded("video/mp4")
    }

    object PCM : JdcrMediaMimeType("audio/pcm")

}

sealed interface JdcrMediaSourceData {

    val id: String
    val uri: String
    val mimeType: JdcrMediaMimeType?

    data class Stream(
        override val id: String,
        override val uri: String,
        override val mimeType: JdcrMediaMimeType = JdcrMediaMimeType.Encoded.MP3,
        val streamBuffer: JdcrAudioStreamBuffer
    ) : JdcrMediaSourceData

    data class File(
        override val id: String,
        override val uri: String,
        override val mimeType: JdcrMediaMimeType? = null,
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
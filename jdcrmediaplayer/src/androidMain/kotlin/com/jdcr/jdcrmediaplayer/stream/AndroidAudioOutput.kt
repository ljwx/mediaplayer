package com.jdcr.jdcrmediaplayer.stream

import android.content.Context
import androidx.core.net.toUri
import androidx.media3.common.*
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.ProgressiveMediaSource
import com.jdcr.jdcrmediaplayer.datasource.*
import com.jdcr.jdcrmediaplayer.stream.JdcrAudioStreamPlayer.StreamState

fun JdcrAudioStreamPlayer(context: Context, spec: JdcrStreamSpec = JdcrStreamSpec()): JdcrAudioStreamPlayer {
    val app = context.applicationContext
    return JdcrAudioStreamPlayer(spec) { buffer, report ->
        if (spec.format.isRawPcm) PcmAudioTrackPlayer(spec, buffer, report)
        else AndroidAudioOutput(app, spec, buffer, report)
    }
}

private class AndroidAudioOutput(
    app: Context,
    private val spec: JdcrStreamSpec,
    private val buffer: JdcrAudioStreamBuffer,
    private val report: (StreamState) -> Unit,
) : AudioOutput, Player.Listener {
    private val attributes = AudioAttributes.Builder().setUsage(C.USAGE_MEDIA)
        .setContentType(C.AUDIO_CONTENT_TYPE_SPEECH).build()
    private val engine = ExoPlayer.Builder(app).setAudioAttributes(attributes, spec.handleAudioFocus).build()

    override fun start(play: Boolean) {
        val uri = "jdcr-stream://audio".toUri()
        val factory = JdcrAudioStreamDataSource.Factory(buffer, uri)
        val item = MediaItem.Builder().setUri(uri).setMimeType(spec.format.mimeType).build()
        engine.addListener(this)
        engine.setMediaSource(ProgressiveMediaSource.Factory(factory).createMediaSource(item))
        engine.playWhenReady = play
        engine.prepare()
    }

    override fun onEvents(player: Player, events: Player.Events) {
        val error = player.playerError
        report(when {
            error != null -> StreamState.Error(error.errorCode, error.message ?: "播放失败")
            player.playbackState == Player.STATE_ENDED -> StreamState.Ended
            player.isPlaying -> StreamState.Playing
            else -> StreamState.Buffering
        })
    }

    override fun requestPlayback(play: Boolean) { engine.playWhenReady = play }
    override fun release() {
        engine.removeListener(this)
        engine.release()
    }
}

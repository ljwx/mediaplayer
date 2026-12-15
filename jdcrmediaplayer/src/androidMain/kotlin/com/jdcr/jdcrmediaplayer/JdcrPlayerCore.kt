package com.jdcr.jdcrmediaplayer

import android.content.Context
import android.graphics.Color
import android.os.Looper
import androidx.core.net.toUri
import androidx.media3.common.*
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.PlayerView
import com.jdcr.jdcrmediaplayer.config.JdcrPlayerConfig
import com.jdcr.jdcrmediaplayer.define.*
import com.jdcr.jdcrmediaplayer.util.JdcrPlayerUtils
import kotlinx.coroutines.*

abstract class JdcrPlayerCore(
    context: Context,
    playerView: JdcrPlayerView? = null,
    private val config: JdcrPlayerConfig
) : PlaybackSession(), JdcrPlayer {
    private val app = context.applicationContext
    protected var view: PlayerView? = null
        private set
    private var pauseReason: Int? = null
    private var ticker: Job? = null

    init {
        require(config.progressIntervalMs > 0)
        check(Looper.myLooper() == Looper.getMainLooper()) { "请在主线程创建播放器" }
    }

    private val engine = ExoPlayer.Builder(app)
        .setAudioAttributes(config.audioAttributes, true)
        .setHandleAudioBecomingNoisy(true)
        .setMediaSourceFactory(JdcrPlayerUtils.getDefaultSourceFactory(app, config))
        .build()

    private val listener = object : Player.Listener {
        override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
            pauseReason = if (playWhenReady) null else reason
        }

        override fun onEvents(player: Player, events: Player.Events) {
            if (destroyed) return
            val source = getCurrentMediaSource()
            val error = player.playerError
            val ended = events.contains(Player.EVENT_PLAYBACK_STATE_CHANGED) &&
                player.playbackState == Player.STATE_ENDED && error == null
            currentIndex.value = player.currentMediaItemIndex
            position.value = player.currentPosition
            state.value = when {
                error != null -> JdcrPlayerState.ERROR(source, error.toPlayerError())
                player.playbackState == Player.STATE_BUFFERING -> JdcrPlayerState.PREPARING(source)
                player.playbackState == Player.STATE_ENDED -> JdcrPlayerState.ENDED(source)
                player.playbackState != Player.STATE_READY -> JdcrPlayerState.IDLE(source)
                player.isPlaying -> JdcrPlayerState.PLAYING(source)
                player.playbackSuppressionReason == Player.PLAYBACK_SUPPRESSION_REASON_TRANSIENT_AUDIO_FOCUS_LOSS ->
                    JdcrPlayerState.PAUSE.LOSE_FOCUS_TEMP(source)
                pauseReason == Player.PLAY_WHEN_READY_CHANGE_REASON_AUDIO_FOCUS_LOSS ->
                    JdcrPlayerState.PAUSE.LOSE_FOCUS_LONG(source)
                pauseReason == Player.PLAY_WHEN_READY_CHANGE_REASON_AUDIO_BECOMING_NOISY ->
                    JdcrPlayerState.PAUSE.AUDIO_BECOMING_NOISY(source)
                pauseReason != null -> JdcrPlayerState.PAUSE.Normal(source)
                else -> JdcrPlayerState.READY(source)
            }
            if (events.contains(Player.EVENT_IS_PLAYING_CHANGED)) {
                ticker?.cancel()
                if (player.isPlaying) ticker = scope.launch {
                    while (isActive) {
                        delay(config.progressIntervalMs)
                        position.value = player.currentPosition
                    }
                }
            }
            if (ended && !destroyed && player.playbackState == Player.STATE_ENDED && getCurrentMediaSource() === source) handlePlayEnded()
        }
    }

    init {
        engine.addListener(listener)
        attach(playerView)
    }

    fun attach(target: PlayerView?) {
        check(!destroyed || target == null)
        if (target === view) return
        if (view != null) captureEnd()
        if (view?.player === engine) view?.player = null
        view = target
        target?.apply {
            controllerAutoShow = false
            setShutterBackgroundColor(Color.TRANSPARENT)
            setKeepContentOnPlayerReset(true)
            setShowBuffering(PlayerView.SHOW_BUFFERING_NEVER)
            player = engine
        }
    }

    fun detach(target: PlayerView) {
        if (target === view) attach(null)
    }

    protected fun getPlayer() = engine
    protected fun getCoroutine() = scope
    protected fun getCurrentResouceMessage() = "${getCurrentIndex()}=${getCurrentMediaSource()?.id}"
    override fun getMediaSourceFactory() = JdcrPlayerUtils.getDefaultSourceFactory(app, config)

    protected inline fun <T> runMain(crossinline block: () -> T): T =
        if (Looper.myLooper() == Looper.getMainLooper()) block()
        else runBlocking(Dispatchers.Main.immediate) { block() }

    protected fun source2Item(source: JdcrMediaSourceData) = MediaItem.Builder()
        .setMediaId(source.id).setUri(source.uri.toUri()).setMimeType(source.mimeType?.mimeType)
        .setTag(source).build()

    override fun getCurrentMediaSource() = runMain {
        engine.currentMediaItem?.localConfiguration?.tag as? JdcrMediaSourceData
    }
    override fun lastSource() = if (engine.mediaItemCount == 0) null else
        engine.getMediaItemAt(engine.mediaItemCount - 1).localConfiguration?.tag as? JdcrMediaSourceData

    override fun setPlayList(mediaSources: List<JdcrMediaSourceData>, index: Int?) = runMain {
        require(index == null || index in mediaSources.indices)
        cancelFallback()
        pauseReason = null
        engine.setMediaItems(mediaSources.map(::source2Item), index ?: 0, 0L)
    }

    override fun setCurrentSource(source: JdcrMediaSourceData) = setPlayList(listOf(source))
    override fun cleanPlayList() = setPlayList(emptyList())
    override fun addPlayList(mediaSources: List<JdcrMediaSourceData>) = runMain {
        if (mediaSources.isNotEmpty()) {
            cancelFallback()
            engine.addMediaItems(mediaSources.map(::source2Item))
        }
    }
    override fun addMediaSource(mediaSource: JdcrMediaSourceData, index: Int?) = runMain {
        cancelFallback()
        engine.addMediaItem(index ?: engine.mediaItemCount, source2Item(mediaSource))
    }
    protected fun removeMediaSourceInternal(mediaSource: JdcrMediaSourceData) {
        for (i in engine.mediaItemCount - 1 downTo 0) {
            if (engine.getMediaItemAt(i).mediaId == mediaSource.id) engine.removeMediaItem(i)
        }
    }
    override fun removeMediaSource(mediaSource: JdcrMediaSourceData) = runMain { removeMediaSourceInternal(mediaSource) }
    override fun removeMediaSource(index: Int) = runMain { engine.removeMediaItem(index) }
    override fun getPlayListSize() = runMain { engine.mediaItemCount }
    override fun getCurrentIndex() = runMain { engine.currentMediaItemIndex }
    override fun seekItemIndex(index: Int) = runMain {
        if (index in 0 until engine.mediaItemCount) engine.seekTo(index, 0L)
    }
    override fun next() = runMain { engine.seekToNextMediaItem() }
    override fun previous() = runMain { engine.seekToPreviousMediaItem() }
    override fun prepare() = runMain { engine.prepare() }
    override fun start() = runMain {
        if (engine.playbackState == Player.STATE_IDLE && engine.mediaItemCount > 0) engine.prepare()
        if (engine.playbackState == Player.STATE_ENDED) engine.seekTo(0L)
        isStopped = false
        engine.play()
    }
    override fun resume() = start()
    override fun pause() = runMain {
        cancelFallback()
        engine.pause()
    }
    override fun stop() = runMain {
        isStopped = true
        pause()
        engine.stop()
    }
    override fun seekToMs(positionMs: Long) = runMain { engine.seekTo(positionMs.coerceAtLeast(0)) }
    override fun setVolume(volume: Float) = runMain { engine.volume = volume.coerceIn(0f, 1f) }
    override fun getCurrentPosition() = runMain { engine.currentPosition }
    override fun getBufferedPosition() = runMain { engine.bufferedPosition }
    override fun getDuration() = runMain { engine.duration }
    override fun isReady() = runMain { engine.playbackState == Player.STATE_READY }
    override fun isPlaying() = runMain { engine.isPlaying }
    override val playWhenReady get() = runMain { engine.playWhenReady }
    override fun applyRate(value: Float) = runMain { engine.setPlaybackSpeed(value) }

    override fun selectSubtitle(language: String?) = runMain {
        engine.trackSelectionParameters = engine.trackSelectionParameters.buildUpon()
            .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, language == null)
            .setPreferredTextLanguage(language).build()
    }

    override fun setRepeatMode(repeatMode: JdcrPlayerRepeatMode) = runMain {
        engine.repeatMode = when (repeatMode) {
            JdcrPlayerRepeatMode.RepeatNo -> Player.REPEAT_MODE_OFF
            JdcrPlayerRepeatMode.RepeatOne -> Player.REPEAT_MODE_ONE
            JdcrPlayerRepeatMode.RepeatAll -> Player.REPEAT_MODE_ALL
        }
    }
    override fun getRepeatMode() = runMain {
        when (engine.repeatMode) {
            Player.REPEAT_MODE_ONE -> JdcrPlayerRepeatMode.RepeatOne
            Player.REPEAT_MODE_ALL -> JdcrPlayerRepeatMode.RepeatAll
            else -> JdcrPlayerRepeatMode.RepeatNo
        }
    }

    override fun reset() = runMain {
        stop()
        cleanPlayList()
        defaultMedia = null
        position.value = 0
        currentIndex.value = 0
        state.value = JdcrPlayerState.IDLE(null)
    }

    override fun destroy() = runMain {
        if (destroyed) return@runMain
        engine.removeListener(listener)
        attach(null)
        releaseSession()
        engine.release()
    }
}

private fun PlaybackException.toPlayerError(): JdcrPlayerError {
    val detail = message ?: errorCodeName
    return when (errorCode) {
        PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED,
        PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT,
        PlaybackException.ERROR_CODE_IO_INVALID_HTTP_CONTENT_TYPE,
        PlaybackException.ERROR_CODE_IO_BAD_HTTP_STATUS -> JdcrPlayerError.NetworkError(errorCode, detail)
        in 2000..2999 -> JdcrPlayerError.SourceError(errorCode, detail)
        in 3000..4999 -> JdcrPlayerError.FormatError(errorCode, detail)
        else -> JdcrPlayerError.UnknowError(errorCode, detail)
    }
}

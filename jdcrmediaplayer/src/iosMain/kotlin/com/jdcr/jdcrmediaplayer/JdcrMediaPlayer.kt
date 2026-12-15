@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package com.jdcr.jdcrmediaplayer

import com.jdcr.jdcrmediaplayer.define.*
import com.jdcr.jdcrmediaplayer.stream.StreamPlayback
import com.jdcr.jdcrmediaplayer.stream.JdcrAudioStreamPlayer.StreamState
import kotlinx.coroutines.*
import platform.AVFoundation.*
import platform.CoreMedia.*
import platform.Foundation.*

class JdcrMediaPlayer(private val progressIntervalMs: Long = 300) : PlaybackSession() {
    init {
        require(progressIntervalMs > 0)
        check(NSThread.isMainThread)
    }

    val nativePlayer = AVPlayer()
    private var stream: StreamPlayback? = null
    private val queue = PlaybackQueue()
    private val center = NSNotificationCenter.defaultCenter
    private var observer: Any? = null
    private var failureObserver: Any? = null
    private var ticker: Job? = null
    private var paused = false
    private var pendingSeek: Long? = null
    private var prepared = false
    private var subtitleLanguage: String? = null
    private var subtitleRequested = false
    override var playWhenReady = false
        private set

    override fun getCurrentMediaSource() = queue.current
    override fun lastSource() = queue.last
    override fun getCurrentIndex() = queue.index
    override fun getPlayListSize() = queue.size
    override fun getRepeatMode() = queue.repeat
    override fun setRepeatMode(repeatMode: JdcrPlayerRepeatMode) { queue.repeat = repeatMode }

    override fun setPlayList(mediaSources: List<JdcrMediaSourceData>, index: Int?) {
        queue.replace(mediaSources, index)
        load()
    }

    override fun setCurrentSource(source: JdcrMediaSourceData) = setPlayList(listOf(source))
    override fun cleanPlayList() = setPlayList(emptyList())
    override fun addPlayList(mediaSources: List<JdcrMediaSourceData>) {
        if (mediaSources.isEmpty()) return
        val empty = queue.size == 0
        cancelFallback()
        mediaSources.forEach { queue.insert(it) }
        if (empty) load()
    }
    override fun addMediaSource(mediaSource: JdcrMediaSourceData, index: Int?) {
        cancelFallback()
        queue.insert(mediaSource, index ?: queue.size)
        if (queue.size == 1) load() else currentIndex.value = queue.index
    }
    override fun removeMediaSource(index: Int) {
        if (queue.remove(index)) load() else currentIndex.value = queue.index
    }
    override fun removeMediaSource(mediaSource: JdcrMediaSourceData) {
        var reload = false
        for (index in queue.matching(mediaSource.id)) if (queue.remove(index)) reload = true
        if (reload) load() else currentIndex.value = queue.index
    }
    override fun next() { if (queue.step(1)) load() }
    override fun previous() { if (queue.step(-1)) load() }
    override fun seekItemIndex(index: Int) { if (queue.select(index)) load() }

    private fun unload() {
        cancelFallback()
        ticker?.cancel()
        stream?.release()
        stream = null
        observer?.let { center.removeObserver(it) }
        failureObserver?.let { center.removeObserver(it) }
        observer = null
        failureObserver = null
        nativePlayer.pause()
        nativePlayer.replaceCurrentItemWithPlayerItem(null)
    }

    private fun load() {
        check(!destroyed)
        unload()
        pendingSeek = null
        position.value = 0
        currentIndex.value = queue.index
        state.value = JdcrPlayerState.IDLE(queue.current)
        if (prepared) prepare()
    }

    override fun prepare() {
        check(!destroyed)
        prepared = true
        val source = queue.current ?: return
        if (stream != null) return
        if (nativePlayer.currentItem != null && state.value !is JdcrPlayerState.ERROR) return
        unload()
        if (source is JdcrMediaSourceData.Stream) return prepareStream(source)
        val url = when {
            source.uri.startsWith("/") -> NSURL.fileURLWithPath(source.uri)
            else -> NSURL.URLWithString(source.uri)?.takeIf { it.scheme != null }
        } ?: return fail("无效的媒体地址")
        val item = AVPlayerItem(uRL = url)
        nativePlayer.replaceCurrentItemWithPlayerItem(item)
        observer = center.addObserverForName(AVPlayerItemDidPlayToEndTimeNotification, item, NSOperationQueue.mainQueue) {
            if (nativePlayer.currentItem === item && !destroyed) onEnd()
        }
        failureObserver = center.addObserverForName(AVPlayerItemFailedToPlayToEndTimeNotification, item, NSOperationQueue.mainQueue) {
            if (nativePlayer.currentItem === item && !destroyed) fail(item.error?.localizedDescription ?: "播放中断")
        }
        state.value = JdcrPlayerState.PREPARING(source)
        if (playWhenReady) nativePlayer.rate = nativeSpeed(speed.value)
        watch(item)
    }

    private fun prepareStream(source: JdcrMediaSourceData.Stream) {
        state.value = JdcrPlayerState.PREPARING(source)
        val next = try {
            StreamPlayback(source) { event ->
                if (destroyed || queue.current !== source || stream == null) return@StreamPlayback
                when (event) {
                    StreamState.Playing -> state.value = JdcrPlayerState.PLAYING(source)
                    StreamState.Ended -> onEnd()
                    is StreamState.Error -> fail(event.msg, event.code)
                    else -> state.value = if (paused) JdcrPlayerState.PAUSE.Normal(source)
                        else JdcrPlayerState.PREPARING(source)
                }
            }
        } catch (error: IllegalStateException) {
            return fail(error.message ?: "无效的分片格式")
        }
        stream = next
        next.volume(nativePlayer.volume)
        next.start(playWhenReady)
    }

    private fun watch(item: AVPlayerItem) {
        ticker?.cancel()
        ticker = scope.launch {
            var ready = false
            while (isActive && nativePlayer.currentItem === item) {
                val error = item.error ?: nativePlayer.error
                if (error != null) {
                    fail(error.localizedDescription, error.code.toInt())
                    break
                }
                if (!ready && isReady()) {
                    ready = true
                    pendingSeek?.let {
                        pendingSeek = null
                        nativePlayer.seekToTime(CMTimeMake(it, 1000))
                    }
                    if (subtitleRequested) applySubtitle(item)
                }
                if (ready && nativePlayer.timeControlStatus == AVPlayerTimeControlStatusPaused && playWhenReady) {
                    playWhenReady = false
                    paused = true
                } else if (isPlaying()) {
                    playWhenReady = true
                    paused = false
                }
                if (pendingSeek == null) position.value = getCurrentPosition()
                state.value = when {
                    isPlaying() -> JdcrPlayerState.PLAYING(queue.current)
                    paused -> JdcrPlayerState.PAUSE.Normal(queue.current)
                    !ready || playWhenReady -> JdcrPlayerState.PREPARING(queue.current)
                    else -> JdcrPlayerState.READY(queue.current)
                }
                delay(progressIntervalMs)
            }
        }
    }

    private fun fail(message: String, code: Int = -1) {
        unload()
        playWhenReady = false
        state.value = JdcrPlayerState.ERROR(queue.current, JdcrPlayerError.SourceError(code, message))
    }

    private fun onEnd() {
        if (stream != null) {
            if (queue.select(queue.index + 1)) return load()
        } else if (queue.step(1, automatic = true)) return load()
        ticker?.cancel()
        position.value = getCurrentPosition()
        playWhenReady = false
        state.value = JdcrPlayerState.ENDED(queue.current)
        handlePlayEnded()
    }

    override fun start() {
        check(!destroyed)
        if (stream != null && state.value is JdcrPlayerState.ENDED) return
        isStopped = false
        paused = false
        playWhenReady = true
        stream?.let {
            it.play()
            return
        }
        if (state.value is JdcrPlayerState.ENDED) seekToMs(0)
        if (nativePlayer.currentItem == null) prepare() else nativePlayer.rate = nativeSpeed(speed.value)
    }
    override fun resume() = start()
    override fun pause() {
        cancelFallback()
        paused = true
        playWhenReady = false
        stream?.let {
            it.pause()
            if (stream === it && state.value !is JdcrPlayerState.ENDED) state.value = JdcrPlayerState.PAUSE.Normal(queue.current)
            return
        }
        nativePlayer.pause()
        if (stream != null) return
        if (nativePlayer.currentItem != null && state.value !is JdcrPlayerState.ENDED)
            state.value = JdcrPlayerState.PAUSE.Normal(queue.current)
    }
    override fun stop() {
        isStopped = true
        paused = false
        playWhenReady = false
        prepared = false
        load()
    }
    override fun reset() {
        stop()
        defaultMedia = null
        cleanPlayList()
    }
    override fun destroy() {
        if (destroyed) return
        unload()
        playWhenReady = false
        queue.replace(emptyList(), null)
        releaseSession()
    }

    override fun isPlaying() = if (stream != null) state.value is JdcrPlayerState.PLAYING else nativePlayer.timeControlStatus == AVPlayerTimeControlStatusPlaying
    override fun isReady() = if (stream != null) isPlaying() || paused else nativePlayer.currentItem?.status == AVPlayerItemStatusReadyToPlay
    override fun getCurrentPosition() = pendingSeek ?: millis(CMTimeGetSeconds(nativePlayer.currentTime()))
    override fun getDuration() = nativePlayer.currentItem?.let { millis(CMTimeGetSeconds(it.duration)) } ?: 0
    override fun getBufferedPosition(): Long {
        val ranges = nativePlayer.currentItem?.loadedTimeRanges ?: return getCurrentPosition()
        val now = nativePlayer.currentTime()
        for (value in ranges) {
            val range = (value as NSValue).CMTimeRangeValue
            if (CMTimeRangeContainsTime(range, now)) return millis(CMTimeGetSeconds(CMTimeRangeGetEnd(range)))
        }
        return getCurrentPosition()
    }
    private fun millis(seconds: Double) = if (seconds.isFinite() && seconds > 0) (seconds * 1000).toLong() else 0L

    override fun seekToMs(positionMs: Long) {
        val item = nativePlayer.currentItem ?: return
        position.value = positionMs.coerceAtLeast(0)
        if (isReady()) {
            pendingSeek = null
            nativePlayer.seekToTime(CMTimeMake(position.value, 1000))
        } else pendingSeek = position.value
        if (state.value is JdcrPlayerState.ENDED) watch(item)
    }
    override fun setVolume(volume: Float) {
        nativePlayer.volume = volume.coerceIn(0f, 1f)
        stream?.volume(nativePlayer.volume)
    }
    override fun applyRate(value: Float) { if (playWhenReady && stream == null) nativePlayer.rate = value }
    override fun selectSubtitle(language: String?) {
        subtitleRequested = true
        subtitleLanguage = language
        if (isReady()) nativePlayer.currentItem?.let(::applySubtitle)
    }
    private fun applySubtitle(item: AVPlayerItem) {
        val group = item.asset.mediaSelectionGroupForMediaCharacteristic(AVMediaCharacteristicLegible!!) ?: return
        val language = subtitleLanguage
        val option = group.options.filterIsInstance<AVMediaSelectionOption>().firstOrNull {
            language != null && it.extendedLanguageTag?.substringBefore('-').equals(language.substringBefore('-'), true)
        }
        item.selectMediaOption(option, group)
    }
}

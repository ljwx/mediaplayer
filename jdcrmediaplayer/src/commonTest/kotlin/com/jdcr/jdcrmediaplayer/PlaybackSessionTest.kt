@file:OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)

package com.jdcr.jdcrmediaplayer

import com.jdcr.jdcrmediaplayer.datasource.*
import com.jdcr.jdcrmediaplayer.define.*
import com.jdcr.jdcrmediaplayer.define.JdcrMediaSourceData.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.test.*
import kotlin.test.*

class PlaybackSessionTest {
    private val dispatcher = StandardTestDispatcher()
    private val clip = File("a", "a", continuedSource = File.ContinuedMediaSource(playEndAutoRemove = true, loopLastDefault = true))
    private val fallback = File("b", "b", continuedSource = File.ContinuedMediaSource(isDefaultSource = true))
    private lateinit var player: TestPlayer

    @BeforeTest fun setup() {
        Dispatchers.setMain(dispatcher)
        player = TestPlayer()
        player.setCurrentSource(clip)
        player.setDefaultSource(fallback)
        player.start()
    }
    @AfterTest fun cleanup() {
        player.destroy()
        Dispatchers.resetMain()
    }

    @Test fun rejectedHandoffDoesNotPause() {
        player.seekToMs(2400)
        assertFalse(player.handoff { assertEquals(2400, it.positionMs); false })
        assertTrue(player.playWhenReady)
    }
    @Test fun acceptedHandoffAndRestore() {
        player.seekToMs(2300)
        player.setPlaybackSpeed(1.5f)
        val output = player.checkpoint()!!
        assertTrue(player.handoff { it == output })
        assertFalse(player.playWhenReady)
        player.setPlaybackSpeed(1f)
        player.restore(output)
        assertEquals(output, player.checkpoint())
    }
    @Test fun staleHandoffDoesNotPauseReplacement() {
        player.handoff { player.setCurrentSource(fallback); true }
        assertTrue(player.playWhenReady)
    }
    @Test fun liveInputCannotBeHandedOff() {
        player.setCurrentSource(JdcrMediaSourceData.Stream("a", "", streamBuffer = JdcrAudioStreamBuffer(JdcrAudioStreamSourceFormat.BINARY)))
        assertFalse(player.handoff { error("不可交接") })
    }
    @Test fun completionRemovesOnlyCurrentAndLoopsDefault() {
        player.end()
        dispatcher.scheduler.runCurrent()
        assertSame(fallback, player.getCurrentMediaSource())
        player.end()
        dispatcher.scheduler.runCurrent()
        assertEquals(1, player.getPlayListSize())
        assertTrue(player.playWhenReady)
    }
    @Test fun selectingAnotherInstanceWithSameIdWinsOverPendingRemoval() {
        val next = clip.copy()
        player.setPlayList(listOf(clip, next), 0)
        player.end()
        player.seekItemIndex(1)
        dispatcher.scheduler.runCurrent()
        assertEquals(2, player.getPlayListSize())
        assertSame(next, player.getCurrentMediaSource())
        assertFalse(player.playWhenReady)
    }

    @Test fun stopCancelsFallback() {
        player.end()
        player.stop()
        dispatcher.scheduler.runCurrent()
        assertFalse(player.playWhenReady)
        assertSame(clip, player.getCurrentMediaSource())
    }
    @Test fun queuedNewItemWinsOverFallback() {
        player.end()
        val replacement = File("c", "c")
        player.addMediaSource(replacement)
        dispatcher.scheduler.runCurrent()
        assertSame(replacement, player.tail())
    }
    @Test fun highSpeedTimerHonorsPauseAndDestroy() {
        player.setPlaybackSpeed(8f)
        dispatcher.scheduler.advanceTimeBy(1001)
        assertEquals(7000L, player.getCurrentPosition())
        player.pause()
        dispatcher.scheduler.advanceTimeBy(1000)
        assertEquals(7000L, player.getCurrentPosition())
        player.destroy()
        dispatcher.scheduler.advanceTimeBy(1000)
        assertEquals(0L, player.getCurrentPosition())
    }
}

private class TestPlayer : PlaybackSession() {
    private val queue = PlaybackQueue()
    override var playWhenReady = false
    fun end() {
        playWhenReady = false
        state.value = JdcrPlayerState.ENDED(queue.current)
        handlePlayEnded()
    }
    fun tail() = lastSource()
    override fun applyRate(value: Float) = Unit
    override fun lastSource() = queue.last
    override fun getCurrentMediaSource() = queue.current
    override fun getPlayListSize() = queue.size
    override fun getCurrentIndex() = queue.index
    override fun setCurrentSource(source: JdcrMediaSourceData) = setPlayList(listOf(source))
    override fun setPlayList(mediaSources: List<JdcrMediaSourceData>, index: Int?) {
        cancelFallback()
        queue.replace(mediaSources, index)
    }
    override fun addMediaSource(mediaSource: JdcrMediaSourceData, index: Int?) {
        cancelFallback()
        queue.insert(mediaSource, index ?: queue.size)
    }
    override fun addPlayList(mediaSources: List<JdcrMediaSourceData>) = mediaSources.forEach { addMediaSource(it) }
    override fun cleanPlayList() = setPlayList(emptyList())
    override fun removeMediaSource(index: Int) { queue.remove(index) }
    override fun removeMediaSource(mediaSource: JdcrMediaSourceData) = queue.matching(mediaSource.id).forEach { queue.remove(it) }
    override fun seekItemIndex(index: Int) { queue.select(index) }
    override fun next() { queue.step(1) }
    override fun previous() { queue.step(-1) }
    override fun prepare() = Unit
    override fun isReady() = true
    override fun isPlaying() = playWhenReady
    override fun getDuration() = 20000L
    override fun getBufferedPosition() = 0L
    override fun getCurrentPosition() = position.value
    override fun seekToMs(positionMs: Long) { position.value = positionMs }
    override fun setVolume(volume: Float) = Unit
    override fun selectSubtitle(language: String?) = Unit
    override fun getRepeatMode() = queue.repeat
    override fun setRepeatMode(repeatMode: JdcrPlayerRepeatMode) { queue.repeat = repeatMode }
    override fun start() { isStopped = false; playWhenReady = true }
    override fun resume() = start()
    override fun pause() { playWhenReady = false }
    override fun stop() { isStopped = true; pause() }
    override fun reset() { stop(); cleanPlayList() }
    override fun destroy() = releaseSession()
}

package com.jdcr.jdcrmediaplayer

import com.jdcr.jdcrmediaplayer.define.*

/** 可重放媒体的交接信息。地址转换、接收端能力和授权由宿主决定。 */
data class PlaybackOutput(
    val source: JdcrMediaSourceData.File,
    val positionMs: Long,
    val playWhenReady: Boolean,
    val speed: Float,
)

fun Playback.checkpoint(): PlaybackOutput? {
    val file = getCurrentMediaSource() as? JdcrMediaSourceData.File ?: return null
    val ended = getState() is JdcrPlayerState.ENDED
    return PlaybackOutput(file, if (ended) 0 else getCurrentPosition().coerceAtLeast(0),
        !ended && playWhenReady, speed.value)
}

fun Playback.handoff(accept: (PlaybackOutput) -> Boolean): Boolean {
    val output = checkpoint() ?: return false
    if (!accept(output)) return false
    if (getCurrentMediaSource() === output.source) pause()
    return true
}

fun Playback.restore(output: PlaybackOutput) {
    require(output.speed in 0.5f..32f)
    pause()
    setCurrentSource(output.source)
    setPlaybackSpeed(output.speed)
    prepare()
    seekToMs(output.positionMs.coerceAtLeast(0))
    if (output.playWhenReady) start()
}

package com.jdcr.jdcrmediaplayer.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.viewinterop.UIKitViewController
import com.jdcr.jdcrmediaplayer.JdcrMediaPlayer
import com.jdcr.jdcrmediaplayer.define.Playback
import platform.AVKit.AVPlayerViewController

@Composable
internal actual fun rememberNativePlayer(): Playback = remember { JdcrMediaPlayer() }

@Composable
internal actual fun NativeSurface(player: Playback, showControls: Boolean, modifier: Modifier) {
    require(player is JdcrMediaPlayer)
    UIKitViewController(
        factory = { AVPlayerViewController().apply { this.player = player.nativePlayer } },
        modifier = modifier,
        update = { it.showsPlaybackControls = showControls },
        onRelease = { it.player = null },
    )
}

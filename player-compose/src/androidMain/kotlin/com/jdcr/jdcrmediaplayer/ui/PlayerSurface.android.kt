package com.jdcr.jdcrmediaplayer.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import com.jdcr.jdcrmediaplayer.JdcrMediaPlayer
import com.jdcr.jdcrmediaplayer.JdcrPlayerCore
import com.jdcr.jdcrmediaplayer.define.JdcrPlayerView
import com.jdcr.jdcrmediaplayer.define.Playback

@Composable
internal actual fun rememberNativePlayer(): Playback {
    val app = LocalContext.current.applicationContext
    return remember(app) { JdcrMediaPlayer(app) }
}

@Composable
internal actual fun NativeSurface(player: Playback, showControls: Boolean, modifier: Modifier) {
    require(player is JdcrPlayerCore)
    AndroidView(
        factory = { JdcrPlayerView(it).also(player::attach) },
        modifier = modifier,
        onRelease = player::detach,
        update = { it.useController = showControls },
    )
}

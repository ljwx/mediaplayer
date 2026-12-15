package com.jdcr.jdcrmediaplayer.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.jdcr.jdcrmediaplayer.Subtitles
import com.jdcr.jdcrmediaplayer.define.Playback

/** 播放器归调用点持有，移除画面不会中断音频。 */
@Composable
fun rememberJdcrPlayer(): Playback {
    val player = rememberNativePlayer()
    DisposableEffect(player) { onDispose { player.destroy() } }
    return player
}

@Composable
fun PlayerSurface(
    player: Playback,
    modifier: Modifier = Modifier,
    subtitles: Subtitles? = null,
    showControls: Boolean = false,
) {
    Box(modifier.background(Color.Black)) {
        key(player) { NativeSurface(player, showControls, Modifier.fillMaxSize()) }
        if (subtitles != null) {
            val progress = remember(player) { player.getProgressFlow() }.collectAsState(0L)
            val text by remember(subtitles, progress) { derivedStateOf { subtitles.textAt(progress.value) } }
            text?.let {
                BasicText(
                    it,
                    Modifier.align(Alignment.BottomCenter).padding(16.dp)
                        .background(Color.Black.copy(alpha = 0.65f)).padding(horizontal = 8.dp, vertical = 4.dp),
                    style = TextStyle(color = Color.White, fontSize = 18.sp, textAlign = TextAlign.Center),
                )
            }
        }
    }
}

@Composable
internal expect fun rememberNativePlayer(): Playback

@Composable
internal expect fun NativeSurface(player: Playback, showControls: Boolean, modifier: Modifier)

package com.jdcr.jdcrmediaplayer

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.jdcr.jdcrmediaplayer.define.*
import com.jdcr.jdcrmediaplayer.stream.*
import com.jdcr.jdcrpullrefresh.*
import kotlinx.coroutines.*
import kotlin.math.sin

@Composable
internal fun PlaybackProbe(player: Playback) {
    val progress by remember(player) { player.getProgressFlow() }.collectAsState(0L)
    val index by remember(player) { player.getCurrentIndexFlow() }.collectAsState(-1)
    var volume by remember { mutableFloatStateOf(1f) }
    var message by remember { mutableStateOf("开始播放后，观察播放时间与缓冲时间") }
    Text("第 ${index + 1} / ${player.getPlayListSize()} 条 · $progress ms")
    Text(message)
    FlowRow {
        TextButton({ player.pause() }) { Text("暂停") }
        TextButton({ player.resume() }) { Text("继续") }
        TextButton({ player.seekToMs(0) }) { Text("从头") }
        TextButton({ if (player.getPlayListSize() > 0) player.seekItemIndex(0) }) { Text("首条") }
        TextButton({
            message = "${player.getState().desc} · 就绪 ${player.isReady()} · 播放 ${player.isPlaying()}\n" +
                "位置 ${player.getCurrentPosition()} / ${player.getDuration()} ms · 缓冲 ${player.getBufferedPosition()} ms"
        }) { Text("读取状态") }
        listOf(JdcrPlayerRepeatMode.RepeatNo, JdcrPlayerRepeatMode.RepeatOne, JdcrPlayerRepeatMode.RepeatAll).forEach { mode ->
            TextButton({ player.setRepeatMode(mode); message = player.getRepeatMode().desc }) { Text(mode.desc) }
        }
    }
    Text("音量 ${(volume * 100).toInt()}%")
    Slider(volume, { volume = it; player.setVolume(it) })
}

@Composable
internal fun StreamLab(back: () -> Unit) {
    BackHandler(onBack = back)
    val context = LocalContext.current.applicationContext
    val scope = rememberCoroutineScope()
    var pcm by remember { mutableStateOf(true) }
    val player = remember(pcm) {
        JdcrAudioStreamPlayer(context, JdcrStreamSpec(format = if (pcm) JdcrAudioFormat.PCM_16 else JdcrAudioFormat.MP3))
    }
    val state by player.state.collectAsState()
    var job by remember { mutableStateOf<Job?>(null) }
    var sent by remember { mutableIntStateOf(0) }
    var message by remember { mutableStateOf("") }
    DisposableEffect(player) { onDispose { job?.cancel(); player.release() } }
    fun stop() { job?.cancel(); player.stop() }
    suspend fun sample() = withContext(Dispatchers.IO) {
        if (pcm) tone() else context.resources.openRawResource(R.raw.victor_test).use { it.readBytes() }
    }
    Scaffold { insets ->
        JdcrPullRefresh(onRefresh = {
            val size = sample().size
            message = "样本大小 $size 字节"
            if (size > 0) PullRefreshResult.Success else PullRefreshResult.Failure
        }, modifier = Modifier.padding(insets).fillMaxSize()) {
            Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)) {
                TextButton(back) { Text("‹  返回播放器") }
                Text("实时音频", style = MaterialTheme.typography.headlineMedium)
                Text("下拉检查样本。播放后应能听到声音，结束后状态变成 Ended。暂停时状态可能显示 Buffering。")
                Row {
                    FilterChip(pcm, { if (!pcm) { stop(); sent = 0; pcm = true; message = "" } }, { Text("PCM · 16 kHz") })
                    Spacer(Modifier.width(10.dp))
                    FilterChip(!pcm, { if (pcm) { stop(); sent = 0; pcm = false; message = "" } }, { Text("内置 MP3") })
                }
                Text("状态  ${(state as? JdcrAudioStreamPlayer.StreamState.Error)?.msg ?: state.javaClass.simpleName}")
                Text("已送入 $sent 字节  $message")
                Button({
                    stop()
                    sent = 0
                    job = scope.launch {
                        try {
                            val data = sample()
                            player.open()
                            player.play()
                            for (start in data.indices step 1024) {
                                val chunk = data.copyOfRange(start, minOf(start + 1024, data.size))
                                player.appendBytes(chunk)
                                sent += chunk.size
                                delay(if (pcm) 28L else 70L)
                            }
                            player.endOfStream()
                        } catch (e: java.io.IOException) {
                            player.stop()
                            message = e.message ?: "样本读取失败"
                        }
                    }
                }) { Text("从头分片播放") }
                Row {
                    TextButton(player::pause) { Text("暂停") }
                    TextButton(player::play) { Text("继续") }
                    TextButton({ stop() }) { Text("中止") }
                }
            }
        }
    }
}

internal fun tone(): ByteArray {
    val data = ByteArray(16_000 * 2 * 3)
    for (i in 0 until data.size / 2) {
        val value = (sin(i * 2 * Math.PI * 440 / 16_000) * 2400).toInt()
        data[i * 2] = value.toByte()
        data[i * 2 + 1] = (value shr 8).toByte()
    }
    return data
}

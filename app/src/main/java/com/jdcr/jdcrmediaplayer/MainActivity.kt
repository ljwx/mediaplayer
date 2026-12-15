package com.jdcr.jdcrmediaplayer

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.jdcr.jdcrmediaplayer.define.*
import com.jdcr.jdcrmediaplayer.test.*
import com.jdcr.jdcrmediaplayer.ui.*
import com.jdcr.jdcrmediaplayer.ui.theme.JdcrMediaPlayerTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent { JdcrMediaPlayerTheme { PlayerDemo() } }
    }
}

@Composable
private fun PlayerDemo() {
    var streamLab by remember { mutableStateOf(false) }
    if (streamLab) { StreamLab { streamLab = false }; return }
    val player = rememberJdcrPlayer()
    val context = LocalContext.current.applicationContext
    val scope = rememberCoroutineScope()
    val demo = remember(player) { DemoPlayback(context, player, scope) }
    val state by remember(player) { player.getStateFlow() }.collectAsState()
    val speed by player.speed.collectAsState()
    var output by remember { mutableStateOf<PlaybackOutput?>(null) }
    var message by remember { mutableStateOf("") }
    var captions by remember { mutableStateOf(false) }
    val sample = remember { Subtitles.parse("1\n00:00:00,000 --> 00:00:03,000\n外挂字幕示例\n\n2\n00:00:03,000 --> 00:00:06,000\n第二条字幕") }

    Scaffold { insets ->
        Column(Modifier.padding(insets).padding(16.dp).verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text("媒体播放", style = MaterialTheme.typography.headlineSmall)
            OutlinedButton({ demo.stop(); streamLab = true }) { Text("离线分片 · PCM 与 MP3 自测") }
            PlayerSurface(player, Modifier.fillMaxWidth().aspectRatio(16f / 9f),
                subtitles = sample.takeIf { captions }, showControls = true)
            Text(listOfNotNull(state.desc, state.source?.titleOrId(), (state as? JdcrPlayerState.ERROR)?.playError?.message)
                .joinToString(" · "))
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Button({ demo.play(*getTestList().toTypedArray()) }) { Text("播放列表") }
                Button(demo::playSequence) { Text("轮询播放") }
                Button({ demo.play(JdcrMediaSourceData.File("音频", answerAudio)) }) { Text("网络音频") }
                TextButton(player::previous) { Text("上一条") }
                TextButton(player::next) { Text("下一条") }
                TextButton(player::stop) { Text("停止") }
                TextButton(demo::stop) { Text("清空") }
            }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                for (value in listOf(0.5f, 1f, 1.5f, 2f, 4f, 8f, 16f, 32f)) {
                    FilterChip(speed == value, { player.setPlaybackSpeed(value) }, { Text("$value×") })
                }
            }
            FlowRow {
                TextButton({ captions = !captions }) { Text(if (captions) "关闭示例字幕" else "示例字幕") }
                TextButton({ (player as JdcrPlayer).captureStart() }) { Text("定格") }
                TextButton({ (player as JdcrPlayer).captureEnd() }) { Text("解除定格") }
                TextButton({
                    message = if (player.handoff { output = it; true }) "已模拟接收，进度 ${output?.positionMs} ms"
                        else "请选择可重放的媒体"
                }) { Text("模拟交接") }
                TextButton({ output?.let(player::restore) }, enabled = output != null) { Text("本地续播") }
            }
            PlaybackProbe(player)
            HorizontalDivider()
            Text("分片音频", style = MaterialTheme.typography.titleMedium)
            FlowRow {
                TextButton({ demo.playChunks { message = it } }) { Text("播放并缓存") }
                TextButton({ message = if (demo.replay()) "读取缓存" else "暂无缓存" }) { Text("重播") }
                TextButton({ demo.clearCache(); message = "已清除分片缓存" }) { Text("清除缓存") }
            }
            Text(message)
        }
    }
}

private fun JdcrMediaSourceData.titleOrId() = (this as? JdcrMediaSourceData.File)?.title ?: id

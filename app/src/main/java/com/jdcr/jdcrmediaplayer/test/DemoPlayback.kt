package com.jdcr.jdcrmediaplayer.test

import android.content.Context
import com.jdcr.jdcrmediaplayer.R
import com.jdcr.jdcrmediaplayer.datasource.*
import com.jdcr.jdcrmediaplayer.define.*
import com.jdcr.jdcrmediaplayer.util.JdcrStreamFileCache
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.first

class DemoPlayback(
    private val context: Context,
    private val player: Playback,
    private val scope: CoroutineScope,
) {
    private val cache = JdcrStreamFileCache(context)
    private var job: Job? = null
    private val mp3 = JdcrMediaMimeType.Encoded.MP3
    private val key = "audio_001"

    fun stop() {
        job?.cancel()
        job = null
        player.reset()
    }

    fun play(vararg items: JdcrMediaSourceData) {
        stop()
        player.setPlayList(items.toList())
        player.prepare()
        player.start()
    }

    fun playSequence() {
        stop()
        job = scope.launch {
            player.setDefaultSource(step1ConfigDefault.toSource())
            for (item in getTestList()) {
                val rule = item.continuedSource
                if (rule?.isDefaultSource == true) {
                    player.setDefaultSource(item)
                    continue
                }
                if (rule?.block == true) player.setCurrentSource(item) else {
                    player.addMediaSource(item)
                    player.seekItemLast()
                }
                player.prepare()
                player.start()
                val result = player.getStateFlow().first {
                    it is JdcrPlayerState.ERROR || it is JdcrPlayerState.ENDED && it.source === item
                }
                if (result is JdcrPlayerState.ERROR) return@launch
                delay(25)
            }
        }
    }

    fun playChunks(onError: (String) -> Unit) {
        val buffer = JdcrAudioStreamBuffer(JdcrAudioStreamSourceFormat.BINARY)
        play(JdcrMediaSourceData.Stream(key, "$JDCR_AUDIO_STREAM_URI/$key", mp3, buffer))
        job = scope.launch {
            try {
                withContext(Dispatchers.IO) {
                    val writer = cache.openWriter(key, mp3)
                    try {
                        context.resources.openRawResource(R.raw.victor_test).use { input ->
                            val chunk = ByteArray(1024)
                            while (true) {
                                val length = input.read(chunk)
                                if (length < 0) break
                                val bytes = chunk.copyOf(length)
                                buffer.append(bytes)
                                writer.writeBytes(bytes)
                                delay(200)
                            }
                        }
                        writer.finish() ?: throw java.io.IOException("本次缓存未保存，重播仍使用已有缓存")
                    } finally {
                        writer.cancel()
                    }
                }
            } catch (error: java.io.IOException) {
                onError(error.message ?: "读写失败")
            } finally {
                buffer.streamEnd()
            }
        }
    }

    fun replay(): Boolean {
        val file = cache.sourceOf(key, mp3) ?: return false
        play(file)
        return true
    }

    fun clearCache() {
        stop()
        cache.clearAll()
    }
}

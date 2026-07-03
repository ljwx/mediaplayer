package com.jdcr.jdcrmediaplayer.test

import android.annotation.SuppressLint
import android.content.Context
import android.util.Base64
import com.jdcr.jdcrmediaplayer.JdcrMediaPlayer
import com.jdcr.jdcrmediaplayer.R
import com.jdcr.jdcrmediaplayer.datasource.JdcrAudioStreamBuffer
import com.jdcr.jdcrmediaplayer.datasource.JdcrAudioStreamSourceFormat
import com.jdcr.jdcrmediaplayer.define.JDCR_AUDIO_STREAM_URI
import com.jdcr.jdcrmediaplayer.define.JdcrMediaMimeType
import com.jdcr.jdcrmediaplayer.define.JdcrMediaSourceData
import com.jdcr.jdcrmediaplayer.define.JdcrPlayer
import com.jdcr.jdcrmediaplayer.define.JdcrPlayerState
import com.jdcr.jdcrmediaplayer.util.JdcrPlayerLog
import com.jdcr.jdcrmediaplayer.util.JdcrStreamFileCache
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancelChildren
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

object Test {

    lateinit var player: JdcrMediaPlayer
    lateinit var coroutine: CoroutineScope
    private val channel = Channel<Any?>()


    private var medias = getTestList()

    val chunkId = "audio_001"
    private var preItem: JdcrMediaSourceData.File? = null

    private suspend fun getTestChunks(context: Context): List<String> {
        val mp3Bytes = context.resources
            .openRawResource(R.raw.victor_test)
            .use { it.readBytes() }

        val base64Chunks = mp3Bytes
            .asIterable()
            .chunked(1024)
            .map { chunk ->
                val bytes = chunk.toByteArray()
                Base64.encodeToString(bytes, Base64.NO_WRAP)
            }
        return base64Chunks
    }

    fun playChunk() {

        val cache = JdcrStreamFileCache()
        val file = cache.sourceOf(chunkId, JdcrMediaMimeType.Encoded.MP3)

        if (file != null) {
            JdcrPlayerLog.i("播放stream缓存文件")
            player.setCurrentSource(file)
            player.prepare()
            player.start()
        }

    }

    fun testMp3Base64ChunkPlay(
        context: Context,
        scope: CoroutineScope
    ) {
        val streamId = "test_mp3_base64_chunk"
        val streamUri = "$JDCR_AUDIO_STREAM_URI/$streamId"

        val streamBuffer = JdcrAudioStreamBuffer(
            sourceFormat = JdcrAudioStreamSourceFormat.BASE64,
        )

        val source = JdcrMediaSourceData.Stream(
            id = streamId,
            uri = streamUri,
            mimeType = JdcrMediaMimeType.Encoded.MP3,
            streamBuffer = streamBuffer
        )

        player.setCurrentSource(source)
        player.prepare()
        player.start()

        val cache = JdcrStreamFileCache()
        val writer = cache.openWriter(
            id = chunkId,
            mimeType = JdcrMediaMimeType.Encoded.MP3
        )

        scope.launch(Dispatchers.IO) {

            val base64Chunks = getTestChunks(context)

            base64Chunks.forEachIndexed { index, base64 ->
                val bytes = Base64.decode(base64, Base64.DEFAULT)
                streamBuffer.append(bytes)
                writer.writeBase64Chunk(base64)
                JdcrPlayerLog.d("模拟收到base64 mp3 chunk: index=$index, bytes=${bytes.size}")
                delay(200)
            }
            writer.finish()

            streamBuffer.streamEnd()
            JdcrPlayerLog.i("模拟base64 mp3 chunk发送完成")
        }
    }

    fun clearChunkCache() {
        val cache = JdcrStreamFileCache()
        cache.clearAll()
    }

    fun playAudio() {
        player.setCurrentSource(
            JdcrMediaSourceData.File(
                "111",
                "https://creation.codemao.cn/396/2e6d041859874760854319aadd34dc1e.mp3",
                JdcrMediaMimeType.Encoded.MP3
            )
        )
        player.prepare()
        player.start()
    }

    fun autoPlay() {
        medias = getTestList()
        player.setPlayList(medias)
        player.prepare()
        player.start()
    }

    @SuppressLint("NewApi")
    fun loopPlay() {
        coroutine.coroutineContext.cancelChildren()
        medias = getTestList()
        player.setDefaultSource(step1ConfigDefault.toSource())
        coroutine.launch {
            for (item in channel) {
                if (item is JdcrMediaSourceData.File) {
                    if (item.continuedSource?.block == true) {
                        player.setCurrentSource(item)
                    } else {
                        player.addMediaSource(item)
                        player.seekItemLast()
                    }
                    player.prepare()
                    player.start()
                }
            }
        }
        switch(player)
        channel.trySend(medias.removeFirst())
    }

    fun stop() {
        coroutine.coroutineContext.cancelChildren()
        player.cleanPlayList()
        player.stop()

    }

    fun clear() {
        player.cleanPlayList()
    }

    fun capture() {
        player.captureStart()
    }

    private fun switch(player: JdcrPlayer) {
        coroutine.launch {
            player.getStateFlow().collect {
                if (it is JdcrPlayerState.ENDED) {
                    var item = getNext()
                    if (item?.continuedSource?.isDefaultSource == true) {
                        Test.player.setDefaultSource(item)
                        item = getNext()
                    }
                    if (preItem?.continuedSource?.loopLastDefault == true) {
                    }
                    delay(25)
                    preItem = item
                    channel.trySend(item)
                }
            }
        }
    }

    @SuppressLint("NewApi")
    private fun getNext(): JdcrMediaSourceData.File? {
        if (medias.isEmpty()) {
            return null
        }
        return medias.removeFirst()
    }

}
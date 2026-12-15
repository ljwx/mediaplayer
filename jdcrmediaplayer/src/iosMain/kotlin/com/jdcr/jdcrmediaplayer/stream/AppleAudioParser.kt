@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package com.jdcr.jdcrmediaplayer.stream

import kotlinx.cinterop.*
import platform.AudioToolbox.*
import platform.CoreAudioTypes.*

internal fun checkAudio(status: Int, operation: String) {
    check(status == 0) { "$operation 失败，OSStatus=$status" }
}

internal class AudioPackets(
    val bytes: ByteArray,
    val descriptions: List<CValue<AudioStreamPacketDescription>> = emptyList(),
)

/** AudioFileStream 回调仅在 ParseBytes 调用期间有效，所有数据在回调返回前复制。 */
internal class AppleAudioParser(format: JdcrAudioFormat) : AutoCloseable {
    private val hint = when (format) {
        JdcrAudioFormat.MP3 -> kAudioFileMP3Type
        JdcrAudioFormat.AAC -> kAudioFileAAC_ADTSType
        JdcrAudioFormat.WAV -> kAudioFileWAVEType
        else -> error("不支持的实时音频格式 $format")
    }
    private val ref = StableRef.create(this)
    private var stream: AudioFileStreamID? = null
    private val packets = mutableListOf<AudioPackets>()
    private var failure: Exception? = null
    private var format: CValue<AudioStreamBasicDescription>? = null

    init {
        memScoped {
            val result = alloc<AudioFileStreamIDVar>()
            val status = AudioFileStreamOpen(ref.asCPointer(),
                staticCFunction { _, _, _, _ -> },
                staticCFunction { context, count, number, data, descriptions ->
                    val parser = context!!.asStableRef<AppleAudioParser>().get()
                    try {
                        val bytes = data!!.reinterpret<ByteVar>().readBytes(count.toInt())
                        val info = if (descriptions == null) emptyList()
                            else List(number.toInt()) { descriptions[it].readValue() }
                        parser.packets.add(AudioPackets(bytes, info))
                    } catch (error: Exception) {
                        parser.failure = error
                    }
                }, hint, result.ptr)
            if (status != 0) ref.dispose()
            checkAudio(status, "打开音频解析器")
            stream = result.value
        }
    }

    fun parse(bytes: ByteArray, offset: Int, length: Int): List<AudioPackets> {
        check(stream != null)
        packets.clear()
        bytes.usePinned {
            checkAudio(AudioFileStreamParseBytes(stream, length.toUInt(), it.addressOf(offset), 0u), "解析分片")
        }
        failure?.let { throw it }
        return packets
    }

    fun description(): CValue<AudioStreamBasicDescription> = format ?: memScoped {
        val data = alloc<AudioStreamBasicDescription>()
        val size = alloc<UIntVar> { value = sizeOf<AudioStreamBasicDescription>().toUInt() }
        checkAudio(AudioFileStreamGetProperty(stream, kAudioFileStreamProperty_DataFormat, size.ptr, data.ptr), "读取音频格式")
        data.readValue().also { format = it }
    }

    fun cookie(): ByteArray? = memScoped {
        val size = alloc<UIntVar>()
        val id = kAudioFileStreamProperty_MagicCookieData
        if (AudioFileStreamGetPropertyInfo(stream, id, size.ptr, null) != 0 || size.value == 0u) return null
        ByteArray(size.value.toInt()).also { bytes ->
            bytes.usePinned {
                checkAudio(AudioFileStreamGetProperty(stream, id, size.ptr, it.addressOf(0)), "读取解码参数")
            }
        }
    }

    override fun close() {
        val current = stream ?: return
        stream = null
        AudioFileStreamClose(current)
        ref.dispose()
    }
}

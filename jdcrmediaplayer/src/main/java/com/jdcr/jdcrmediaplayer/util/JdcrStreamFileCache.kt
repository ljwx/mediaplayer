package com.jdcr.jdcrmediaplayer.util

import android.net.Uri
import android.util.Base64
import com.jdcr.jdcrbase.app.JdcrAppUtils
import com.jdcr.jdcrmediaplayer.define.JdcrMediaMimeType
import com.jdcr.jdcrmediaplayer.define.JdcrMediaSourceData
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileOutputStream
import java.security.MessageDigest

class JdcrStreamFileCache {

    private val context = JdcrAppUtils.getAppContext()

    private val dirName = "/media/stream/cache/file"

    private val dir = File(context.applicationContext.cacheDir, dirName).apply {
        if (!exists()) mkdirs()
    }

    fun fileOf(id: String, mimeType: JdcrMediaMimeType): File {
        return File(dir, "${sha256(id)}.${extOf(mimeType)}")
    }

    fun sourceOf(id: String, mimeType: JdcrMediaMimeType): JdcrMediaSourceData.File? {
        val file = fileOf(id, mimeType)
        if (!file.exists() || file.length() <= 0L) {
            JdcrPlayerLog.i("流式缓存文件不存在:$id,$mimeType")
            return null
        }
        JdcrPlayerLog.i("匹配到流式缓存文件:$id,$mimeType")
        return JdcrMediaSourceData.File(
            id = id,
            uri = Uri.fromFile(file).toString(),
            mimeType = mimeType
        )
    }

    fun openWriter(id: String, mimeType: JdcrMediaMimeType): Writer {
        val finalFile = fileOf(id, mimeType)
        val tmpFile = File(dir, "${sha256(id)}.${extOf(mimeType)}.tmp")
        if (tmpFile.exists()) tmpFile.delete()
        return Writer(id, mimeType, tmpFile, finalFile)
    }

    fun clearAll(): Int {
        var count = 0
        dir.listFiles()?.forEach {
            if (it.isFile && it.delete()) count++
        }
        JdcrPlayerLog.i("已清除所有流式缓存文件")
        return count
    }

    class Writer(
        private val id: String,
        private val mimeType: JdcrMediaMimeType,
        private val tmpFile: File,
        private val finalFile: File
    ) {
        private val output = BufferedOutputStream(FileOutputStream(tmpFile))
        private var closed = false

        fun writeBytes(bytes: ByteArray) {
            if (closed || bytes.isEmpty()) return
            output.write(bytes)
        }

        fun writeBase64Chunk(base64: String) {
            val text = base64.trim()
            val index = text.indexOf("base64,")
            val payload = if (index >= 0) text.substring(index + "base64,".length) else text
            writeBytes(Base64.decode(payload, Base64.DEFAULT))
        }

        fun finish(): JdcrMediaSourceData.File? {
            if (closed) return toSourceOrNull()

            closed = true
            output.flush()
            output.close()
            JdcrPlayerLog.i("单个资源流式数据缓存完成")

            if (tmpFile.length() <= 0L) {
                tmpFile.delete()
                return null
            }

            if (finalFile.exists()) finalFile.delete()

            return if (tmpFile.renameTo(finalFile)) {
                toSourceOrNull()
            } else {
                tmpFile.delete()
                null
            }
        }

        fun cancel() {
            if (!closed) {
                closed = true
                runCatching { output.close() }
            }
            tmpFile.delete()
        }

        private fun toSourceOrNull(): JdcrMediaSourceData.File? {
            if (!finalFile.exists() || finalFile.length() <= 0L) return null

            JdcrPlayerLog.i("chunk流式缓存文件存在:${finalFile.path}")
            return JdcrMediaSourceData.File(
                id = id,
                uri = Uri.fromFile(finalFile).toString(),
                mimeType = mimeType
            )
        }
    }

    private fun extOf(mimeType: JdcrMediaMimeType): String {
        return when (mimeType) {
            JdcrMediaMimeType.Encoded.MP3 -> "mp3"
            JdcrMediaMimeType.Encoded.AAC -> "aac"
            JdcrMediaMimeType.Encoded.WAV -> "wav"
            JdcrMediaMimeType.Encoded.OGG -> "ogg"
            JdcrMediaMimeType.Encoded.MP4 -> "mp4"
            JdcrMediaMimeType.PCM -> "pcm"
        }
    }

    private fun sha256(value: String): String {
        val bytes = MessageDigest.getInstance("SHA-256")
            .digest(value.toByteArray(Charsets.UTF_8))
        return bytes.joinToString("") { "%02x".format(it) }
    }
}
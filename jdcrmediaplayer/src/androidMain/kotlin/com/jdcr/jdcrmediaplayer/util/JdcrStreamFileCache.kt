package com.jdcr.jdcrmediaplayer.util

import android.net.Uri
import android.content.Context
import com.jdcr.jdcrbase.app.JdcrAppUtils
import com.jdcr.jdcrmediaplayer.define.JdcrMediaMimeType
import com.jdcr.jdcrmediaplayer.define.JdcrMediaSourceData
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.security.MessageDigest

class JdcrStreamFileCache(context: Context = JdcrAppUtils.getAppContext()) : StreamFileCache {

    private val dirName = "/media/stream/cache/file"

    private val dir = File(context.applicationContext.cacheDir, dirName).apply {
        if (!exists()) mkdirs()
    }

    fun fileOf(id: String, mimeType: JdcrMediaMimeType): File {
        return File(dir, "${sha256(id)}.${mimeType.extension}")
    }

    override fun sourceOf(id: String, mimeType: JdcrMediaMimeType): JdcrMediaSourceData.File? {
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

    override fun openWriter(id: String, mimeType: JdcrMediaMimeType): Writer {
        val finalFile = fileOf(id, mimeType)
        val tmpFile = File.createTempFile(finalFile.name, ".tmp", dir)
        return Writer(id, mimeType, tmpFile, finalFile)
    }

    override fun clearAll(): Int {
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
    ) : StreamCacheWriter {
        private val output = BufferedOutputStream(FileOutputStream(tmpFile))
        private var closed = false
        private var completed: JdcrMediaSourceData.File? = null

        override fun writeBytes(bytes: ByteArray) {
            if (closed || bytes.isEmpty()) return
            try {
                output.write(bytes)
            } catch (failure: IOException) {
                cancel()
                throw failure
            }
        }

        override fun finish(): JdcrMediaSourceData.File? {
            if (closed) return completed
            closed = true
            try {
                output.close()
                if (tmpFile.length() > 0 && tmpFile.renameTo(finalFile)) completed = toSourceOrNull()
                return completed
            } finally {
                tmpFile.delete()
            }
        }

        override fun cancel() {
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

    private fun sha256(value: String): String {
        val bytes = MessageDigest.getInstance("SHA-256")
            .digest(value.toByteArray(Charsets.UTF_8))
        return bytes.joinToString("") { "%02x".format(it) }
    }
}
@file:OptIn(kotlin.ExperimentalUnsignedTypes::class, kotlinx.cinterop.ExperimentalForeignApi::class)

package com.jdcr.jdcrmediaplayer.util

import com.jdcr.jdcrmediaplayer.define.JdcrMediaMimeType
import com.jdcr.jdcrmediaplayer.define.JdcrMediaSourceData
import kotlinx.cinterop.*
import platform.CoreCrypto.CC_SHA256
import platform.Foundation.*
import platform.posix.*

private val files get() = NSFileManager.defaultManager
private val cacheLock = NSLock()

private inline fun <T> locked(action: () -> T): T {
    cacheLock.lock()
    return try { action() } finally { cacheLock.unlock() }
}

private fun fileSize(path: String): Long =
    (files.attributesOfItemAtPath(path, null)?.get(NSFileSize) as? NSNumber)?.longLongValue ?: 0L

private fun key(id: String): String {
    require(id.isNotEmpty())
    val digest = UByteArray(32)
    id.encodeToByteArray().usePinned { input ->
        digest.usePinned { out ->
            CC_SHA256(input.addressOf(0), input.get().size.toUInt(), out.addressOf(0))
        }
    }
    return digest.asByteArray().toHexString()
}

/** 缓存目录可被系统回收。不同账号应使用独立 namespace。 */
class JdcrStreamFileCache(
    namespace: String = "default",
    private val maxBytes: Long = 500L * 1024 * 1024,
) : StreamFileCache {
    private val root = NSSearchPathForDirectoriesInDomains(NSCachesDirectory, NSUserDomainMask, true).first() as String
    private val dir = "$root/jdcr-media/${key(namespace)}"

    init { require(maxBytes > 0) }

    fun fileOf(id: String, mimeType: JdcrMediaMimeType) = "$dir/${key(id)}.${mimeType.extension}"

    override fun sourceOf(id: String, mimeType: JdcrMediaMimeType): JdcrMediaSourceData.File? = locked {
        val path = fileOf(id, mimeType)
        if (fileSize(path) <= 0) return null
        files.setAttributes(mapOf<Any?, Any?>(NSFileModificationDate to NSDate()), path, null)
        JdcrMediaSourceData.File(id, NSURL.fileURLWithPath(path).absoluteString!!, mimeType)
    }

    private fun entries() = files.contentsOfDirectoryAtPath(dir, null).orEmpty()
        .filterIsInstance<String>().map { "$dir/$it" }

    override fun clearAll(): Int = locked {
        entries().count { files.removeItemAtPath(it, null) }
    }

    override fun openWriter(id: String, mimeType: JdcrMediaMimeType): StreamCacheWriter {
        val target = fileOf(id, mimeType)
        val temp = temporaryPath()
        return Writer(temp) { commit(temp, target, id, mimeType) }
    }

    internal fun temporaryPath(): String {
        check(files.createDirectoryAtPath(dir, true, null, null)) { "无法创建媒体缓存目录" }
        return "$dir/${NSUUID().UUIDString}.tmp"
    }

    internal fun reserveDownload(): String = locked {
        val path = temporaryPath()
        check(files.createFileAtPath(path, null, null)) { "无法预留下载位置" }
        path
    }

    internal fun acceptDownload(path: String, temp: String): Boolean = locked {
        files.fileExistsAtPath(temp) && fileSize(path) in 1..maxBytes && rename(path, temp) == 0
    }

    internal fun commit(temp: String, target: String, id: String, mimeType: JdcrMediaMimeType): JdcrMediaSourceData.File? = locked {
        val size = fileSize(temp)
        if (size !in 1..maxBytes || rename(temp, target) != 0) return null
        val others = entries().filter { it != target && !it.endsWith(".tmp") }
        var total = size + others.sumOf(::fileSize)
        if (total > maxBytes) {
            for (path in others.sortedBy { path ->
                (files.attributesOfItemAtPath(path, null)?.get(NSFileModificationDate) as? NSDate)?.timeIntervalSince1970
            }) {
                if (total <= maxBytes) break
                val bytes = fileSize(path)
                if (files.removeItemAtPath(path, null)) total -= bytes
            }
        }
        JdcrMediaSourceData.File(id, NSURL.fileURLWithPath(target).absoluteString!!, mimeType)
    }

    private inner class Writer(
        private val path: String,
        private val publish: () -> JdcrMediaSourceData.File?,
    ) : StreamCacheWriter {
        private val output = checkNotNull(fopen(path, "wb")) { "无法打开缓存文件" }
        private var closed = false
        private var written = 0L
        private var result: JdcrMediaSourceData.File? = null

        override fun writeBytes(bytes: ByteArray) {
            if (closed || bytes.isEmpty()) return
            if (bytes.size > maxBytes - written || bytes.usePinned {
                    fwrite(it.addressOf(0), 1uL, bytes.size.convert(), output).toLong() != bytes.size.toLong()
                }) {
                cancel()
                error("缓存超出容量或磁盘写入失败")
            }
            written += bytes.size
        }

        override fun finish(): JdcrMediaSourceData.File? {
            if (closed) return result
            closed = true
            try {
                if (fclose(output) == 0 && fileSize(path) == written) result = publish()
                return result
            } finally {
                unlink(path)
            }
        }

        override fun cancel() {
            if (closed) return
            closed = true
            fclose(output)
            unlink(path)
        }
    }
}

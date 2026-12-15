@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package com.jdcr.jdcrmediaplayer.util

import com.jdcr.jdcrmediaplayer.define.JdcrMediaSourceData
import kotlinx.coroutines.*
import platform.Foundation.*
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/** 显式缓存可完整下载的单文件。缓存键须包含账号、资源及版本信息。 */
suspend fun JdcrStreamFileCache.download(
    source: JdcrMediaSourceData.File,
    refresh: Boolean = false,
): JdcrMediaSourceData.File = withContext(Dispatchers.Default) {
    val type = requireNotNull(source.mimeType) { "缓存需要指定媒体类型" }
    val target = fileOf(source.id, type)
    if (!refresh) sourceOf(source.id, type)?.let { return@withContext source.copy(uri = it.uri) }
    val url = requireNotNull(NSURL.URLWithString(source.uri))
    require(url.scheme in listOf("https", "http") && !url.host.isNullOrEmpty())
    val temp = reserveDownload()
    try {
        downloadTo(url, temp)
        ensureActive()
        val cached = checkNotNull(commit(temp, target, source.id, type)) { "文件为空、超出容量或写入失败" }
        source.copy(uri = cached.uri)
    } finally {
        NSFileManager.defaultManager.removeItemAtPath(temp, null)
    }
}

private suspend fun JdcrStreamFileCache.downloadTo(url: NSURL, temp: String) = suspendCancellableCoroutine { continuation ->
    val task = NSURLSession.sharedSession.downloadTaskWithURL(url) { file, response, failure ->
        val http = response as? NSHTTPURLResponse
        val manager = NSFileManager.defaultManager
        if (!continuation.isActive) return@downloadTaskWithURL
        val path = file?.path
        val reason = when {
            failure != null -> failure.localizedDescription
            http?.statusCode != 200L -> "HTTP ${http?.statusCode}"
            http.MIMEType?.startsWith("text/") == true || http.MIMEType?.contains("mpegurl") == true -> "需要单个媒体文件"
            path == null -> "下载结果为空"
            !acceptDownload(path, temp) -> "缓存已清除、文件超限或无法保存"
            else -> null
        }
        if (reason != null) continuation.resumeWithException(IllegalStateException(reason))
        else continuation.resume(Unit) { _, _, _ -> manager.removeItemAtPath(temp, null) }
    }
    continuation.invokeOnCancellation { task.cancel() }
    task.resume()
}

package com.jdcr.jdcrmediaplayer.datasource

import android.net.Uri
import androidx.media3.common.C
import androidx.media3.datasource.*
import java.io.IOException
import java.io.InterruptedIOException

class JdcrAudioStreamDataSource(
    private val buffer: JdcrAudioStreamBuffer,
    private val uri: Uri
) : BaseDataSource(false) {
    private var opened = false
    override fun read(target: ByteArray, offset: Int, length: Int): Int {
        val size = try {
            buffer.read(target, offset, length)
        } catch (failure: InterruptedException) {
            Thread.currentThread().interrupt()
            throw InterruptedIOException()
        } catch (failure: IllegalStateException) {
            throw IOException(failure)
        }
        if (size > 0) bytesTransferred(size)
        return size
    }

    override fun open(dataSpec: DataSpec): Long {
        transferInitializing(dataSpec)
        if (dataSpec.position != 0L) throw IOException("实时流不支持随机定位")
        opened = true
        transferStarted(dataSpec)
        return C.LENGTH_UNSET.toLong()
    }

    override fun getUri() = uri

    override fun close() {
        if (opened) {
            opened = false
            transferEnded()
        }
    }

    class Factory(private val buffer: JdcrAudioStreamBuffer, private val uri: Uri) : DataSource.Factory {
        override fun createDataSource() = JdcrAudioStreamDataSource(buffer, uri)
    }
}

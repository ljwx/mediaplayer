package com.jdcr.jdcrmediaplayer.datasource

import android.net.Uri
import com.google.android.exoplayer2.upstream.DataSource
import com.google.android.exoplayer2.upstream.DataSpec
import com.jdcr.jdcrmediaplayer.util.JdcrPlayerLog

class JdcrMediaCacheSourceLogFactory(
    private val delegate: DataSource.Factory
) : DataSource.Factory {

    override fun createDataSource(): DataSource {
        val upstream = delegate.createDataSource()

        return object : DataSource by upstream {
            private var currentUri: Uri? = null

            override fun open(dataSpec: DataSpec): Long {
                currentUri = dataSpec.uri
                JdcrPlayerLog.d("准备读取资源,uri:${dataSpec.uri}, position:${dataSpec.position}")
                return upstream.open(dataSpec)
            }

            override fun close() {
                upstream.close()
                currentUri = null
            }
        }
    }
}
package com.jdcr.jdcrmediaplayer.datasource

import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import com.jdcr.jdcrmediaplayer.util.JdcrPlayerLog

class JdcrMediaCacheSourceLogFactory(
    private val delegate: DataSource.Factory
) : DataSource.Factory {

    override fun createDataSource(): DataSource {
        val upstream = delegate.createDataSource()

        return object : DataSource by upstream {

            override fun open(dataSpec: DataSpec): Long {
                JdcrPlayerLog.d("准备读取资源,scheme=${dataSpec.uri.scheme}, position:${dataSpec.position}")
                return upstream.open(dataSpec)
            }
        }
    }
}

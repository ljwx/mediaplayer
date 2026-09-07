package com.jdcr.jdcrmediaplayer.util

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import com.google.android.exoplayer2.C
import com.google.android.exoplayer2.database.DatabaseProvider
import com.google.android.exoplayer2.database.DefaultDatabaseProvider
import com.google.android.exoplayer2.source.DefaultMediaSourceFactory
import com.google.android.exoplayer2.source.MediaSourceFactory
import com.google.android.exoplayer2.upstream.DataSource
import com.google.android.exoplayer2.upstream.DataSpec
import com.google.android.exoplayer2.upstream.DefaultDataSource
import com.google.android.exoplayer2.upstream.DefaultHttpDataSource
import com.google.android.exoplayer2.upstream.DefaultLoadErrorHandlingPolicy
import com.google.android.exoplayer2.upstream.HttpDataSource
import com.google.android.exoplayer2.upstream.LoadErrorHandlingPolicy
import com.google.android.exoplayer2.upstream.TransferListener
import com.google.android.exoplayer2.upstream.cache.Cache
import com.google.android.exoplayer2.upstream.cache.CacheDataSource
import com.google.android.exoplayer2.upstream.cache.LeastRecentlyUsedCacheEvictor
import com.google.android.exoplayer2.upstream.cache.SimpleCache
import com.jdcr.jdcrbase.app.JdcrAppUtils
import com.jdcr.jdcrmediaplayer.config.JdcrPlayerErrorRetryConfig
import com.jdcr.jdcrmediaplayer.config.JdcrPlayerCacheConfig
import com.jdcr.jdcrmediaplayer.config.JdcrPlayerConfig
import com.jdcr.jdcrmediaplayer.datasource.JdcrMediaCacheSourceLogFactory
import com.jdcr.jdcrmediaplayer.datasource.JdcrMediaStreamSourceFactory
import java.io.File
import java.net.UnknownHostException

object JdcrPlayerUtils {

    private const val CACHE_DATABASE_NAME = "jdcr_media_player_cache.db"
    private const val CACHE_DATABASE_VERSION = 1

    private val applicationContext by lazy { JdcrAppUtils.getAppContext() }

    private val cacheDatabaseProvider: DatabaseProvider by lazy {
        DefaultDatabaseProvider(CacheDatabaseOpenHelper(applicationContext))
    }

    internal val cacheSourceDirName = "exoplayer/cache_source"

    private val SIZE_MB_UNIT = 1024 * 1024L

    private var cacheLock = Any()
    private val cacheMap = HashMap<String, Cache>()

    private fun buildCacheKey(cacheConfig: JdcrPlayerCacheConfig): String {
        return "${cacheSourceDirName}_${cacheConfig.cacheSizeMB}"
    }

    private fun getDefaultCache(cacheConfig: JdcrPlayerCacheConfig): Cache {
        val key = buildCacheKey(cacheConfig)
        synchronized(cacheLock) {
            return cacheMap.getOrPut(key) {
                val cacheDir = File(applicationContext.cacheDir, cacheSourceDirName)
                if (!cacheDir.exists()) {
                    cacheDir.mkdirs()
                }
                val evictor = LeastRecentlyUsedCacheEvictor(cacheConfig.cacheSizeMB * SIZE_MB_UNIT)
                SimpleCache(cacheDir, evictor, cacheDatabaseProvider)
            }
        }
    }

    private class CacheDatabaseOpenHelper(context: Context) : SQLiteOpenHelper(
        context.applicationContext,
        CACHE_DATABASE_NAME,
        null,
        CACHE_DATABASE_VERSION
    ) {
        override fun onCreate(db: SQLiteDatabase) = Unit

        override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) = Unit
    }

    private fun isOffline(e: Throwable?): Boolean {
        var cur = e
        repeat(4) {
            if (cur is UnknownHostException) return true
            if (cur is java.net.SocketTimeoutException) return true
            cur = cur?.cause
        }
        return false
    }

    private fun isHttp4xxNoRetry(e: Throwable?): Boolean {
        var cur = e
        repeat(4) {
            if (cur is HttpDataSource.InvalidResponseCodeException) {
                return (cur as HttpDataSource.InvalidResponseCodeException).responseCode in 400..499
            }
            cur = cur?.cause
        }
        return false
    }

    private fun getLoadErrorHandler(errorPolicy: JdcrPlayerErrorRetryConfig?): DefaultLoadErrorHandlingPolicy? {
        errorPolicy ?: return null
        return object : DefaultLoadErrorHandlingPolicy() {

            override fun getRetryDelayMsFor(loadErrorInfo: LoadErrorHandlingPolicy.LoadErrorInfo): Long {
                val e = loadErrorInfo.exception
                // 彻底离线、4xx 可直接不重试
                return if (isOffline(e) || isHttp4xxNoRetry(e)) {
                    C.TIME_UNSET
                } else {
                    super.getRetryDelayMsFor(loadErrorInfo)
                }

            }

            override fun getMinimumLoadableRetryCount(dataType: Int): Int {
                return when (dataType) {
                    C.DATA_TYPE_MANIFEST -> errorPolicy.manifestRetryTimes
                    C.DATA_TYPE_MEDIA_INITIALIZATION -> errorPolicy.initRetryTimes
                    C.DATA_TYPE_MEDIA -> errorPolicy.mediaRetryTimes
                    else -> errorPolicy.retryTimes
                }
            }
        }
    }

    fun getDefaultSourceFactory(config: JdcrPlayerConfig): MediaSourceFactory {

        val httpDataSourceFactory = DefaultHttpDataSource.Factory()
            .setAllowCrossProtocolRedirects(true)
            .setConnectTimeoutMs(config.timeout.connectMs)
            .setReadTimeoutMs(config.timeout.readMs)
            .setTransferListener(object : TransferListener {
                override fun onTransferInitializing(
                    source: DataSource,
                    dataSpec: DataSpec,
                    isNetwork: Boolean
                ) {

                }

                override fun onTransferStart(
                    source: DataSource,
                    dataSpec: DataSpec,
                    isNetwork: Boolean
                ) {
                    if (isNetwork) {
                        JdcrPlayerLog.i("走网络加载:${dataSpec.uri}, position=${dataSpec.position}")
                    }
                }

                override fun onBytesTransferred(
                    source: DataSource,
                    dataSpec: DataSpec,
                    isNetwork: Boolean,
                    bytesTransferred: Int
                ) {

                }

                override fun onTransferEnd(
                    source: DataSource,
                    dataSpec: DataSpec,
                    isNetwork: Boolean
                ) {
                    if (isNetwork) {
                        JdcrPlayerLog.i("网络加载结束:${dataSpec.uri}")
                    }
                }

            })

        //支持 http/https/file/content/asset 等多种 scheme
        val upstreamFactory = DefaultDataSource.Factory(applicationContext, httpDataSourceFactory)

        val cacheDataSourceFactory = if (config.localCache != null) {
            val factory = CacheDataSource.Factory()
                .setCache(getDefaultCache(config.localCache)) // 设置刚才的 Cache 实例
                .setUpstreamDataSourceFactory(upstreamFactory) // 未命中缓存时，使用网络数据源下载
                .setFlags(CacheDataSource.FLAG_IGNORE_CACHE_ON_ERROR) // 发生错误时忽略缓存，直接走网络
                .setEventListener(object : CacheDataSource.EventListener {
                    override fun onCachedBytesRead(cacheSizeBytes: Long, cachedBytesRead: Long) {
                        JdcrPlayerLog.i(
                            "触发走缓存,cacheSizeBytes=$cacheSizeBytes, cachedBytesRead=$cachedBytesRead"
                        )
                    }

                    override fun onCacheIgnored(reason: Int) {
                        JdcrPlayerLog.w("缓存被忽略,不走缓存,reason:$reason")
                    }

                })
            JdcrMediaCacheSourceLogFactory(factory)
        } else {
            null
        }

        val finalSourceFactory = cacheDataSourceFactory ?: upstreamFactory
        val delegate = DefaultMediaSourceFactory(finalSourceFactory)

        getLoadErrorHandler(config.retryConfig)?.let {
            delegate.setLoadErrorHandlingPolicy(it)
        }

        JdcrPlayerLog.i("资源配置已组装好:$finalSourceFactory")
        return JdcrMediaStreamSourceFactory(delegate)
    }

}

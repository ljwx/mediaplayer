package com.jdcr.jdcrmediaplayer.util

import android.content.Context
import androidx.media3.common.AudioAttributes
import androidx.media3.exoplayer.ExoPlayer
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import androidx.media3.common.C
import androidx.media3.database.DatabaseProvider
import androidx.media3.database.DefaultDatabaseProvider
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.exoplayer.source.MediaSource
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.exoplayer.upstream.DefaultLoadErrorHandlingPolicy
import androidx.media3.datasource.HttpDataSource
import androidx.media3.exoplayer.upstream.LoadErrorHandlingPolicy
import androidx.media3.datasource.cache.Cache
import androidx.media3.datasource.cache.CacheDataSource
import androidx.media3.datasource.cache.LeastRecentlyUsedCacheEvictor
import androidx.media3.datasource.cache.SimpleCache
import com.jdcr.jdcrbase.app.JdcrAppUtils
import com.jdcr.jdcrmediaplayer.config.JdcrPlayerErrorRetryConfig
import com.jdcr.jdcrmediaplayer.config.JdcrPlayerCacheConfig
import com.jdcr.jdcrmediaplayer.config.JdcrPlayerConfig
import com.jdcr.jdcrmediaplayer.datasource.JdcrMediaStreamSourceFactory
import java.io.File
import java.net.UnknownHostException

object JdcrPlayerUtils {

    /** 仅注入数据源，沿用 Media3 默认音频策略。适合预览、离线播放和时长探测。由调用方释放。 */
    fun createPlayer(context: Context, mediaSources: MediaSource.Factory): ExoPlayer =
        playerBuilder(context, mediaSources).build()

    private fun playerBuilder(context: Context, mediaSources: MediaSource.Factory) =
        ExoPlayer.Builder(context.applicationContext).setMediaSourceFactory(mediaSources)

    /** For hosts using MediaSession or custom data sources. The caller owns and releases the player. */
    fun createPlayer(
        context: Context,
        mediaSources: MediaSource.Factory,
        audioAttributes: AudioAttributes,
    ): ExoPlayer = playerBuilder(context, mediaSources)
        .setAudioAttributes(audioAttributes, true)
        .setHandleAudioBecomingNoisy(true)
        .build()

    private const val CACHE_DATABASE_NAME = "jdcr_media_player_cache.db"
    private const val CACHE_DATABASE_VERSION = 1

    internal const val cacheSourceDirName = "exoplayer/cache_source"
    private val caches = mutableMapOf<File, Cache>()

    @Synchronized
    private fun getDefaultCache(context: Context, config: JdcrPlayerCacheConfig): Cache {
        require(config.cacheSizeMB > 0)
        val dir = File(context.cacheDir, cacheSourceDirName)
        return caches.getOrPut(dir) {
            val database = DefaultDatabaseProvider(CacheDatabaseOpenHelper(context))
            SimpleCache(dir, LeastRecentlyUsedCacheEvictor(config.cacheSizeMB * 1024L * 1024), database)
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

    private fun skipRetry(error: Throwable): Boolean =
        generateSequence(error) { it.cause }.take(4).any {
            it is UnknownHostException || it is java.net.SocketTimeoutException ||
                it is HttpDataSource.InvalidResponseCodeException && it.responseCode in 400..499
        }

    private fun getLoadErrorHandler(errorPolicy: JdcrPlayerErrorRetryConfig?): DefaultLoadErrorHandlingPolicy? {
        errorPolicy ?: return null
        return object : DefaultLoadErrorHandlingPolicy() {

            override fun getRetryDelayMsFor(loadErrorInfo: LoadErrorHandlingPolicy.LoadErrorInfo): Long {
                return if (skipRetry(loadErrorInfo.exception)) C.TIME_UNSET
                else super.getRetryDelayMsFor(loadErrorInfo)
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

    fun getDefaultSourceFactory(config: JdcrPlayerConfig) =
        getDefaultSourceFactory(JdcrAppUtils.getAppContext(), config)

    fun getDefaultSourceFactory(context: Context, config: JdcrPlayerConfig): MediaSource.Factory {
        val applicationContext = context.applicationContext

        val httpDataSourceFactory = DefaultHttpDataSource.Factory()
            .setAllowCrossProtocolRedirects(true)
            .setConnectTimeoutMs(config.timeout.connectMs)
            .setReadTimeoutMs(config.timeout.readMs)
        //支持 http/https/file/content/asset 等多种 scheme
        val upstreamFactory = DefaultDataSource.Factory(applicationContext, httpDataSourceFactory)

        val cacheDataSourceFactory = if (config.localCache != null) {
            CacheDataSource.Factory()
                .setCache(getDefaultCache(applicationContext, config.localCache))
                .setUpstreamDataSourceFactory(upstreamFactory)
                .setFlags(CacheDataSource.FLAG_IGNORE_CACHE_ON_ERROR)
        } else null

        val finalSourceFactory = cacheDataSourceFactory ?: upstreamFactory
        val delegate = DefaultMediaSourceFactory(finalSourceFactory)

        getLoadErrorHandler(config.retryConfig)?.let {
            delegate.setLoadErrorHandlingPolicy(it)
        }

        return JdcrMediaStreamSourceFactory(delegate)
    }

}

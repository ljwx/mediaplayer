package com.jdcr.jdcrmediaplayer.config

import com.google.android.exoplayer2.C
import com.google.android.exoplayer2.audio.AudioAttributes

data class JdcrPlayerSourceTimeout(val connectMs: Int = 1000, val readMs: Int = 2000)

data class JdcrPlayerCacheConfig(
    val cacheSizeMB: Int = 500,
    val cacheDir: String = "exoplayer_cache",
)

data class JdcrPlayerErrorRetryConfig(
    val retryTimes: Int = 1,
    val manifestRetryTimes: Int = 1,
    val mediaRetryTimes: Int = 1,
    val initRetryTimes: Int = 1,
)

data class JdcrPlayerConfig(
    val timeout: JdcrPlayerSourceTimeout,
    val localCache: JdcrPlayerCacheConfig?,
    val retryConfig: JdcrPlayerErrorRetryConfig?,
    val progressIntervalMs: Long,
    val audioAttributes: AudioAttributes,
) {
    companion object {
        val DEFAULT = JdcrPlayerConfig(
            JdcrPlayerSourceTimeout(),
            JdcrPlayerCacheConfig(),
            JdcrPlayerErrorRetryConfig(),
            500,
            AudioAttributes.Builder().setUsage(C.USAGE_MEDIA)
                .setContentType(C.CONTENT_TYPE_MUSIC).build()
        )
    }
}
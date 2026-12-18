package com.jdcr.jdcrmediaplayer

import com.jdcr.jdcrmediaplayer.define.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*

/** 在主线程串行处理播放控制。原生引擎负责时间线和解码。 */
abstract class PlaybackSession : Playback {
    protected val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    protected val state = MutableStateFlow<JdcrPlayerState>(JdcrPlayerState.IDLE(null))
    protected val position = MutableStateFlow(0L)
    protected val currentIndex = MutableStateFlow(0)
    protected var defaultMedia: JdcrMediaSourceData? = null
    protected var isStopped = true
    protected var destroyed = false
        private set
    private val rate = MutableStateFlow(1f)
    private var scan: Job? = null
    private var fallback: Job? = null

    final override val speed = rate.asStateFlow()
    override fun getState() = state.value
    override fun getStateFlow() = state.asStateFlow()
    override fun getProgressFlow() = position.asStateFlow()
    override fun getCurrentIndexFlow() = currentIndex.asStateFlow()
    override fun setDefaultSource(default: JdcrMediaSourceData?) { defaultMedia = default }
    override fun seekItemLast() {
        if (getPlayListSize() > 0) seekItemIndex(getPlayListSize() - 1)
    }

    protected abstract fun applyRate(value: Float)
    protected abstract fun lastSource(): JdcrMediaSourceData?

    override fun setPlaybackSpeed(speed: Float) {
        check(!destroyed)
        require(speed in 0.5f..32f)
        if (rate.value == speed) return
        scan?.cancel()
        applyRate(nativeSpeed(speed))
        rate.value = speed
        if (speed > 4f) scan = scope.launch {
            while (isActive) {
                delay(1000)
                if (!isPlaying()) continue
                scanTarget(getCurrentPosition(), getDuration(), speed)?.let(::seekToMs)
            }
        }
    }

    protected fun cancelFallback() { fallback?.cancel() }

    /** 延后一轮主线程消息，让结束回调里的替换、追加或停止优先。 */
    protected open fun handlePlayEnded() {
        val ended = getCurrentMediaSource() ?: return
        val action = ended.endAction()
        if (action == EndAction.Keep) return
        cancelFallback()
        fallback = scope.launch {
            yield()
            if (isStopped || getState() !is JdcrPlayerState.ENDED || getCurrentMediaSource() !== ended) return@launch
            if (action.remove) removeMediaSource(getCurrentIndex())
            val source = defaultMedia ?: return@launch
            if (!action.loopDefault || isStopped) return@launch
            if (lastSource()?.uri != source.uri) addMediaSource(source)
            seekItemLast()
            prepare()
            start()
        }
    }

    protected fun releaseSession() {
        destroyed = true
        scope.cancel()
        defaultMedia = null
        state.value = JdcrPlayerState.IDLE(null)
        position.value = 0
        currentIndex.value = 0
    }
}

internal fun nativeSpeed(speed: Float) = if (speed > 4f) 1f else speed

internal fun scanTarget(position: Long, duration: Long, speed: Float): Long? {
    if (speed <= 4f || duration <= 0 || position !in 0 until duration) return null
    return position + minOf(duration - position, ((speed - 1f) * 1000).toLong())
}

/** 默认片段优先循环。普通片段只有明确自动移除后才允许回到默认片段。 */
internal enum class EndAction(val remove: Boolean, val loopDefault: Boolean) {
    Keep(false, false),
    LoopDefault(false, true),
    Remove(true, false),
    RemoveAndLoop(true, true)
}

internal fun JdcrMediaSourceData.endAction(): EndAction {
    val policy = (this as? JdcrMediaSourceData.File)?.continuedSource ?: return EndAction.Keep
    return when {
        policy.isDefaultSource == true -> EndAction.LoopDefault
        policy.playEndAutoRemove != true -> EndAction.Keep
        policy.loopLastDefault == true -> EndAction.RemoveAndLoop
        else -> EndAction.Remove
    }
}

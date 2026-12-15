package com.jdcr.jdcrmediaplayer

import com.jdcr.jdcrmediaplayer.define.JdcrMediaSourceData
import com.jdcr.jdcrmediaplayer.define.JdcrPlayerRepeatMode

/** 给只持有一个原生播放项的引擎使用。 */
internal class PlaybackQueue {
    private val items = mutableListOf<JdcrMediaSourceData>()
    var index = 0
        private set
    val current get() = items.getOrNull(index)
    val last get() = items.lastOrNull()
    val size get() = items.size
    var repeat: JdcrPlayerRepeatMode = JdcrPlayerRepeatMode.RepeatNo

    fun replace(sources: List<JdcrMediaSourceData>, start: Int?) {
        require(start == null || start in sources.indices)
        items.clear()
        items.addAll(sources)
        index = start ?: 0
    }

    fun insert(source: JdcrMediaSourceData, at: Int = size) {
        require(at in 0..size)
        if (size > 0 && at <= index) index++
        items.add(at, source)
    }

    fun remove(at: Int): Boolean {
        if (at !in items.indices) return false
        val reload = at == index
        items.removeAt(at)
        if (at < index || (index >= size && index > 0)) index--
        return reload
    }

    fun matching(id: String) = items.indices.reversed().filter { items[it].id == id }

    fun select(at: Int): Boolean {
        if (at !in items.indices) return false
        index = at
        return true
    }

    fun step(delta: Int, automatic: Boolean = false): Boolean {
        if (size == 0) return false
        if (automatic && repeat == JdcrPlayerRepeatMode.RepeatOne) return true
        val target = index + delta
        return select(if (repeat == JdcrPlayerRepeatMode.RepeatAll) target.mod(size) else target)
    }
}

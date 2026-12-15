package com.jdcr.jdcrmediaplayer

/** 外挂 SRT / WebVTT 纯文本字幕。文件读取与字符集转换由宿主负责。 */
class Subtitles private constructor(private val cues: List<Cue>) {
    private data class Cue(val start: Long, val end: Long, val text: String)
    private val maxDuration = cues.maxOfOrNull { it.end - it.start } ?: 0

    fun textAt(positionMs: Long): String? {
        var high = cues.size
        var low = 0
        while (low < high) {
            val mid = (low + high) ushr 1
            if (cues[mid].start <= positionMs) low = mid + 1 else high = mid
        }
        val lines = mutableListOf<String>()
        for (i in low - 1 downTo 0) {
            val cue = cues[i]
            if (positionMs - cue.start >= maxDuration) break
            if (positionMs < cue.end) lines.add(cue.text)
        }
        return lines.asReversed().joinToString("\n").ifEmpty { null }
    }

    companion object {
        private val clock = Regex("""(?:(\d{1,6}):)?([0-5]\d):([0-5]\d)[,.](\d{3})""")
        private fun time(raw: String): Long? {
            val (h, m, s, ms) = clock.matchEntire(raw)?.destructured ?: return null
            return ((h.toLongOrNull() ?: 0) * 3600 + m.toLong() * 60 + s.toLong()) * 1000 + ms.toLong()
        }

        fun parse(text: String): Subtitles {
            val cues = text.removePrefix("\uFEFF").replace("\r\n", "\n").replace('\r', '\n')
                .split(Regex("\n[ \\t]*\n")).mapNotNull { block ->
                    val lines = block.trim().lines()
                    val i = lines.indexOfFirst { "-->" in it }
                    if (i !in 0..1 || lines.first().startsWith("NOTE")) return@mapNotNull null
                    val start = time(lines[i].substringBefore("-->").trim()) ?: return@mapNotNull null
                    val end = time(lines[i].substringAfter("-->").trim().substringBefore(' ')) ?: return@mapNotNull null
                    val body = lines.drop(i + 1).joinToString("\n").trim()
                    if (end > start && body.isNotEmpty()) Cue(start, end, body) else null
                }
            return Subtitles(cues.sortedBy { it.start })
        }
    }
}

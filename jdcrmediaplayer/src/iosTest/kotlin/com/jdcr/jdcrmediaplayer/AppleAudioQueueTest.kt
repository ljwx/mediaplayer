package com.jdcr.jdcrmediaplayer

import com.jdcr.jdcrmediaplayer.stream.*
import com.jdcr.jdcrmediaplayer.stream.JdcrAudioStreamPlayer.StreamState
import platform.Foundation.*
import kotlin.test.*

class AppleAudioQueueTest {
    /** 静音 PCM 验证真实回收回调，覆盖销毁等待主队列导致的长时间阻塞。 */
    @Test fun silentPcmDrainsAndReleases() {
        check(NSThread.isMainThread)
        val stream = JdcrAudioStreamPlayer(JdcrStreamSpec(format = JdcrAudioFormat.PCM_16))
        val start = NSProcessInfo.processInfo.systemUptime
        try {
            stream.open()
            stream.appendBytes(ByteArray(16000))
            stream.endOfStream()
            stream.play()
            while (NSProcessInfo.processInfo.systemUptime - start < 5.0) {
                if (stream.state.value is StreamState.Ended || stream.state.value is StreamState.Error) break
                NSRunLoop.currentRunLoop.runUntilDate(NSDate.dateWithTimeIntervalSinceNow(0.02))
            }
            assertEquals<StreamState>(StreamState.Ended, stream.state.value)
        } finally {
            stream.release()
        }
        assertTrue(NSProcessInfo.processInfo.systemUptime - start < 5.0)
    }
}

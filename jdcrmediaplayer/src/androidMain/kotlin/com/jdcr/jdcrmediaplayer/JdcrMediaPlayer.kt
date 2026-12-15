package com.jdcr.jdcrmediaplayer

import android.content.Context
import android.graphics.Bitmap
import android.os.Handler
import android.os.Looper
import android.view.PixelCopy
import android.view.SurfaceView
import android.view.TextureView
import android.widget.FrameLayout.LayoutParams
import android.widget.ImageView
import com.jdcr.jdcrbase.app.JdcrAppUtils
import com.jdcr.jdcrmediaplayer.config.JdcrPlayerConfig
import com.jdcr.jdcrmediaplayer.define.JdcrPlayerView

class JdcrMediaPlayer(
    context: Context = JdcrAppUtils.getAppContext(),
    playerView: JdcrPlayerView? = null,
    config: JdcrPlayerConfig = JdcrPlayerConfig.DEFAULT
) : JdcrPlayerCore(context, playerView, config) {
    companion object {
        private var shared: JdcrMediaPlayer? = null
        fun instance(): JdcrMediaPlayer = shared?.takeUnless { it.destroyed }
            ?: JdcrMediaPlayer().also { shared = it }
    }

    override fun destroy() = runMain {
        if (shared === this) shared = null
        super.destroy()
    }

    private var overlay: ImageView? = null
    private var captureId = 0

    fun capturePreviewBitmap(): Bitmap? = (view?.videoSurfaceView as? TextureView)?.bitmap

    fun capturePreviewBitmap(result: (Bitmap?) -> Unit) {
        val surface = view?.videoSurfaceView as? SurfaceView ?: return result(capturePreviewBitmap())
        if (!surface.holder.surface.isValid || surface.width <= 0 || surface.height <= 0) return result(null)
        val bitmap = Bitmap.createBitmap(surface.width, surface.height, Bitmap.Config.ARGB_8888)
        try {
            PixelCopy.request(surface, bitmap, { code ->
                result(bitmap.takeIf { code == PixelCopy.SUCCESS && !destroyed && surface === view?.videoSurfaceView })
            }, Handler(Looper.getMainLooper()))
        } catch (_: IllegalArgumentException) {
            result(null)
        }
    }

    override fun captureStart() = runMain {
        captureEnd()
        val id = captureId
        val target = view ?: return@runMain
        capturePreviewBitmap { frame ->
            if (frame != null && id == captureId && view === target) {
                overlay = ImageView(target.context).apply {
                    setImageBitmap(frame)
                    target.addView(this, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
                }
            }
        }
    }

    override fun captureEnd() = runMain {
        captureId++
        overlay?.let { view?.removeView(it) }
        overlay = null
    }
}

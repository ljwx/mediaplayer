package com.jdcr.jdcrmediaplayer.define

import android.content.Context
import android.util.AttributeSet
import androidx.media3.ui.PlayerView

class JdcrPlayerView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : PlayerView(context, attrs, defStyleAttr) {

    init {
        useController = false
    }

}
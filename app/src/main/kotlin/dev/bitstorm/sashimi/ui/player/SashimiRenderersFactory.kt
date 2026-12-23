package dev.bitstorm.sashimi.ui.player

import android.content.Context
import android.os.Handler
import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.Renderer
import androidx.media3.exoplayer.mediacodec.MediaCodecInfo
import androidx.media3.exoplayer.mediacodec.MediaCodecSelector
import androidx.media3.exoplayer.video.MediaCodecVideoRenderer
import androidx.media3.exoplayer.video.VideoRendererEventListener

/** Media3's renderers, for every player in the app that shows a picture. */
@OptIn(UnstableApi::class)
internal open class SashimiRenderersFactory(
    context: Context,
) : DefaultRenderersFactory(context) {
    override fun buildVideoRenderers(
        context: Context,
        extensionRendererMode: Int,
        mediaCodecSelector: MediaCodecSelector,
        enableDecoderFallback: Boolean,
        eventHandler: Handler,
        eventListener: VideoRendererEventListener,
        allowedVideoJoiningTimeMs: Long,
        out: ArrayList<Renderer>,
    ) {
        out +=
            SashimiVideoRenderer(
                MediaCodecVideoRenderer
                    .Builder(context)
                    .setCodecAdapterFactory(codecAdapterFactory)
                    .setMediaCodecSelector(mediaCodecSelector)
                    .setAllowedJoiningTimeMs(allowedVideoJoiningTimeMs)
                    .setEnableDecoderFallback(enableDecoderFallback)
                    .setEventHandler(eventHandler)
                    .setEventListener(eventListener)
                    .setMaxDroppedFramesToNotify(MAX_DROPPED_VIDEO_FRAME_COUNT_TO_NOTIFY),
            )
    }
}

/**
 * Always gives the decoder something to draw on. With no screen (home pressed
 * while a video loads, a hero trailer before its page is up) Media3 on Android
 * 15+ starts it with no surface at all, and some decoders then draw only black
 * on the real one. Media3 lists makers it knows of and has no public switch;
 * without the mode it uses its off-screen surface, as on Android 14 and older.
 */
@OptIn(UnstableApi::class)
internal class SashimiVideoRenderer(
    builder: MediaCodecVideoRenderer.Builder,
) : MediaCodecVideoRenderer(builder) {
    override fun shouldUseDetachedSurface(codecInfo: MediaCodecInfo) = false
}

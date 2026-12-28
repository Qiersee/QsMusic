package app.qsmusic.feature.player

import android.graphics.Matrix
import android.view.TextureView
import androidx.annotation.OptIn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.key
import androidx.lifecycle.compose.LifecycleStartEffect
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.currentStateAsState
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.VideoSize
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.RenderersFactory
import androidx.media3.exoplayer.video.MediaCodecVideoRenderer
import androidx.media3.common.PlaybackException

// Only the full-frame video has an opaque fill behind the TextureView. Even a small
// amount of transparency (or a moving sheet) requires the live scene underneath.
internal fun videoCoversBackdrop(
    expanded: Boolean, inCover: Boolean, ready: Boolean, fadedIn: Boolean,
    pageOffset: Float, baseAlpha: Float,
): Boolean = expanded && !inCover && ready && fadedIn && pageOffset == 0f && baseAlpha == 1f

@OptIn(UnstableApi::class)
@Composable
internal fun MotionArtworkVideo(
    url: String,
    active: Boolean,
    onReadyChanged: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current.applicationContext
    val ready by rememberUpdatedState(onReadyChanged)
    var player by remember(url) { mutableStateOf<ExoPlayer?>(null) }
    var failed by remember(url) { mutableStateOf(false) }
    if (failed) return
    // ON_STOP must release even when Compose's frame clock has already been suspended.
    LifecycleStartEffect(url) {
        val loadControl = DefaultLoadControl.Builder()
            .setBufferDurationsMsForStreaming(2500, 6000, 750, 1500)
            .setBufferDurationsMsForLocalPlayback(1000, 2500, 250, 750)
            .setTargetBufferBytes(4 * 1024 * 1024)
            .build()
        // Artwork cannot produce audio, captions or timed metadata. Keep the main
        // audio player's track selection, clock and buffers entirely independent.
        val renderers = RenderersFactory { handler, listener, _, _, _ ->
            arrayOf(MediaCodecVideoRenderer.Builder(context)
                .setEventHandler(handler)
                .setEventListener(listener)
                .setAllowedJoiningTimeMs(5000L)
                .setEnableDecoderFallback(true)
                .build())
        }
        val video = ExoPlayer.Builder(context, renderers).setLoadControl(loadControl).build().apply {
            volume = 0f
            repeatMode = Player.REPEAT_MODE_ONE
            trackSelectionParameters = trackSelectionParameters.buildUpon()
                .setTrackTypeDisabled(C.TRACK_TYPE_AUDIO, true)
                .setMaxVideoSize(1440, 1920)
                .build()
            setMediaItem(MediaItem.fromUri(url))
        }
        player = video
        onStopOrDispose {
            player = null
            ready(false)
            video.clearVideoSurface()
            video.release()
        }
    }
    val exo = player ?: return
    key(exo) {
        VideoSurface(exo, active, { ready(true) }, {
            if (player === exo) {
                ready(false)
                failed = true
            }
        }, modifier)
    }
}

@OptIn(UnstableApi::class)
@Composable
private fun VideoSurface(exo: ExoPlayer, active: Boolean, onFirstFrame: () -> Unit, onFailed: () -> Unit, modifier: Modifier) {
    val latestFirstFrame by rememberUpdatedState(onFirstFrame)
    val lifecycle by LocalLifecycleOwner.current.lifecycle.currentStateAsState()
    val resumed = lifecycle.isAtLeast(Lifecycle.State.RESUMED)
    LaunchedEffect(exo, active, resumed) { exo.playWhenReady = active && resumed }

    val ref = remember(exo) { TextureRef() }
    fun fit(size: VideoSize) {
        val v = ref.view ?: return
        if (size.width <= 0 || size.height <= 0 || v.width <= 0 || v.height <= 0) return
        val videoAspect = size.width * size.pixelWidthHeightRatio / size.height
        val viewAspect = v.width.toFloat() / v.height
        val sx = if (videoAspect > viewAspect) videoAspect / viewAspect else 1f
        val sy = if (videoAspect > viewAspect) 1f else viewAspect / videoAspect
        if (ref.width == v.width && ref.height == v.height && ref.sx == sx && ref.sy == sy) return
        ref.width = v.width
        ref.height = v.height
        ref.sx = sx
        ref.sy = sy
        ref.transform.setScale(sx, sy, v.width / 2f, v.height / 2f)
        v.setTransform(ref.transform)
    }

    DisposableEffect(exo) {
        val listener = object : Player.Listener {
            override fun onRenderedFirstFrame() = latestFirstFrame()
            override fun onPlayerError(error: PlaybackException) = onFailed()
            override fun onVideoSizeChanged(videoSize: VideoSize) = fit(videoSize)
        }
        exo.addListener(listener)
        // Register before preparing so a fast local first frame cannot be missed.
        exo.prepare()
        onDispose {
            exo.removeListener(listener)
            ref.view = null
        }
    }

    AndroidView(
        factory = { ctx ->
            TextureView(ctx).also { tv ->
                ref.view = tv
                // Center-crop fills the view. Fade the containing layer, not the texture.
                tv.isOpaque = true
                tv.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ -> fit(exo.videoSize) }
                exo.setVideoTextureView(tv)
            }
        },
        modifier = modifier,
        onRelease = { ref.view = null },
    )
}

private class TextureRef {
    var view: TextureView? = null
    val transform = Matrix()
    var width = 0
    var height = 0
    var sx = 0f
    var sy = 0f
}

package app.qsmusic.feature.artist

import android.graphics.Matrix
import android.view.TextureView
import androidx.annotation.OptIn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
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

@OptIn(UnstableApi::class)
@Composable
internal fun ArtistMotionVideo(
    url: String,
    active: Boolean,
    onFirstFrame: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val latestFirstFrame by rememberUpdatedState(onFirstFrame)
    val exo = remember(url) {
        ExoPlayer.Builder(context).build().apply {
            volume = 0f
            repeatMode = Player.REPEAT_MODE_ONE
            trackSelectionParameters = trackSelectionParameters.buildUpon()
                .setTrackTypeDisabled(C.TRACK_TYPE_AUDIO, true)
                .setMaxVideoSize(1440, 1440)
                .build()
            setMediaItem(MediaItem.fromUri(url))
            prepare()
        }
    }
    val lifecycle by LocalLifecycleOwner.current.lifecycle.currentStateAsState()
    val resumed = lifecycle.isAtLeast(Lifecycle.State.RESUMED)
    LaunchedEffect(exo, active, resumed) { exo.playWhenReady = active && resumed }

    val ref = remember(exo) { ArtistTextureRef() }
    fun fit(size: VideoSize) {
        val v = ref.view ?: return
        if (size.width <= 0 || size.height <= 0 || v.width <= 0 || v.height <= 0) return
        val videoAspect = size.width * size.pixelWidthHeightRatio / size.height
        val viewAspect = v.width.toFloat() / v.height
        val sx = if (videoAspect > viewAspect) videoAspect / viewAspect else 1f
        val sy = if (videoAspect > viewAspect) 1f else viewAspect / videoAspect
        v.setTransform(Matrix().apply { setScale(sx, sy, v.width / 2f, v.height / 2f) })
    }

    DisposableEffect(exo) {
        val listener = object : Player.Listener {
            override fun onRenderedFirstFrame() = latestFirstFrame()
            override fun onVideoSizeChanged(videoSize: VideoSize) = fit(videoSize)
        }
        exo.addListener(listener)
        onDispose {
            exo.removeListener(listener)
            exo.release()
        }
    }

    AndroidView(
        factory = { ctx ->
            TextureView(ctx).also { tv ->
                ref.view = tv
                tv.isOpaque = false
                tv.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ -> fit(exo.videoSize) }
                exo.setVideoTextureView(tv)
            }
        },
        modifier = modifier,
        onRelease = { exo.clearVideoTextureView(it) },
    )
}

private class ArtistTextureRef { var view: TextureView? = null }

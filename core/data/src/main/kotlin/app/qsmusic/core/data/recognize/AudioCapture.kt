package app.qsmusic.core.data.recognize

import app.qsmusic.core.model.UiText

import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioPlaybackCaptureConfiguration
import android.media.AudioRecord
import android.media.MediaRecorder
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.os.IBinder
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withTimeout

enum class CaptureSource { Microphone, System }

@Singleton
class AudioCapture @Inject constructor(@ApplicationContext private val context: Context) {

    @Volatile internal var projectionWaiter: CompletableDeferred<MediaProjection>? = null

    fun screenCaptureIntent(): Intent =
        context.getSystemService(MediaProjectionManager::class.java).createScreenCaptureIntent()

    @SuppressLint("MissingPermission")
    fun record(source: CaptureSource, projectionData: Intent? = null): Flow<ShortArray> = flow {
        var projection: MediaProjection? = null
        val format = AudioFormat.Builder()
            .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
            .setSampleRate(SAMPLE_RATE)
            .setChannelMask(AudioFormat.CHANNEL_IN_MONO)
            .build()
        val minBuf = AudioRecord.getMinBufferSize(SAMPLE_RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
        val bufferBytes = maxOf(minBuf, SAMPLE_RATE * 2)
        val recorder = when (source) {
            CaptureSource.Microphone -> AudioRecord.Builder()
                .setAudioSource(MediaRecorder.AudioSource.MIC)
                .setAudioFormat(format)
                .setBufferSizeInBytes(bufferBytes)
                .build()
            CaptureSource.System -> {
                val data = requireNotNull(projectionData) { UiText.ScreenSharingPermissionRequired() }
                val waiter = CompletableDeferred<MediaProjection>().also { projectionWaiter = it }
                context.startForegroundService(
                    Intent(context, RecognizeCaptureService::class.java).putExtra(RecognizeCaptureService.EXTRA_DATA, data),
                )
                projection = withTimeout(5_000) { waiter.await() }
                val config = AudioPlaybackCaptureConfiguration.Builder(projection)
                    .addMatchingUsage(AudioAttributes.USAGE_MEDIA)
                    .addMatchingUsage(AudioAttributes.USAGE_GAME)
                    .addMatchingUsage(AudioAttributes.USAGE_UNKNOWN)
                    .build()
                AudioRecord.Builder()
                    .setAudioFormat(format)
                    .setBufferSizeInBytes(bufferBytes)
                    .setAudioPlaybackCaptureConfig(config)
                    .build()
            }
        }
        try {
            check(recorder.state == AudioRecord.STATE_INITIALIZED) { UiText.RecordingDeviceUnavailable() }
            recorder.startRecording()
            val chunk = ShortArray(SAMPLE_RATE / 10)
            while (currentCoroutineContext().isActive) {
                var filled = 0
                while (filled < chunk.size) {
                    val n = recorder.read(chunk, filled, chunk.size - filled)
                    if (n < 0) error(UiText.RecordingInterrupted() + " ($n)")
                    filled += n
                }
                emit(chunk.copyOf())
            }
        } finally {
            runCatching { recorder.stop() }
            recorder.release()
            projection?.stop()
            projectionWaiter = null
            if (source == CaptureSource.System) context.stopService(Intent(context, RecognizeCaptureService::class.java))
        }
    }.flowOn(Dispatchers.IO)

    companion object {
        const val SAMPLE_RATE = ShazamSignature.SAMPLE_RATE
    }
}

@dagger.hilt.android.AndroidEntryPoint
class RecognizeCaptureService : Service() {
    @Inject lateinit var capture: AudioCapture

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val manager = getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(NotificationChannel(CHANNEL, UiText.IdentifyMusic(), NotificationManager.IMPORTANCE_LOW))
        val notification = Notification.Builder(this, CHANNEL)
            .setSmallIcon(android.R.drawable.ic_btn_speak_now)
            .setContentTitle(UiText.IdentifyingMusic())
            .setOngoing(true)
            .build()
        startForeground(NOTIFICATION_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION)
        val data = intent?.let {
            if (android.os.Build.VERSION.SDK_INT >= 33) it.getParcelableExtra(EXTRA_DATA, Intent::class.java)
            else @Suppress("DEPRECATION") it.getParcelableExtra(EXTRA_DATA)
        }
        val waiter = capture.projectionWaiter
        if (data == null || waiter == null) {
            stopSelf()
            return START_NOT_STICKY
        }
        runCatching {
            val projection = getSystemService(MediaProjectionManager::class.java).getMediaProjection(android.app.Activity.RESULT_OK, data)
                ?: error(UiText.InvalidScreenSharingPermission())

            projection.registerCallback(object : MediaProjection.Callback() {}, null)
            waiter.complete(projection)
        }.onFailure { waiter.completeExceptionally(it); stopSelf() }
        return START_NOT_STICKY
    }

    companion object {
        const val EXTRA_DATA = "projection"
        private const val CHANNEL = "recognize"
        private const val NOTIFICATION_ID = 4001
    }
}

package app.qsmusic.core.data.player

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioDeviceCallback
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.media.AudioTrack
import android.os.Build
import android.os.Handler
import android.os.Looper
import java.lang.ref.WeakReference
import java.util.concurrent.CopyOnWriteArrayList
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

object AudioOutputTiming {
    private val tracks = CopyOnWriteArrayList<WeakReference<AudioTrack>>()
    private val state = MutableStateFlow<DeviceTiming?>(null)
    val current = state.asStateFlow()
    private var manager: AudioManager? = null
    private var prefs: android.content.SharedPreferences? = null
    private var selectedId: Int? = null
    private var legacy = 0
    private val media = AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA)
        .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build()

    private val callback = object : AudioDeviceCallback() {
        override fun onAudioDevicesAdded(addedDevices: Array<out AudioDeviceInfo>) = updateRoute()
        override fun onAudioDevicesRemoved(removedDevices: Array<out AudioDeviceInfo>) {
            if (removedDevices.any { it.id == selectedId }) {
                selectedId = null
                state.value = null
            }
            updateRoute()
        }
    }

    internal fun start(context: Context) {
        val app = context.applicationContext
        prefs = app.getSharedPreferences("output_timing", Context.MODE_PRIVATE)
        manager = app.getSystemService(AudioManager::class.java)
        manager?.registerAudioDeviceCallback(callback, Handler(Looper.getMainLooper()))
        updateRoute()
    }

    internal fun readLegacy(delayMs: Int) {
        if (legacy == delayMs) return
        legacy = delayMs
        state.value?.let { state.value = it.copy(manualMs = read(it.key, it.kind)) }
    }

    private fun read(key: String, kind: OutputKind): Int? {
        val store = prefs ?: return null
        val stored = if (store.contains(key)) store.getInt(key, Int.MIN_VALUE) else null
        return savedTiming(kind, stored, legacy)
    }

    fun setOffset(key: String, value: Int?, persist: Boolean = true) {
        val route = state.value?.takeIf { it.key == key } ?: return
        val ms = value?.coerceIn(-500, 500)
        if (persist) prefs?.edit()?.putInt(key, ms ?: Int.MIN_VALUE)?.apply()
        state.value = route.copy(manualMs = ms)
    }

    fun discardPreview(key: String) {
        val route = state.value?.takeIf { it.key == key } ?: return
        state.value = route.copy(manualMs = read(key, route.kind))
    }

    fun observe(track: AudioTrack, prioritize: Boolean = false) {
        if (prioritize) tracks.add(0, WeakReference(track)) else tracks.add(WeakReference(track))
    }

    internal fun updateRoute() {
        val audio = manager ?: return
        tracks.removeIf { it.get()?.state != AudioTrack.STATE_INITIALIZED }
        val actual = tracks.firstNotNullOfOrNull { ref ->
            val track = ref.get() ?: return@firstNotNullOfOrNull null
            runCatching { track.routedDevice }.getOrNull()
        }
        val route = actual ?: if (Build.VERSION.SDK_INT >= 33) {
            runCatching { audio.getAudioDevicesForAttributes(media).singleOrNull() }.getOrNull()
        } else null
        // Older releases return no route while paused. Retain the last connected output.
        if (route == null || selectedId == route.id) return
        val kind = when (route.type) {
            AudioDeviceInfo.TYPE_BUILTIN_SPEAKER, AudioDeviceInfo.TYPE_BUILTIN_SPEAKER_SAFE,
            AudioDeviceInfo.TYPE_BUILTIN_EARPIECE -> OutputKind.Speaker
            AudioDeviceInfo.TYPE_BLUETOOTH_A2DP, AudioDeviceInfo.TYPE_BLUETOOTH_SCO,
            AudioDeviceInfo.TYPE_BLE_HEADSET, AudioDeviceInfo.TYPE_BLE_SPEAKER,
            AudioDeviceInfo.TYPE_BLE_BROADCAST, AudioDeviceInfo.TYPE_HEARING_AID -> OutputKind.Bluetooth
            AudioDeviceInfo.TYPE_WIRED_HEADPHONES, AudioDeviceInfo.TYPE_WIRED_HEADSET,
            AudioDeviceInfo.TYPE_LINE_ANALOG -> OutputKind.Wired
            AudioDeviceInfo.TYPE_USB_DEVICE, AudioDeviceInfo.TYPE_USB_ACCESSORY,
            AudioDeviceInfo.TYPE_USB_HEADSET -> OutputKind.Usb
            else -> OutputKind.Other
        }
        val name = runCatching { route.productName.toString().trim() }.getOrDefault("")
        val address = runCatching { route.address }.getOrDefault("")
        val key = timingKey(kind, route.type, address, name)
        selectedId = route.id
        state.value = DeviceTiming(key, kind, name.takeUnless { it == Build.MODEL || it == address }.orEmpty(), read(key, kind))
    }

    internal fun stop() {
        manager?.unregisterAudioDeviceCallback(callback)
        manager = null
        prefs = null
        tracks.clear()
        selectedId = null
        legacy = 0
        state.value = null
    }
}

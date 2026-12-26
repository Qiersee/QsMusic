package app.qsmusic.core.data.spotify

import android.content.*
import android.os.*

import kotlinx.coroutines.flow.MutableStateFlow

object SoloistSettings {
    const val SERVICE = "app.qsmusic.soloist.Receiver"
    @Volatile var audible: AudiblePosition? = null
        internal set
    data class Output(val rate: Int, val channels: Int, val bits: Int,
                      val tier: String = "", val sourceBits: Int = 0) {
        val depth get() = sourceBits.takeIf { tier == "lossless" && (it == 16 || it == 24) }
    }
    data class Route(val trackId: String? = null, val label: String = "", val previous: String? = null,
                     val output: Output? = null) {
        fun outputFor(id: String) = output?.takeIf { trackId == id && label == "Soloist" }
        fun forTrack(id: String): String {
            if (trackId != id || label.isEmpty() || label == "×") return "—"
            return if (label.startsWith("WebView") && previous != null) "$previous → $label" else label
        }
    }
    val route = MutableStateFlow(Route())
    enum class Fallback { ACCOUNT, SOLOIST, TIMEOUT, PLAYBACK }
    val diagnostic = MutableStateFlow("")
    fun strict(c: Context) = c.packageName.endsWith(".preview") && prefs(c).getBoolean("strictEngine", false)
    fun setStrict(c: Context, on: Boolean) { prefs(c).edit().putBoolean("strictEngine", on).apply() }
    val fallback = MutableStateFlow<Fallback?>(null)
    private fun prefs(c: Context) = c.getSharedPreferences("soloist", Context.MODE_PRIVATE)
    fun pairedWith(c: Context, id: String?) = !id.isNullOrBlank() && prefs(c).getString("paired", null) == id
    fun enabled(c: Context) = prefs(c).getBoolean("prefer", false)
    fun enable(c: Context, value: Boolean) { prefs(c).edit().putBoolean("prefer", value).remove("nativePreferred").apply() }
    fun available(c: Context) = runCatching {
        if (Build.VERSION.SDK_INT >= 37 &&
            c.checkSelfPermission("android.permission.ACCESS_LOCAL_NETWORK") != android.content.pm.PackageManager.PERMISSION_GRANTED
        ) return@runCatching false
        c.packageManager.getServiceInfo(ComponentName(c.packageName, SERVICE), 0).enabled
    }.getOrDefault(false)
}

internal class SoloistLink(
    private val context: Context,
    private val id: String,
    position: Long,
    private var gain: Float,
    private val sample: (SpotifyPlayback, SoloistSettings.Output?) -> Unit,
    private val fallback: (Long, String) -> Unit,
) : ServiceConnection {
    private val main = Handler(Looper.getMainLooper())
    private var bound = false
    private var remote: Messenger? = null
    private var paused = false
    private var pendingFailure: String? = null
    private val progress = SoloistProgress(id, position)
    private var closed = false
    private val timeout = Runnable { fail(false) }
    private fun now() = SystemClock.elapsedRealtime()
    private val inbox = Messenger(Handler(Looper.getMainLooper()) { message ->
        if (!closed && message.sendingUid == remoteUid) {
            when (message.what) {
                3 -> fail()
                4 -> fail(reason = "PAIR")
                5 -> fail(reason = "EXPIRED")
                6 -> fail(reason = "VERIFY")
                2 -> {
                    val data = message.data
                    val pos = data.getLong("position")
                    if (progress.sample(data.getString("id"), pos, now())) {
                        arm()
                        val output = if (data.containsKey("rate")) SoloistSettings.Output(
                            data.getInt("rate"), data.getInt("channels"), data.getInt("bits"),
                            data.getString("tier").orEmpty(), data.getInt("depth")
                        ) else null
                        val received = now()
                        val duration = data.getLong("duration")
                        val heardPos = heardPosition(pos, data.getLong("queued"),
                            received - data.getLong("observed", received), duration)
                        SoloistSettings.audible = AudiblePosition(id, heardPos,
                            app.qsmusic.core.model.monotonicMs())
                        sample(SpotifyPlayback(id, false, heardPos, duration, received), output)
                    }
                }
            }
        }
        true
    })
    private var remoteUid = -1
    fun open(): Boolean {
        val pkg = context.packageName
        bound = runCatching {
            remoteUid = context.applicationInfo.uid
            context.bindService(Intent().setClassName(pkg, SoloistSettings.SERVICE), this, Context.BIND_AUTO_CREATE)
        }.getOrDefault(false)
        if (bound) { progress.resume(now()); arm() }
        return bound
    }
    private fun arm() {
        main.removeCallbacks(timeout)
        main.postDelayed(timeout, (progress.deadline - now()).coerceAtLeast(0))
    }
    private fun fail(disconnected: Boolean = true, reason: String = if (disconnected) "CONNECT" else "TIMEOUT") {
        if (closed) return
        if (paused) {
            if (disconnected && pendingFailure == null) pendingFailure = reason
            return
        }
        progress.fallback(now(), disconnected)?.let { position ->
            close()
            fallback(position, reason)
        }
    }
    override fun onServiceConnected(name: ComponentName, service: IBinder) {
        if (closed) return
        remote = Messenger(service)
        if (!paused) send(1)
    }
    override fun onServiceDisconnected(name: ComponentName) { remote = null; fail() }
    override fun onNullBinding(name: ComponentName) = fail()
    override fun onBindingDied(name: ComponentName) = fail()
    private fun send(code: Int) {
        val m = remote ?: return
        try {
            m.send(Message.obtain(null, code).apply {
                replyTo = inbox
                data = Bundle().apply {
                    putString("id", id)
                    putLong("position", progress.position)
                    putFloat("gain", gain)
                }
            })
        } catch (_: RemoteException) { fail() }
    }
    fun pause() { SoloistSettings.audible = null; paused = true; progress.pause(); main.removeCallbacks(timeout); send(2) }
    fun resume() {
        paused = false
        progress.resume(now())
        pendingFailure?.let { fail(reason = it); return }
        arm()
        send(if (progress.started) 3 else 1)
    }
    fun seek(pos: Long) { SoloistSettings.audible = null; progress.seek(pos, now()); if (!paused) arm(); send(4) }
    fun gain(value: Float) { gain = value; send(5) }
    fun wake() { send(7) }
    fun close(handoff: Boolean = false, continuous: Boolean = false) {
        if (closed) return
        closed = true
        progress.close()
        main.removeCallbacks(timeout)
        SoloistSettings.audible = null
        send(if (continuous) 8 else 6)
        if (bound) {
            val release = Runnable { runCatching { context.unbindService(this) } }
            if (handoff && remote != null) main.postDelayed(release, 750L) else release.run()
        }
        remote = null
    }
}

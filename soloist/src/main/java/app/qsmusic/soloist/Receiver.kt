package app.qsmusic.soloist

import android.app.Service
import app.qsmusic.core.data.spotify.SoloistTimeline
import android.content.Intent
import android.os.*
import dev.lelonio.square.playback.soloist.SoloistRuntime as Runtime
import dev.lelonio.square.playback.soloist.ZeroConf
import java.io.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.sync.withLock
import okhttp3.*
import org.json.JSONObject

class Receiver : Service() {
    companion object {
        enum class State { Idle, Starting, Discovering, DiscoveryFailed, SignedOut, Dns, Network, Pairing, Ready, Error, Expired, Invalid }
        val status = MutableStateFlow(State.Idle)
        private val client = OkHttpClient.Builder().proxy(java.net.Proxy.NO_PROXY)
            .followRedirects(false).followSslRedirects(false).build()
        var deviceName: String? = null
            private set
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val sound = Audio()
    private var child: java.lang.Process? = null
    private var socket: WebSocket? = null
    private var auth: Boolean? = null
    private val connected get() = auth == true
    private var authWatch: Job? = null
    private var networkWatch: Job? = null
    private var registration = 0
    private var announced = false

    private fun refreshPairing() {
        if (!setup || failed || connected) return
        if (ConnectionSignals.canPair(setup, auth, deviceName)) status.value = State.Pairing
        else if (auth == false) status.value = State.Discovering
        val (port, path) = announcement ?: return
        if (announced) return
        announced = true
        val ticket = ++registration
        try {
            ZeroConf.announce(this, port, path) { name ->
                scope.launch {
                    if (registration != ticket || failed || !setup || connected) return@launch
                    if (name.isNullOrBlank()) fail(State.DiscoveryFailed)
                    else {
                        deviceName = name
                        refreshPairing()
                    }
                }
            }
        } catch (_: Exception) { fail(State.DiscoveryFailed) }
    }

    private fun withdraw() {
        registration++
        deviceName = null
        announced = false
        ZeroConf.withdraw(this)
    }

    private fun networkError(code: Int) {
        if (connected || failed || networkWatch?.isActive == true) return
        networkWatch = scope.launch {
            delay(10_000)
            if (!connected && !failed && setup) fail(if (code == 6) State.Dns else State.Network)
        }
    }

    private var retries = 0
    private var portWatch: Job? = null
    private var reply: Messenger? = null
    private var requested = ""
    private var seekAfterStart = 0L
    private var playing = false
    private var nearEnd = false
    private var failed = false
    private var setup = false
    private var announcement: Pair<Int, String>? = null
    private var fifoGuard: RandomAccessFile? = null
    private var poll: Job? = null
    private var probe: Job? = null
    private var audioThread: Thread? = null
    @Volatile private var audioActive = false

    private var queue = QueueBridge()
    private var continuing: String? = null
    private var handoff: Job? = null
    private var tier = ""
    private var depth = 0

    private fun respond(what: Int, id: String = "", position: Long = 0, duration: Long = 0) {
        runCatching {
            reply?.send(Message.obtain(null, what).apply {
                data = Bundle().apply {
                    putString("id", id)
                    putLong("position", position)
                    putLong("duration", duration)
                    if (what == 2) sound.format?.let {
                        putInt("rate", it.rate)
                        putInt("channels", it.channels)
                        putInt("bits", it.bits)
                        putString("tier", tier)
                        putInt("depth", depth)
                        putLong("queued", sound.delayMs())
                        putLong("observed", SystemClock.elapsedRealtime())
                    }
                }
            })
        }
    }

    private val binder = Messenger(Handler(Looper.getMainLooper()) { msg ->
        if (msg.sendingUid == applicationInfo.uid && msg.what == 10) {
            setup = true
            if (requested.isEmpty()) sound.allowed = true
            refreshPairing()
        } else if (msg.sendingUid == applicationInfo.uid) {
            if (msg.what in 2..8 && reply?.binder != msg.replyTo?.binder) return@Handler true
            when (msg.what) {
                1 -> {
                    val next = msg.data.getString("id").orEmpty()
                    val follow = next == continuing && playing && connected && sound.allowed
                    continuing = null
                    handoff?.cancel()
                    queue = QueueBridge()
                    tier = ""
                    depth = 0
                    if (!follow && sound.allowed) sound.silence()
                    nearEnd = false
                    reply = msg.replyTo
                    requested = next
                    seekAfterStart = msg.data.getLong("position")
                    sound.gain = msg.data.getFloat("gain", 1f).coerceIn(0f, 1f)
                    playing = true
                    if (failed || !requested.matches(Regex("[a-zA-Z0-9]{22}"))) reportFailure()
                    else if (follow) {
                        seekAfterStart = 0
                        command("get_state")
                        watchPlayback()
                        handoff = scope.launch {
                            delay(1400)
                            if (playing && requested == next) startSong()
                        }
                    } else if (connected) startSong()
                    else if (!setup && status.value == State.Pairing) respond(4)
                }
                2 -> { handoff?.cancel(); probe?.cancel(); playing = false; poll?.cancel(); sound.silence(); command("pause") }
                3 -> {
                    // Wait for the transport to confirm the requested URI before resuming PCM.
                    playing = true
                    if (connected) { command("play"); watchPlayback(); probeState() }
                }
                4 -> {
                    val position = msg.data.getLong("position")
                    if (!connected || seekAfterStart > 0) seekAfterStart = position
                    else { command("seek", position); probeState() }
                }
                5 -> sound.gain = msg.data.getFloat("gain").coerceIn(0f, 1f)
                6 -> { handoff?.cancel(); probe?.cancel(); poll?.cancel(); requested = ""; playing = false; sound.silence(); command("pause"); reply = null }
                7 -> if (connected) command("get_state")
                8 -> {
                    continuing = queue.expected
                    reply = null
                    poll?.cancel()
                    handoff?.cancel()
                    if (continuing == null) {
                        playing = false
                        sound.silence()
                        command("pause")
                    } else handoff = scope.launch {
                        delay(650)
                        if (reply == null) {
                            playing = false
                            continuing = null
                            sound.silence()
                            command("pause")
                        }
                    }
                }
                11 -> { setup = false; withdraw(); if (requested.isEmpty()) { sound.silence(); command("pause") } }
            }
        }
        true
    })
    override fun onBind(intent: Intent) = binder.binder

    private fun command(name: String, position: Long? = null, uri: String? = null) {
        val payload = JSONObject().put("type", "command").put("command", name)
        if (name == "get_queue") payload.put("limit", 1)
        if (position != null) payload.put("position_ms", position)
        if (uri != null) payload.put("uri", uri)
        socket?.send(payload.toString())
    }

    private fun startSong() {
        if (!playing || requested.isEmpty()) return
        command("play", uri = "spotify:track:$requested")
        watchPlayback()
        probeState()
    }

    private fun watchPlayback() {
        poll?.cancel()
        poll = scope.launch {
            while (isActive) {
                delay(if (nearEnd || !sound.allowed) 125 else 400)
                if (playing) command("get_state")
            }
        }
    }

    private fun probeState() {
        probe?.cancel()
        probe = scope.launch {
            delay(120)
            if (playing && connected) command("get_state")
            delay(260)
            if (playing && connected) command("get_state")
        }
    }

    private fun event(e: JSONObject) {
        when (e.optString("type")) {
            "auth_state" -> {
                val ready = e.opt("logged_in") as? Boolean ?: return
                val wasConnected = connected
                auth = ready
                if (ready) {
                    networkWatch?.cancel()
                    status.value = State.Ready
                    if (!wasConnected) startSong()
                } else if (wasConnected) {
                    fail(State.SignedOut)
                } else refreshPairing()
            }
            "queue_changed" -> {
                if (!playing || reply == null) return
                val upcoming = e.optJSONArray("upcoming") ?: return
                val first = upcoming.optJSONObject(0)
                val uri = if (upcoming.length() == 0) null else
                    first?.optJSONObject("item")?.optString("uri") ?: return
                queue.response(SoloistTimeline.next(requested), uri, first?.optString("source") == "autoplay")
                    ?.let {
                        command("add_to_queue", uri = "spotify:track:$it")
                        command("get_queue")
                    }
            }
            "playback_state" -> {
                if (!playing || e.optString("status") != "playing") return
                val item = e.optJSONObject("item")
                val uri = item?.optString("uri")
                // An inspected queue is not permission to play it. Only message 8
                // authorizes the short natural handoff while the new owner binds.
                if (item == null || !acceptsPlaybackUri(uri, requested, continuing)) {
                    if (sound.allowed) sound.silence()
                    return
                }
                if (reply == null) return
                handoff?.cancel()
                e.optJSONObject("audio_quality")?.let { quality ->
                    tier = quality.optString("tier")
                    depth = quality.optInt("source_bit_depth", 0)
                }
                if (seekAfterStart > 0) {
                    command("seek", seekAfterStart)
                    seekAfterStart = 0
                    return
                }
                sound.allowed = true
                val p = e.optJSONObject("position") ?: return
                if (SystemClock.elapsedRealtime() - sound.lastWrite !in 0..2000 || sound.lastWrite == 0L) return
                val now = System.currentTimeMillis()
                val duration = item.optJSONObject("decorations")?.optJSONObject("playback")?.optLong("duration_ms") ?: 0L
                if (p.optDouble("speed", 1.0) <= 0.0) return
                val position = Frames.position(now, p.optLong("position_ms"), p.optLong("timestamp_ms", now), duration)
                nearEnd = duration > 0 && duration - position <= 3000L
                if (reply != null && queue.inspect(SoloistTimeline.next(requested), duration - position,
                        e.optJSONObject("available_actions")?.has("add_to_queue") == true)) command("get_queue")
                respond(2, requested, position, duration)
            }
        }
    }

    private fun connect(port: Int) {
        if (socket != null || port !in 1..65535 || failed) return
        portWatch?.cancel()
        socket = client.newWebSocket(Request.Builder().url("ws://127.0.0.1:$port").build(), object : WebSocketListener() {
            override fun onOpen(webSocket: WebSocket, response: Response) {
                scope.launch {
                    if (webSocket !== socket || failed) return@launch
                    authWatch?.cancel()
                    authWatch = launch {
                        val start = SystemClock.elapsedRealtime()
                        while (socket === webSocket && !failed && !connected) {
                            if (!setup && requested.isNotEmpty() && auth == false &&
                                SystemClock.elapsedRealtime() - start >= 5_000) {
                                respond(4)
                                break
                            }
                            command("get_auth_state")
                            delay(1500)
                        }
                    }
                }
            }
            override fun onMessage(webSocket: WebSocket, text: String) {
                scope.launch {
                    if (webSocket === socket && !failed) runCatching { event(JSONObject(text)) }
                }
            }
            override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                scope.launch { socketClosed(webSocket, port) }
            }
            override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
                scope.launch { socketClosed(webSocket, port) }
            }
        })
    }

    private fun socketClosed(source: WebSocket, port: Int) {
        if (failed || socket !== source) return
        socket = null
        if (connected || retries >= 2) { fail(); return }
        retries++
        scope.launch { delay(250L * retries); connect(port) }
    }

    private fun reportFailure() = respond(when (status.value) {
        State.SignedOut -> 4
        State.Expired -> 5
        State.Invalid -> 6
        else -> 3
    })

    private fun fail(state: State = State.Error) {
        if (failed) return
        failed = true
        status.value = state
        reportFailure()
        shutdown()
    }

    override fun onCreate() {
        super.onCreate()
        status.value = State.Starting
        scope.launch {
            try {
                val fifo = File(cacheDir, "output")
                val builder = withContext(Dispatchers.IO) {
                    SoloistManager.files.withLock {
                        if (Install.installed(Runtime.binary(this@Receiver)) == null) return@withContext null
                    }
                    val dir = Runtime.install(this@Receiver)
                    Runtime.writeResolver(this@Receiver, dir)
                    LocalControl.clear(File(dir, "data"))
                    val key = Runtime.key(this@Receiver)
                    require(key.isNotBlank())
                    fifo.delete()
                    android.system.Os.mkfifo(fifo.path, 384)
                    ProcessBuilder(Runtime.command(this@Receiver, dir) + listOf(
                        "-n", "QsMusic Soloist", "-D", File(dir, "data").path,
                        "-C", File(dir, "cache").path, "-z", "128", "-i", "100",
                        "-w", "127.0.0.1:0", "-v", "-k", key
                    )).directory(dir).redirectErrorStream(true).apply {
                        Runtime.environment(this@Receiver, dir, environment())
                        environment()["SQUARE_PCM_FIFO"] = fifo.path
                    }
                }
                ensureActive()
                if (builder == null) { fail(State.Invalid); return@launch }
                fifoGuard = RandomAccessFile(fifo, "rw")
                val process = builder.start()
                child = process
                portWatch = launch watch@{
                    val data = File(Runtime.home(this@Receiver), "data")
                    repeat(60) {
                        delay(150)
                        val port = withContext(Dispatchers.IO) { LocalControl.port(data) }
                        if (port != null) {
                            connect(port)
                            return@watch
                        }
                    }
                    if (socket == null) fail()
                }
                audioActive = true
                audioThread = Thread({
                    runCatching { android.os.Process.setThreadPriority(android.os.Process.THREAD_PRIORITY_URGENT_AUDIO) }
                    try {
                        DataInputStream(BufferedInputStream(FileInputStream(fifo), 65536)).use {
                            sound.read(it) { audioActive }
                        }
                    } catch (_: Exception) {
                        if (audioActive) scope.launch { fail() }
                    }
                }, "QsSoloistAudio").apply {
                    isDaemon = true
                    start()
                }
                withContext(Dispatchers.IO) {
                    process.inputStream.bufferedReader().useLines { lines ->
                        for (raw in lines) {
                            ensureActive()
                            val line = ConnectionSignals.clean(raw)
                            ConnectionSignals.socket(line)?.let { port -> scope.launch { connect(port) } }
                            ConnectionSignals.networkError(line)?.let { code -> scope.launch { networkError(code) } }
                            ConnectionSignals.endpoint(line)?.let { endpoint ->
                                scope.launch {
                                    if (announcement != endpoint && announced) withdraw()
                                    announcement = endpoint
                                    refreshPairing()
                                }
                            }
                        }
                    }
                }
                val exit = withContext(Dispatchers.IO) { process.waitFor() }
                fail(if (exit == 10) State.Expired else State.Error)
            } catch (e: CancellationException) { throw e }
            catch (_: Exception) { fail() }
        }
    }

    private fun shutdown() {
        audioActive = false
        audioThread?.interrupt()
        audioThread = null
        portWatch?.cancel()
        handoff?.cancel()
        probe?.cancel()
        poll?.cancel()
        socket?.cancel()
        socket = null
        authWatch?.cancel()
        networkWatch?.cancel()
        withdraw()
        sound.silence()
        child?.let { process ->
            process.destroy()
            if (process.isAlive) android.os.Handler(Looper.getMainLooper()).postDelayed({
                if (process.isAlive) process.destroyForcibly()
            }, 500)
        }
        fifoGuard?.close()
        fifoGuard = null
        child = null
    }
    override fun onDestroy() {
        status.value = State.Idle
        scope.cancel()
        shutdown()
        super.onDestroy()
    }
}

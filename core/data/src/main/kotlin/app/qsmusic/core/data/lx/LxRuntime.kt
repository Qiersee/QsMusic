package app.qsmusic.core.data.lx

import android.content.Context
import androidx.javascriptengine.IsolateStartupParameters
import androidx.javascriptengine.JavaScriptSandbox
import app.qsmusic.core.model.AudioQuality
import app.qsmusic.core.model.Track
import kotlinx.coroutines.*
import kotlinx.coroutines.guava.await
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.*

internal object LxRuntime {
    private val lock = Mutex()
    data class Result(val capabilities: Map<String, List<String>>, val url: String? = null)

    suspend fun evaluate(context: Context, script: String, track: Track? = null, quality: AudioQuality? = null): Result =
        withContext(Dispatchers.IO) {
            withTimeout(9000) {
                lock.withLock {
                    check(JavaScriptSandbox.isSupported())
                    JavaScriptSandbox.createConnectedInstanceAsync(context.applicationContext).await().use { sandbox ->
                        val params = IsolateStartupParameters()
                        if (sandbox.isFeatureSupported(JavaScriptSandbox.JS_FEATURE_ISOLATE_MAX_HEAP_SIZE))
                            params.setMaxHeapSizeBytes(32L * 1024 * 1024)
                        params.setMaxEvaluationReturnSizeBytes(512 * 1024)
                        sandbox.createIsolate(params).use { js ->
                            suspend fun eval(code: String) = js.evaluateJavaScriptAsync(code).await()
                            val meta = buildJsonObject {
                                LxSource.metadata(script).forEach { (k, v) -> put(k, v) }
                                put("rawScript", script)
                            }
                            val runtime = context.assets.open("lx-runtime.js").bufferedReader().use { it.readText() }
                            eval("$runtime($meta); ''")
                            eval(script + "\n;''")
                            val end = android.os.SystemClock.elapsedRealtime() + 7500
                            var requests = 0
                            suspend fun receive(kind: String): JsonObject {
                                while (true) {
                                    val remaining = end - android.os.SystemClock.elapsedRealtime()
                                    check(remaining > 0)
                                    val msg = Json.parseToJsonElement(eval("__lxPoll()")).jsonObject
                                    when (msg["kind"]?.jsonPrimitive?.content) {
                                        kind -> return msg
                                        null -> delay(20)
                                        "http" -> {
                                            check(++requests <= 8)
                                            val id = msg.getValue("id").jsonPrimitive.int
                                            val response = runCatching { LxNetwork.execute(msg, remaining) }.getOrNull()
                                            eval("__lxReply($id,$response); ''")
                                        }
                                        else -> error("Invalid event")
                                    }
                                }
                            }
                            val sources = LxSource.capabilities(receive("ready").getValue("data").jsonObject)
                            if (sources.isEmpty()) throw UnsupportedOperationException()
                            check(eval("__lxReady()") == "yes")
                            if (track == null) Result(sources) else {
                                val request = LxSource.request(track, requireNotNull(quality), sources)
                                if (request == null) Result(sources) else {
                                    eval("__lxPlay($request); ''")
                                    Result(sources, LxSource.playbackUrl(receive("url").getValue("url")))
                                }
                            }
                        }
                    }
                }
            }
        }
}

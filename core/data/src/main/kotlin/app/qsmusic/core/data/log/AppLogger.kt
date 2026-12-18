package app.qsmusic.core.data.log

import android.content.Context
import android.content.SharedPreferences
import android.os.Build
import android.os.Process
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import java.io.File
import java.io.FileOutputStream
import java.io.PrintWriter
import java.io.StringWriter
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.Executors

/**
 * Lightweight rolling file logger with crash capture, secret redaction, export and sharing support.
 */
object AppLogger {
    private const val PREFS = "app_logs"
    private const val KEY_ENABLED = "enabled"
    private const val MAX_FILE_BYTES = 1024L * 1024L // 1 MB per file (up to 2 files)

    private val executor = Executors.newSingleThreadExecutor { r ->
        Thread(r, "qs-logger").apply { isDaemon = true }
    }
    private val lineFormat = SimpleDateFormat("yyyy-MM-dd HH:mm:ss.SSS", Locale.US)
    private val fileFormat = SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US)
    // Discard the rest of a sensitive line, including multi-cookie and quoted values.
    private val secretRegex = Regex(
        """(?i)(?<![a-z0-9])((?:[a-z0-9_-]*(?:token|cookie|password|secret|authorization|sessionid)|sk|api_sig|play_auth|api_key|music_u|sp_dc|sessdata|refresh_key))["']?[ \t]*[:=][^\r\n]*""",
    )

    @Volatile private var prefs: SharedPreferences? = null
    @Volatile private var logDir: File? = null
    @Volatile private var enabled: Boolean = true
    @Volatile private var appVersion: String = "unknown"
    @Volatile private var initialized: Boolean = false

    private val _version = MutableStateFlow(0)
    val version: StateFlow<Int> = _version.asStateFlow()

    fun init(context: Context) {
        if (initialized) return
        synchronized(this) {
            if (initialized) return
            val app = context.applicationContext
            prefs = app.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            enabled = prefs?.getBoolean(KEY_ENABLED, true) ?: true
            logDir = File(app.filesDir, "logs").apply { mkdirs() }
            appVersion = runCatching {
                val info = app.packageManager.getPackageInfo(app.packageName, 0)
                "${info.versionName} (${info.longVersionCode})"
            }.getOrDefault("unknown")

            val previous = Thread.getDefaultUncaughtExceptionHandler()
            Thread.setDefaultUncaughtExceptionHandler { thread, throwable ->
                runCatching {
                    writeSync("F", "Crash", "Uncaught exception on ${thread.name}", throwable)
                }
                previous?.uncaughtException(thread, throwable)
            }

            initialized = true
            i("App", "Started version=$appVersion sdk=${Build.VERSION.SDK_INT} device=${Build.MANUFACTURER} ${Build.MODEL}")
        }
    }

    fun isEnabled(): Boolean = enabled

    fun setEnabled(value: Boolean) {
        enabled = value
        prefs?.edit()?.putBoolean(KEY_ENABLED, value)?.apply()
        if (value) i("App", "Logging enabled")
        _version.update { it + 1 }
    }

    fun i(tag: String, message: String) = log("I", tag, message, null)
    fun w(tag: String, message: String, throwable: Throwable? = null) = log("W", tag, message, throwable)
    fun e(tag: String, message: String, throwable: Throwable? = null) = log("E", tag, message, throwable)

    private fun log(level: String, tag: String, message: String, throwable: Throwable?) {
        if (!enabled || logDir == null) return
        val ts = synchronized(lineFormat) { lineFormat.format(Date()) }
        val entry = formatEntry(ts, level, tag, message, throwable)
        executor.execute {
            appendRaw(entry)
            _version.update { it + 1 }
        }
    }

    private fun writeSync(level: String, tag: String, message: String, throwable: Throwable?) {
        if (!enabled || logDir == null) return
        val ts = synchronized(lineFormat) { lineFormat.format(Date()) }
        appendRaw(formatEntry(ts, level, tag, message, throwable))
    }

    private fun formatEntry(ts: String, level: String, tag: String, message: String, throwable: Throwable?): String {
        val sb = StringBuilder()
        sb.append(ts).append(" [").append(level).append('/').append(tag).append("] ")
            .append(redact(message)).append('\n')
        if (throwable != null) {
            val sw = StringWriter()
            throwable.printStackTrace(PrintWriter(sw))
            sb.append(redact(sw.toString()))
            if (!sb.endsWith('\n')) sb.append('\n')
        }
        return sb.toString()
    }

    internal fun redact(text: String): String = secretRegex.replace(text) { m ->
        "${m.groupValues[1]}=***"
    }

    private fun currentFile(): File? = logDir?.let { File(it, "qsmusic.log") }
    private fun rotatedFile(): File? = logDir?.let { File(it, "qsmusic.log.1") }

    @Synchronized
    private fun appendRaw(text: String) {
        val file = currentFile() ?: return
        runCatching {
            file.parentFile?.mkdirs()
            if (file.exists() && file.length() > MAX_FILE_BYTES) {
                val backup = rotatedFile()
                if (backup != null) {
                    if (backup.exists()) backup.delete()
                    file.renameTo(backup)
                }
            }
            FileOutputStream(file, true).use { it.write(text.toByteArray(Charsets.UTF_8)) }
        }
    }

    @Synchronized
    fun sizeBytes(): Long {
        val a = currentFile()?.takeIf { it.exists() }?.length() ?: 0L
        val b = rotatedFile()?.takeIf { it.exists() }?.length() ?: 0L
        return a + b
    }

    private val entryStartRegex = Regex("""^\d{4}-\d{2}-\d{2} \d{2}:\d{2}:\d{2}\.\d{3} """)

    @Synchronized
    fun readTail(maxLines: Int = 300): String {
        val file = currentFile() ?: return ""
        if (!file.exists()) return ""
        return runCatching {
            val tail = file.readLines(Charsets.UTF_8).takeLast(maxLines)
            val entries = ArrayList<StringBuilder>()
            for (line in tail) {
                if (entries.isEmpty() || entryStartRegex.containsMatchIn(line)) {
                    entries += StringBuilder(line)
                } else {
                    entries.last().append('\n').append(line)
                }
            }
            redact(entries.asReversed().joinToString("\n"))
        }.getOrDefault("")
    }

    @Synchronized
    fun buildExportContent(): String {
        val sb = StringBuilder()
        sb.append("=== QsMusic Diagnostic Log ===\n")
        sb.append("App Version: ").append(appVersion).append('\n')
        sb.append("Android: ").append(Build.VERSION.RELEASE)
            .append(" (SDK ").append(Build.VERSION.SDK_INT).append(")\n")
        sb.append("Device: ").append(Build.MANUFACTURER).append(' ').append(Build.MODEL).append('\n')
        sb.append("ABI: ").append(Build.SUPPORTED_ABIS.joinToString(", ")).append('\n')
        sb.append("Exported At: ").append(synchronized(lineFormat) { lineFormat.format(Date()) }).append('\n')
        sb.append("==============================\n\n")

        val backup = rotatedFile()
        if (backup != null && backup.exists()) {
            runCatching { sb.append(redact(backup.readText(Charsets.UTF_8))) }
        }
        val file = currentFile()
        if (file != null && file.exists()) {
            runCatching { sb.append(redact(file.readText(Charsets.UTF_8))) }
        }

        val logcat = readProcessLogcat()
        if (logcat.isNotBlank()) {
            sb.append("\n=== Recent Process Logcat ===\n")
            sb.append(redact(logcat))
            if (!sb.endsWith('\n')) sb.append('\n')
        }
        return sb.toString()
    }

    private fun readProcessLogcat(): String = runCatching {
        val pid = Process.myPid().toString()
        val proc = ProcessBuilder("logcat", "-d", "-v", "time", "-t", "200", "--pid=$pid")
            .redirectErrorStream(true)
            .start()
        val text = proc.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
        proc.waitFor()
        text.trim()
    }.getOrDefault("")

    fun defaultExportFileName(): String {
        val stamp = synchronized(fileFormat) { fileFormat.format(Date()) }
        return "QsMusic-log-$stamp.txt"
    }

    fun prepareShareFile(context: Context): File {
        val dir = File(context.cacheDir, "logs").apply { mkdirs() }
        dir.listFiles()?.forEach { old ->
            if (old.isFile && System.currentTimeMillis() - old.lastModified() > 3_600_000L) {
                old.delete()
            }
        }
        val out = File(dir, defaultExportFileName())
        out.writeText(buildExportContent(), Charsets.UTF_8)
        return out
    }

    @Synchronized
    fun clear() {
        currentFile()?.delete()
        rotatedFile()?.delete()
        _version.update { it + 1 }
    }
}

package app.qsmusic.core.data.feedback

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import android.net.Uri
import android.os.Build
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.AtomicFile
import android.util.Base64
import app.qsmusic.core.data.log.AppLogger
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.security.KeyStore
import java.security.SecureRandom
import java.util.concurrent.TimeUnit
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

class FeedbackError(val code: Int) : IOException()

private object Installation {
    private const val alias = "qs.feedback.installation"
    private fun file(context: Context) = AtomicFile(File(context.noBackupFilesDir, "feedback.bin"))
    fun exists(context: Context) = file(context).baseFile.exists()

    @Synchronized
    fun token(context: Context, create: Boolean): String {
        val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        val record = file(context)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        val bytes = if (exists(context)) {
            val data = record.readFully()
            val key = store.getKey(alias, null) as SecretKey
            cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(128, data, 0, 12))
            cipher.doFinal(data, 12, data.size - 12)
        } else {
            check(create)
            val key = KeyGenerator.getInstance("AES", "AndroidKeyStore").apply {
                init(KeyGenParameterSpec.Builder(alias, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                    .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                    .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).build())
            }.generateKey()
            cipher.init(Cipher.ENCRYPT_MODE, key)
            val raw = ByteArray(32).also { SecureRandom().nextBytes(it) }
            val output = record.startWrite()
            try {
                output.write(cipher.iv + cipher.doFinal(raw))
                record.finishWrite(output)
            } catch (e: Exception) {
                record.failWrite(output)
                throw e
            }
            raw
        }
        return bytes.joinToString("") { "%02x".format(it) }
    }

    @Synchronized
    fun forget(context: Context) {
        file(context).delete()
        KeyStore.getInstance("AndroidKeyStore").apply { load(null); deleteEntry(alias) }
    }
}

class FeedbackClient(context: Context) {
    private val app = context.applicationContext
    val registered get() = Installation.exists(app)
    val device: String get() {
        val version = app.packageManager.getPackageInfo(app.packageName, 0).versionName
        return "QsMusic $version · Android " + Build.VERSION.RELEASE + " · " + Build.MANUFACTURER + " " + Build.MODEL
    }

    private suspend fun request(path: String, data: JSONObject? = null, delete: Boolean = false) = withContext(Dispatchers.IO) {
        val token = Installation.token(app, path == "/tickets" && data != null)
        val builder = Request.Builder().url("$base$path").header("Authorization", "Bearer $token")
        if (delete) builder.delete()
        else if (data != null) builder.post(data.toString().toRequestBody("application/json".toMediaType()))
        http.newCall(builder.build()).execute().use {
            if (!it.isSuccessful) throw FeedbackError(it.code)
            if (delete && path == "/account") Installation.forget(app)
            it.body.bytes()
        }
    }

    suspend fun get(path: String, data: JSONObject? = null) = JSONObject(request(path, data).decodeToString())
    suspend fun delete(path: String) { request(path, delete = true) }
    suspend fun picture(id: Long) = withContext(Dispatchers.IO) {
        val bytes = request("/tickets/$id/photo")
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
    }

    suspend fun diagnostics() = withContext(Dispatchers.IO) {
        val event = Regex("""^(\d{4}-\d\d-\d\d \d\d:\d\d:\d\d)\.\d+ \[([EW])/""")
        val error = Regex("""^(?:Caused by: )?((?:java|android|kotlin|androidx|app\.qsmusic)[\w.]+(?:Exception|Error))[: ]?""")
        val frame = Regex("""^\s*at (app\.qsmusic\.[\w.$]+)\(""")
        AppLogger.readTail(160).lineSequence().mapNotNull { line ->
            event.find(line)?.let { it.groupValues[1] + " " + it.groupValues[2] }
                ?: error.find(line)?.groupValues?.get(1)
                ?: frame.find(line)?.groupValues?.get(1)
        }.take(32).joinToString("\n").take(4000)
    }

    suspend fun compress(uri: Uri) = withContext(Dispatchers.IO) {
        require(uri.scheme == "content")
        var bitmap = ImageDecoder.decodeBitmap(ImageDecoder.createSource(app.contentResolver, uri)) { decoder, info, _ ->
            val size = info.size
            val ratio = (maxOf(size.width, size.height) / 1600f).coerceAtLeast(1f)
            decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
            decoder.setTargetSize((size.width / ratio).toInt().coerceAtLeast(1), (size.height / ratio).toInt().coerceAtLeast(1))
        }
        val buffer = ByteArrayOutputStream()
        while (true) {
            buffer.reset()
            check(bitmap.compress(Bitmap.CompressFormat.JPEG, 82, buffer))
            if (buffer.size() <= 512 * 1024) break
            bitmap = Bitmap.createScaledBitmap(bitmap, maxOf(1, bitmap.width / 2), maxOf(1, bitmap.height / 2), true)
        }
        val bytes = buffer.toByteArray()
        Base64.encodeToString(bytes, Base64.NO_WRAP) to BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
    }

    private companion object {
        const val base = "https://feedback.qiersee.com/api"
        val http by lazy {
            OkHttpClient.Builder().followRedirects(false).followSslRedirects(false)
                .callTimeout(24, TimeUnit.SECONDS).build()
        }
    }
}

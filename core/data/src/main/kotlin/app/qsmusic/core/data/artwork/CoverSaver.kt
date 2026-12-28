package app.qsmusic.core.data.artwork

import app.qsmusic.core.model.UiText

import android.content.ContentValues
import android.content.Context
import android.graphics.BitmapFactory
import android.provider.MediaStore
import app.qsmusic.core.model.Source
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class CoverSaver @Inject constructor(@ApplicationContext private val context: Context) {
    private val http = OkHttpClient()
    suspend fun save(source: Source, name: String, url: String): String = withContext(Dispatchers.IO) {
        val original = when (source) {
            Source.Netease -> url.substringBefore("?param=")
            Source.AppleMusic -> if (url.contains(".mzstatic.com/")) url.replace("1200x1200bb", "9999x9999bb") else url
            Source.QQ -> url.replace("T002R500x500", "T002R0x0")
            Source.Kugou -> url.replace("/400/", "/0/")
            Source.YouTube -> url.replace(Regex("""=w\d+-h\d+[^/]*$"""), "=s0")
            Source.Bilibili, Source.Local -> url
            else -> url
        }
        val file = File.createTempFile("album", ".tmp", context.cacheDir)
        try {
            for (candidate in listOf(original, url).distinct()) {
                val info = runCatching {
                    if (source == Source.Local && candidate.startsWith("content://media/external/audio/")) {
                        val bytes = app.qsmusic.core.data.local.embeddedArtwork(context, candidate)
                        if (bytes != null) file.writeBytes(bytes)
                        else requireNotNull(context.contentResolver.openInputStream(android.net.Uri.parse(candidate.substringBefore("?qsTrack="))))
                            .use { input -> file.outputStream().use { input.copyTo(it) } }
                    } else http.newCall(Request.Builder().url(candidate).build()).execute().use { res ->
                        check(res.isSuccessful)
                        res.body.byteStream().use { input -> file.outputStream().use { input.copyTo(it) } }
                    }
                    BitmapFactory.Options().apply {
                        inJustDecodeBounds = true
                        BitmapFactory.decodeFile(file.path, this)
                        check(outWidth > 0 && outHeight > 0 && outMimeType.startsWith("image/"))
                    }
                }.getOrNull() ?: continue
                val resolver = context.contentResolver
                val values = ContentValues().apply {
                    val ext = android.webkit.MimeTypeMap.getSingleton().getExtensionFromMimeType(info.outMimeType) ?: "jpg"
                    put(MediaStore.Images.Media.DISPLAY_NAME, name.replace('/', '_').take(80) + "." + ext)
                    put(MediaStore.Images.Media.MIME_TYPE, info.outMimeType)
                    put(MediaStore.Images.Media.RELATIVE_PATH, "Pictures/QsMusic")
                    put(MediaStore.Images.Media.IS_PENDING, 1)
                }
                val uri = resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values) ?: error(UiText.CanTWriteToGallery())
                try {
                    checkNotNull(resolver.openOutputStream(uri)).use { out -> file.inputStream().use { it.copyTo(out) } }
                    values.clear()
                    values.put(MediaStore.Images.Media.IS_PENDING, 0)
                    check(resolver.update(uri, values, null, null) == 1)
                    return@withContext UiText.SavedToGallery() + " · ${info.outWidth} × ${info.outHeight}"
                } catch (e: Exception) {
                    resolver.delete(uri, null, null)
                    throw e
                }
            }
            error(UiText.CouldnTDownloadCover())
        } finally { file.delete() }
    }
}

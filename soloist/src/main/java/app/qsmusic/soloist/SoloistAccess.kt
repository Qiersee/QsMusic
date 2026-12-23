package app.qsmusic.soloist

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.AtomicFile
import java.io.File
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

internal object SoloistAccess {
    private const val alias = "qsmusic.soloist.personal.v1"
    private fun storage(c: Context) = AtomicFile(File(c.noBackupFilesDir, "soloist.access"))
    private fun store() = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }

    private fun existing() = store().getKey(alias, null) as? SecretKey
    private fun generate() = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore").run {
        init(KeyGenParameterSpec.Builder(alias, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).build())
        generateKey()
    }

    fun configured(c: Context) = storage(c).baseFile.isFile

    @Synchronized fun save(c: Context, value: String) {
        require(value.length in 1..4096 && value.all { it.code in 33..126 })
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, existing() ?: generate())
        check(cipher.iv.size == 12)
        val plain = value.toByteArray()
        val encoded = try { cipher.iv + cipher.doFinal(plain) } finally { plain.fill(0) }
        val f = storage(c)
        val stream = f.startWrite()
        try {
            stream.write(encoded)
            f.finishWrite(stream)
        } catch (e: Exception) {
            f.failWrite(stream)
            throw e
        }
    }

    @Synchronized fun read(c: Context): String {
        val encoded = storage(c).readFully()
        require(encoded.size in 29..4124)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, checkNotNull(existing()), GCMParameterSpec(128, encoded, 0, 12))
        val plain = cipher.doFinal(encoded, 12, encoded.size - 12)
        return try { plain.decodeToString() } finally { plain.fill(0) }
    }

    @Synchronized fun clear(c: Context) {
        storage(c).delete()
        store().deleteEntry(alias)
    }
}

package app.qsmusic.core.data.netease

import java.math.BigInteger
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.SecretKeySpec

internal object NeteaseCrypto {
    private const val PRESET_KEY = "0CoJUm6Qyw8W8jud"
    private const val IV = "0102030405060708"
    private const val BASE62 = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789"
    private const val PUBLIC_EXPONENT = "010001"
    private const val MODULUS =
        "00e0b509f6259df8642dbc35662901477df22677ec152b5ff68ace615bb7b725152b3ab17a876aea8a5aa76d2e417629ec4ee341f56135fccf695280104e0312ecbda92557c93870114af6c9d05c4f7f0c3685b7a46bee255932575cce10b424d813cfe4875d3e82047b97ddef52741d546b8e289dc6935b3ece0462db0a22b8e7"
    private const val EAPI_KEY = "e82ckenh8dichen8"

    private val random = SecureRandom()

    data class WeapiForm(val params: String, val encSecKey: String)

    fun weapi(json: String): WeapiForm {
        val secretKey = buildString(16) { repeat(16) { append(BASE62[random.nextInt(BASE62.length)]) } }
        val first = aesCbcBase64(json, PRESET_KEY)
        val params = aesCbcBase64(first, secretKey)
        return WeapiForm(params = params, encSecKey = rsaEncrypt(secretKey.reversed()))
    }

    fun eapi(apiPath: String, json: String): String {
        val message = "nobody${apiPath}use${json}md5forencrypt"
        val digest = md5Hex(message)
        val data = "$apiPath-36cd479b6b5-$json-36cd479b6b5-$digest"
        val cipher = Cipher.getInstance("AES/ECB/PKCS5Padding")
        cipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec(EAPI_KEY.toByteArray(), "AES"))
        return cipher.doFinal(data.toByteArray()).toHex().uppercase()
    }

    fun anonymousUsername(): String {
        val deviceId = buildString(32) { repeat(32) { append("0123456789ABCDEF"[random.nextInt(16)]) } }
        val xored = String(CharArray(deviceId.length) { i ->
            (deviceId[i].code xor ANON_XOR_KEY[i % ANON_XOR_KEY.length].code).toChar()
        })
        val digest = Base64.getEncoder().encodeToString(
            MessageDigest.getInstance("MD5").digest(xored.toByteArray(Charsets.UTF_8)),
        )
        return Base64.getEncoder().encodeToString("$deviceId $digest".toByteArray(Charsets.UTF_8))
    }

    private const val ANON_XOR_KEY = "3go8&\$8*3*3h0k(2)2"

    private fun aesCbcBase64(text: String, key: String): String {
        val cipher = Cipher.getInstance("AES/CBC/PKCS5Padding")
        cipher.init(
            Cipher.ENCRYPT_MODE,
            SecretKeySpec(key.toByteArray(), "AES"),
            IvParameterSpec(IV.toByteArray()),
        )
        return Base64.getEncoder().encodeToString(cipher.doFinal(text.toByteArray()))
    }

    private fun rsaEncrypt(text: String): String {
        val message = BigInteger(1, text.toByteArray())
        val result = message.modPow(BigInteger(PUBLIC_EXPONENT, 16), BigInteger(MODULUS, 16))
        return result.toString(16).padStart(256, '0')
    }

    private fun md5Hex(text: String): String =
        MessageDigest.getInstance("MD5").digest(text.toByteArray()).toHex()

    private fun ByteArray.toHex(): String = joinToString("") { "%02x".format(it) }
}

package app.qsmusic.soloist

import java.security.KeyFactory
import java.security.Signature
import java.security.spec.X509EncodedKeySpec
import java.util.Base64

internal class SoloistBuild private constructor(
    val revision: Long, val version: String,
    val size: Long, val archiveHash: String,
    val executableSize: Long, val executableHash: String,
    val signed: String,
) {
    val label: String get() = "$version · ${revision.toString().substring(4, 6)}/${revision.toString().substring(6, 8)}"

    companion object {
        const val LIMIT = 1024
        private const val PUBLIC_KEY = "MFkwEwYHKoZIzj0CAQYIKoZIzj0DAQcDQgAEncv+VE3minQKZlUf8QJsZ5NIQJvh24fqfh26x67cQAJQ6u7774/itCJ4cbm9KbQydaZTARifKo3KLJ7MRta7bQ=="
        private val publicKey by lazy {
            KeyFactory.getInstance("EC").generatePublic(X509EncodedKeySpec(Base64.getDecoder().decode(PUBLIC_KEY)))
        }
        val legacy by lazy { verify("soloist-arm64-v1|20261222002805|2.1.1|13757802|591c51578f627b689d16f4f7b6b8558e157ec97db971518b08da78a0db27319b|33802480|58628d78819aaf9e77052d308819026eb654d1178239fe091b955e1636d3f141|MEYCIQCKH6FZc6YX6/+YZuwndfmE2LQG1kHsrrWZ66iAWBzxagIhAML9Ta0FtyuZ/JcNA77IzFMbqqa143uESKibUJgR9FlA") }
        val prior by lazy { verify("soloist-arm64-v1|20261223002327|2.1.1|13754524|af8f2662a121397b2a0b84e20eb89a5552305be2fc0882cb301676904bfb2c4b|33806336|b024c21fa8bbaea43d491eca8cd4607126376a0e726574f7ebc241bde678ba33|MEUCIQD7I5twMZBqcxUqZFmFp5MXrsFGpeos0frJIrG5PWsEWAIgciA7TsRM4W0PBHO/ngpWWlKnaXQGwNc2ZBzdb/28IPY=") }
        val previous by lazy { verify("soloist-arm64-v1|20261223062856|2.1.1|13763023|8d042dfd39c73afe8866f3349b66ce15ef6893efa3f49cd3fe52c0964bcf14a3|33826880|c51eb0202f359d46c92d517a0329e3d490e5361cd90ec90b0a88f031f5d93c7f|MEQCID1Za3xWlNCd7TKj41/85c04qWhxbWeMXJbhlSfUWdqTAiBI0ZrQXzRib6K6pLI90BJfbC8Rw3fPiQj+ZaOIa+qsZA==") }
        val b18 by lazy { verify("soloist-arm64-v1|20261223123435|2.1.1|13894474|63691b5cc186ccb3b092851d24cc2d89b74a17d86d0a0b231354b54ca43f0168|34105232|a678a36471012f6f6d4e94325cc5a2eec0e69c473a0d86ac55d9d171eed45d8c|MEUCIQD5Vp0zEdn4Rhb1FlSz7j2na599u2DXdyTb5v2NIg2+JAIgccH0pa6lbT56fWeeIBguC5cozsDwd0jaqC40CWk4Ou8=") }

        val b20 by lazy { verify("soloist-arm64-v1|20261225182459|2.1.1|13783293|9370d9c48e5b02da17103068b6951e99a08de07bacf37242b9b9005b0c514a04|33859248|34f78d88adfa052e97498474aea0eb29632a1281854726851d784173f2d06ca3|MEQCIEIbWn9XGeR2HFk0Ex5qqzq14JubpZQ7UdgWivdopv0uAiAUB5XSSxA4ctxNyRB9h+1x1oeN+AqZQz5bdAYf6lkXWQ==") }

        val b21 by lazy { verify("soloist-arm64-v1|20261230062336|2.1.1|13755866|21ed7154667bbcd4407d658ad102ea74c4817ef2b3ce1c62583ff7c600b9921a|33810224|6a895c4db9266e8bf87fd4f6681eb0cb9c0ca502909cdf7b156e3ec9892dacc5|MEQCIA5+SIkDnyrhUO4QPJUY5dkfRfUagobRxiYsfLww7JRvAiB2JmLWbHTWb9PdXQdAxBgcOMc/SLiyx1Yt3BFxjzeEaA==") }

        val bundled by lazy { verify("soloist-arm64-v1|20261231162937|2.1.1|13866121|b7789e32625e38fff3ee6fd7a0cac8f1fe1aa540f9b3568b847b4adbe6ed38cd|34056112|c82bb96ba6e42e819b3ce696bf7c25c00ec05e4f335dcf167577fc2a45b1d62b|MEQCICtap4EWjI/Sfw2xdOFA0bb/0piMxmEAknSH+PVmpzMTAiBkzL01G1j6F3TRayg4FJeu7YBPPPvx6IKXAU6WOm3CAA==") }

        // Older installations may predate the local signed build cache.
        val knownBuilds by lazy { listOf(bundled, b21, b20, b18, previous, prior, legacy) }

        fun verify(text: String): SoloistBuild {
            require(text.length in 1..LIMIT && text.all { it.code in 33..126 })
            val parts = text.split('|')
            require(parts.size == 8 && parts[0] == "soloist-arm64-v1")
            val payload = text.substringBeforeLast('|').toByteArray(Charsets.US_ASCII)
            require(runCatching {
                val bytes = Base64.getDecoder().decode(parts.last())
                Base64.getEncoder().encodeToString(bytes) == parts.last() &&
                    Signature.getInstance("SHA256withECDSA").run {
                        initVerify(publicKey)
                        update(payload)
                        verify(bytes)
                    }
            }.getOrDefault(false)) { "Untrusted Soloist build" }
            require(parts[1].matches(Regex("20[0-9]{12}")))
            require(parts[2].matches(Regex("[0-9]{1,4}([.][0-9]{1,4}){2}")))
            require(parts[3].toLong() in 1..25000000L && parts[5].toLong() in 1..50000000L)
            require(listOf(parts[4], parts[6]).all { it.matches(Regex("[0-9a-f]{64}")) })
            return SoloistBuild(parts[1].toLong(), parts[2], parts[3].toLong(), parts[4],
                parts[5].toLong(), parts[6], text)
        }

        fun latest(local: SoloistBuild?, remote: SoloistBuild?): SoloistBuild {
            val floor = maxOf(bundled, local ?: bundled, compareBy { it.revision })
            if (remote == null || remote.revision < floor.revision) return floor
            require(remote.revision != floor.revision || remote.archiveHash == floor.archiveHash)
            return remote
        }
    }
}

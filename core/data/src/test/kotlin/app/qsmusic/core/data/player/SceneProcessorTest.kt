package app.qsmusic.core.data.player

import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor
import app.qsmusic.core.data.vocal.VocalAudioEngine
import app.qsmusic.core.model.*
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.*
import org.junit.After
import org.junit.Assert.*
import org.junit.Test

class SceneProcessorTest {
    private val echo = SoundScene(SoundPreset.Echo, 100, true)
    @After fun reset() {
        SceneControls.scenes = SoundScenes()
        AudioEffectsEngine.updateSettings(false, emptyList(), false)
        AudioEffectsEngine.setTrack(null, null)
        VocalAudioEngine.configure(false, 1f)
    }

    @Test fun comparisonIsTemporaryAndTrackBound() {
        val p = SceneProcessor(44100, 1)
        val scene = echo.copy(preset = SoundPreset.Bass)
        val token = SceneComparison("A")
        fun render(key: String): Float {
            p.prepare(scene, key)
            repeat(3000) { p.sample(0, .1f) }
            return p.sample(0, .1f)
        }
        try {
            val wet = render("A")
            assertTrue(wet > .15f)
            token.start()
            assertEquals(.1f, render("A"), 0f)
            assertEquals(wet, render("B"), .0001f)
            token.stop()
            assertEquals(wet, render("A"), .0001f)
        } finally { token.stop() }
    }

    @Test fun strongerUpperHalfAndBoundedTail() {
        for (rate in listOf(44100, 48000)) for (preset in SoundPreset.entries) {
            fun energy(level: Int): Double {
                val p = SceneProcessor(rate, 1)
                p.prepare(SoundScene(preset, level, true))
                var sum = 0.0
                repeat(rate * 5) { i ->
                    val dry = if (i < rate) .13f * (sin(i * .009f) + sin(i * .15f) + sin(i * 1.2f)) else 0f
                    val y = p.sample(0, dry)
                    if (!y.isFinite() || abs(y) > 2f || (i > 4 * rate && abs(y) > .003f)) fail(preset.name)
                    sum += (y - dry) * (y - dry)
                }
                return sum
            }
            val mid = energy(50)
            val full = energy(100)
            assertTrue("$preset $rate $mid $full", mid > 0 && full > 1.2 * mid)
        }
    }

    @Test fun recipesRespectClockIsolationAndOffload() {
        val key = "local:1"
        val scenes = SoundScenes(vocal = echo, combined = true, trackKey = key, recipe = MixPreset.Slowed)
        assertEquals(.88f, scenes.rateFor(key, false))
        assertEquals(1f, scenes.rateFor("local:2", false))
        assertEquals(1f, scenes.rateFor(key, true))
        assertEquals(1f, scenes.master(false).rateFor(key, false))
        assertEquals(1f, scenes.copy(strength = 0).rateFor(key, false))
        assertEquals(1.12f, scenes.copy(recipe = MixPreset.SpedUp).rateFor(key, false))
        assertFalse(scenes.forPlayback().vocal.active)
        assertTrue(scenes.copy(combined = false).forPlayback().vocal.active)
        assertFalse(AppSettings(powerSaving = true, crossfadeSec = 0, soundScenes = scenes).canOffload())
        for (id in listOf("spotify:1", "applemusic:2", "youtube:3")) {
            val external = scenes.copy(trackKey = id)
            assertEquals(1f, external.rateFor(id, false))
            assertFalse(external.forPlayback().mix.active)
        }
    }

    @Test fun recipeChangesAndDryComparison() {
        val p = SceneProcessor(48000, 2)
        val outputs = mutableSetOf<Int>()
        for (recipe in MixPreset.entries) {
            assertTrue(p.prepare(echo, "local:A", recipe))
            val output = FloatArray(48000)
            for (i in output.indices) {
                val x = .18f * sin(i * .009f) + .09f * sin(i * .34f)
                output[i] = p.sample(0, x)
                assertEquals(0f, p.sample(1, 0f), 0f)
                assertTrue(output[i].isFinite() && abs(output[i]) < 1.5f)
            }
            assertTrue(outputs.add(output.contentHashCode()))
            val hold = SceneComparison("local:A")
            try {
                hold.start()
                p.prepare(echo, "local:A", recipe)
                repeat(2000) { p.sample(0, .2f); p.sample(1, 0f) }
                assertEquals(.2f, p.sample(0, .2f), 0f)
                p.sample(1, 0f)
            } finally { hold.stop() }
        }
        p.prepare(SoundScene(), "local:B")
        assertEquals(0f, p.sample(0, 0f), 0f)
    }

    @Test fun offloadRequiresBypass() {
        val base = AppSettings(powerSaving = true, crossfadeSec = 0)
        assertTrue(base.canOffload())
        assertFalse(base.copy(soundScenes = SoundScenes(mix = echo)).canOffload())
        assertTrue(base.copy(soundScenes = SoundScenes(vocal = echo)).canOffload())
    }

    @Test fun impulseShowsDistinctDecayAndNoChannelBleed() {
        val signatures = mutableSetOf<Int>()
        for (preset in SoundPreset.entries) {
            val processor = SceneProcessor(48000, 2)
            assertTrue(processor.prepare(echo.copy(preset = preset)))
            val out = FloatArray(96000) { i ->
                val sample = processor.sample(0, if (i == 1600) 0.6f else 0f)
                assertEquals(0f, processor.sample(1, 0f), 0f)
                sample
            }
            assertTrue(preset.name, out[1600] > .1f)
            assertTrue(preset.name, out.all { it.isFinite() && abs(it) < 1f })
            if (preset in setOf(SoundPreset.Room, SoundPreset.Hall, SoundPreset.Air, SoundPreset.Echo, SoundPreset.Live)) {
                assertTrue(out.drop(2600).any { abs(it) > .01f })
                assertTrue(preset.name, out.takeLast(2000).all { abs(it) < .01f })
            }
            assertTrue(signatures.add(out.contentHashCode()))
        }
    }

    @Test fun bypassFlushAndTrackChangeClearDelayedSound() {
        val processor = SceneProcessor(44100, 1)
        for (mode in 0..2) {
            processor.prepare(echo, "a")
            repeat(1800) { processor.sample(0, .3f) }
            when (mode) {
                0 -> processor.reset()
                1 -> processor.prepare(echo, "b")
                else -> {
                    processor.prepare(SoundScene(), "a")
                    repeat(1400) { processor.sample(0, 0f) }
                    assertFalse(processor.prepare(SoundScene(), "a"))
                }
            }
            processor.prepare(echo, if (mode == 1) "b" else "a")
            repeat(18000) { assertEquals(0f, processor.sample(0, 0f), 0f) }
        }
    }

    @Test fun allPresetsWorkOnBothPcmFormatsAndReturnToByteExactDry() {
        for (floating in listOf(false, true)) {
            val processor = AudioEffectsEngine.PcmProcessor().apply { configure(48000, 2); flush() }
            fun signal(): ByteBuffer {
                val b = ByteBuffer.allocate(12000 * if (floating) 4 else 2).order(ByteOrder.nativeOrder())
                repeat(12000) {
                    val x = .8f * sin(it * .21f)
                    if (floating) b.putFloat(x) else b.putShort((x * 32767).toInt().toShort())
                }
                b.flip()
                return b
            }
            val original = signal().array()
            for (preset in SoundPreset.entries) {
                SceneControls.scenes = SoundScenes(mix = echo.copy(preset = preset))
                val data = signal()
                processor.inPlace(data, floating)
                assertFalse(original.contentEquals(data.array()))
                assertEquals(0, data.position())
                if (floating) while (data.hasRemaining()) assertTrue(abs(data.float) <= 1f)
            }
            SceneControls.scenes = SoundScenes(vocal = echo)
            processor.inPlace(signal(), floating)
            val dry = signal()
            processor.inPlace(dry, floating)
            assertArrayEquals(original, dry.array())
        }
    }

    @Test fun media3AndInPlaceRenderSameFramesWithEqAndLoudness() {
        AudioEffectsEngine.updateSettings(true, List(10) { if (it == 3) 2f else 0f }, true)
        SceneControls.scenes = SoundScenes(mix = echo.copy(preset = SoundPreset.Air))
        val media = AudioEffectsEngine.createProcessor()
        media.configure(AudioProcessor.AudioFormat(44100, 2, C.ENCODING_PCM_16BIT))
        media.flush()
        val direct = AudioEffectsEngine.PcmProcessor().apply { configure(44100, 2); flush() }
        repeat(50) { i ->
            val a = ByteBuffer.allocateDirect(4096).order(ByteOrder.nativeOrder())
            val b = ByteBuffer.allocateDirect(4096).order(ByteOrder.nativeOrder())
            repeat(2048) {
                val x = (sin((i * 2048 + it) * .079) * 26000).toInt().toShort()
                a.putShort(x)
                b.putShort(x)
            }
            a.flip()
            b.flip()
            media.queueInput(a)
            direct.inPlace(b, false)
            assertEquals(b, media.output)
        }
    }

    @Test fun stereoFallbackHearsVocalEffectAtUnityAndLeavesSideAlone() {
        fun render(side: Boolean, effect: Boolean): ByteBuffer {
            VocalAudioEngine.configure(true, 1f, 1f)
            SceneControls.scenes = if (effect) SoundScenes(vocal = echo) else SoundScenes()
            val media = AudioEffectsEngine.createProcessor()
            media.configure(AudioProcessor.AudioFormat(48000, 2, C.ENCODING_PCM_16BIT))
            media.flush()
            val input = ByteBuffer.allocateDirect(24000).order(ByteOrder.nativeOrder())
            repeat(6000) {
                val x = (10000 * sin(it * .13)).toInt()
                input.putShort(x.toShort()).putShort((if (side) -x else x).toShort())
            }
            input.flip()
            media.queueInput(input)
            return media.output.order(ByteOrder.nativeOrder())
        }
        assertNotEquals(render(false, false), render(false, true))
        val dry = render(true, false)
        val wet = render(true, true)
        while (dry.hasRemaining()) assertTrue(abs(dry.short - wet.short) <= 1)
    }
}

package app.qsmusic.feature.home

import app.qsmusic.core.designsystem.theme.QsText as Text
import android.graphics.RuntimeShader
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredHeight
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.snapshotFlow
import kotlinx.coroutines.flow.first
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.BlurEffect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.qsmusic.core.data.player.AudioLevelMeter
import app.qsmusic.core.designsystem.R
import app.qsmusic.core.model.UiText
import kotlinx.coroutines.delay

/**
 * 首页「在所有平台的收藏中漫游」入口。没有卡片边框：一条左右铺满、上下羽化的动态背景，文字直接压在上面；
 * 背景在六种风格（等高线 / 星轨 / 摩尔纹 / 几何构成 / 液态金属 / 声波）之间轮换——每次回到首页换一种，停留时约 40 秒换一种，
 * 旧的模糊淡出、新的从模糊中淡入。
 */
@Composable
internal fun RoamRow(
    songCount: Int,
    loading: Boolean,
    onClick: () -> Unit,
    dark: Boolean = true,
    lightMotion: Boolean = false,
) {
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val glow by animateFloatAsState(if (pressed) 1f else 0f, tween(if (pressed) 90 else 320), label = "roamPress")
    val spin by animateFloatAsState(if (loading) 1f else 0f, tween(260), label = "roamLoading")
    if (!dark) {
        val accent = app.qsmusic.core.designsystem.theme.Qs.colors.accent
        Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
        if (lightMotion && !app.qsmusic.core.designsystem.component.rememberReducedMotion()) {
            RoamBackdrop(Modifier.fillMaxWidth().requiredHeight(100.dp).graphicsLayer { alpha = .18f })
        }
        Row(
            Modifier
                .fillMaxWidth()
                .height(60.dp)
                .graphicsLayer {
                    alpha = 1f - 0.3f * glow
                }
                .clickable(interactionSource = interaction, indication = null, role = Role.Button, onClick = onClick)
                .padding(start = 22.dp, end = 20.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                UiText.RoamAllFavorites(),
                color = Color(0xFF111318),
                fontSize = 16.sp,
                fontWeight = FontWeight.Medium,
                letterSpacing = (-0.2).sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            Row(Modifier.padding(start = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                val count = if (songCount > 0) UiText.RoamSongCount(songCount) else ""
                androidx.compose.animation.Crossfade(count, animationSpec = tween(320), label = "roamCountLight") { text ->
                    if (text.isNotEmpty()) Text(
                        text,
                        color = Color(0xFF6B7280),
                        fontSize = 12.5.sp,
                        fontWeight = FontWeight.Normal,
                        maxLines = 1,
                        modifier = Modifier.padding(end = 6.dp),
                    )
                }
                Box(Modifier.size(18.dp), contentAlignment = Alignment.Center) {
                    if (spin > 0.01f) {
                        CircularProgressIndicator(
                            color = accent,
                            strokeWidth = 1.8.dp,
                            modifier = Modifier.size(14.dp).graphicsLayer { alpha = spin },
                        )
                    }
                    if (spin < 0.99f) {
                        Icon(
                            painterResource(R.drawable.ic_chevron_right),
                            contentDescription = null,
                            tint = Color(0xFF9CA3AF),
                            modifier = Modifier.size(16.dp).graphicsLayer { alpha = 1f - spin },
                        )
                    }
                }
            }
        }
        }
        return
    }
    Box(
        Modifier
            .fillMaxWidth()
            .height(76.dp)
            .clickable(interactionSource = interaction, indication = null, role = Role.Button, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        // 背景比整条高出上下各 24dp、整体只留约四成浓度，边缘羽化更宽，融进页面而不是一块色带。
        RoamBackdrop(Modifier.fillMaxWidth().requiredHeight(124.dp).graphicsLayer { alpha = 0.42f })
        Box(
            Modifier
                .fillMaxSize()
                .graphicsLayer { alpha = glow }
                .background(
                    Brush.verticalGradient(
                        0f to Color.Transparent, 0.35f to Color.White.copy(alpha = 0.06f),
                        0.65f to Color.White.copy(alpha = 0.06f), 1f to Color.Transparent,
                    ),
                ),
        )
        Row(
            Modifier.fillMaxSize().padding(start = 22.dp, end = 20.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                UiText.RoamAllFavorites(),
                color = Color.White,
                fontSize = 17.sp,
                fontWeight = FontWeight.Normal,
                letterSpacing = (-0.2).sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            // 右侧是「N 首歌」加一个简单的右箭头；加载时箭头淡成转圈，按下时箭头往右轻推。
            Row(Modifier.padding(start = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                val count = if (songCount > 0) UiText.RoamSongCount(songCount) else ""
                androidx.compose.animation.Crossfade(count, animationSpec = tween(320), label = "roamCount") { text ->
                    if (text.isNotEmpty()) Text(
                        text,
                        color = Color.White.copy(alpha = 0.55f),
                        fontSize = 12.5.sp,
                        fontWeight = FontWeight.Normal,
                        letterSpacing = 0.3.sp,
                        maxLines = 1,
                        modifier = Modifier.padding(end = 8.dp),
                    )
                }
                Box(Modifier.size(16.dp), contentAlignment = Alignment.Center) {
                    androidx.compose.foundation.Canvas(
                        Modifier.fillMaxSize().graphicsLayer { alpha = 1f - spin; translationX = glow * 3.dp.toPx() },
                    ) {
                        val s = 1.4.dp.toPx()
                        val c = Color.White.copy(alpha = 0.6f)
                        val y = size.height / 2f
                        val x0 = size.width * 0.12f
                        val x1 = size.width * 0.88f
                        val head = size.width * 0.32f
                        drawLine(c, androidx.compose.ui.geometry.Offset(x0, y), androidx.compose.ui.geometry.Offset(x1, y), s, androidx.compose.ui.graphics.StrokeCap.Round)
                        drawLine(c, androidx.compose.ui.geometry.Offset(x1 - head, y - head), androidx.compose.ui.geometry.Offset(x1, y), s, androidx.compose.ui.graphics.StrokeCap.Round)
                        drawLine(c, androidx.compose.ui.geometry.Offset(x1 - head, y + head), androidx.compose.ui.geometry.Offset(x1, y), s, androidx.compose.ui.graphics.StrokeCap.Round)
                    }
                    if (spin > 0.01f) {
                        CircularProgressIndicator(
                            color = Color.White.copy(alpha = 0.6f),
                            strokeWidth = 1.4.dp,
                            modifier = Modifier.size(14.dp).graphicsLayer { alpha = spin },
                        )
                    }
                }
            }
        }
    }
}

/** 轮换的起点。每次组合（回到首页、滚回来）前进一格，所以每次看到的都不一样。 */
private object RoamStyleClock {
    var next = (System.currentTimeMillis() / 1000 % RoamShaders.size).toInt()
    fun take(): Int = next.also { next = (next + 1) % RoamShaders.size }
}

private const val SWITCH_MS = 40_000L
private const val FADE_MS = 1_200

@Composable
private fun RoamBackdrop(modifier: Modifier) {
    if (android.os.Build.VERSION.SDK_INT >= 33) {
        ShaderBackdrop(modifier)
        return
    }
    val clock = ambientTime()
    val audio = remember { LevelSmoother() }
    Box(modifier.drawWithCache {
        val w = size.width
        val h = size.height
        val radius = (h * 0.5f).coerceAtLeast(1f)
        val glows = listOf(Color(0xFF4B9FFF), Color(0xFFAD65FD), Color(0xFFFF648E)).map { color ->
            Brush.radialGradient(listOf(color, color.copy(alpha = 0f)), androidx.compose.ui.geometry.Offset.Zero, radius)
        }
        val ribbon = androidx.compose.ui.graphics.Path()
        val line = androidx.compose.ui.graphics.drawscope.Stroke(width = 0.8.dp.toPx())
        val ink = Brush.horizontalGradient(
            listOf(Color.Transparent, Color(0xA571CFFF), Color(0xB3E3BAFF), Color.Transparent),
        )
        onDrawBehind {
            if (size.minDimension <= 0f) return@onDrawBehind
            val t = clock.floatValue
            val pulse = audio.at(t).coerceIn(0f, 1f)
            glows.forEachIndexed { i, glow ->
                val phase = t * 0.42f + i * 2.094f
                val x = w * (0.5f + 0.36f * kotlin.math.sin(phase))
                val y = h * (0.50f + 0.07f * kotlin.math.cos(phase * 2f))
                translate(x, y) {
                    scale(1.85f + pulse * 0.35f, 0.80f + pulse * 0.12f, androidx.compose.ui.geometry.Offset.Zero) {
                        drawCircle(glow, radius, androidx.compose.ui.geometry.Offset.Zero)
                    }
                }
            }
            repeat(8) { i ->
                val wave = (0.11f + 0.14f * pulse) * kotlin.math.sin(t * 0.85f + i * 0.28f)
                val y = h * (0.60f + 0.014f * i)
                ribbon.rewind()
                ribbon.moveTo(0f, y)
                ribbon.cubicTo(0.35f * w, y - h * wave, 0.65f * w, y + h * wave, w, y)
                drawPath(ribbon, ink, style = line)
            }
        }
    })
}

@androidx.annotation.RequiresApi(33)
@Composable
private fun ShaderBackdrop(modifier: Modifier) {
    var current by remember { mutableIntStateOf(RoamStyleClock.take()) }
    var previous by remember { mutableStateOf<Int?>(null) }
    val progress = remember { Animatable(0f) }
    // 用首页共用时钟（约 30fps，播放页盖住时停走），不再自己每帧重绘。
    val time = ambientTime()
    val level = remember { LevelSmoother() }
    val paused = app.qsmusic.core.designsystem.component.LocalAmbientMotionPaused.current
    LaunchedEffect(current) {
        progress.snapTo(0f)
        progress.animateTo(1f, tween(FADE_MS))
        previous = null
        delay(SWITCH_MS)
        snapshotFlow { paused.value }.first { !it }
        previous = current
        current = RoamStyleClock.take()
    }
    val shaders = remember { arrayOfNulls<RuntimeShader>(RoamShaders.size) }
    fun shader(i: Int) = shaders[i] ?: RuntimeShader(RoamShaders[i]).also { shaders[i] = it }
    Box(modifier) {
        previous?.let { prev ->
            ShaderLayer(
                { shader(prev) }, time, level,
                Modifier.fillMaxSize().graphicsLayer {
                    val p = progress.value
                    alpha = 1f - p
                    val r = p * 14.dp.toPx()
                    renderEffect = if (r > 0.5f) BlurEffect(r, r, TileMode.Decal) else null
                },
            )
        }
        ShaderLayer(
            { shader(current) }, time, level,
            Modifier.fillMaxSize().graphicsLayer {
                val p = progress.value
                alpha = p
                val r = (1f - p) * 14.dp.toPx()
                renderEffect = if (r > 0.5f) BlurEffect(r, r, TileMode.Decal) else null
            },
        )
    }
}

@androidx.annotation.RequiresApi(33)
@Composable
private fun ShaderLayer(
    shader: () -> RuntimeShader,
    time: androidx.compose.runtime.FloatState,
    level: LevelSmoother,
    modifier: Modifier,
) {
    Box(
        modifier.drawBehind {
            val s = shader()
            s.setFloatUniform("res", size.width, size.height)
            s.setFloatUniform("time", time.floatValue)
            s.setFloatUniform("level", level.at(time.floatValue))
            s.setFloatUniform("dpr", density)
            drawRect(ShaderBrush(s))
        },
    )
}

/** 共用的 AGSL 函数：噪声、上下与左右羽化遮罩、冷色调色板。 */
private const val COMMON = """
uniform float2 res;
uniform float time;
uniform float level;
uniform float dpr;

const float3 BLUE = float3(0.38, 0.55, 0.98);
const float3 TEAL = float3(0.32, 0.80, 0.88);
const float3 VIOLET = float3(0.64, 0.52, 0.98);
const float3 SILVER = float3(0.84, 0.88, 0.97);

float hash(float2 p) {
    p = fract(p * float2(123.34, 456.21));
    p += dot(p, p + 45.32);
    return fract(p.x * p.y);
}
float noise(float2 p) {
    float2 i = floor(p);
    float2 f = fract(p);
    float2 u = f * f * (3.0 - 2.0 * f);
    return mix(mix(hash(i), hash(i + float2(1.0, 0.0)), u.x),
               mix(hash(i + float2(0.0, 1.0)), hash(i + float2(1.0, 1.0)), u.x), u.y);
}
float fbm(float2 p) {
    float v = 0.0;
    float a = 0.5;
    for (int i = 0; i < 4; i++) {
        v += a * noise(p);
        p = p * 2.03 + float2(1.7, 9.2);
        a *= 0.5;
    }
    return v;
}
float edgeMask(float2 uv) {
    float y = smoothstep(0.0, 0.46, uv.y) * smoothstep(1.0, 0.54, uv.y);
    float x = smoothstep(0.0, 0.22, uv.x) * smoothstep(1.0, 0.78, uv.x);
    return y * x;
}
half4 tint(float3 c, float a) {
    a = clamp(a, 0.0, 1.0);
    return half4(half3(c * a), half(a));
}
"""

/** 等高线：缓慢起伏的地形噪声取等值线。 */
private const val CONTOUR = COMMON + """
half4 main(float2 fc) {
    float2 uv = fc / res;
    float2 p = float2(uv.x * res.x / res.y, uv.y) * 0.9;
    float n = fbm(p * 1.1 + float2(time * 0.035, -time * 0.022));
    float v = n * 11.0;
    float d = abs(fract(v) - 0.5) * 2.0;
    float line = smoothstep(0.86, 0.97, d);
    float3 col = mix(TEAL, BLUE, smoothstep(0.15, 0.85, uv.x + 0.25 * sin(time * 0.08)));
    return tint(col, line * 0.28 * edgeMask(uv));
}
"""

/** 星轨：细小光点沿缓慢弯曲的轨道划过，带渐隐尾迹。 */
private const val STAR_TRAILS = COMMON + """
half4 main(float2 fc) {
    float2 uv = fc / res;
    float acc = 0.0;
    float3 col = float3(0.0);
    for (int i = 0; i < 14; i++) {
        float fi = float(i);
        float seed = hash(float2(fi, 3.1));
        float lane = (fi + 0.5) / 14.0;
        float speed = 0.018 + 0.03 * seed;
        float head = fract(seed * 7.0 + time * speed) * 1.5 - 0.25;
        float len = 0.16 + 0.18 * hash(float2(fi, 8.3));
        float tail = head - uv.x;
        if (tail > 0.0 && tail < len) {
            float y = lane + 0.07 * sin(uv.x * 6.0 + seed * 6.2831 + time * 0.12);
            float dy = abs(uv.y - y) * res.y / dpr;
            float fade = 1.0 - tail / len;
            float glow = exp(-dy * dy / 0.9) * 0.9 + exp(-dy / 3.0) * 0.12;
            float w = glow * fade * fade;
            acc += w;
            col += mix(SILVER, mix(BLUE, VIOLET, seed), 1.0 - fade) * w;
        }
    }
    col = acc > 0.0 ? col / acc : SILVER;
    return tint(col, acc * 0.7 * edgeMask(uv));
}
"""

/** 摩尔纹：两组缓慢移动的同心圆相互错位，在交叠处浮出干涉条纹。 */
private const val MOIRE = COMMON + """
half4 main(float2 fc) {
    float2 uv = fc / res;
    float aspect = res.x / res.y;
    float2 p = float2(uv.x * aspect, uv.y);
    float2 c1 = float2((0.30 + 0.10 * sin(time * 0.07)) * aspect, 0.5 + 0.9 * cos(time * 0.05));
    float2 c2 = float2((0.70 + 0.12 * cos(time * 0.06)) * aspect, 0.5 + 0.9 * sin(time * 0.083));
    float k = 34.0;
    float v = sin(length(p - c1) * k) + sin(length(p - c2) * k);
    float a = smoothstep(1.15, 1.9, v);
    float3 col = mix(VIOLET, BLUE, uv.x);
    return tint(col, a * 0.30 * edgeMask(uv));
}
"""

/** 几何构成：圆、方、三角的细描边缓慢漂移与旋转。 */
private const val GEOMETRY = COMMON + """
float sdBox(float2 p, float b) {
    float2 d = abs(p) - float2(b);
    return length(max(d, float2(0.0))) + min(max(d.x, d.y), 0.0);
}
float sdTri(float2 p, float r) {
    float k = 1.7320508;
    p.x = abs(p.x) - r;
    p.y = p.y + r / k;
    if (p.x + k * p.y > 0.0) p = float2(p.x - k * p.y, -k * p.x - p.y) / 2.0;
    p.x -= clamp(p.x, -2.0 * r, 0.0);
    return -length(p) * sign(p.y);
}
half4 main(float2 fc) {
    float2 uv = fc / res;
    float aspect = res.x / res.y;
    float2 p = float2(uv.x * aspect, uv.y);
    float w = 1.1 * dpr / res.y;
    float acc = 0.0;
    float3 col = float3(0.0);
    for (int i = 0; i < 8; i++) {
        float fi = float(i);
        float s1 = hash(float2(fi, 1.7));
        float s2 = hash(float2(fi, 5.3));
        float s3 = hash(float2(fi, 9.1));
        float2 c = float2(fract(s1 + time * (0.004 + 0.006 * s2)) * (aspect + 0.8) - 0.4,
                          0.2 + 0.6 * s2 + 0.12 * sin(time * 0.18 + s3 * 6.2831));
        float size = 0.16 + 0.16 * s3;
        float ang = time * 0.12 * (s1 - 0.5) * 2.0 + s2 * 6.2831;
        float cs = cos(ang);
        float sn = sin(ang);
        float2 q = p - c;
        q = float2(cs * q.x - sn * q.y, sn * q.x + cs * q.y);
        float kind = floor(s1 * 3.0);
        float d = kind < 1.0 ? length(q) - size : (kind < 2.0 ? sdBox(q, size * 0.78) : sdTri(q, size));
        float stroke = 1.0 - smoothstep(w * 0.5, w * 1.6, abs(d));
        float fill = d < 0.0 ? 0.05 : 0.0;
        float a = stroke * 0.8 + fill;
        acc += a;
        col += mix(BLUE, mix(TEAL, VIOLET, s2), s3) * a;
    }
    col = acc > 0.0 ? col / acc : BLUE;
    return tint(col, min(acc, 1.0) * 0.30 * edgeMask(uv));
}
"""

/** 液态金属：几团银色流体相互融合，带简单的光泽。 */
private const val LIQUID_METAL = COMMON + """
half4 main(float2 fc) {
    float2 uv = fc / res;
    float aspect = res.x / res.y;
    float2 p = float2(uv.x * aspect, uv.y);
    float f = 0.0;
    float2 g = float2(0.0);
    for (int i = 0; i < 7; i++) {
        float fi = float(i);
        float s1 = hash(float2(fi, 2.3));
        float s2 = hash(float2(fi, 7.7));
        float2 c = float2((0.5 + 0.48 * sin(time * (0.05 + 0.05 * s1) + s2 * 6.2831)) * aspect,
                          0.5 + 0.32 * cos(time * (0.07 + 0.05 * s2) + s1 * 6.2831));
        float r = 0.20 + 0.10 * s1;
        float2 d = p - c;
        float dd = dot(d, d) + 0.0004;
        float wgt = r * r / dd;
        f += wgt;
        g += -2.0 * wgt * d / dd;
    }
    float surf = smoothstep(0.92, 1.25, f);
    float3 n = normalize(float3(-g * 0.05, 1.0));
    float3 l = normalize(float3(-0.45, 0.55, 0.7));
    float diff = clamp(dot(n, l), 0.0, 1.0);
    float spec = pow(clamp(dot(reflect(-l, n), float3(0.0, 0.0, 1.0)), 0.0, 1.0), 22.0);
    float3 col = mix(float3(0.22, 0.27, 0.40), SILVER, diff) + spec * 0.7;
    return tint(col, surf * 0.24 * edgeMask(uv));
}
"""

/** 声波：几层细波形，振幅跟随正在播放的音量。 */
private const val SOUND_WAVE = COMMON + """
half4 main(float2 fc) {
    float2 uv = fc / res;
    float acc = 0.0;
    float3 col = float3(0.0);
    for (int i = 0; i < 5; i++) {
        float fi = float(i);
        float amp = (0.08 + 0.26 * level) * (0.65 + 0.35 * sin(time * 0.6 + fi * 1.7));
        float freq = 2.2 + fi * 1.3;
        float phase = time * (0.5 + 0.22 * fi) + fi * 1.3;
        float env = sin(uv.x * 3.14159);
        float y = 0.5 + amp * env * sin(uv.x * freq * 6.2831 + phase) * (0.75 + 0.25 * sin(uv.x * 2.0 + time * 0.3));
        float dy = abs(uv.y - y) * res.y / dpr;
        float line = exp(-dy * dy / 0.8) + exp(-dy / 4.0) * 0.10;
        float w = line * (0.6 - fi * 0.08);
        acc += w;
        col += mix(TEAL, mix(BLUE, VIOLET, fi / 4.0), fi / 4.0) * w;
    }
    col = acc > 0.0 ? col / acc : TEAL;
    return tint(col, acc * 0.55 * edgeMask(uv));
}
"""

private val RoamShaders = arrayOf(CONTOUR, STAR_TRAILS, MOIRE, GEOMETRY, LIQUID_METAL, SOUND_WAVE)

/** 声波用的音量：跟实际播放音量，没声音时自己衰减；每个时钟拍只前进一次（转场时两层共用）。 */
private class LevelSmoother {
    private var value = 0f
    private var lastTime = -1f
    fun at(time: Float): Float {
        if (time != lastTime) {
            lastTime = time
            AudioLevelMeter.request()
            val target = AudioLevelMeter.level
            AudioLevelMeter.decay()
            value += (target - value) * 0.3f
        }
        return value
    }
}

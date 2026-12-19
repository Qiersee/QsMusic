package app.qsmusic.feature.settings

import app.qsmusic.core.designsystem.theme.QsText as Text
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.*
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.qsmusic.core.designsystem.theme.Qs
import kotlinx.coroutines.delay
import kotlin.math.*
import kotlin.random.Random

@Composable
fun CorePage(contentPadding: PaddingValues, onBack: () -> Unit) {
    val context = LocalContext.current
    val ink = Qs.colors.label
    SettingsPage("QsmCore", contentPadding, onBack) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 12.dp)) {
            RecordSketch(Modifier.widthIn(max = 420.dp).fillMaxWidth().aspectRatio(1.63f))
            Spacer(Modifier.height(26.dp))
            Text(stringResource(R.string.core_title), pageTitle = true, color = ink, fontSize = 26.sp,
                lineHeight = 34.sp, fontWeight = FontWeight.Bold, letterSpacing = (-.55).sp)
            Spacer(Modifier.height(14.dp))
            Text(stringResource(R.string.core_body), color = ink.copy(alpha = .72f),
                fontSize = 16.sp, lineHeight = 25.sp)
            Spacer(Modifier.height(28.dp))
            Button(
                onClick = {
                    val url = "https://github.com/Qiersee/QsmCore"
                    try {
                        context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
                    } catch (_: android.content.ActivityNotFoundException) {
                        android.widget.Toast.makeText(context, url, android.widget.Toast.LENGTH_LONG).show()
                    }
                },
                modifier = Modifier.heightIn(min = 50.dp),
                colors = ButtonDefaults.buttonColors(containerColor = ink, contentColor = Qs.colors.groupedBackground),
            ) { Text(stringResource(R.string.core_link) + "    →", fontSize = 16.sp, fontWeight = FontWeight.SemiBold) }
            Spacer(Modifier.height(36.dp))
        }
    }
}

private data class Mark(val path: Path, val width: Float, val alpha: Float, val red: Boolean)

// Draw a short cycle of independent pencil strokes. Geometry stays fixed between frames.
private fun sketch(seed: Int) = buildList {
    val rng = Random(seed)
    fun shake() = rng.nextFloat() - .5f
    fun line(width: Float, opacity: Float, red: Boolean = false, steps: Int = 12, point: (Float) -> Offset) {
        val path = Path()
        for (i in 0..steps) {
            val p = point(i.toFloat() / steps) + Offset(shake(), shake()) * 1.25f
            if (i == 0) path.moveTo(p.x,p.y) else path.lineTo(p.x,p.y)
        }
        add(Mark(path, width * (.91f + rng.nextFloat() * .18f), opacity, red))
    }
    fun arc(radius: Float, start: Float, end: Float, weight: Float, alpha: Float, red: Boolean = false) {
        line(weight,alpha,red, max(10, ((end-start)*radius/4).toInt())) {
            val a = start + it * (end-start)
            Offset(111f + radius*cos(a), 99f + radius*sin(a))
        }
    }
    repeat(3) { arc(81f+it*.8f, -.8f+it, 5.65f+it, if(it==0) 1.9f else .85f,.8f) }
    repeat(31) { i ->
        val r = 34f + i * 1.4f
        val angle = i * 2.37f
        arc(r,angle,angle+4.8f,.9f,.19f)
        arc(r,1.8f+.14f*sin(i.toFloat()),3.28f,.85f,.54f)
        arc(r,4.95f,6.14f+.14f*cos(i.toFloat()),.8f,.52f)
    }
    repeat(3) { arc(30f+it*.85f,0f,6.35f,1.25f,.86f,true) }
    for(i in -18..18) {
        val y = i*1.58f
        val end = sqrt(860f-y*y)
        line(2.25f,.88f,true) {
            val x = (2*it-1)*end
            Offset(111f+.8f*x+.6f*y,99f-.6f*x+.8f*y)
        }
    }
    // The groove leaves the disc and forms a waveform.
    repeat(3) { n ->
        line(if(n==0) 1.8f else .9f, .82f, false, 100) {
            val x = 147f+160*it
            val envelope = 41f*exp(-((it-.56f)*6).pow(2)) + 13f*exp(-((it-.83f)*12).pow(2))
            Offset(x, 101f + n*.7f + sin(48*it)*envelope + 4f*sin(8*it))
        }
    }
    for ((x,y) in listOf(222f to 41f, 268f to 151f, 14f to 63f)) {
        repeat(4) { n ->
            val a = n * 1.571f + .17f
            line(1.65f,.93f,true,5) { Offset(x,y) + Offset(cos(a),sin(a)) * (it * if(n%2==0) 8f else 12f) }
        }
    }
    repeat(3) { n ->
        line(1.6f,.86f,false,6) { Offset(204f + 18f*it, 149f+n*9f+it*(n*6f-5f)) }
    }
}

@Composable
private fun RecordSketch(modifier: Modifier) {
    val ink = Qs.colors.label
    val paper = Qs.colors.groupedBackground
    val accent = Qs.colors.accent
    val frames = remember { List(5) { sketch(it) } }
    val frame = remember { mutableIntStateOf(0) }
    val animated = android.animation.ValueAnimator.areAnimatorsEnabled()
    LaunchedEffect(animated) {
        if (animated) while (true) {
            delay(155)
            frame.intValue = (frame.intValue + 1) % frames.size
        }
    }
    Canvas(modifier) {
        scale(size.width / 320f, pivot = Offset.Zero) {
            frames[frame.intValue].forEach {
                drawPath(it.path, if (it.red) accent else ink, alpha = it.alpha,
                    style = Stroke(it.width, cap = StrokeCap.Round, join = StrokeJoin.Round))
            }
            drawCircle(paper, 5f, Offset(111f,99f))
            drawCircle(ink, 3.1f, Offset(111f,99f))
        }
    }
}

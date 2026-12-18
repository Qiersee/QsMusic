package app.qsmusic.feature.settings

import android.content.Intent
import android.net.Uri
import app.qsmusic.core.model.UiText
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.*
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.*

@Composable
fun CorePage(contentPadding: PaddingValues, onBack: () -> Unit) {
    val context = LocalContext.current
    SettingsPage("QsmCore", contentPadding, onBack) {
        Column(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(32.dp))
                .background(Brush.verticalGradient(listOf(Color(0xFF24133C), Color(0xFF100E18), Color(0xFF191420))))
                .padding(horizontal = 24.dp, vertical = 28.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Canvas(Modifier.fillMaxWidth().aspectRatio(1.28f)) {
                val r = size.minDimension * 0.42f
                drawCircle(Brush.radialGradient(listOf(Color(0x9A994DFF), Color.Transparent), center, r * 1.46f), r * 1.46f)
                for (i in 0 until 144) {
                    val a = i * PI / 72
                    val dir = Offset(cos(a).toFloat(), sin(a).toFloat())
                    val amp = (0.5 + 0.25 * sin(6*a) + 0.16 * cos(11*a) + 0.09 * sin(29*a)).toFloat()
                    drawLine(Color.hsv((275 + 72 * cos(a)).toFloat(), 0.5f, 1f),
                        center + dir * (r * 0.63f), center + dir * (r * (0.69f + amp * 0.38f)),
                        r * 0.016f, StrokeCap.Round)
                }
                drawCircle(Brush.linearGradient(listOf(Color(0xFFFFA3CC), Color(0xFF8356FA)), center - Offset(r,r), center + Offset(r,r)), r * 0.49f)
                listOf(0.065f, 0.16f, 0.26f, 0.125f, 0.08f).forEachIndexed { i, h ->
                    val p = center + Offset((i - 2) * r * 0.125f, 0f)
                    drawLine(Color.White, p - Offset(0f, h*r), p + Offset(0f, h*r), r * 0.075f, StrokeCap.Round)
                }
            }
            Text(UiText.CoreTitle(), color = Color.White, fontSize = 23.sp,
                lineHeight = 33.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center)
            Spacer(Modifier.height(14.dp))
            Text(UiText.CoreBody(), color = Color(0xFFD1C8DF),
                fontSize = 15.sp, lineHeight = 24.sp, textAlign = TextAlign.Center)
            Spacer(Modifier.height(32.dp))
            Button(
                onClick = {
                    val url = "https://github.com/Qiersee/QsmCore"
                    try {
                        context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
                    } catch (_: android.content.ActivityNotFoundException) {
                        android.widget.Toast.makeText(context, url, android.widget.Toast.LENGTH_LONG).show()
                    }
                },
                modifier = Modifier.fillMaxWidth().heightIn(min = 54.dp),
                colors = ButtonDefaults.buttonColors(containerColor = Color.White, contentColor = Color(0xFF1B122A)),
            ) { Text(UiText.CoreLink(), fontSize = 16.sp, fontWeight = FontWeight.Bold) }
        }
    }
}

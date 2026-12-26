package app.qsmusic.feature.player

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PlayerPanelTest {
    @Test fun paleCoversStayBehindWhiteText() {
        listOf(Color.White, Color.Yellow, Color.Cyan, Color.Green, Color.Magenta, Color.Red).forEach {
            assertTrue(playerPanelTint(it).luminance() < .079f)
        }
    }

    @Test fun alreadyDarkCoversKeepTheirHue() {
        val base = Color(0xFF53283C)
        assertEquals(lerp(base, Color(0xFF121216), .36f), playerPanelTint(base))
    }
}

package app.qsmusic.feature.settings

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.qsmusic.core.designsystem.component.groupCardColor
import app.qsmusic.core.designsystem.theme.Qs
import app.qsmusic.core.designsystem.theme.QsText

@Composable
internal fun InfoButton(title: String, explanation: String) {
    var open by remember { mutableStateOf(false) }
    Box {
        IconButton(onClick = { open = true }, modifier = Modifier.size(40.dp)) {
            Icon(painterResource(app.qsmusic.core.designsystem.R.drawable.ic_info), title,
                Modifier.size(18.dp), tint = Qs.colors.secondaryLabel)
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false },
            offset = androidx.compose.ui.unit.DpOffset((-72).dp, 0.dp),
            shape = RoundedCornerShape(20.dp), containerColor = groupCardColor,
            modifier = Modifier.widthIn(max = 284.dp)) {
            QsText(explanation, Modifier.padding(horizontal = 18.dp, vertical = 8.dp),
                color = Qs.colors.label, fontSize = 15.sp, lineHeight = 22.sp)
        }
    }
}

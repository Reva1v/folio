package app.folio.edit

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import app.folio.ui.Folio
import app.folio.ui.MainButton
import app.folio.ui.Tone
import app.folio.ui.Type
import app.folio.ui.panel

class SheetAction(val title: String, val tone: Tone = Tone.PLAIN, val run: () -> Unit)

/** A row of the list in a sheet: an element of the file, a version of it. */
class SheetLine(val icon: ImageVector, val title: String, val end: String = "")

/**
 * A question from the bottom: an icon, [title], [text], maybe a list, then [content] and the buttons. It stays until the
 * caller stops composing it; [onDismiss] is Back or a tap outside.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ActionSheet(
    title: String, actions: List<SheetAction>, onDismiss: () -> Unit, text: String? = null, icon: ImageVector? = null,
    danger: Boolean = false, lines: List<SheetLine> = emptyList(), content: @Composable ColumnScope.() -> Unit = {},
) {
    ModalBottomSheet(
        onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp), containerColor = Folio.sheet, scrimColor = Color(0x8F040506),
        dragHandle = { Box(Modifier.padding(vertical = 12.dp).size(36.dp, 4.dp).clip(CircleShape).background(Folio.textDim)) },
    ) {
        Column(Modifier.verticalScroll(rememberScrollState()).padding(start = 16.dp, end = 16.dp, bottom = 24.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                if (icon != null) {
                    Box(
                        Modifier.size(48.dp).clip(RoundedCornerShape(16.dp)).background(if (danger) Folio.dangerSoft else Folio.accentSoft),
                        contentAlignment = Alignment.Center,
                    ) { Icon(icon, null, Modifier.size(24.dp), if (danger) Folio.danger else Folio.accentText) }
                }
                Column(Modifier.weight(1f), Arrangement.spacedBy(4.dp)) {
                    Text(title, color = Folio.text, style = Type.large)
                    if (text != null) Text(text, color = Folio.textDim, style = Type.body)
                }
            }
            if (lines.isNotEmpty()) {
                Column(Modifier.padding(top = 14.dp).fillMaxWidth().panel().padding(horizontal = 14.dp, vertical = 4.dp)) {
                    lines.forEach { line ->
                        Row(Modifier.heightIn(min = 48.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
                            Icon(line.icon, null, Modifier.size(20.dp), Folio.textDim)
                            Text(line.title, Modifier.weight(1f), Folio.text, style = Type.body)
                            Text(line.end, color = Folio.textDim, style = Type.small)
                        }
                    }
                }
            }
            content()
            Column(Modifier.padding(top = 18.dp), Arrangement.spacedBy(10.dp)) {
                actions.forEach { MainButton(it.title, Modifier.fillMaxWidth(), it.tone, onClick = it.run) }
            }
        }
    }
}

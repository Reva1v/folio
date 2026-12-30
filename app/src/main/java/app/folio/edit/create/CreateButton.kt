package app.folio.edit.create

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import app.folio.R
import app.folio.data.Format
import app.folio.edit.Editors
import app.folio.ui.Folio
import app.folio.ui.Icons
import app.folio.ui.Type
import app.folio.ui.glass
import app.folio.ui.panel

private class Kind(val title: Int, val extension: String, val icon: ImageVector)

/** In the order of the design, the plain text file after them. */
private val kinds = listOf(
    Kind(R.string.create_document, "docx", Icons.Document),
    Kind(R.string.create_table, "xlsx", Icons.Table),
    Kind(R.string.create_slides, "pptx", Icons.Shapes),
    Kind(R.string.create_note, "md", Icons.Markdown),
    Kind(R.string.create_text, "txt", Icons.File),
)

/** «+» above the search button of the library (LibPlus), and the menu of what can be made (LibNew). */
@Composable
fun BoxScope.CreateButton(shown: Boolean) {
    if (!shown) return
    var open by remember { mutableStateOf(false) }
    val shape = RoundedCornerShape(22.dp)
    // The dock below is 66 dp high, 12 dp from the edge, with 8 dp between
    Box(
        Modifier.align(Alignment.BottomEnd).navigationBarsPadding().padding(end = 14.dp, bottom = 86.dp).size(66.dp, 56.dp)
            .glass(shape).border(1.dp, Folio.accentLine, shape).clickable(role = Role.Button) { open = true },
        contentAlignment = Alignment.Center,
    ) { Icon(Icons.Plus, stringResource(R.string.create_new_file), Modifier.size(24.dp), Folio.text) }
    if (open) CreateSheet { open = false }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun CreateSheet(onDismiss: () -> Unit) {
    val context = LocalContext.current
    // A kind that no editor takes would lead nowhere: it appears by itself once its editor does
    val offered = remember { kinds.filter { Editors.of("x.${it.extension}", Format.ofName("x.${it.extension}")) != null } }
    ModalBottomSheet(
        onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp), containerColor = Folio.sheet, scrimColor = Color(0x8F040506),
        dragHandle = { Box(Modifier.padding(vertical = 12.dp).size(36.dp, 4.dp).clip(CircleShape).background(Folio.textDim)) },
    ) {
        Column(
            Modifier.verticalScroll(rememberScrollState()).padding(start = 16.dp, end = 16.dp, bottom = 24.dp),
            Arrangement.spacedBy(8.dp),
        ) {
            Text(stringResource(R.string.create_new_file), Modifier.padding(bottom = 4.dp), Folio.text, style = Type.large)
            offered.chunked(2).forEach { pair ->
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    pair.forEach { kind ->
                        val title = stringResource(kind.title)
                        Tile(kind, title, Modifier.weight(1f)) {
                            onDismiss()
                            NewFiles.open(context, "$title.${kind.extension}")
                        }
                    }
                    if (pair.size == 1) Spacer(Modifier.weight(1f))
                }
            }
        }
    }
}

@Composable
private fun Tile(kind: Kind, title: String, modifier: Modifier, onClick: () -> Unit) {
    val dim = Folio.textDim
    Column(
        modifier.fillMaxWidth().height(96.dp).panel().clickable(role = Role.Button, onClick = onClick).padding(14.dp),
        Arrangement.SpaceBetween,
    ) {
        Icon(kind.icon, null, Modifier.size(24.dp), Folio.text)
        Text(
            buildAnnotatedString {
                append(title)
                withStyle(SpanStyle(color = dim)) { append(" .${kind.extension}") }
            },
            color = Folio.text, style = Type.body, maxLines = 1,
        )
    }
}

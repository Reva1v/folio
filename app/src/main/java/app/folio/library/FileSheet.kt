package app.folio.library

import android.text.format.DateFormat
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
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
import androidx.compose.ui.unit.dp
import app.folio.R
import app.folio.data.DocFile
import app.folio.data.FileRecord
import app.folio.data.Format
import app.folio.data.Thumbnails
import app.folio.ui.Field
import app.folio.ui.FieldBox
import app.folio.ui.Folio
import app.folio.ui.Icons
import app.folio.ui.MainButton
import app.folio.ui.Tag
import app.folio.ui.Tone
import app.folio.ui.Type
import app.folio.ui.panel
import java.util.Date

private enum class Step { MAIN, RENAME, DELETE }

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FileSheet(
    file: DocFile, record: FileRecord?, thumbnails: Thumbnails, onDismiss: () -> Unit, onOpen: (() -> Unit)?, onShare: () -> Unit, onStar: () -> Unit,
    onPrint: () -> Unit, onFolder: () -> Unit, onRename: (String, failed: () -> Unit) -> Unit, onDelete: (failed: () -> Unit) -> Unit,
) {
    var step by remember { mutableStateOf(Step.MAIN) }
    val context = LocalContext.current
    val failed = stringResource(R.string.action_failed)
    val complain = { Toast.makeText(context, failed, Toast.LENGTH_LONG).show() }
    fun leave(action: () -> Unit) { onDismiss(); action() }
    ModalBottomSheet(
        onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true), shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
        containerColor = Folio.sheet, scrimColor = Color(0x8F040506),
        dragHandle = { Box(Modifier.padding(vertical = 12.dp).size(36.dp, 4.dp).clip(CircleShape).background(Folio.textDim)) },
    ) {
        Column(Modifier.padding(start = 16.dp, end = 16.dp, bottom = 16.dp), Arrangement.spacedBy(10.dp)) {
            Row(Modifier.padding(bottom = 6.dp), Arrangement.spacedBy(14.dp), Alignment.CenterVertically) {
                val frame = RoundedCornerShape(12.dp)
                Picture(file, thumbnails, Modifier.size(76.dp, 100.dp).clip(frame).border(1.dp, Folio.lineSoft, frame))
                Column(Modifier.weight(1f), Arrangement.spacedBy(8.dp)) {
                    Tag(file.name)
                    Text(file.name, color = Folio.text, style = Type.medium)
                }
            }
            when (step) {
                Step.MAIN -> {
                    if (onOpen != null) MainButton(stringResource(R.string.open), Modifier.fillMaxWidth()) { leave(onOpen) }
                    Row(Modifier.fillMaxWidth().panel().padding(horizontal = 4.dp)) {
                        val starred = record?.favourite == true
                        Action(Icons.Share, stringResource(R.string.share), Modifier.weight(1f)) { leave(onShare) }
                        Action(
                            if (starred) Icons.StarOn else Icons.Star, stringResource(if (starred) R.string.is_favourite else R.string.to_favourites),
                            Modifier.weight(1f), if (starred) Folio.accentText else Folio.text, onStar,
                        )
                        if (file.format == Format.PDF) Action(Icons.Print, stringResource(R.string.print), Modifier.weight(1f)) { leave(onPrint) }
                        Action(Icons.Folder, stringResource(R.string.in_folder), Modifier.weight(1f)) { leave(onFolder) }
                    }
                    Column(Modifier.fillMaxWidth().panel().padding(horizontal = 14.dp, vertical = 12.dp), Arrangement.spacedBy(8.dp)) {
                        val pages = record?.pages ?: 0
                        Detail(R.string.details_type, Format.extensionOf(file.name).uppercase() + if (pages > 1) ", " + stringResource(R.string.pages_count, pages) else "")
                        Detail(R.string.details_size, sizeText(file.size))
                        val date = Date(file.modified)
                        Detail(R.string.details_date, "${DateFormat.getLongDateFormat(context).format(date)}, ${DateFormat.getTimeFormat(context).format(date)}")
                        Detail(R.string.details_path, file.path.removePrefix("$ROOT/"))
                    }
                    Pair({ MainButton(stringResource(R.string.rename), Modifier.weight(1f), Tone.PLAIN, Icons.Edit) { step = Step.RENAME } }) {
                        MainButton(stringResource(R.string.delete), Modifier.weight(1f), Tone.DANGER, Icons.Trash) { step = Step.DELETE }
                    }
                }
                Step.RENAME -> {
                    var name by remember { mutableStateOf(file.name) }
                    val good = name.isNotBlank() && '/' !in name && name != file.name
                    Text(stringResource(R.string.new_name), color = Folio.textDim, style = Type.small)
                    FieldBox(Modifier.fillMaxWidth()) { Field(name, "", Modifier.weight(1f)) { name = it } }
                    Pair({ MainButton(stringResource(R.string.cancel), Modifier.weight(1f), Tone.PLAIN) { step = Step.MAIN } }) {
                        MainButton(stringResource(R.string.save), Modifier.weight(1f), enabled = good) { leave { onRename(name.trim(), complain) } }
                    }
                }
                Step.DELETE -> {
                    Text(stringResource(R.string.delete_detail), color = Folio.textDim, style = Type.body)
                    Pair({ MainButton(stringResource(R.string.cancel), Modifier.weight(1f), Tone.PLAIN) { step = Step.MAIN } }) {
                        MainButton(stringResource(R.string.delete_file), Modifier.weight(1f), Tone.DANGER, Icons.Trash) { leave { onDelete(complain) } }
                    }
                }
            }
        }
    }
}

@Composable
private fun Pair(first: @Composable androidx.compose.foundation.layout.RowScope.() -> Unit, second: @Composable androidx.compose.foundation.layout.RowScope.() -> Unit) =
    Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(10.dp)) { first(); second() }

@Composable
private fun Action(icon: ImageVector, name: String, modifier: Modifier, tint: Color = Folio.text, onClick: () -> Unit) = Column(
    modifier.height(72.dp).clip(RoundedCornerShape(16.dp)).clickable(onClick = onClick),
    Arrangement.spacedBy(6.dp, Alignment.CenterVertically), Alignment.CenterHorizontally,
) {
    Icon(icon, null, Modifier.size(24.dp), tint)
    Text(name, color = Folio.text, style = Type.small, maxLines = 1)
}

@Composable
private fun Detail(name: Int, value: String) = Row {
    Text(stringResource(name), Modifier.width(88.dp), Folio.textDim, style = Type.small)
    Text(value, Modifier.weight(1f), Folio.text, style = Type.body)
}

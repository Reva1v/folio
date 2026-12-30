package app.folio.library

import android.text.format.DateFormat
import android.widget.Toast
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.folio.R
import app.folio.data.DocFile
import app.folio.ui.Folio
import app.folio.ui.IconButton
import app.folio.ui.Icons
import app.folio.ui.MainButton
import java.util.Date

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FileSheet(
    file: DocFile, starred: Boolean, onDismiss: () -> Unit, onOpen: () -> Unit, onShare: () -> Unit, onStar: () -> Unit,
    onDelete: (failed: () -> Unit) -> Unit,
) {
    var asking by remember { mutableStateOf(false) }
    val context = LocalContext.current
    ModalBottomSheet(onDismiss, containerColor = Color(0xFF17191D)) {
        Column(Modifier.padding(start = 20.dp, end = 20.dp, bottom = 20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(file.name, color = Folio.Text, fontSize = 19.sp, fontWeight = FontWeight.SemiBold)
            Detail(stringResource(R.string.details_size), sizeText(file.size))
            val date = Date(file.modified)
            Detail(
                stringResource(R.string.details_date),
                "${DateFormat.getMediumDateFormat(context).format(date)}, ${DateFormat.getTimeFormat(context).format(date)}",
            )
            Detail(stringResource(R.string.details_path), shortPath(file.folder))
            Row(Modifier.padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                MainButton(stringResource(R.string.open), Modifier.weight(1f)) { onDismiss(); onOpen() }
                IconButton(
                    if (starred) Icons.StarOn else Icons.Star, stringResource(R.string.favourite), Modifier.padding(start = 8.dp),
                    if (starred) Color(0xFFFFC83D) else Folio.Text, onStar,
                )
                IconButton(Icons.Share, stringResource(R.string.share)) { onDismiss(); onShare() }
                IconButton(Icons.Trash, stringResource(R.string.delete), tint = Folio.Danger) { asking = true }
            }
        }
    }
    if (asking) {
        val failed = stringResource(R.string.delete_failed)
        AlertDialog(
            onDismissRequest = { asking = false },
            title = { Text(stringResource(R.string.delete_question)) },
            text = { Text(file.name) },
            confirmButton = {
                TextButton({
                    onDelete { Toast.makeText(context, failed, Toast.LENGTH_LONG).show() }
                    onDismiss()
                }) { Text(stringResource(R.string.delete), color = Folio.Danger) }
            },
            dismissButton = { TextButton({ asking = false }) { Text(stringResource(R.string.cancel)) } },
        )
    }
}

@Composable
private fun Detail(name: String, value: String) = Row(Modifier.fillMaxWidth()) {
    Text(name, Modifier.width(92.dp), Folio.TextDim, fontSize = 14.sp)
    Text(value, color = Folio.Text, fontSize = 14.sp)
}

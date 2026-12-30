package app.folio.edit

import android.content.Intent
import android.provider.Settings
import android.text.format.DateUtils
import android.text.format.Formatter
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.folio.R
import app.folio.ui.Folio
import app.folio.ui.Icons
import app.folio.ui.Tone
import app.folio.ui.Type
import app.folio.ui.panel

/** Whatever the session is asking right now: EwSave, EwDis, EwCopy, EwRo, EwCx, EwErr, EwNs, EwCf. */
@Composable
fun EditSheets(session: EditSession) {
    val sheet = session.sheet ?: return
    val context = LocalContext.current
    val back = SheetAction(stringResource(R.string.edit_keep_editing)) { session.dismiss() }
    val stay = SheetAction(stringResource(R.string.edit_stay)) { session.leave(null) }

    @Composable
    fun copyAction(tone: Tone = Tone.PLAIN) = SheetAction(stringResource(R.string.edit_save_copy), tone) { session.askCopy() }

    when (sheet) {
        is EditSheet.Refused -> ActionSheet(
            stringResource(R.string.edit_refused), listOf(stay), { session.leave(null) },
            text = stringResource(sheet.text), icon = Icons.Lock,
        )

        is EditSheet.OnlyCopy -> ActionSheet(
            stringResource(R.string.edit_only_copy),
            listOf(SheetAction(stringResource(R.string.edit_edit_copy), Tone.MAIN) { session.proceed(sheet.reason) }, stay),
            { session.leave(null) }, text = reasonText(sheet.reason), icon = Icons.Lock,
        )

        is EditSheet.Complex -> ActionSheet(
            stringResource(R.string.edit_complex),
            listOfNotNull(
                SheetAction(stringResource(R.string.edit_edit_copy), Tone.MAIN) { session.proceed(sheet.reason ?: CopyReason.FORMAT_NOT_WRITABLE) },
                // The file itself only when nothing else forbids it
                if (sheet.reason == null) SheetAction(stringResource(R.string.edit_edit_this)) { session.proceed() } else null,
                SheetAction(stringResource(R.string.edit_cancel)) { session.leave(null) },
            ),
            { session.leave(null) }, text = stringResource(R.string.edit_complex_text), icon = Icons.Broken,
            lines = sheet.parts.map { SheetLine(it.icon, stringResource(it.name), it.count.toString()) },
        )

        EditSheet.Save -> ActionSheet(
            stringResource(R.string.edit_save_ask),
            listOf(
                SheetAction(stringResource(R.string.edit_save), Tone.MAIN) { session.save() },
                copyAction(),
                SheetAction(stringResource(R.string.edit_dont_save), Tone.DANGER) { session.sheet = EditSheet.Discard },
            ),
            { session.dismiss() }, text = stringResource(R.string.edit_save_ask_text, session.name), icon = Icons.Save,
        )

        EditSheet.Discard -> ActionSheet(
            stringResource(R.string.edit_discard_ask),
            listOf(SheetAction(stringResource(R.string.edit_discard), Tone.DANGER) { session.leave(null) }, back),
            { session.dismiss() }, text = stringResource(R.string.edit_discard_text), icon = Icons.Broken, danger = true,
        )

        is EditSheet.Copy -> CopySheet(session, sheet.ask)

        is EditSheet.Conflict -> ActionSheet(
            stringResource(R.string.edit_conflict),
            listOf(
                SheetAction(stringResource(R.string.edit_conflict_copy), Tone.MAIN) { session.askCopy() },
                SheetAction(stringResource(R.string.edit_conflict_replace)) { session.save(force = true) },
                SheetAction(stringResource(R.string.edit_conflict_theirs), Tone.DANGER) { session.takeTheirs() },
            ),
            { session.dismiss() }, text = stringResource(R.string.edit_conflict_text), icon = Icons.Duplicate,
            lines = listOf(
                SheetLine(Icons.Edit, stringResource(R.string.edit_yours), timeText(System.currentTimeMillis())),
                SheetLine(Icons.External, stringResource(R.string.edit_theirs), if (sheet.theirs > 0) timeText(sheet.theirs) else ""),
            ),
        )

        is EditSheet.NoSpace -> ActionSheet(
            stringResource(R.string.edit_no_space),
            listOf(
                SheetAction(stringResource(R.string.edit_retry), Tone.MAIN) { retry(session, sheet.ask) },
                SheetAction(stringResource(R.string.edit_storage_settings)) {
                    runCatching {
                        context.startActivity(Intent(Settings.ACTION_INTERNAL_STORAGE_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                    }
                },
                back,
            ),
            { session.dismiss() },
            text = stringResource(R.string.edit_no_space_text, Formatter.formatShortFileSize(context, sheet.missing)),
            icon = Icons.Broken, danger = true,
        )

        is EditSheet.Error -> ActionSheet(
            stringResource(R.string.edit_failed),
            // A file of the editor's own has no other copy than itself
            listOfNotNull(
                SheetAction(stringResource(R.string.edit_retry), Tone.MAIN) { retry(session, sheet.ask) },
                if (sheet.ask?.source == null) copyAction() else null, back,
            ),
            { session.dismiss() },
            text = stringResource(if (sheet.intact) R.string.edit_failed_text else R.string.edit_failed_broken),
            icon = Icons.Broken, danger = true,
        )

        is EditSheet.Broken -> ActionSheet(
            stringResource(R.string.edit_broken),
            listOf(SheetAction(stringResource(R.string.edit_close)) { session.giveUp() }), { session.giveUp() },
            text = stringResource(
                when (sheet.failure) {
                    EditFailure.ENGINE_DIED -> R.string.edit_broken_engine
                    EditFailure.MEMORY -> R.string.edit_broken_memory
                    EditFailure.DAMAGED -> R.string.edit_broken_damaged
                    EditFailure.PASSWORD -> R.string.edit_broken_password
                    EditFailure.UNAVAILABLE -> R.string.edit_broken_unavailable
                },
            ),
            icon = Icons.Broken, danger = true,
        )

        EditSheet.Properties -> ActionSheet(
            session.name, listOf(SheetAction(stringResource(R.string.edit_close)) { session.dismiss() }),
            { session.dismiss() }, text = session.editor?.state?.info?.takeIf { it.isNotEmpty() },
            lines = listOf(
                SheetLine(Icons.File, stringResource(R.string.edit_size), Formatter.formatShortFileSize(context, session.file.size)),
                SheetLine(
                    Icons.Folder,
                    session.folder
                        ?: stringResource(if (session.target is SaveTarget.NewFile) R.string.create_not_saved else R.string.edit_elsewhere),
                ),
            ),
        )
    }
}

private fun retry(session: EditSession, ask: CopyAsk?) {
    session.sheet = null
    if (ask != null) session.sheet = EditSheet.Copy(ask) else session.save()
}

@Composable
private fun reasonText(reason: CopyReason) = stringResource(
    when (reason) {
        CopyReason.READ_ONLY -> R.string.edit_reason_read_only
        CopyReason.PASSWORD -> R.string.edit_reason_password
        CopyReason.GUESSED_ENCODING -> R.string.edit_reason_encoding
        CopyReason.FORMAT_NOT_WRITABLE -> R.string.edit_reason_format
        CopyReason.MACROS -> R.string.edit_reason_macros
    },
)

@Composable
private fun timeText(time: Long): String =
    DateUtils.formatDateTime(LocalContext.current, time, DateUtils.FORMAT_SHOW_TIME or DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_ABBREV_ALL)

@Composable
private fun CopySheet(session: EditSession, ask: CopyAsk) {
    val folders = remember(ask) { session.copyFolders() }
    var name by remember(ask) { mutableStateOf(ask.name) }
    var folder by remember(ask) { mutableStateOf(folders?.firstOrNull()) }
    val fresh = session.target is SaveTarget.NewFile && ask.source == null
    val save = stringResource(if (fresh) R.string.edit_save else R.string.edit_save_copy)
    val focus = LocalFocusManager.current
    // Where «Готово» leads straight here, this sheet also has to offer the way out
    val only = ask.source == null && (session.target is SaveTarget.CopyOnly || session.target is SaveTarget.NewFile)
    val drop = SheetAction(stringResource(R.string.edit_dont_save), Tone.DANGER) { session.sheet = EditSheet.Discard }
    ActionSheet(
        stringResource(if (fresh) R.string.edit_new_save else R.string.edit_save_copy),
        listOfNotNull(SheetAction(save, Tone.MAIN) { session.saveCopy(ask, name, folder) }, if (only) drop else null),
        { session.dismiss() },
        text = stringResource(if (fresh) R.string.edit_new_text else R.string.edit_copy_text),
        icon = if (fresh) Icons.Save else Icons.Duplicate,
    ) {
        Text(stringResource(if (fresh) R.string.create_file_name else R.string.edit_copy_name), Modifier.padding(top = 16.dp, bottom = 6.dp), Folio.textDim, style = Type.small)
        val shape = RoundedCornerShape(15.dp)
        BasicTextField(
            name, { name = it },
            Modifier.fillMaxWidth().height(48.dp).clip(shape).background(Folio.surface).border(1.5.dp, Folio.accentText, shape),
            singleLine = true, cursorBrush = SolidColor(Folio.accentText),
            textStyle = Type.body.copy(color = Folio.text, fontSize = 16.sp),
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
            keyboardActions = KeyboardActions(onDone = { focus.clearFocus() }),
            decorationBox = { inner -> Box(Modifier.padding(horizontal = 14.dp), contentAlignment = Alignment.CenterStart) { inner() } },
        )
        if (folders != null) {
            Text(stringResource(R.string.edit_copy_folder), Modifier.padding(top = 14.dp, bottom = 4.dp), Folio.textDim, style = Type.small)
            Column(Modifier.fillMaxWidth().panel().padding(4.dp)) {
                folders.forEach { choice ->
                    val on = choice.folder == folder?.folder
                    Row(
                        Modifier.fillMaxWidth().heightIn(min = 48.dp).clip(RoundedCornerShape(15.dp))
                            .selectable(on, role = Role.RadioButton) { folder = choice }.padding(horizontal = 12.dp),
                        Arrangement.spacedBy(12.dp), Alignment.CenterVertically,
                    ) {
                        Icon(Icons.Folder, null, Modifier.size(20.dp), Folio.text)
                        Text(choice.title, Modifier.weight(1f), Folio.text, style = Type.body)
                        if (on) Icon(Icons.Check, null, Modifier.size(20.dp), Folio.accentText)
                    }
                }
            }
        }
    }
}

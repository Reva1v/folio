package app.folio.edit

import android.content.Intent
import android.text.format.DateUtils
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.LifecycleResumeEffect
import app.folio.R
import app.folio.ui.Icons
import app.folio.ui.Tone
import app.folio.viewer.ViewerActivity
import kotlinx.coroutines.launch

/** Drafts the user has put off until the next start. */
private val later = mutableSetOf<String>()

/** «Восстановить правки?» over the library (LibRec), for a draft whose process died. */
@Composable
fun RecoveryOffer() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var drafts by remember { mutableStateOf<List<Draft>>(emptyList()) }

    fun look() {
        scope.launch { drafts = Drafts.left(context).filter { it.id !in later } }
    }
    LifecycleResumeEffect(Unit) {
        look()
        onPauseOrDispose {}
    }

    val draft = drafts.firstOrNull() ?: return
    val meta = remember(draft.id) { draft.read() } ?: return
    ActionSheet(
        stringResource(R.string.edit_recover),
        listOf(
            SheetAction(stringResource(R.string.edit_restore), Tone.MAIN) {
                drafts = emptyList()
                context.startActivity(
                    Intent(context, ViewerActivity::class.java).setData(meta.uri).putExtra(ViewerActivity.DRAFT, draft.id),
                )
            },
            SheetAction(stringResource(R.string.edit_delete_draft), Tone.DANGER) {
                drafts = emptyList()
                scope.launch {
                    Drafts.discard(context, draft)
                    look()
                }
            },
            SheetAction(stringResource(R.string.edit_not_now)) {
                later += draft.id
                drafts = drafts.drop(1)
            },
        ),
        {
            later += drafts.map { it.id }
            drafts = emptyList()
        },
        text = stringResource(R.string.edit_recover_text), icon = Icons.Clock,
        lines = listOf(
            SheetLine(
                Icons.File, meta.name,
                DateUtils.getRelativeTimeSpanString(meta.time, System.currentTimeMillis(), DateUtils.MINUTE_IN_MILLIS).toString(),
            ),
        ),
    )
}

package app.folio.update

import android.content.Intent
import android.net.Uri
import android.provider.Settings
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.folio.R
import app.folio.library.Section
import app.folio.library.Setting
import app.folio.library.Toggle
import app.folio.library.sizeText
import app.folio.ui.Folio
import app.folio.ui.MainButton
import app.folio.ui.Tone
import app.folio.ui.Type
import app.folio.ui.panel
import kotlinx.coroutines.launch

/** What of updates needs a screen: the daily check, the system's windows and the word after an update. */
@Composable
fun UpdateHost() {
    val context = LocalContext.current
    if (!updatesOffered(context)) return
    val updater = remember { Updater.of(context) }
    val state by updater.state.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { updater.permissionAnswered() }
    LifecycleResumeEffect(updater) {
        updater.resumed()
        scope.launch {
            updater.justUpdated()?.let { Toast.makeText(context, context.getString(R.string.update_done, it), Toast.LENGTH_SHORT).show() }
        }
        onPauseOrDispose { updater.paused() }
    }
    LaunchedEffect(state.askPermission) {
        if (!state.askPermission) return@LaunchedEffect
        updater.permissionAsked()
        val ours = Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${context.packageName}"))
        runCatching { permission.launch(ours) }.onFailure { updater.permissionAnswered() }
    }
    LaunchedEffect(state.confirm) {
        updater.takeConfirm()?.let { window -> runCatching { context.startActivity(window) } }
    }
}

/** The quiet card over the library. */
@Composable
fun UpdateCard(modifier: Modifier = Modifier) {
    val context = LocalContext.current
    if (!updatesOffered(context)) return
    val updater = remember { Updater.of(context) }
    val state by updater.state.collectAsStateWithLifecycle()
    val release = state.release ?: return
    if (state.phase == Phase.IDLE && (!state.auto || state.postponed || release.url == null)) return
    Column(modifier.fillMaxWidth().panel().padding(14.dp), Arrangement.spacedBy(10.dp)) {
        Heading(release)
        Actions(state, updater, release, canPostpone = true)
    }
}

/** The section of the settings screen. */
@Composable
fun UpdateSettings() {
    val context = LocalContext.current
    if (!updatesOffered(context)) return
    val updater = remember { Updater.of(context) }
    val state by updater.state.collectAsStateWithLifecycle()
    Section(R.string.update_title)
    Column(Modifier.fillMaxWidth().panel().padding(horizontal = 14.dp, vertical = 6.dp)) {
        Setting(stringResource(R.string.update_auto), stringResource(R.string.update_auto_detail)) {
            Toggle(state.auto, updater::setAuto)
        }
        Column(Modifier.padding(top = 4.dp, bottom = 8.dp), Arrangement.spacedBy(10.dp)) {
            Text(stringResource(R.string.update_installed, updater.installed), color = Folio.text, style = Type.body)
            MainButton(
                stringResource(if (state.checking) R.string.update_checking else R.string.update_check),
                Modifier.fillMaxWidth(), Tone.PLAIN, enabled = !state.checking && state.phase == Phase.IDLE,
            ) { updater.check(manual = true) }
            val release = state.release
            if (release == null) {
                Said(state.note)
            } else {
                Heading(release)
                if (release.url == null) Said(state.note) else Actions(state, updater, release, canPostpone = false)
                if (release.summary.isNotEmpty()) {
                    Text(release.summary, color = Folio.textDim, style = Type.small, fontSize = 13.sp, lineHeight = 18.sp)
                }
            }
        }
    }
}

@Composable
private fun Heading(release: Release) = Row(verticalAlignment = Alignment.CenterVertically) {
    Text(stringResource(R.string.update_available, release.version.toString()), Modifier.weight(1f), Folio.text, style = Type.medium)
    if (release.url != null) Text(sizeText(release.size), color = Folio.textDim, style = Type.small)
}

@Composable
private fun Said(note: Note?) {
    if (note != null) Text(stringResource(note.text, note.argument.orEmpty()), color = Folio.textDim, style = Type.small, fontSize = 13.sp, lineHeight = 18.sp)
}

/** The note, the progress and the buttons under a newer version. */
@Composable
private fun Actions(state: UpdateState, updater: Updater, release: Release, canPostpone: Boolean) {
    Said(state.note)
    when (state.phase) {
        Phase.LOADING -> {
            Box(Modifier.fillMaxWidth().height(6.dp).clip(RoundedCornerShape(3.dp)).background(Folio.surfaceStrong)) {
                val part = (state.done.toFloat() / release.size.coerceAtLeast(1)).coerceIn(0f, 1f)
                Box(Modifier.fillMaxHeight().fillMaxWidth(part).background(Folio.accent))
            }
            Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
                Text(
                    stringResource(R.string.update_progress, sizeText(state.done), sizeText(release.size)),
                    Modifier.weight(1f), Folio.textDim, style = Type.small,
                )
                MainButton(stringResource(R.string.cancel), tone = Tone.PLAIN) { updater.cancel() }
            }
        }
        Phase.INSTALLING -> Text(stringResource(R.string.update_installing), color = Folio.textDim, style = Type.body)
        Phase.IDLE, Phase.CONFIRMING -> {
            if (state.phase == Phase.CONFIRMING) Text(stringResource(R.string.update_confirm), color = Folio.textDim, style = Type.body)
            Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(8.dp)) {
                if (canPostpone) MainButton(stringResource(R.string.update_later), Modifier.weight(1f), Tone.PLAIN) { updater.later() }
                MainButton(stringResource(if (state.ready) R.string.update_install else R.string.update_now), Modifier.weight(1f)) { updater.update() }
            }
        }
    }
}

package app.folio.viewer

import android.app.Activity
import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.provider.OpenableColumns
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.IntentCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import app.folio.data.Format
import app.folio.data.Settings
import app.folio.data.SettingsStore
import app.folio.data.Store
import app.folio.data.recordKey
import app.folio.ui.FolioTheme
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Shows one file, from the library or from any other app. */
class ViewerActivity : ComponentActivity() {
    private var shown by mutableStateOf<Shown?>(null)
    private val settings by lazy { SettingsStore(this) }

    private class Shown(val file: OpenedFile, val state: ViewerState)

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge(SystemBarStyle.dark(0), SystemBarStyle.dark(0))
        super.onCreate(savedInstanceState)
        val uri = intent.data ?: IntentCompat.getParcelableExtra(intent, Intent.EXTRA_STREAM, Uri::class.java)
        if (uri == null) return finish()
        load(uri)
        setContent {
            FolioTheme {
                val chosen by settings.flow.collectAsStateWithLifecycle(null as Settings?)
                val now = shown
                val prefs = chosen
                if (now != null && prefs != null) {
                    ViewerScreen(
                        now.file, now.state, prefs.night, onBack = ::finish,
                        onNight = { lifecycleScope.launch { settings.setNight(it) } },
                        onShare = { shareFile(now.file.uri, now.file.name) },
                        onElsewhere = { openElsewhere(now.file.uri, now.file.name) },
                        onRetry = { save(); shown = null; load(uri) },
                    )
                }
            }
        }
    }

    private fun load(uri: Uri) = lifecycleScope.launch {
        val file = withContext(Dispatchers.IO) { describe(uri) }
        val state = ViewerState(file)
        shown = Shown(file, state)
        when {
            file.size < 0 -> state.error = ViewerError.GONE
            file.format == Format.UNKNOWN -> state.error = ViewerError.UNKNOWN
            else -> Store.get(this@ViewerActivity).records().update(file.key) { it.copy(openedAt = System.currentTimeMillis()) }
        }
    }

    /** Size is -1 when the file cannot be read any more. */
    private suspend fun describe(uri: Uri): OpenedFile {
        var name = uri.lastPathSegment?.substringAfterLast('/') ?: "file"
        runCatching {
            contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                if (c.moveToFirst()) c.getString(0)?.let { name = it }
            }
        }
        val size = runCatching {
            contentResolver.openAssetFileDescriptor(uri, "r")?.use { it.length.coerceAtLeast(0) }
        }.getOrNull() ?: -1
        val mime = runCatching { contentResolver.getType(uri) }.getOrNull() ?: intent.type
        var format = Format.detect(name, mime)
        if (format == Format.UNKNOWN && size > 0 && startsAsPdf(uri)) format = Format.PDF
        val key = recordKey(name, size)
        val record = Store.get(this).records().get(key)
        return OpenedFile(uri, name, size, key, format, record?.page ?: 0, record?.place)
    }

    private fun startsAsPdf(uri: Uri) = runCatching {
        contentResolver.openInputStream(uri)?.use { String(it.readNBytes(5), Charsets.US_ASCII) } == "%PDF-"
    }.getOrDefault(false)

    override fun onStop() {
        super.onStop()
        save()
    }

    private fun save() {
        val (file, state) = shown?.let { it.file to it.state } ?: return
        if (state.error != null || state.loading) return
        val page = state.page
        val pages = state.pages
        val place = state.place
        val records = Store.get(this).records()
        saving.launch { records.update(file.key) { it.copy(page = page, pages = pages, place = place) } }
    }

    private companion object {
        /** Outlives the activity, so that the last place is written after it closes. */
        val saving = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    }
}

private fun Context.typeOf(uri: Uri) = contentResolver.getType(uri) ?: "application/octet-stream"

fun Activity.shareFile(uri: Uri, name: String) {
    val send = Intent(Intent.ACTION_SEND).setType(typeOf(uri)).putExtra(Intent.EXTRA_STREAM, uri)
        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    send.clipData = ClipData.newRawUri(name, uri)
    startActivity(Intent.createChooser(send, name))
}

fun Activity.openElsewhere(uri: Uri, name: String) {
    val view = Intent(Intent.ACTION_VIEW).setDataAndType(uri, typeOf(uri)).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    startActivity(
        Intent.createChooser(view, name)
            .putExtra(Intent.EXTRA_EXCLUDE_COMPONENTS, arrayOf(android.content.ComponentName(this, ViewerActivity::class.java))),
    )
}

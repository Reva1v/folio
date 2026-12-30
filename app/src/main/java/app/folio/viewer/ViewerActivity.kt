package app.folio.viewer

import android.app.Activity
import android.content.ClipData
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.provider.MediaStore
import android.provider.OpenableColumns
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.core.content.IntentCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import app.folio.MainActivity
import app.folio.R
import app.folio.data.DocFile
import app.folio.data.FileIndex
import app.folio.data.Format
import app.folio.data.Settings
import app.folio.data.SettingsStore
import app.folio.data.Store
import app.folio.data.Thumbnails
import app.folio.data.recordKey
import app.folio.exact.ExactView
import app.folio.exact.ExactViewException
import app.folio.library.FileSheet
import app.folio.ui.FolioTheme
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Shows one file, from the library or from any other app. */
class ViewerActivity : ComponentActivity() {
    private var shown by mutableStateOf<Shown?>(null)
    private val settings by lazy { SettingsStore(this) }
    private val records by lazy { Store.get(this).records() }
    private val index by lazy { FileIndex(this) }

    private val converter by lazy { ExactView(this) }
    private var converting: Job? = null

    private class Shown(val file: OpenedFile, val state: ViewerState, val exact: Exact = Exact.Off)

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge(SystemBarStyle.dark(0), SystemBarStyle.dark(0))
        super.onCreate(savedInstanceState)
        val uri = intent.data ?: IntentCompat.getParcelableExtra(intent, Intent.EXTRA_STREAM, Uri::class.java)
        if (uri == null) return finish()
        load(uri)
        setContent {
            val chosen by settings.flow.collectAsStateWithLifecycle(null as Settings?)
            val prefs = chosen ?: return@setContent
            FolioTheme(prefs.look, prefs.accent) {
                val now = shown ?: return@FolioTheme
                var menu by remember { mutableStateOf(false) }
                ViewerScreen(
                    now.file, now.state, now.exact, prefs.night, onBack = ::finish,
                    onNight = { lifecycleScope.launch { settings.setNight(it) } },
                    onMenu = { menu = true },
                    onExact = { if (it) showExact() else showFast() },
                    onShare = { shareFile(now.file.uri, now.file.name) },
                    onElsewhere = { openElsewhere(now.file.uri, now.file.name) },
                    onRetry = { save(); converting?.cancel(); shown = null; load(uri) },
                )
                val doc = now.file.doc
                if (menu && doc != null) Menu(doc) { menu = false }
            }
        }
    }

    @androidx.compose.runtime.Composable
    private fun Menu(doc: DocFile, onDismiss: () -> Unit) {
        val all by records.all().collectAsStateWithLifecycle(emptyList())
        val thumbnails = remember { Thumbnails(this) }
        FileSheet(
            doc, all.find { it.key == doc.key }, thumbnails, onDismiss, onOpen = null,
            onShare = { shareFile(doc.uri, doc.name) },
            onStar = { lifecycleScope.launch { records.update(doc.key) { it.copy(favourite = !it.favourite) } } },
            onPrint = { printPdf(doc.uri, doc.name) },
            onFolder = { startActivity(MainActivity.folder(this, doc.folder)); finish() },
            onRename = { name, failed ->
                lifecycleScope.launch {
                    if (index.rename(doc, name)) {
                        records.get(doc.key)?.let { records.put(it.copy(key = recordKey(name, doc.size))) }
                        finish()
                    } else failed()
                }
            },
            onDelete = { failed -> lifecycleScope.launch { if (index.trash(doc)) finish() else failed() } },
        )
    }

    private fun load(uri: Uri) = lifecycleScope.launch {
        val file = withContext(Dispatchers.IO) { describe(uri) }
        val state = ViewerState(file)
        shown = Shown(file, state)
        when {
            file.size < 0 -> state.error = ViewerError.GONE
            file.format == Format.UNKNOWN -> state.error = ViewerError.UNKNOWN
            else -> {
                records.update(file.key) { it.copy(openedAt = System.currentTimeMillis()) }
                if (file.format.hasExact && settings.flow.first().exact) showExact()
            }
        }
    }

    /** The same file at the place reached so far, for the other engine to open. */
    private fun Shown.reached() = if (state.loading) file else file.copy(page = state.page, place = state.place)

    private fun showFast() {
        converting?.cancel()
        shown = shown?.reached()?.let { Shown(it, ViewerState(it)) }
    }

    private fun showExact() {
        val file = shown?.reached() ?: return
        converting?.cancel()
        shown = Shown(file, ViewerState(file), Exact.Working)
        converting = lifecycleScope.launch {
            try {
                val pdf = converter.toPdf(file.uri, file.name, file.size)
                shown = Shown(file, ViewerState(file), Exact.On(Uri.fromFile(pdf)))
            } catch (e: ExactViewException) {
                val reason = when (e.reason) {
                    ExactViewException.Reason.PASSWORD -> R.string.exact_password
                    ExactViewException.Reason.TIMEOUT, ExactViewException.Reason.MEMORY -> R.string.exact_heavy
                    else -> R.string.exact_failed
                }
                Toast.makeText(this@ViewerActivity, reason, Toast.LENGTH_LONG).show()
                shown = Shown(file, ViewerState(file))
            }
        }
    }

    /** Size is -1 when the file cannot be read any more. */
    private suspend fun describe(uri: Uri): OpenedFile {
        val doc = if (uri.authority == MediaStore.AUTHORITY) runCatching { index.find(uri) }.getOrNull() else null
        var name = doc?.name ?: uri.lastPathSegment?.substringAfterLast('/') ?: "file"
        if (doc == null) {
            runCatching {
                contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                    if (c.moveToFirst()) c.getString(0)?.let { name = it }
                }
            }
        }
        val size = runCatching {
            contentResolver.openAssetFileDescriptor(uri, "r")?.use { it.length.coerceAtLeast(0) }
        }.getOrNull() ?: -1
        val mime = runCatching { contentResolver.getType(uri) }.getOrNull() ?: intent.type
        var format = Format.detect(name, mime)
        if (format == Format.UNKNOWN && size > 0 && startsAsPdf(uri)) format = Format.PDF
        val key = recordKey(name, size)
        val record = records.get(key)
        return OpenedFile(uri, name, size, key, format, record?.page ?: 0, record?.place, doc)
    }

    private fun startsAsPdf(uri: Uri) = runCatching {
        contentResolver.openInputStream(uri)?.use { String(it.readUpToFive(), Charsets.US_ASCII) } == "%PDF-"
    }.getOrDefault(false)

    private fun java.io.InputStream.readUpToFive() = ByteArray(5).also { read(it) }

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
        val store = records
        saving.launch { store.get(file.key)?.let { store.put(it.copy(page = page, pages = pages, place = place)) } }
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
    val ours = arrayOf(ComponentName(this, ViewerActivity::class.java))
    startActivity(Intent.createChooser(view, name).putExtra(Intent.EXTRA_EXCLUDE_COMPONENTS, ours))
}

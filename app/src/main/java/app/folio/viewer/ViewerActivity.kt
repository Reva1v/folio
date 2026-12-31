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
import android.view.WindowManager
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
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
import app.folio.data.SettingsStore
import app.folio.data.Store
import app.folio.data.Thumbnails
import app.folio.data.recordKey
import app.folio.edit.EditModel
import app.folio.edit.EditScreen
import app.folio.edit.EditSession
import app.folio.edit.EditSheets
import app.folio.edit.Editors
import app.folio.edit.Pickers
import app.folio.edit.UndoMessage
import app.folio.edit.create.NewFiles
import app.folio.exact.ExactView
import app.folio.exact.ExactViewException
import app.folio.exact.preview.Previewer
import app.folio.library.FileSheet
import app.folio.ui.Folio
import app.folio.ui.FolioTheme
import app.folio.ui.Motion
import app.folio.viewer.pdf.EarlyPdf
import app.folio.viewer.web.DocumentWebView
import app.folio.viewer.web.PageFacts
import app.folio.viewer.web.SpareWeb
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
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
    private var early: EarlyPdf? = null
    /** The page started before the file was looked into, and what that look finds. */
    private var web: DocumentWebView? = null
    private var looked: Deferred<PageFacts>? = null

    private val edits by viewModels<EditModel>()
    /** Said by the editor on its way out: «Сохранено». */
    private var notice by mutableStateOf<String?>(null)

    private val imagePicker = registerForActivityResult(ActivityResultContracts.PickVisualMedia()) { edits.session?.picked(it) }
    private val filePicker = registerForActivityResult(ActivityResultContracts.OpenDocument()) { edits.session?.picked(it) }
    private val fileMaker = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { edits.session?.picked(it.data?.data) }
    private val pickers = object : Pickers {
        override fun image() = imagePicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
        override fun file(mimes: Array<String>) = filePicker.launch(mimes)
        override fun create(name: String, mime: String) = fileMaker.launch(
            Intent(Intent.ACTION_CREATE_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType(mime).putExtra(Intent.EXTRA_TITLE, name),
        )
    }

    private class Shown(val file: OpenedFile, val state: ViewerState, val exact: Exact = Exact.Off)

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge(SystemBarStyle.dark(0), SystemBarStyle.dark(0))
        super.onCreate(savedInstanceState)
        val uri = asked(intent) ?: return finish()
        // A new file has nothing to show yet: there is only its editor
        val fresh = NewFiles.name(uri)
        if (fresh == null) {
            if (edits.session == null) getAhead(uri)
            load(uri)
        }
        val draft = intent.getStringExtra(DRAFT)
        if (savedInstanceState == null && edits.session == null) {
            if (draft != null) {
                edits.session = EditSession.resume(this, draft)
            } else if (fresh != null) {
                edits.session = EditSession.create(this, fresh)
                if (edits.session == null) Toast.makeText(this, R.string.edit_cannot_start, Toast.LENGTH_LONG).show()
            }
        }
        // Also after the process died: the draft is then offered by the library
        if (fresh != null && edits.session == null) return finish()
        setContent {
            val chosen by settings.flow.collectAsStateWithLifecycle(SettingsStore.last)
            val prefs = chosen ?: return@setContent
            FolioTheme(prefs.look, prefs.accent) {
                val session = edits.session
                val editing = session?.takeIf { it.entered }
                val night = { on: Boolean -> lifecycleScope.launch { settings.setNight(on) }; Unit }
                AnimatedContent(
                    editing,
                    transitionSpec = {
                        if (targetState != null) {
                            fadeIn(tween(Motion.ENTER, easing = Motion.Decel)) togetherWith fadeOut(tween(Motion.ENTER))
                        } else {
                            fadeIn(tween(Motion.LEAVE)) togetherWith fadeOut(tween(Motion.LEAVE, easing = Motion.Accel))
                        }
                    },
                    label = "edit",
                ) { edit ->
                    if (edit != null) {
                        EditScreen(edit, prefs.night, night)
                        return@AnimatedContent
                    }
                    val now = shown ?: return@AnimatedContent
                    var menu by remember { mutableStateOf(false) }
                    ViewerScreen(
                        now.file, now.state, now.exact, prefs.night, onBack = ::finish,
                        onNight = night,
                        onMenu = { menu = true },
                        onExact = { if (it) showExact() else showFast() },
                        onShare = { shareFile(now.file.uri, now.file.name) },
                        onElsewhere = { openElsewhere(now.file.uri, now.file.name) },
                        onRetry = { save(); converting?.cancel(); shown = null; load(now.file.uri) },
                        onEdit = if (Editors.of(now.file.name, now.file.format) != null) ::edit else null,
                    )
                    val doc = now.file.doc
                    if (menu && doc != null) Menu(doc) { menu = false }
                }
                if (session != null) {
                    // The copy of a big file takes a while; Back gives up on it
                    if (!session.entered && session.sheet == null && session.end == null) {
                        BackHandler { session.giveUp() }
                        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                            CircularProgressIndicator(Modifier.size(40.dp), Folio.accent)
                        }
                    }
                    DisposableEffect(session) {
                        session.pickers = pickers
                        onDispose { session.pickers = null }
                    }
                    EditSheets(session)
                    val end = session.end
                    LaunchedEffect(end) {
                        if (end == null) return@LaunchedEffect
                        edits.session = null
                        notice = end.message
                        val saved = end.uri
                        if (fresh != null && shown == null && saved == null) {
                            // A new file that was dropped, or saved where it cannot be shown from: back to the library
                            end.message?.let { Toast.makeText(this@ViewerActivity, it, Toast.LENGTH_SHORT).show() }
                            finish()
                            return@LaunchedEffect
                        }
                        // From now on this screen is the viewer of the saved file, also when it is made anew
                        if (fresh != null && saved != null) intent.data = saved
                        // The file may have changed under the viewer, so it is read anew at the same place
                        if (session.entered || saved != null) reload(saved ?: shown?.file?.uri ?: uri)
                    }
                }
                // Without adjustResize the keyboard's height is not told, and the tools stand on it
                LaunchedEffect(editing != null) {
                    window.setSoftInputMode(
                        if (editing != null) WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE
                        else WindowManager.LayoutParams.SOFT_INPUT_ADJUST_NOTHING,
                    )
                }
                notice?.let { text ->
                    LaunchedEffect(text) {
                        delay(2_600)
                        notice = null
                    }
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.BottomCenter) {
                        UndoMessage(text, null, Modifier.navigationBarsPadding().padding(start = 16.dp, end = 16.dp, bottom = 96.dp))
                    }
                }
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

    override fun onStart() {
        super.onStart()
        // The file, its exact view and its editor need the phone to themselves.
        Previewer.pause()
    }

    private fun asked(intent: Intent): Uri? =
        intent.data ?: IntentCompat.getParcelableExtra(intent, Intent.EXTRA_STREAM, Uri::class.java)

    /**
     * Another file for the open viewer. Without this Android would only bring the task to the front when it had begun
     * with that same file, and the one opened later would stay.
     */
    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        val uri = asked(intent) ?: return
        if (uri == shown?.file?.uri && !intent.hasExtra(DRAFT)) return
        if (edits.session != null || intent.hasExtra(DRAFT) || NewFiles.name(uri) != null) {
            // What is being edited stays where it is
            startActivity(Intent(intent).addFlags(Intent.FLAG_ACTIVITY_NEW_DOCUMENT or Intent.FLAG_ACTIVITY_MULTIPLE_TASK))
            return
        }
        setIntent(intent)
        save()
        looked = null
        early?.drop()
        early = null
        reload(uri)
    }

    /** Wakes the engine the file will need, at the same time as the first frame is drawn. */
    private fun getAhead(uri: Uri) {
        val type = intent.type ?: runCatching { contentResolver.getType(uri) }.getOrNull()
        when (val format = Format.detect(uri.lastPathSegment.orEmpty(), type)) {
            Format.PDF -> early = EarlyPdf(this, uri)
            Format.UNKNOWN -> Unit
            else -> {
                val room = roomAtStart(this)
                val facts = lifecycleScope.async(Dispatchers.IO) {
                    val night = async { settings.flow.first().night }
                    PageFacts(describe(uri), night.await(), room)
                }
                looked = facts
                if (SpareWeb.started) return openAhead(format, facts)
                // Most of the engine's start goes on beside the first frame, which keeps the main thread
                SpareWeb.start(this) { if (looked === facts && !isDestroyed) openAhead(format, facts) }
            }
        }
    }

    private fun openAhead(format: Format, facts: Deferred<PageFacts>) {
        web = SpareWeb.take(this).also { it.open(format, facts) }
    }

    override fun onDestroy() {
        super.onDestroy()
        early?.drop()
        web?.release()
        shown?.state?.web?.release()
    }

    private var loading: Job? = null

    private fun load(uri: Uri) {
        // The file asked for last is the one to show
        loading?.cancel()
        loading = lifecycleScope.launch { show(uri) }
    }

    private suspend fun show(uri: Uri) {
        val file = looked?.await()?.file ?: withContext(Dispatchers.IO) { describe(uri) }
        looked = null
        val state = ViewerState(file)
        state.early = early
        val direct = file.size >= 0 && file.format != Format.UNKNOWN && file.format != Format.PDF &&
            (file.format != Format.SHEET || file.size < LARGE_SHEET) && !(file.format.hasExact && settings.flow.first().exact)
        state.web = web?.takeIf { direct && it.suits(file) }
        if (state.web == null) web?.release()
        web = null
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

    private fun edit() {
        if (edits.session != null) return
        val file = shown?.reached() ?: return
        val factory = Editors.of(file.name, file.format) ?: return
        save()
        edits.session = EditSession.start(this, file, factory)
        if (edits.session == null) Toast.makeText(this, R.string.edit_cannot_start, Toast.LENGTH_LONG).show()
    }

    /** Reads [from] again, after editing. */
    private fun reload(from: Uri) {
        converting?.cancel()
        shown = null
        load(from)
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
        edits.session?.stash()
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

    companion object {
        /** The id of a draft to go on with. */
        const val DRAFT = "draft"

        /** Outlives the activity, so that the last place is written after it closes. */
        private val saving = CoroutineScope(SupervisorJob() + Dispatchers.IO)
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

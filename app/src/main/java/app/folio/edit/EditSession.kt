package app.folio.edit

import android.app.Application
import android.content.Context
import android.net.Uri
import android.os.Environment
import android.provider.DocumentsContract
import android.provider.OpenableColumns
import android.text.format.DateFormat
import android.webkit.MimeTypeMap
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import app.folio.R
import app.folio.data.FileRecord
import app.folio.data.Format
import app.folio.data.Store
import app.folio.data.recordKey
import app.folio.edit.create.NewFiles
import app.folio.viewer.OpenedFile
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileInputStream
import java.io.IOException
import java.util.Date

/** The one edit of a viewer, kept over configuration changes. */
class EditModel(app: Application) : AndroidViewModel(app) {
    var session by mutableStateOf<EditSession?>(null)

    override fun onCleared() {
        session?.abandon()
    }
}

/** A question the shell is asking. */
sealed interface EditSheet {
    data class Refused(val text: Int) : EditSheet

    /** Only a copy can be saved; asked before editing. */
    data class OnlyCopy(val reason: CopyReason) : EditSheet

    /** Elements that saving may change; asked before editing. */
    data class Complex(val parts: List<ComplexPart>, val reason: CopyReason?) : EditSheet
    data object Save : EditSheet
    data object Discard : EditSheet
    data class Copy(val ask: CopyAsk) : EditSheet
    data class Conflict(val theirs: Long) : EditSheet
    data class NoSpace(val missing: Long, val ask: CopyAsk?) : EditSheet
    data class Error(val intact: Boolean, val ask: CopyAsk?) : EditSheet

    /** The editor cannot go on. */
    data class Broken(val failure: EditFailure) : EditSheet
    data object Properties : EditSheet
}

/** What the copy sheet saves: the document, or a file the editor made ([source]). */
class CopyAsk(val name: String, val source: File? = null, val done: CompletableDeferred<Boolean>? = null)

/** A folder a copy can go to. */
class CopyFolder(val folder: File, val title: String)

/** Editing is over: show [uri] (null: the same file again) and say [message]. */
class EditEnd(val uri: Uri?, val message: String? = null)

/** What only an activity can do for the session. */
interface Pickers {
    fun image()
    fun file(mimes: Array<String>)
    fun create(name: String, mime: String)
}

/** One file being edited: the draft, the editor and everything between «pencil» and «Готово». */
class EditSession private constructor(override val context: Context, private val draft: Draft) : EditHost {
    override val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    override lateinit var file: OpenedFile
        private set
    private lateinit var factory: EditorFactory
    private lateinit var meta: DraftMeta
    private val store = SaveStore(context)

    var editor by mutableStateOf<Editor?>(null)
        private set
    var sheet by mutableStateOf<EditSheet?>(null)
    var saving by mutableStateOf(false)
        private set
    var failed by mutableStateOf(false)
        private set
    var end by mutableStateOf<EditEnd?>(null)
        private set

    var pickers: Pickers? = null
    private var waiting: CompletableDeferred<Uri?>? = null

    private val writing = Mutex()
    private var autosave: Job? = null
    private var cleanRevision = 0L
    private var draftRevision = 0L
    private var recovered = false
    private var quietUntil = 0L
    private var restarts = 0
    private var ended = false

    /** The screen has turned into the editor at least once; the viewer then has to read the file again. */
    var entered by mutableStateOf(false)
        private set

    init {
        open += this
    }

    val name: String get() = meta.name

    /** The folder of the file on the phone; null when it is another app's. */
    val folder: String? get() = meta.path?.let { File(it).parent }
    val target: SaveTarget get() = meta.target

    val changed: Boolean get() = editor?.let { recovered || it.state.revision != cleanRevision } == true

    val state: SaveState
        get() = when {
            saving -> SaveState.SAVING
            failed -> SaveState.FAILED
            changed -> SaveState.DIRTY
            meta.target is SaveTarget.NewFile -> SaveState.NEW
            meta.target is SaveTarget.CopyOnly -> SaveState.COPY
            else -> SaveState.SAVED
        }

    /** The extension of what [Editor.write] makes: a copy of a format that cannot be written back changes it. */
    private val extension: String
        get() {
            val own = extensionOf(meta.name, meta.format)
            val reason = (meta.target as? SaveTarget.CopyOnly)?.reason
            return when {
                reason == CopyReason.FORMAT_NOT_WRITABLE && own in setOf("xlsb", "xltx") -> "xlsx"
                reason == CopyReason.MACROS && own in setOf("docm", "xlsm", "pptm") -> own.dropLast(1) + "x"
                else -> own
            }
        }

    private val outName: String
        get() = if (Format.extensionOf(meta.name) == extension) meta.name else meta.name.substringBeforeLast('.') + "." + extension

    // Starting

    private fun prepare(opened: OpenedFile, chosen: EditorFactory) {
        file = opened
        factory = chosen
        meta = DraftMeta(
            opened.uri, opened.name, opened.doc?.path, opened.format, SaveTarget.CopyOnly(CopyReason.READ_ONLY),
            Fingerprint(0, 0, ""), opened.page, opened.place,
        )
        scope.launch {
            try {
                val target = store.target(opened, null)
                val work = draft.newWork(extensionOf(opened.name, opened.format))
                val original = store.copyIn(opened, target, work)
                val check = withContext(Dispatchers.IO) { factory.check(context, work) }
                val refused = check.refuse
                if (refused != null) {
                    sheet = EditSheet.Refused(refused)
                    return@launch
                }
                val reason = check.copyOnly ?: (target as? SaveTarget.CopyOnly)?.reason
                meta = meta.copy(target = reason?.let { SaveTarget.CopyOnly(it) } ?: target, original = original)
                pendingWork = work
                when {
                    check.complex.isNotEmpty() -> sheet = EditSheet.Complex(check.complex, reason)
                    reason != null -> sheet = EditSheet.OnlyCopy(reason)
                    else -> proceed()
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                sheet = EditSheet.Broken((e as? EditException)?.failure ?: EditFailure.DAMAGED)
            }
        }
    }

    /** A file that is not on the phone yet: its original is the empty file of its kind. */
    private fun prepareNew(name: String, chosen: EditorFactory) {
        val format = Format.ofName(name)
        val uri = NewFiles.uri(name)
        file = OpenedFile(uri, name, 0, recordKey(name, 0), format, 0, null, null)
        factory = chosen
        meta = DraftMeta(uri, name, null, format, SaveTarget.NewFile, Fingerprint(0, 0, ""))
        scope.launch {
            try {
                val work = draft.newWork(extensionOf(name, format))
                val hash = withContext(Dispatchers.IO) { NewFiles.write(context, name, work) }
                meta = meta.copy(original = Fingerprint(work.length(), 0, hash))
                open(work)
            } catch (e: IOException) {
                sheet = EditSheet.Broken(EditFailure.DAMAGED)
            }
        }
    }

    private var pendingWork: File? = null

    /** The user has read the sheet shown before editing. [onlyCopy] leaves the original alone. */
    fun proceed(onlyCopy: CopyReason? = null) {
        val work = pendingWork ?: return
        pendingWork = null
        sheet = null
        if (onlyCopy != null) meta = meta.copy(target = SaveTarget.CopyOnly(onlyCopy))
        scope.launch { open(work) }
    }

    private suspend fun open(work: File) {
        try {
            withContext(Dispatchers.IO) { draft.write(meta) }
            val new = factory.create(this)
            editor = new
            entered = true
            new.open(work)
            new.state.loading = false
            cleanRevision = new.state.revision
            draftRevision = new.state.revision
            watch(new)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            sheet = EditSheet.Broken((e as? EditException)?.failure ?: EditFailure.DAMAGED)
        }
    }

    private fun restore() {
        val old = draft.read()
        val saved = draft.saved()
        val chosen = old?.let { Editors.of(it.name, it.format) }
        if (old == null || saved == null || chosen == null) {
            finish(EditEnd(null, context.getString(R.string.edit_draft_broken)), keep = true)
            return
        }
        meta = old
        factory = chosen
        recovered = true
        file = OpenedFile(old.uri, old.name, old.original.size, recordKey(old.name, old.original.size), old.format, old.page, old.place, null)
        scope.launch {
            val work = draft.newWork(saved.extension)
            try {
                // The right to write into another app's file does not outlive the process that was given it
                if (old.target is SaveTarget.Provider) meta = meta.copy(target = store.target(file, null))
                withContext(Dispatchers.IO) { FileInputStream(saved).use { SaveStore.copy(it, work) } }
                open(work)
            } catch (e: IOException) {
                sheet = EditSheet.Broken(EditFailure.DAMAGED)
            }
        }
    }

    // While editing

    /** Writes the draft behind the typing: 3 s after the last change, 20 s after the first, never one write on another. */
    private fun watch(watched: Editor) {
        autosave?.cancel()
        autosave = scope.launch {
            var seen = watched.state.revision
            var changedAt = 0L
            var behindSince = 0L
            while (isActive) {
                delay(500)
                val failure = watched.state.failure
                if (failure != null) {
                    scope.launch { broke(failure) }
                    return@launch
                }
                val now = System.currentTimeMillis()
                val revision = watched.state.revision
                if (revision != seen) {
                    seen = revision
                    changedAt = now
                }
                if (revision == draftRevision) {
                    behindSince = 0
                    continue
                }
                if (behindSince == 0L) behindSince = now
                if (!saving && now >= quietUntil && (now - changedAt >= 3_000 || now - behindSince >= 20_000)) {
                    // A failed draft is tried again later; the save itself will say what is wrong
                    runCatching { writeDraft() }.onFailure { quietUntil = System.currentTimeMillis() + 20_000 }
                    behindSince = 0
                }
            }
        }
    }

    /** The activity stops: the last changes go to the draft now. */
    fun stash() {
        val now = editor ?: return
        if (ended || saving || now.state.loading || now.state.revision == draftRevision) return
        scope.launch { runCatching { writeDraft() } }
    }

    private suspend fun writeDraft(): File = writing.withLock {
        val writer = editor ?: throw IOException("no editor")
        val revision = writer.state.revision
        val next = draft.next(extension)
        val started = System.currentTimeMillis()
        writer.write(next)
        val name = outName
        val kept = withContext(Dispatchers.IO) {
            if (!FileCheck.passes(next, name)) throw IOException("the written file is broken")
            draft.keep(next).also {
                meta = meta.copy(time = System.currentTimeMillis())
                draft.write(meta)
            }
        }
        draftRevision = revision
        quietUntil = System.currentTimeMillis().let { it + 10 * (it - started) }
        kept
    }

    private suspend fun broke(failure: EditFailure) {
        if (failure != EditFailure.ENGINE_DIED || restarts++ >= 2) {
            sheet = EditSheet.Broken(failure)
            return
        }
        autosave?.cancel()
        val old = editor ?: return
        editor = null
        runCatching { old.close() }
        val saved = draft.saved()
        try {
            val work = draft.newWork(saved?.extension ?: extensionOf(meta.name, meta.format))
            if (saved != null) {
                withContext(Dispatchers.IO) { FileInputStream(saved).use { SaveStore.copy(it, work) } }
            } else if (meta.target is SaveTarget.NewFile) {
                withContext(Dispatchers.IO) { NewFiles.write(context, meta.name, work) }
            } else {
                store.copyIn(file, meta.target, work)
            }
            recovered = saved != null
            open(work)
            val time = DateFormat.getTimeFormat(context).format(Date(meta.time))
            editor?.state?.say(
                if (saved != null) context.getString(R.string.edit_restarted_draft, time) else context.getString(R.string.edit_restarted),
            )
        } catch (e: IOException) {
            sheet = EditSheet.Broken(EditFailure.ENGINE_DIED)
        }
    }

    // Leaving

    /** «Готово». */
    fun done() {
        if (saving || ended) return
        val now = editor
        // Not open yet, or being restarted: leave only when there is no draft to lose
        if (now == null || now.state.loading) {
            if (draft.saved() == null) leave(null)
            return
        }
        now.commit()
        when {
            !changed -> leave(null)
            meta.target is SaveTarget.CopyOnly || meta.target is SaveTarget.NewFile -> askCopy()
            else -> sheet = EditSheet.Save
        }
    }

    fun back() {
        if (saving) return
        val now = editor
        if (now == null || now.state.loading || !now.back()) done()
    }

    /** «Вернуться к правке», Back or a tap outside: the sheet goes and nothing else happens. */
    fun dismiss() {
        val asked = when (val now = sheet) {
            is EditSheet.Copy -> now.ask
            is EditSheet.NoSpace -> now.ask
            is EditSheet.Error -> now.ask
            else -> null
        }
        sheet = null
        // An editor waiting in saveAside must hear that nothing was saved
        asked?.done?.complete(false)
    }

    /** Ends editing without saving. */
    fun leave(uri: Uri?) {
        sheet = null
        finish(EditEnd(uri))
    }

    /** Editing cannot begin or go on: what is in a draft stays there. */
    fun giveUp() {
        sheet = null
        finish(EditEnd(null), keep = draft.saved() != null)
    }

    /** «Взять новую версию»: our changes go, the file is shown as the other program left it. */
    fun takeTheirs() {
        sheet = null
        scope.launch {
            val path = (meta.target as? SaveTarget.OnPhone)?.path
            finish(EditEnd(path?.let { store.scan(it) }))
        }
    }

    fun save(force: Boolean = false) {
        if (saving || ended) return
        sheet = null
        saving = true
        failed = false
        scope.launch {
            try {
                val written = writeDraft()
                val result = store.replace(meta.target, written, meta.original, draft.backup(), force) {
                    meta = meta.copy(replacing = it)
                    draft.write(meta)
                }
                when (result) {
                    is SaveResult.Saved -> saved(result.fingerprint)
                    SaveResult.Changed -> {
                        val path = (meta.target as? SaveTarget.OnPhone)?.path
                        sheet = EditSheet.Conflict(path?.let { File(it).lastModified() } ?: 0)
                    }
                    is SaveResult.NoSpace -> sheet = EditSheet.NoSpace(result.missing, null)
                    is SaveResult.Failed -> {
                        failed = true
                        sheet = EditSheet.Error(result.intact, null)
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                wentWrong(e, null)
            } finally {
                saving = false
            }
        }
    }

    private suspend fun wentWrong(e: Exception, ask: CopyAsk?) {
        if (e is EditException && e.failure == EditFailure.ENGINE_DIED) {
            saving = false
            broke(e.failure)
            return
        }
        failed = true
        val need = meta.original.size * 2 + (1L shl 20)
        val missing = need - draft.folder.usableSpace
        sheet = if (missing > 0) EditSheet.NoSpace(missing, ask) else EditSheet.Error(true, ask)
    }

    private suspend fun saved(print: Fingerprint) {
        recovered = false
        cleanRevision = draftRevision
        // Whole again, whichever way it was written; and nothing left to offer should the process die now
        meta = meta.copy(replacing = false)
        runCatching { draft.write(meta) }
        draft.saved()?.delete()
        val path = (meta.target as? SaveTarget.OnPhone)?.path
        val uri = if (path == null) meta.uri else store.scan(path) ?: Uri.fromFile(File(path))
        runCatching { moveRecord(meta.name, meta.original.size, print.size) }
        finish(EditEnd(uri, context.getString(R.string.edit_saved)))
    }

    /** The record's key is name and size: without this the file loses its star and place with every save. */
    private suspend fun moveRecord(name: String, before: Long, after: Long) {
        val records = Store.get(context).records()
        val key = recordKey(name, after)
        val old = records.get(recordKey(name, before)) ?: FileRecord(key)
        records.put(old.copy(key = key, openedAt = System.currentTimeMillis()))
    }

    // Copies

    /** Opens the copy sheet for the document itself. */
    fun askCopy() {
        editor?.commit()
        val suggested = if (meta.target is SaveTarget.NewFile) {
            outName
        } else {
            val dot = outName.lastIndexOf('.').takeIf { it > 0 } ?: outName.length
            outName.substring(0, dot) + " " + context.getString(R.string.edit_copy_mark) + outName.substring(dot)
        }
        sheet = EditSheet.Copy(CopyAsk(suggested))
    }

    /** Null: copies go through the system picker, there is no access to folders. */
    fun copyFolders(): List<CopyFolder>? {
        if (!Environment.isExternalStorageManager()) return null
        val own = (meta.path ?: (meta.target as? SaveTarget.OnPhone)?.path)?.let { File(it).parentFile }
        val usual = listOf(
            Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOCUMENTS) to R.string.edit_folder_documents,
            Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS) to R.string.edit_folder_downloads,
        )
        val first = own?.takeIf { folder -> usual.none { it.first == folder } }?.let { CopyFolder(it, it.name) }
        return listOfNotNull(first) + usual.map { CopyFolder(it.first, context.getString(it.second)) }
    }

    /** [folder] null: the system picker asks where. */
    fun saveCopy(ask: CopyAsk, typed: String, folder: CopyFolder?) {
        if (saving || ended) return
        val name = fileName(typed, Format.extensionOf(ask.name))
        sheet = null
        saving = true
        failed = false
        scope.launch {
            try {
                val written = ask.source ?: writeDraft()
                val uri: Uri?
                val where: String
                if (folder != null) {
                    val made = store.copyTo(written, folder.folder, name)
                    uri = if (meta.target is SaveTarget.NewFile || recovered) store.scan(made.path) else null
                    val said = if (meta.target is SaveTarget.NewFile) R.string.create_saved_to else R.string.edit_copied_to
                    where = context.getString(said, folder.title)
                } else {
                    val mime = MimeTypeMap.getSingleton().getMimeTypeFromExtension(Format.extensionOf(name)) ?: "application/octet-stream"
                    val chosen = pick { create(name, mime) }
                    if (chosen == null) {
                        sheet = EditSheet.Copy(ask)
                        return@launch
                    }
                    store.copyTo(written, chosen)
                    uri = if (meta.target is SaveTarget.NewFile || recovered) chosen else null
                    where = context.getString(if (meta.target is SaveTarget.NewFile) R.string.edit_saved else R.string.edit_copied)
                }
                if (ask.source != null) {
                    editor?.state?.say(where)
                    ask.done?.complete(true)
                } else {
                    finish(EditEnd(uri, where))
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                wentWrong(e, ask)
            } finally {
                saving = false
            }
        }
    }

    /** A typed name made safe for a file system, with its extension kept. */
    private fun fileName(typed: String, extension: String): String {
        var name = typed.replace(Regex("[/\\\\:*?\"<>|\\x00-\\x1F]"), " ").trim().trimStart('.')
        if (name.isEmpty()) name = context.getString(R.string.edit_untitled)
        if (extension.isNotEmpty() && Format.extensionOf(name) != extension) name = "$name.$extension"
        return name
    }

    /** [keep]: the draft stays on the disk and is offered at the next start. */
    private fun finish(with: EditEnd, keep: Boolean = false) {
        if (ended) return
        ended = true
        open -= this
        autosave?.cancel()
        if (!keep && !meta.replacing) draft.saved()?.delete()
        dismiss()
        waiting?.complete(null)
        val closing = editor
        end = with
        cleanup.launch {
            // The screen still shows the editor while it fades out
            delay(600)
            writing.withLock { runCatching { closing?.close() } }
            if (keep) Drafts.release(draft) else Drafts.discard(context, draft)
            scope.cancel()
        }
    }

    /** The activity is gone without an answer: changes stay as a draft. */
    fun abandon() {
        if (ended) return
        finish(EditEnd(null), keep = changed || draft.saved() != null)
    }

    // What the editor asks

    private suspend fun pick(start: Pickers.() -> Unit): Uri? {
        waiting?.complete(null)
        val asked = CompletableDeferred<Uri?>()
        waiting = asked
        (pickers ?: return null).start()
        return asked.await()
    }

    fun picked(uri: Uri?) {
        waiting?.complete(uri)
        waiting = null
    }

    override suspend fun pickImage(): File? {
        val uri = pick { image() } ?: return null
        return withContext(Dispatchers.IO) {
            runCatching {
                val type = context.contentResolver.getType(uri)
                val extension = MimeTypeMap.getSingleton().getExtensionFromMimeType(type) ?: "jpg"
                val into = draft.newPicture(extension)
                context.contentResolver.openInputStream(uri)!!.use { SaveStore.copy(it, into) }
                into
            }.getOrNull()
        }
    }

    override suspend fun pickFile(vararg mimes: String): Uri? {
        val types = arrayOf(*mimes)
        return pick { file(types) }
    }

    override suspend fun saveAside(file: File, name: String): Boolean {
        val done = CompletableDeferred<Boolean>()
        sheet = EditSheet.Copy(CopyAsk(name, file, done))
        return done.await()
    }

    companion object {
        /** Outlives the session: closing an editor and clearing its draft must finish. */
        private val cleanup = CoroutineScope(SupervisorJob() + Dispatchers.Main)

        private val open = mutableSetOf<EditSession>()

        /** Some file being edited holds changes that are not saved: nothing may end the app now. Main thread. */
        val unsaved: Boolean get() = open.any { it.changed || it.saving }

        /** Starts editing [file]. Null when the draft folder cannot be made. */
        fun start(context: Context, file: OpenedFile, factory: EditorFactory): EditSession? = runCatching {
            val app = context.applicationContext
            EditSession(app, Drafts.create(app)).also { it.prepare(file, factory) }
        }.getOrNull()

        /** Starts editing a new file called [name]. Null when nothing edits it or the draft folder cannot be made. */
        fun create(context: Context, name: String): EditSession? = runCatching {
            val factory = Editors.of(name, Format.ofName(name)) ?: return null
            val app = context.applicationContext
            EditSession(app, Drafts.create(app)).also { it.prepareNew(name, factory) }
        }.getOrNull()

        /** Goes on with a draft left by a dead process. */
        fun resume(context: Context, id: String): EditSession? {
            val app = context.applicationContext
            val draft = Drafts.take(app, id) ?: return null
            if (draft.read() == null) {
                Drafts.release(draft)
                return null
            }
            return EditSession(app, draft).also { it.restore() }
        }

        private fun extensionOf(name: String, format: Format): String = Format.extensionOf(name).ifEmpty {
            when (format) {
                Format.PDF -> "pdf"
                Format.DOCX -> "docx"
                Format.SHEET -> "xlsx"
                Format.SLIDES -> "pptx"
                Format.MARKDOWN -> "md"
                else -> "txt"
            }
        }
    }
}

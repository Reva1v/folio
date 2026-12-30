package app.folio.edit

import android.content.Context
import android.net.Uri
import android.os.Environment
import app.folio.data.Format
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.util.UUID

/** What a draft remembers about its original, enough to save it after the process has died. */
data class DraftMeta(
    val uri: Uri,
    val name: String,
    /** The file on the phone; null when it is another app's. */
    val path: String?,
    val format: Format,
    val target: SaveTarget,
    val original: Fingerprint,
    val page: Int = 0,
    val place: String? = null,
    /** When the draft was last written. */
    val time: Long = 0,
    /** The original is being overwritten in place: it may be half of one version and half of another. */
    val replacing: Boolean = false,
)

/** One edit of one file: a folder under noBackupFilesDir, which a dead process leaves behind. */
class Draft(val folder: File) {
    val id: String get() = folder.name

    fun read(): DraftMeta? = parse(folder)

    /** A new name for every opening: an engine leaves a lock beside the file it had open. */
    fun newWork(extension: String) = File(folder, "work-${UUID.randomUUID().toString().take(8)}.$extension")

    /** The last complete version of the changes, if any. */
    fun saved(): File? = folder.listFiles()?.firstOrNull { it.nameWithoutExtension == DRAFT }

    /** Where the editor writes before the file is checked and takes [saved]'s name. */
    fun next(extension: String): File = File(folder, "next.$extension").also { it.delete() }

    /** The old bytes of an original that has to be overwritten in place. */
    fun backup(): File = File(folder, "before.bak")

    /** Makes [written], checked, the draft. */
    fun keep(written: File): File {
        FileOutputStream(written, true).use { it.fd.sync() }
        val target = File(folder, "$DRAFT.${written.extension}")
        saved()?.takeIf { it != target }?.delete()
        Files.move(written.toPath(), target.toPath(), StandardCopyOption.ATOMIC_MOVE)
        return target
    }

    /** Pictures picked while editing are kept beside the draft. */
    fun newPicture(extension: String) = File(folder, "picture-${UUID.randomUUID().toString().take(8)}.$extension")

    fun write(meta: DraftMeta) {
        val json = JSONObject()
            .put("uri", meta.uri.toString()).put("name", meta.name).put("path", meta.path).put("format", meta.format.name)
            .put("size", meta.original.size).put("modified", meta.original.modified).put("sha", meta.original.sha256)
            .put("page", meta.page).put("place", meta.place).put("time", meta.time).put("replacing", meta.replacing)
        when (val t = meta.target) {
            is SaveTarget.OnPhone -> json.put("target", "phone").put("targetPath", t.path)
            is SaveTarget.Provider -> json.put("target", "provider")
            is SaveTarget.CopyOnly -> json.put("target", "copy").put("reason", t.reason.name)
            SaveTarget.NewFile -> json.put("target", "new")
        }
        val temp = File(folder, "meta.tmp")
        FileOutputStream(temp).use {
            it.write(json.toString().toByteArray())
            it.fd.sync()
        }
        Files.move(temp.toPath(), File(folder, META).toPath(), StandardCopyOption.ATOMIC_MOVE)
    }

    companion object {
        private const val DRAFT = "draft"
        private const val META = "meta.json"

        private fun parse(folder: File): DraftMeta? = runCatching {
            val json = JSONObject(File(folder, META).readText())
            val uri = Uri.parse(json.getString("uri"))
            fun text(key: String) = if (json.has(key) && !json.isNull(key)) json.getString(key) else null
            val target = when (json.getString("target")) {
                "phone" -> SaveTarget.OnPhone(json.getString("targetPath"))
                "provider" -> SaveTarget.Provider(uri)
                "copy" -> SaveTarget.CopyOnly(CopyReason.valueOf(json.getString("reason")))
                else -> SaveTarget.NewFile
            }
            DraftMeta(
                uri, json.getString("name"), text("path"), Format.valueOf(json.getString("format")), target,
                Fingerprint(json.getLong("size"), json.getLong("modified"), json.getString("sha")),
                json.getInt("page"), text("place"), json.getLong("time"), json.getBoolean("replacing"),
            )
        }.getOrNull()
    }
}

/** The drafts of the app, and what is done with those a dead process left. */
object Drafts {
    /** Ids of drafts being edited right now, so that they are neither offered nor cleaned away. */
    private val live = mutableSetOf<String>()

    private fun root(context: Context) = File(context.noBackupFilesDir, "drafts")

    fun create(context: Context): Draft {
        val folder = File(root(context), UUID.randomUUID().toString())
        synchronized(live) { live += folder.name }
        check(folder.mkdirs()) { "cannot make $folder" }
        return Draft(folder)
    }

    /** Takes a draft left behind into editing again. Null when somebody else has it or it is gone. */
    fun take(context: Context, id: String): Draft? {
        val folder = File(root(context), File(id).name)
        if (!folder.isDirectory) return null
        synchronized(live) { if (!live.add(folder.name)) return null }
        return Draft(folder)
    }

    /** Stops holding a draft: it stays on the disk and is offered again. */
    fun release(draft: Draft) = synchronized(live) { live -= draft.id }.let {}

    fun delete(draft: Draft) {
        draft.folder.deleteRecursively()
        release(draft)
    }

    /**
     * Drafts to offer, newest first. On the way: folders with nothing to restore go, and an original that a killed
     * process left half written gets its old bytes back.
     */
    suspend fun left(context: Context): List<Draft> = withContext(Dispatchers.IO) {
        root(context).listFiles().orEmpty().mapNotNull { folder ->
            if (synchronized(live) { folder.name in live }) return@mapNotNull null
            val draft = Draft(folder)
            val meta = draft.read()
            if (meta?.replacing == true) repair(context, draft, meta)
            val after = draft.read()
            val saved = draft.saved()
            when {
                saved != null && after != null && !alreadySaved(saved, after) -> draft to after.time
                // Changes whose description cannot be read, and the old bytes of a half written original, stay
                saved != null && after == null || after?.replacing == true -> null
                else -> {
                    folder.deleteRecursively()
                    null
                }
            }
        }.sortedByDescending { it.second }.map { it.first }
    }

    /** The process died between writing the original and removing the draft. */
    private fun alreadySaved(saved: File, meta: DraftMeta): Boolean {
        val path = (meta.target as? SaveTarget.OnPhone)?.path ?: return false
        return runCatching {
            val original = File(path)
            original.length() == saved.length() && SaveStore.hash(original) == SaveStore.hash(saved)
        }.getOrDefault(false)
    }

    /** Whether [file] holds only the first bytes of [whole]: a writing that was cut. */
    private fun cutShort(file: File, whole: File): Boolean {
        if (!file.isFile) return true
        if (file.length() >= whole.length()) return false
        file.inputStream().buffered().use { a ->
            whole.inputStream().buffered().use { b ->
                while (true) {
                    val x = a.read()
                    if (x < 0) return true
                    if (x != b.read()) return false
                }
            }
        }
    }

    /**
     * Puts a half written original right, when it can be reached by its path. Only a file that is plainly our cut
     * writing is touched: anything else may be another program's newer version, and saving will ask about it.
     */
    private suspend fun repair(context: Context, draft: Draft, meta: DraftMeta) {
        val path = (meta.target as? SaveTarget.OnPhone)?.path ?: return
        val backup = draft.backup()
        val new = draft.saved() ?: return
        if (!backup.isFile || !Environment.isExternalStorageManager()) return
        runCatching {
            val target = File(path)
            val now = if (target.isFile) SaveStore.hash(target) else null
            if (now == SaveStore.hash(new)) {
                // It was written whole before the process died
                draft.write(meta.copy(replacing = false))
                draft.folder.deleteRecursively()
                return
            }
            if (now != SaveStore.hash(backup)) {
                if (!cutShort(target, new)) return
                SaveStore(context).replace(
                    SaveTarget.OnPhone(path), backup, meta.original, File(draft.folder, "broken.bak"), force = true,
                ).also { if (it !is SaveResult.Saved) return }
            }
            draft.write(meta.copy(replacing = false))
        }
    }

    /**
     * «Удалить черновик». An original still half written keeps its old bytes: they go beside the other documents
     * first. False when they could not, and then nothing is deleted.
     */
    suspend fun discard(context: Context, draft: Draft): Boolean = withContext(Dispatchers.IO) {
        draft.read()?.let { if (it.replacing) repair(context, draft, it) }
        val meta = draft.read()
        if (meta?.replacing == true && draft.backup().isFile) {
            val folder = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOCUMENTS)
            runCatching { SaveStore(context).copyTo(draft.backup(), folder, meta.name) }.getOrNull() ?: return@withContext false
        }
        delete(draft)
        true
    }
}

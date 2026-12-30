package app.folio.edit.create

import android.content.Context
import android.content.Intent
import android.net.Uri
import app.folio.data.Format
import app.folio.edit.SaveStore
import app.folio.viewer.ViewerActivity
import java.io.File

/**
 * A new file has nothing on the phone until its first save: only a name, under a uri of our own that no provider
 * answers, and the draft.
 */
object NewFiles {
    private const val SCHEME = "folio-new"

    fun uri(name: String): Uri = Uri.fromParts(SCHEME, name, null)

    /** The name a new file was asked for under; null for the uri of a real file. */
    fun name(uri: Uri): String? = uri.takeIf { it.scheme == SCHEME }?.schemeSpecificPart

    /** Opens the editor on a new file called [name]; the extension says what it is. */
    fun open(context: Context, name: String) =
        context.startActivity(Intent(context, ViewerActivity::class.java).setData(uri(name)))

    /** Writes the empty file of [name]'s kind into [into] and returns its hash. Office files are assets, text is empty. */
    fun write(context: Context, name: String, into: File): String {
        val extension = Format.extensionOf(name)
        val empty = if (extension in setOf("docx", "xlsx", "pptx")) context.assets.open("edit/new.$extension") else ByteArray(0).inputStream()
        return empty.use { SaveStore.copy(it, into) }
    }
}

package app.folio.exact.edit

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.net.Uri
import android.util.Log
import app.folio.exact.Engine
import app.folio.exact.ExactViewException
import org.json.JSONException
import org.json.JSONObject
import org.libreoffice.kit.LibreOfficeKit
import java.io.File
import java.nio.ByteBuffer
import java.util.Locale

/**
 * LibreOffice in the `:preview` process: paints the first page or slide of a document. Here, and not with the rest of
 * the previews, because [LokBridge] is seen only from this package. All calls come from one thread.
 */
internal class SnapshotEngine(private val context: Context) : LokBridge.Listener {
    private var office = 0L
    val started get() = office != 0L

    /** Its profile and temporary files are its own: the other engines may be running at the same time. */
    fun start() {
        if (office != 0L) return
        Engine.start(context, folder = "preview-engine", scratch = "preview-engine-tmp")
        System.loadLibrary("folio_lok")
        LokBridge.listener = this
        office = LokBridge.attach(LibreOfficeKit.getLibreOfficeKitHandle())
        if (office == 0L) {
            throw ExactViewException(ExactViewException.Reason.UNAVAILABLE, "another version of LibreOffice")
        }
    }

    /**
     * The first page or slide of [source], [width] pixels wide. Null when there is none, or when it is a spreadsheet:
     * then it has been saved as xlsx to [book]. [source] is a copy: the engine puts a lock file beside it.
     */
    fun draw(source: File, book: File, width: Int): Bitmap? {
        val document = LokBridge.load(office, url(source), "Language=${Locale.getDefault().toLanguageTag()}".toByteArray())
        if (document == 0L) return null
        try {
            LokBridge.start(document, 1, RENDERING.toByteArray())
            return when (LokBridge.type(document)) {
                TEXT -> firstPage(document, width)
                SPREADSHEET -> {
                    LokBridge.save(document, url(book), "xlsx".toByteArray(), ByteArray(0))
                    null
                }
                else -> firstSlide(document, width)
            }
        } finally {
            LokBridge.destroy(document)
        }
    }

    private fun firstPage(document: Long, width: Int): Bitmap? {
        // «x, y, width, height; ...» in twips.
        val first = LokBridge.pageRectangles(document)?.decodeToString().orEmpty().substringBefore(';')
            .split(',').mapNotNull { it.trim().toIntOrNull() }
        if (first.size == 4) return paint(document, 0, first[0], first[1], first[2], first[3], width)
        return whole(document, 0, width)
    }

    private fun firstSlide(document: Long, width: Int): Bitmap? {
        val part = (0 until LokBridge.parts(document)).firstOrNull { !hidden(document, it) } ?: 0
        LokBridge.setPart(document, part)
        return whole(document, part, width)
    }

    private fun hidden(document: Long, part: Int): Boolean = try {
        LokBridge.partInfo(document, part)?.let { JSONObject(it.decodeToString()).optString("visible", "1") == "0" } == true
    } catch (_: JSONException) {
        false
    }

    private fun whole(document: Long, part: Int, width: Int): Bitmap? {
        val size = LokBridge.size(document)
        return paint(document, part, 0, 0, (size shr 32).toInt(), size.toInt(), width)
    }

    private fun paint(document: Long, part: Int, x: Int, y: Int, w: Int, h: Int, width: Int): Bitmap? {
        if (w <= 0 || h <= 0) return null
        // A page that is endlessly long is shown from its top.
        val height = (width.toLong() * h / w).toInt().coerceIn(1, width * 2)
        val area = minOf(h.toLong(), height.toLong() * w / width).toInt()
        val pixels = ByteBuffer.allocateDirect(width * height * 4)
        if (!LokBridge.paint(document, pixels, part, 0, width, height, x, y, w, area)) return null
        val painted = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        painted.copyPixelsFromBuffer(pixels)
        // What the engine leaves transparent is white paper.
        val page = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        page.eraseColor(Color.WHITE)
        Canvas(page).drawBitmap(painted, 0f, 0f, null)
        painted.recycle()
        return page
    }

    /** From a thread of the engine: the only thing to answer is a question for a password, and the answer is none. */
    override fun onEvent(document: Int, type: Int, payload: ByteArray) {
        if (document == 0 && (type == Lok.DOCUMENT_PASSWORD || type == Lok.DOCUMENT_PASSWORD_TO_MODIFY)) {
            Log.i("FolioPreview", "the document asks for a password")
            LokBridge.setPassword(office, payload, null)
        }
    }

    private fun url(file: File): ByteArray = Uri.fromFile(file).toString().toByteArray()

    private companion object {
        // LibreOfficeKitDocumentType.
        const val TEXT = 0
        const val SPREADSHEET = 1

        const val RENDERING = """{".uno:SpellOnline":{"type":"boolean","value":"false"}}"""
    }
}

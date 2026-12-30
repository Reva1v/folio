package app.folio.edit.pdf

import android.content.Context
import android.net.Uri
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.platform.LocalContext
import app.folio.R
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader
import com.tom_roush.pdfbox.io.MemoryUsageSetting
import com.tom_roush.pdfbox.pdmodel.PDDocument
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private class Viewed(val shapes: List<PageShape>, val marks: Map<Int, List<PdfMark>>, val painter: Painter)

private fun viewed(context: Context, uri: Uri, password: String?): Viewed? {
    PDFBoxResourceLoader.init(context.applicationContext)
    val input = context.contentResolver.openInputStream(uri) ?: return null
    val content = input.use { PDDocument.load(it, password ?: "", MemoryUsageSetting.setupTempFileOnly()).use(::readPdf) }
    if (content.start.marks.isEmpty()) return null
    val pageOf = content.start.pages.associate { it.id to it.index }
    val widths = FontWidths(context.resources.openRawResource(R.font.onest).use { it.readBytes() })
    return Viewed(content.shapes, content.start.marks.groupBy { pageOf.getValue(it.page) }, Painter(context.resources.getFont(R.font.onest), widths))
}

/**
 * The marks of a PDF for the viewer to draw: Android's renderer leaves annotations out, so without this a saved mark
 * is seen only in other programs. The result goes to the `over` of PagesView.
 */
@Composable
fun rememberPdfMarks(uri: Uri, password: String?): DrawScope.(page: Int, corner: Offset, scale: Float) -> Unit {
    val context = LocalContext.current
    var read by remember(uri) { mutableStateOf<Viewed?>(null) }
    LaunchedEffect(uri, password) {
        read = withContext(Dispatchers.IO) {
            try {
                viewed(context, uri, password)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                // The pages are shown all the same
                null
            } catch (_: OutOfMemoryError) {
                null
            }
        }
    }
    return remember(uri) {
        { index, corner, scale ->
            val now = read
            val marks = now?.marks?.get(index)
            if (now != null && marks != null) {
                val page = OnScreen(now.shapes[index], 0, corner, scale)
                with(now.painter) { marks.forEach { mark(it, page) } }
            }
        }
    }
}

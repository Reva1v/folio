package app.folio.viewer.web

import android.content.ContentResolver
import android.content.Context
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import androidx.webkit.WebViewAssetLoader
import app.folio.data.Format
import app.folio.viewer.OpenedFile
import java.io.ByteArrayInputStream
import java.io.FileInputStream
import java.io.IOException
import java.io.InputStream
import java.io.SequenceInputStream

// Adapted from Gander (https://github.com/mokshablr/gander), MIT, see assets/viewer/GANDER-LICENSE.txt

internal const val HOST = "appassets.androidplatform.net"

private const val POLICY = "default-src 'none'; script-src 'self' 'wasm-unsafe-eval'; style-src 'self' 'unsafe-inline'; " +
    "img-src 'self' data: blob:; font-src 'self' data: blob:; media-src 'self' data: blob:; connect-src 'self'; " +
    "worker-src 'self'; frame-src 'none'; object-src 'none'; form-action 'none'; base-uri 'none'"

/** Serves the viewer's own pages and the one opened document, and nothing else. */
internal class DocumentServer(context: Context, private val file: OpenedFile) {
    private val resolver: ContentResolver = context.contentResolver
    private val assets = WebViewAssetLoader.Builder()
        .addPathHandler("/assets/", WebViewAssetLoader.AssetsPathHandler(context)).build()
    private val mime = documentMime(Format.extensionOf(file.name))

    fun respond(request: WebResourceRequest): WebResourceResponse? {
        val url = request.url
        if (url.scheme == "https" && url.host == HOST && url.path?.startsWith("/doc/") == true) {
            return document(request.requestHeaders["Range"], url.getQueryParameter("encoding") == "guess")
        }
        assets.shouldInterceptRequest(url)?.let { page ->
            page.responseHeaders = page.responseHeaders.orEmpty() + ("Content-Security-Policy" to POLICY)
            return page
        }
        return if (url.scheme == "http" || url.scheme == "https") notFound() else null
    }

    private fun document(range: String?, guessEncoding: Boolean): WebResourceResponse = try {
        val total = file.size
        val span = if (useRanges(total)) range?.let { parseRange(it, total) } else null
        val headers = mutableMapOf("X-Content-Type-Options" to "nosniff")
        if (useRanges(total)) headers["Accept-Ranges"] = "bytes"
        if (span == null) {
            if (total > 0) headers["Content-Length"] = total.toString()
            var body: InputStream = resolver.openInputStream(file.uri) ?: throw IOException("no stream")
            if (guessEncoding) {
                val head = TextEncoding.readHead(body)
                runCatching { TextEncoding.guess(head) }.getOrNull()?.let { headers["X-Gander-Encoding"] = it }
                body = SequenceInputStream(ByteArrayInputStream(head), body)
            }
            WebResourceResponse(mime, null, 200, "OK", headers, body)
        } else {
            val (start, end) = span
            headers["Content-Range"] = "bytes $start-$end/$total"
            headers["Content-Length"] = (end - start + 1).toString()
            WebResourceResponse(mime, null, 206, "Partial Content", headers, slice(start, end))
        }
    } catch (_: Exception) {
        notFound()
    }

    private fun slice(start: Long, end: Long): InputStream {
        val source = resolver.openAssetFileDescriptor(file.uri, "r") ?: throw IOException("no descriptor")
        val stream = FileInputStream(source.fileDescriptor)
        stream.channel.position(source.startOffset + start)
        return LimitedInputStream(stream, end - start + 1, source)
    }

    private fun notFound() = WebResourceResponse("text/plain", "utf-8", 404, "Not Found", null, ByteArrayInputStream(ByteArray(0)))
}

package app.folio.viewer.web

import android.annotation.SuppressLint
import android.content.Context
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.webkit.CookieManager
import android.webkit.RenderProcessGoneDetail
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import android.view.ViewGroup
import androidx.compose.ui.viewinterop.AndroidView
import androidx.webkit.WebMessageCompat
import androidx.webkit.WebMessagePortCompat
import androidx.webkit.WebViewCompat
import app.folio.data.Format
import app.folio.viewer.ContentsLine
import app.folio.viewer.OpenedFile
import app.folio.viewer.ViewerCommands
import app.folio.viewer.ViewerError
import app.folio.viewer.ViewerState

/** Shows a document with Gander's web pages. [room] is what the bars cover. */
class BarRoom(val top: Int, val foot: Int, /** How much of the top bar is out of sight. */ val gone: Int)

@Composable
fun WebDocument(file: OpenedFile, state: ViewerState, night: Boolean, room: BarRoom, modifier: Modifier = Modifier) = AndroidView(
    factory = { context ->
        DocumentWebView(context, file, state).apply {
            // Without a definite size the page is told that 100vh is 0
            layoutParams = ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
            open(night, room)
        }
    },
    modifier = modifier,
    update = { it.keepClear(room) },
    onRelease = { it.release() },
)

@SuppressLint("SetJavaScriptEnabled", "RequiresFeature", "ViewConstructor")
private class DocumentWebView(context: Context, private val file: OpenedFile, private val state: ViewerState) :
    WebView(context), ViewerCommands {
    private val server = DocumentServer(context, file)
    private var port: WebMessagePortCompat? = null
    private var room: BarRoom? = null

    init {
        setBackgroundColor(android.graphics.Color.TRANSPARENT)
        settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = false
            allowFileAccess = false
            allowContentAccess = false
            // The app holds INTERNET for its updates; a document must never use it, whatever the manifest denies
            blockNetworkLoads = true
            builtInZoomControls = true
            displayZoomControls = false
            useWideViewPort = true
            loadWithOverviewMode = true
            if (file.format == Format.PDF || file.format == Format.SHEET) minimumFontSize = 1
            if (file.format == Format.SHEET) textZoom = 100
        }
        CookieManager.getInstance().setAcceptCookie(false)
        webViewClient = Client()
        state.commands = this
    }

    fun open(night: Boolean, room: BarRoom) {
        val query = buildString {
            append("?name=${Uri.encode(file.name)}&ext=${Uri.encode(Format.extensionOf(file.name))}")
            append("&ranged=${if (useRanges(file.size)) 1 else 0}")
            if (file.size > 0) append("&length=${file.size}")
            append("&night=${if (night) 1 else 0}&top=${room.top}&foot=${room.foot}")
            if (file.page > 1) append("&resume=${file.page}")
            file.place?.let { append("&at=$it") }
        }
        loadUrl("https://$HOST/assets/viewer/${file.format.page}$query")
    }

    /** The system tells the height of its bars only after the first frame, and the bars come and go. */
    fun keepClear(room: BarRoom) {
        this.room = room
        tell(PortCommand.barHeight(room.top.toString()))
        tell(PortCommand.footRoom(room.foot.toString()))
        tell(PortCommand.barGone(room.gone.toString()))
    }

    fun release() {
        if (state.commands === this) state.commands = null
        runCatching { port?.close() }
        port = null
        stopLoading()
        destroy()
    }

    override fun find(text: String) {
        state.searching = true
        tell(PortCommand.query(text))
    }
    override fun nextMatch() = tell(PortCommand.next())
    override fun previousMatch() = tell(PortCommand.prev())
    override fun clearFind() {
        state.searching = false
        tell(PortCommand.clear())
    }
    override fun goToPage(page: Int) = tell(PortCommand.goToPage(page))
    override fun setNight(on: Boolean) = tell(PortCommand.nightMode(on))
    override fun openContents(line: Int) = tell(PortCommand.contentsEntry(line))

    private fun tell(command: String) {
        port?.postMessage(WebMessageCompat(command))
    }

    private fun openChannel() {
        if (port != null) return
        val (mine, theirs) = WebViewCompat.createWebMessageChannel(this)
        mine.setWebMessageCallback(
            Handler(Looper.getMainLooper()),
            object : WebMessagePortCompat.WebMessageCallbackCompat() {
                override fun onMessage(port: WebMessagePortCompat, message: WebMessageCompat?) = heard(parsePortMessage(message?.data))
            },
        )
        port = mine
        WebViewCompat.postWebMessage(this, WebMessageCompat("vw-search-port", arrayOf(theirs)), Uri.parse("https://$HOST"))
        room?.let(::keepClear)
    }

    private fun heard(message: PortMessage?) {
        when (message) {
            is PortMessage.Page -> { state.page = message.n; state.pages = message.of }
            is PortMessage.SearchCount -> {
                state.match = message.at
                state.matches = message.total
                state.searching = !message.done
            }
            is PortMessage.Place -> state.place = "${message.chapter}.${message.past}"
            is PortMessage.Contents -> state.contents = message.entries.map { ContentsLine(it.title, it.depth, if (file.format == Format.DOCX) it.place else 0) }
            PortMessage.Failed -> state.error = ViewerError.DAMAGED
            PortMessage.Shown -> state.loading = false
            else -> Unit
        }
    }

    private inner class Client : WebViewClient() {
        override fun onPageFinished(view: WebView, url: String) {
            openChannel()
        }

        override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest) = server.respond(request)

        /** Links in a document lead nowhere: a document has no network. */
        override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest) = request.url.host != HOST

        override fun onRenderProcessGone(view: WebView, detail: RenderProcessGoneDetail): Boolean {
            state.error = if (detail.didCrash()) ViewerError.DAMAGED else ViewerError.MEMORY
            return true
        }
    }
}

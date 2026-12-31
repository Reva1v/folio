package app.folio.viewer.web

import android.annotation.SuppressLint
import android.content.Context
import android.content.MutableContextWrapper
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
import androidx.webkit.WebViewStartUpConfig
import app.folio.data.Format
import app.folio.viewer.ContentsLine
import app.folio.viewer.OpenedFile
import app.folio.viewer.ViewerCommands
import app.folio.viewer.ViewerError
import app.folio.viewer.ViewerState
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.asExecutor

/** Shows a document with Gander's web pages. [room] is what the bars cover. */
class BarRoom(val top: Int, val foot: Int, /** How much of the top bar is out of sight. */ val gone: Int)

/** What a page is told of its document. */
class PageFacts(val file: OpenedFile, val night: Boolean, val room: BarRoom)

@Composable
fun WebDocument(file: OpenedFile, state: ViewerState, night: Boolean, room: BarRoom, modifier: Modifier = Modifier) = AndroidView(
    factory = { context ->
        val early = state.web?.also { state.web = null }
        val web = early ?: SpareWeb.take(context).apply { open(file.format, CompletableDeferred(PageFacts(file, night, room))) }
        web.show(file, state)
        // Without a definite size the page is told that 100vh is 0
        web.layoutParams = ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
        web
    },
    modifier = modifier,
    update = { it.keepClear(room) },
    onRelease = { it.release() },
)

/**
 * A web view ready for a document. Making the first one and starting its process takes longer than showing a short
 * document, so one is made ahead of any file while the library is on the screen.
 */
object SpareWeb {
    private var ready: DocumentWebView? = null

    /** Whether the engine runs already, so that a web view is made at once. */
    var started = false
        private set

    /** Starts the engine beside the main thread as far as it can, then calls [then] on the main one. */
    fun start(context: Context, then: () -> Unit) = WebViewCompat.startUpWebView(
        context.applicationContext, WebViewStartUpConfig.Builder(Dispatchers.Default.asExecutor()).build(),
        WebViewCompat.WebViewStartUpCallback { then() },
    )

    /**
     * Has one waiting with its process started, made when [whenIdle] says so. It costs memory: [drop] it when nobody
     * is looking.
     */
    fun wake(context: Context, whenIdle: (make: () -> Unit) -> Unit) {
        if (ready != null) return
        start(context) {
            whenIdle {
                if (ready == null) ready = make(context.applicationContext).also { it.loadUrl("https://$HOST/assets/viewer/blank.html") }
            }
        }
    }

    fun take(context: Context): DocumentWebView {
        val web = ready ?: return make(context)
        ready = null
        return web.also { (it.context as MutableContextWrapper).baseContext = context }
    }

    fun drop() {
        ready?.release()
        ready = null
    }

    private fun make(context: Context) = DocumentWebView(MutableContextWrapper(context)).also { started = true }
}

@SuppressLint("SetJavaScriptEnabled", "RequiresFeature", "ViewConstructor")
class DocumentWebView internal constructor(context: Context) : WebView(context), ViewerCommands {
    private var file: OpenedFile? = null
    private var state: ViewerState? = null
    private var format = Format.UNKNOWN
    /** Also read by the threads that answer the page. */
    @Volatile private var server = DocumentServer(context, null)
    private var port: WebMessagePortCompat? = null
    private var room: BarRoom? = null
    private var finished = false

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
        }
        CookieManager.getInstance().setAcceptCookie(false)
        webViewClient = Client()
    }

    /**
     * Starts the page for a file of this format. What it is told of the file comes when it is known: the page waits for
     * [facts] on a thread of its own, so neither the look into the file nor the first frame of the screen holds it up.
     */
    fun open(format: Format, facts: Deferred<PageFacts?>) {
        this.format = format
        server = DocumentServer(context, facts)
        finished = false
        if (format == Format.PDF || format == Format.SHEET) settings.minimumFontSize = 1
        if (format == Format.SHEET) settings.textZoom = 100
        loadUrl("https://$HOST/assets/viewer/${format.page}?")
    }

    /** From now on [state] is told what the page says. */
    fun show(file: OpenedFile, state: ViewerState) {
        this.file = file
        this.state = state
        state.commands = this
        if (finished) openChannel()
    }

    /** Whether the page started ahead is the one for [file]. */
    fun suits(file: OpenedFile) = file.format.page == format.page && (file.format == Format.SHEET) == (format == Format.SHEET)

    /** The system tells the height of its bars only after the first frame, and the bars come and go. */
    fun keepClear(room: BarRoom) {
        this.room = room
        tell(PortCommand.barHeight(room.top.toString()))
        tell(PortCommand.footRoom(room.foot.toString()))
        tell(PortCommand.barGone(room.gone.toString()))
    }

    fun release() {
        if (state?.commands === this) state?.commands = null
        runCatching { port?.close() }
        port = null
        stopLoading()
        destroy()
    }

    override fun find(text: String) {
        state?.searching = true
        tell(PortCommand.query(text))
    }
    override fun nextMatch() = tell(PortCommand.next())
    override fun previousMatch() = tell(PortCommand.prev())
    override fun clearFind() {
        state?.searching = false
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
        val state = state ?: return
        when (message) {
            is PortMessage.Page -> { state.page = message.n; state.pages = message.of }
            is PortMessage.SearchCount -> {
                state.match = message.at
                state.matches = message.total
                state.searching = !message.done
            }
            is PortMessage.Place -> state.place = "${message.chapter}.${message.past}"
            is PortMessage.Contents -> state.contents = message.entries.map { ContentsLine(it.title, it.depth, if (file?.format == Format.DOCX) it.place else 0) }
            PortMessage.Failed -> state.error = ViewerError.DAMAGED
            PortMessage.Shown -> state.loading = false
            else -> Unit
        }
    }

    private inner class Client : WebViewClient() {
        override fun onPageFinished(view: WebView, url: String) {
            if (url.endsWith("/blank.html")) return
            finished = true
            if (state != null) openChannel()
        }

        override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest) = server.respond(request)

        /** Links in a document lead nowhere: a document has no network. */
        override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest) = request.url.host != HOST

        override fun onRenderProcessGone(view: WebView, detail: RenderProcessGoneDetail): Boolean {
            // The next file starts another process
            if (state == null) SpareWeb.drop()
            state?.error = if (detail.didCrash()) ViewerError.DAMAGED else ViewerError.MEMORY
            return true
        }
    }
}

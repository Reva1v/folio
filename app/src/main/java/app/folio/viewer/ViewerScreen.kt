package app.folio.viewer

import android.content.Context
import android.graphics.Bitmap
import android.view.WindowManager
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.folio.R
import app.folio.data.Format
import app.folio.library.sizeText
import app.folio.ui.Backdrop
import app.folio.ui.Field
import app.folio.ui.FieldBox
import app.folio.ui.Folio
import app.folio.ui.IconButton
import app.folio.ui.Icons
import app.folio.ui.MainButton
import app.folio.ui.Message
import app.folio.ui.Motion
import app.folio.ui.PageSlider
import app.folio.ui.Tone
import app.folio.ui.Type
import app.folio.ui.glass
import app.folio.viewer.pdf.PdfScreen
import app.folio.viewer.web.BarRoom
import app.folio.viewer.web.WebDocument
import kotlin.math.roundToInt
import kotlinx.coroutines.delay

internal const val LARGE_SHEET = 15L * 1024 * 1024
private const val LARGE_PDF = 250L * 1024 * 1024

private const val BAR_ABOVE = 70
private const val BAR_BELOW = 8

/** The bars of the system as the window will have them, known before it is on the screen. */
private fun systemBars(context: Context): PaddingValues {
    val bars = context.getSystemService(WindowManager::class.java).currentWindowMetrics.windowInsets.getInsets(android.view.WindowInsets.Type.systemBars())
    val density = context.resources.displayMetrics.density
    return PaddingValues(top = (bars.top / density).dp, bottom = (bars.bottom / density).dp)
}

/** What the bars cover when a file opens. */
fun roomAtStart(context: Context): BarRoom {
    val bars = systemBars(context)
    return BarRoom((bars.calculateTopPadding().value + BAR_ABOVE).roundToInt(), (bars.calculateBottomPadding().value + BAR_BELOW).roundToInt(), 0)
}

@Composable
fun ViewerScreen(
    file: OpenedFile, state: ViewerState, exact: Exact, night: Boolean, onBack: () -> Unit, onNight: (Boolean) -> Unit, onMenu: () -> Unit,
    onExact: (Boolean) -> Unit,
    onShare: () -> Unit, onElsewhere: () -> Unit, onRetry: () -> Unit,
    /** Null: the file cannot be edited, and there is no pencil. */
    onEdit: (() -> Unit)? = null,
) {
    var bars by rememberSaveable { mutableStateOf(true) }
    var finding by rememberSaveable { mutableStateOf(false) }
    var drawer by rememberSaveable { mutableStateOf(Drawer.NONE) }
    var webPdf by rememberSaveable { mutableStateOf(file.size > LARGE_PDF) }
    var allowed by rememberSaveable { mutableStateOf(file.format != Format.SHEET || file.size < LARGE_SHEET) }
    // The system reports its bars after the first frame, and a document laid out before that would start under our bar
    val told = WindowInsets.systemBars.asPaddingValues()
    val known = systemBars(LocalContext.current)
    val insets = if (told.calculateTopPadding() > 0.dp) told else known
    val top = insets.calculateTopPadding() + BAR_ABOVE.dp
    val foot = insets.calculateBottomPadding() + BAR_BELOW.dp
    val error = state.error

    fun stopFinding() {
        finding = false
        state.commands?.clearFind()
    }
    BackHandler(finding) { stopFinding() }
    BackHandler(drawer != Drawer.NONE) { drawer = Drawer.NONE }
    val toggleNight = {
        state.commands?.setNight(!night)
        onNight(!night)
    }

    Box(Modifier.fillMaxSize().background(if (error == null) Folio.docBg else Folio.bg)) {
        val onTap = {
            when {
                finding -> Unit
                drawer != Drawer.NONE -> drawer = Drawer.NONE
                else -> bars = !bars
            }
        }
        val taps = Modifier.fillMaxSize().onTap(onTap)
        when {
            error != null -> Failure(error, onElsewhere, onRetry)
            !allowed -> Message(Icons.Broken, stringResource(R.string.large_title), stringResource(R.string.large_detail, sizeText(file.size))) {
                MainButton(stringResource(R.string.open_anyway), Modifier.fillMaxWidth()) { allowed = true }
            }
            exact == Exact.Working -> Message(Icons.Pages, stringResource(R.string.exact_working), stringResource(R.string.exact_working_detail)) {
                CircularProgressIndicator(Modifier.align(Alignment.CenterHorizontally), Folio.accent)
                MainButton(stringResource(R.string.exact_cancel), Modifier.fillMaxWidth(), Tone.PLAIN) { onExact(false) }
            }
            exact is Exact.On -> key(state) {
                PdfScreen(
                    file.copy(uri = exact.pdf), state, night, PaddingValues(top = top, bottom = foot), bars && !finding, onTap, onFallback = { onExact(false) },
                ) { wrong, onPassword -> PasswordDialog(wrong, onBack, onPassword) }
            }
            file.format == Format.PDF && !webPdf -> PdfScreen(
                file, state, night, PaddingValues(top = top, bottom = foot), bars && !finding, onTap, onFallback = { webPdf = true },
            ) { wrong, onPassword -> PasswordDialog(wrong, onBack, onPassword) }
            else -> key(state) {
                WebDocument(
                    file, state, night,
                    BarRoom(top.value.roundToInt(), foot.value.roundToInt(), if (bars) 0 else (top - insets.calculateTopPadding()).value.roundToInt()),
                    taps,
                )
            }
        }
        if (error == null && allowed && exact != Exact.Working) {
            // A file that opens at once goes straight to the screen
            var slow by remember(state) { mutableStateOf(false) }
            LaunchedEffect(state) { delay(350); slow = true }
            AnimatedVisibility(state.loading && slow, Modifier.align(Alignment.Center), fadeIn(), fadeOut()) {
                Row(
                    Modifier.glass(RoundedCornerShape(26.dp)).padding(horizontal = 24.dp, vertical = 20.dp), Arrangement.spacedBy(16.dp), Alignment.CenterVertically,
                ) {
                    CircularProgressIndicator(Modifier.size(28.dp), Folio.accent, 3.dp)
                    Text(stringResource(R.string.opening), color = Folio.text, style = Type.medium)
                }
            }
        }

        // The clock and the battery stay readable over a white page
        if (error == null) Box(Modifier.fillMaxWidth().height(insets.calculateTopPadding()).background(Folio.docBg.copy(alpha = .9f)))

        AnimatedVisibility(
            bars || error != null, Modifier.align(Alignment.TopCenter),
            enter = slideInVertically(tween(250, easing = Motion.Decel)) { -it } + fadeIn(tween(200)),
            exit = slideOutVertically(tween(200, easing = Motion.Standard)) { -it } + fadeOut(tween(200)),
        ) {
            Row(
                Modifier.statusBarsPadding().padding(horizontal = 10.dp, vertical = 4.dp).fillMaxWidth().height(58.dp).glass(RoundedCornerShape(22.dp)).padding(horizontal = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton(Icons.Back, stringResource(R.string.back), onClick = onBack)
                Column(Modifier.weight(1f).padding(horizontal = 4.dp)) {
                    Text(file.name, color = Folio.text, style = Type.body, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.MiddleEllipsis)
                    val type = Format.extensionOf(file.name).uppercase()
                    Text(if (file.size > 0) "$type · ${sizeText(file.size)}" else type, color = Folio.textDim, style = Type.small, maxLines = 1)
                }
                if (error == null && file.format.canFind) {
                    IconButton(Icons.Search, stringResource(R.string.find), tint = if (finding) Folio.accentText else Folio.text) {
                        if (finding) stopFinding() else { drawer = Drawer.NONE; finding = true }
                    }
                }
                if (error == null && file.format.hasNight && state.pages <= 1) NightButton(night, toggleNight)
                if (error == null && file.format.hasExact && exact != Exact.Working && state.pages <= 1) {
                    IconButton(Icons.File, stringResource(R.string.exact_view), tint = if (exact is Exact.On) Folio.accentText else Folio.text) { onExact(exact == Exact.Off) }
                }
                if (onEdit != null && error == null && allowed && !state.loading) IconButton(Icons.Edit, stringResource(R.string.edit_start), onClick = onEdit)
                if (file.doc != null) IconButton(Icons.More, stringResource(R.string.menu), onClick = onMenu)
                else IconButton(Icons.Share, stringResource(R.string.share), onClick = onShare)
            }
        }
        val lower = Modifier.align(Alignment.BottomCenter)
        val come = slideInVertically(tween(250, easing = Motion.Decel)) { it } + fadeIn(tween(200))
        val go = slideOutVertically(tween(200, easing = Motion.Standard)) { it } + fadeOut(tween(200))
        val shape = Modifier.navigationBarsPadding().padding(start = 10.dp, end = 10.dp, bottom = 12.dp).fillMaxWidth().glass(RoundedCornerShape(26.dp))
        AnimatedVisibility(bars && !finding && !state.overview && error == null && state.pages > 1, lower, come, go) {
            PagePanel(file, state, night, drawer, { drawer = it }, toggleNight, exact is Exact.On, onExact, shape.padding(6.dp))
        }
        AnimatedVisibility(finding, lower, come, go) { FindPanel(state, Modifier.imePadding().then(shape).padding(8.dp), ::stopFinding) }
    }
}

enum class Drawer { NONE, CONTENTS, PAGES }

@Composable
private fun NightButton(night: Boolean, onNight: () -> Unit) =
    IconButton(Icons.Moon, stringResource(R.string.night), tint = if (night) Folio.accentText else Folio.text, onClick = onNight)

@Composable
private fun PagePanel(file: OpenedFile, state: ViewerState, night: Boolean, drawer: Drawer, onDrawer: (Drawer) -> Unit, onNight: () -> Unit, exact: Boolean, onExact: (Boolean) -> Unit, modifier: Modifier) =
    Column(modifier) {
        when (drawer) {
            Drawer.CONTENTS -> ContentsList(state) { onDrawer(Drawer.NONE) }
            Drawer.PAGES -> PageStrip(state)
            Drawer.NONE -> Unit
        }
        var dragged by remember { mutableStateOf<Int?>(null) }
        val page = dragged ?: state.page.coerceIn(1, state.pages.coerceAtLeast(1))
        Row(Modifier.padding(horizontal = 12.dp).height(48.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
            Text(stringResource(R.string.page_of, page, state.pages), color = Folio.text, style = Type.body)
            PageSlider(page, state.pages, Modifier.weight(1f), { dragged = it }) {
                state.commands?.goToPage(it)
                dragged = null
            }
        }
        Row {
            fun toggle(which: Drawer) = onDrawer(if (drawer == which) Drawer.NONE else which)
            if (state.contents.isNotEmpty()) Tool(Icons.Contents, R.string.contents, drawer == Drawer.CONTENTS) { toggle(Drawer.CONTENTS) }
            if (state.pagePicture != null) Tool(Icons.Pages, R.string.pages, drawer == Drawer.PAGES) { toggle(Drawer.PAGES) }
            if (file.format.hasExact) Tool(Icons.File, R.string.exact_short, exact) { onExact(!exact) }
            if (file.format.hasNight || exact) Tool(Icons.Moon, R.string.night_short, night, onNight)
        }
    }

@Composable
private fun RowScope.Tool(icon: ImageVector, name: Int, on: Boolean, onClick: () -> Unit) {
    val ink = if (on) Folio.accentText else Folio.textDim
    Column(
        Modifier.weight(1f).height(54.dp).clip(RoundedCornerShape(16.dp)).clickable(onClick = onClick),
        Arrangement.spacedBy(2.dp, Alignment.CenterVertically), Alignment.CenterHorizontally,
    ) {
        Icon(icon, null, Modifier.size(24.dp), ink)
        Text(stringResource(name), color = ink, style = Type.small, maxLines = 1)
    }
}

@Composable
private fun ContentsList(state: ViewerState, onDone: () -> Unit) = Column {
    Text(stringResource(R.string.contents), Modifier.padding(start = 10.dp, top = 8.dp, bottom = 4.dp), Folio.text, style = Type.medium)
    LazyColumn(Modifier.heightIn(max = 390.dp)) {
        itemsIndexed(state.contents) { i, line ->
            Row(
                Modifier.fillMaxWidth().heightIn(min = 48.dp).clip(RoundedCornerShape(16.dp)).clickable { state.commands?.openContents(i); onDone() }
                    .padding(start = (10 + line.depth * 14).dp, end = 12.dp, top = 6.dp, bottom = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(line.title, Modifier.weight(1f), Folio.text, style = Type.body)
                if (line.page > 0) Text(line.page.toString(), color = Folio.textDim, style = Type.small)
            }
        }
    }
}

@Composable
private fun PageStrip(state: ViewerState) = LazyRow(
    state = rememberLazyListState((state.page - 2).coerceAtLeast(0)), contentPadding = PaddingValues(8.dp), horizontalArrangement = Arrangement.spacedBy(10.dp),
) {
    items(state.pages) { i ->
        val page = i + 1
        val picture by produceState<Bitmap?>(null, page) { value = state.pagePicture?.invoke(page) }
        val on = page == state.page.coerceAtLeast(1)
        Column(Modifier.clickable { state.commands?.goToPage(page) }, Arrangement.spacedBy(6.dp), Alignment.CenterHorizontally) {
            val shape = RoundedCornerShape(10.dp)
            Box(Modifier.size(84.dp, 119.dp).clip(shape).background(Color.White).border(if (on) 3.dp else 0.dp, if (on) Folio.accent else Color.Transparent, shape)) {
                picture?.let { Image(it.asImageBitmap(), null, Modifier.fillMaxSize(), Alignment.TopCenter, ContentScale.FillWidth) }
            }
            Text(page.toString(), color = if (on) Folio.accentText else Folio.textDim, style = Type.small)
        }
    }
}

@Composable
private fun FindPanel(state: ViewerState, modifier: Modifier, onClose: () -> Unit) = Column(modifier) {
    var text by rememberSaveable { mutableStateOf("") }
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { focus.requestFocus() }
    LaunchedEffect(text) {
        delay(300)
        if (text.isBlank()) state.commands?.clearFind() else state.commands?.find(text)
    }
    Row(verticalAlignment = Alignment.CenterVertically) {
        FieldBox(Modifier.weight(1f)) {
            Icon(Icons.Search, null, Modifier.size(20.dp), Folio.textDim)
            Field(text, stringResource(R.string.find_hint), Modifier.weight(1f).focusRequester(focus), { state.commands?.nextMatch() }) { text = it }
        }
        IconButton(Icons.Close, stringResource(R.string.close), onClick = onClose)
    }
    Row(Modifier.padding(start = 12.dp, top = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        val said = when {
            text.isBlank() -> ""
            state.matches > 0 -> stringResource(R.string.page_of, state.match, state.matches)
            state.searching -> stringResource(R.string.searching)
            else -> stringResource(R.string.no_matches)
        }
        Text(said, Modifier.weight(1f), Folio.text, style = Type.body)
        IconButton(Icons.Up, stringResource(R.string.match_previous)) { state.commands?.previousMatch() }
        IconButton(Icons.Down, stringResource(R.string.match_next)) { state.commands?.nextMatch() }
    }
}

@Composable
private fun Failure(error: ViewerError, onElsewhere: () -> Unit, onRetry: () -> Unit) {
    val (title, detail) = when (error) {
        ViewerError.DAMAGED -> R.string.error_damaged_title to R.string.error_damaged
        ViewerError.GONE -> R.string.error_gone_title to R.string.error_gone
        ViewerError.MEMORY -> R.string.error_memory_title to R.string.error_memory
        ViewerError.UNKNOWN -> R.string.error_unknown_title to R.string.error_unknown
    }
    Backdrop {
        Message(Icons.Broken, stringResource(title), stringResource(detail)) {
            if (error != ViewerError.GONE) MainButton(stringResource(R.string.open_elsewhere), Modifier.fillMaxWidth(), icon = Icons.External, onClick = onElsewhere)
            if (error != ViewerError.UNKNOWN) MainButton(stringResource(R.string.retry), Modifier.fillMaxWidth(), Tone.PLAIN, onClick = onRetry)
        }
    }
}

@Composable
private fun PasswordDialog(wrong: Boolean, onCancel: () -> Unit, onPassword: (String) -> Unit) {
    var text by remember { mutableStateOf("") }
    val focus = remember { FocusRequester() }
    AlertDialog(
        onDismissRequest = onCancel,
        title = { Text(stringResource(R.string.password_title)) },
        text = {
            // The dialog is a window of its own: only there is it known when it can take the keyboard
            val ready = LocalWindowInfo.current.isWindowFocused
            LaunchedEffect(ready) { if (ready) focus.requestFocus() }
            OutlinedTextField(
                text, { text = it }, Modifier.focusRequester(focus), label = { Text(stringResource(R.string.password_hint)) }, singleLine = true, isError = wrong,
                supportingText = if (wrong) ({ Text(stringResource(R.string.password_wrong)) }) else null,
                visualTransformation = PasswordVisualTransformation(),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, imeAction = ImeAction.Go),
                keyboardActions = KeyboardActions(onGo = { if (text.isNotEmpty()) onPassword(text) }),
            )
        },
        confirmButton = { TextButton({ onPassword(text) }, enabled = text.isNotEmpty()) { Text(stringResource(R.string.open)) } },
        dismissButton = { TextButton(onCancel) { Text(stringResource(R.string.cancel)) } },
    )
}

/** Notices a single tap without taking it from the document below: links, zoom and scrolling keep working. */
private fun Modifier.onTap(action: () -> Unit) = pointerInput(Unit) {
    awaitEachGesture {
        val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
        var tap = true
        while (true) {
            val event = awaitPointerEvent(PointerEventPass.Initial)
            val change = event.changes.first()
            if (event.changes.size > 1 || (change.position - down.position).getDistance() > viewConfiguration.touchSlop) tap = false
            if (event.changes.none { it.pressed }) {
                if (tap && change.uptimeMillis - down.uptimeMillis < viewConfiguration.longPressTimeoutMillis) {
                    // A second touch right after is a double-tap zoom, not a call for the bars
                    val again = withTimeoutOrNull(viewConfiguration.doubleTapTimeoutMillis) {
                        awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                    }
                    if (again == null) action()
                }
                break
            }
        }
    }
}

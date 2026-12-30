package app.folio.viewer

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.folio.R
import app.folio.data.Format
import app.folio.library.sizeText
import app.folio.ui.Field
import app.folio.ui.Folio
import app.folio.ui.IconButton
import app.folio.ui.Icons
import app.folio.ui.MainButton
import app.folio.ui.Message
import app.folio.ui.glass
import app.folio.viewer.pdf.PdfScreen
import app.folio.viewer.web.BarRoom
import app.folio.viewer.web.WebDocument
import kotlinx.coroutines.delay
import kotlin.math.roundToInt

private const val LARGE_SHEET = 15L * 1024 * 1024
private const val LARGE_PDF = 250L * 1024 * 1024

@Composable
fun ViewerScreen(
    file: OpenedFile, state: ViewerState, night: Boolean, onBack: () -> Unit, onNight: (Boolean) -> Unit,
    onShare: () -> Unit, onElsewhere: () -> Unit, onRetry: () -> Unit,
) {
    var bars by rememberSaveable { mutableStateOf(true) }
    var finding by rememberSaveable { mutableStateOf(false) }
    var webPdf by rememberSaveable { mutableStateOf(file.size > LARGE_PDF) }
    var allowed by rememberSaveable { mutableStateOf(file.format != Format.SHEET || file.size < LARGE_SHEET) }
    val insets = WindowInsets.systemBars.asPaddingValues()
    val top = insets.calculateTopPadding() + 68.dp
    val foot = insets.calculateBottomPadding() + 8.dp
    val error = state.error
    // The system reports its bars after the first frame; a document laid out before that starts under our bar
    var measured by remember { mutableStateOf(false) }
    LaunchedEffect(insets.calculateTopPadding()) {
        if (insets.calculateTopPadding() == 0.dp) delay(150)
        measured = true
    }

    fun stopFinding() {
        finding = false
        state.commands?.clearFind()
    }
    BackHandler(finding) { stopFinding() }

    Box(Modifier.fillMaxSize().background(Folio.Background)) {
        val taps = Modifier.fillMaxSize().onTap { if (!finding) bars = !bars }
        when {
            error != null -> {
                bars = true
                Failure(error, onElsewhere, onRetry)
            }
            !allowed -> Message(stringResource(R.string.large_title), stringResource(R.string.large_detail, sizeText(file.size))) {
                MainButton(stringResource(R.string.open_anyway)) { allowed = true }
            }
            !measured -> Unit
            file.format == Format.PDF && !webPdf -> PdfScreen(
                file, state, night, PaddingValues(top = top, bottom = foot), taps, onFallback = { webPdf = true },
            ) { wrong, onPassword -> PasswordDialog(wrong, onBack, onPassword) }
            else -> WebDocument(
                file, state, night,
                BarRoom(top.value.roundToInt(), foot.value.roundToInt(), if (bars || finding) 0 else (top - insets.calculateTopPadding()).value.roundToInt()),
                taps,
            )
        }
        if (state.loading && error == null && allowed) CircularProgressIndicator(Modifier.align(Alignment.Center), Folio.Accent)

        // The clock and the battery stay readable over a white page
        Box(Modifier.fillMaxWidth().height(insets.calculateTopPadding()).background(Folio.Background.copy(alpha = .85f)))

        AnimatedVisibility(
            bars || finding, Modifier.align(Alignment.TopCenter),
            enter = fadeIn() + slideInVertically { -it }, exit = fadeOut() + slideOutVertically { -it },
        ) {
            val bar = Modifier.statusBarsPadding().padding(horizontal = 10.dp, vertical = 4.dp).glass().fillMaxWidth().heightIn(min = 56.dp)
            if (finding) FindBar(state, bar, ::stopFinding) else {
                Row(bar.padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    IconButton(Icons.Back, stringResource(R.string.back), onClick = onBack)
                    Text(
                        file.name, Modifier.weight(1f).padding(horizontal = 4.dp), Folio.Text, fontSize = 15.sp, fontWeight = FontWeight.SemiBold,
                        maxLines = 1, overflow = TextOverflow.MiddleEllipsis,
                    )
                    if (error == null && file.format.canFind) IconButton(Icons.Search, stringResource(R.string.find)) { finding = true }
                    if (error == null && file.format.hasNight) {
                        IconButton(Icons.Moon, stringResource(R.string.night), tint = if (night) Folio.Accent else Folio.Text) {
                            state.commands?.setNight(!night)
                            onNight(!night)
                        }
                    }
                    IconButton(Icons.Share, stringResource(R.string.share), onClick = onShare)
                }
            }
        }
        AnimatedVisibility(
            bars && !finding && error == null && state.pages > 1, Modifier.align(Alignment.BottomCenter),
            enter = fadeIn() + slideInVertically { it }, exit = fadeOut() + slideOutVertically { it },
        ) { PageBar(state, Modifier.navigationBarsPadding().padding(10.dp).glass().fillMaxWidth()) }
    }
}

@Composable
private fun PageBar(state: ViewerState, modifier: Modifier) = Row(
    modifier.padding(horizontal = 16.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically,
) {
    var dragged by remember { mutableStateOf<Float?>(null) }
    val page = dragged?.roundToInt() ?: state.page.coerceIn(1, state.pages)
    Slider(
        page.toFloat(), { dragged = it }, Modifier.weight(1f), valueRange = 1f..state.pages.toFloat(),
        onValueChangeFinished = {
            dragged?.let { state.commands?.goToPage(it.roundToInt()) }
            dragged = null
        },
    )
    Text(stringResource(R.string.page_of, page, state.pages), Modifier.padding(start = 14.dp), Folio.Text, fontSize = 14.sp)
}

@Composable
private fun FindBar(state: ViewerState, modifier: Modifier, onClose: () -> Unit) = Row(
    modifier.padding(start = 16.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically,
) {
    var text by rememberSaveable { mutableStateOf("") }
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { focus.requestFocus() }
    LaunchedEffect(text) {
        delay(300)
        if (text.isBlank()) state.commands?.clearFind() else state.commands?.find(text)
    }
    Field(text, stringResource(R.string.find_hint), Modifier.weight(1f).focusRequester(focus), { state.commands?.nextMatch() }) { text = it }
    if (text.isNotBlank()) {
        val counting = if (state.searching) "…" else ""
        Text("${state.match}/${state.matches}$counting", Modifier.padding(horizontal = 8.dp), Folio.TextDim, fontSize = 14.sp)
    }
    IconButton(Icons.Up, stringResource(R.string.back)) { state.commands?.previousMatch() }
    IconButton(Icons.Down, stringResource(R.string.next)) { state.commands?.nextMatch() }
    IconButton(Icons.Close, stringResource(R.string.close), onClick = onClose)
}

@Composable
private fun Failure(error: ViewerError, onElsewhere: () -> Unit, onRetry: () -> Unit) {
    val detail = when (error) {
        ViewerError.DAMAGED -> R.string.error_damaged
        ViewerError.GONE -> R.string.error_gone
        ViewerError.MEMORY -> R.string.error_memory
        ViewerError.UNKNOWN -> R.string.error_unknown
    }
    Message(stringResource(R.string.error_title), stringResource(detail)) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            if (error != ViewerError.GONE) MainButton(stringResource(R.string.open_elsewhere), onClick = onElsewhere)
            if (error != ViewerError.UNKNOWN) {
                TextButton(onRetry) { Text(stringResource(R.string.retry), color = Folio.Accent) }
            }
        }
    }
}

@Composable
private fun PasswordDialog(wrong: Boolean, onCancel: () -> Unit, onPassword: (String) -> Unit) {
    var text by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onCancel,
        title = { Text(stringResource(R.string.password_title)) },
        text = {
            OutlinedTextField(
                text, { text = it }, label = { Text(stringResource(R.string.password_hint)) }, singleLine = true, isError = wrong,
                supportingText = if (wrong) ({ Text(stringResource(R.string.password_wrong)) }) else null,
                visualTransformation = PasswordVisualTransformation(),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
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

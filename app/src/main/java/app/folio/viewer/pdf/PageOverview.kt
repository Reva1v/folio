package app.folio.viewer.pdf

import android.graphics.Bitmap
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentSize
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.folio.R
import app.folio.ui.Folio
import app.folio.ui.Icons
import app.folio.ui.Type
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch

/** All pages as small pictures, three in a row. */
@Composable
fun PageOverview(count: Int, current: Int, room: PaddingValues, picture: suspend (Int) -> Bitmap?, onPage: (Int) -> Unit) {
    val grid = rememberLazyGridState((current - 4).coerceAtLeast(0))
    val scope = rememberCoroutineScope()
    Box(Modifier.fillMaxSize().background(Folio.docBg)) {
        LazyVerticalGrid(
            GridCells.Fixed(3), Modifier.fillMaxSize(), grid,
            PaddingValues(start = 14.dp, end = 40.dp, top = room.calculateTopPadding(), bottom = room.calculateBottomPadding() + 16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp), horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            items(count) { page ->
                val shown by produceState<Bitmap?>(null, page) {
                    // Pages that only fly past are not worth drawing
                    delay(50)
                    value = picture(page + 1)
                }
                val on = page == current
                Column(Modifier.clickable { onPage(page) }, Arrangement.spacedBy(4.dp), Alignment.CenterHorizontally) {
                    val shape = RoundedCornerShape(10.dp)
                    Box(
                        Modifier.fillMaxWidth().aspectRatio(.707f).clip(shape).background(Color.White)
                            .border(if (on) 3.dp else 1.dp, if (on) Folio.accent else Folio.line, shape),
                    ) { shown?.let { Image(it.asImageBitmap(), null, Modifier.fillMaxSize(), contentScale = ContentScale.Fit) } }
                    Text((page + 1).toString(), color = if (on) Folio.accentText else Folio.text, style = Type.small)
                }
            }
        }
        if (count > 12) {
            ScrollHandle(
                { grid.firstVisibleItemIndex / (count - 1f) }, stringResource(R.string.page_of, grid.firstVisibleItemIndex + 1, count), true, false, room,
            ) { part -> scope.launch { grid.scrollToItem((part * (count - 1)).roundToInt()) } }
        }
    }
}

/**
 * True from a really fast fling until the pages have come to rest. A slow one never sets it, and the pause lasts over the
 * next touch, so that nothing flickers between flings.
 */
@Composable
fun flyingFast(pages: PagesState): Boolean {
    var fast by remember(pages) { mutableStateOf(false) }
    LaunchedEffect(pages) {
        snapshotFlow {
            val speed = abs(pages.speed)
            when {
                speed > 3f * pages.height -> 2
                speed > 0f -> 1
                else -> 0
            }
        }.collectLatest {
            if (it == 2) fast = true
            if (it == 0) {
                delay(800)
                fast = false
            }
        }
    }
    return fast
}

/** A handle at the right edge that is taken with a finger and runs through the whole document. */
@Composable
fun ScrollHandle(progress: () -> Float, label: String, shown: Boolean, moving: Boolean, room: PaddingValues, onHeld: (Boolean) -> Unit = {}, onMove: (Float) -> Unit) {
    var held by remember { mutableStateOf(false) }
    var part by remember { mutableStateOf(0f) }
    val move by rememberUpdatedState(onMove)
    val hold by rememberUpdatedState(onHeld)
    val at by rememberUpdatedState(progress)
    AnimatedVisibility(shown || moving || held, enter = fadeIn(), exit = fadeOut()) {
        BoxWithConstraints(Modifier.fillMaxSize().padding(room)) {
            val track = with(LocalDensity.current) { (maxHeight - 64.dp).toPx() }.coerceAtLeast(1f)
            Box(Modifier.fillMaxHeight().align(Alignment.TopEnd)) {
                Box(
                    Modifier.align(Alignment.TopEnd).offset { IntOffset(0, ((if (held) part else at()).coerceIn(0f, 1f) * track).roundToInt()) }
                        .wrapContentSize(unbounded = true, align = Alignment.TopEnd),
                    contentAlignment = Alignment.CenterEnd,
                ) {
                    AnimatedVisibility(held || moving, enter = fadeIn(), exit = fadeOut()) {
                        Text(
                            label, Modifier.padding(end = 60.dp).clip(CircleShape).background(Color(0xF2141618)).border(1.dp, Color(0x33FFFFFF), CircleShape)
                                .padding(horizontal = 18.dp, vertical = 10.dp),
                            Color(0xFFF4F5F6), style = Type.body, fontSize = 17.sp, fontWeight = FontWeight.SemiBold, maxLines = 1,
                        )
                    }
                    Box(
                        Modifier.size(52.dp, 64.dp).pointerInput(track) {
                            detectVerticalDragGestures(
                                onDragStart = { part = at(); held = true; hold(true) },
                                onDragEnd = { held = false; hold(false) }, onDragCancel = { held = false; hold(false) },
                            ) { change, by ->
                                change.consume()
                                part = (part + by / track).coerceIn(0f, 1f)
                                move(part)
                            }
                        },
                        contentAlignment = Alignment.CenterEnd,
                    ) {
                        Column(
                            Modifier.width(34.dp).clip(RoundedCornerShape(topStart = 17.dp, bottomStart = 17.dp)).background(Folio.accent).padding(vertical = 8.dp),
                            Arrangement.spacedBy(2.dp), Alignment.CenterHorizontally,
                        ) {
                            Icon(Icons.Up, null, Modifier.size(20.dp), Folio.onAccent)
                            Icon(Icons.Down, stringResource(R.string.scroll_handle), Modifier.size(20.dp), Folio.onAccent)
                        }
                    }
                }
            }
        }
    }
}

package app.folio.library

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.folio.R
import app.folio.data.DocFile
import app.folio.data.FileRecord
import app.folio.data.Format
import app.folio.data.Thumbnails
import app.folio.ui.Folio
import app.folio.ui.IconButton
import app.folio.ui.Icons
import app.folio.ui.Tag
import app.folio.ui.Type

private val shade = Brush.verticalGradient(0f to Color(0x0008090A), .4f to Color(0xD608090A), 1f to Color(0xF208090A))

/** A slide or a page on its side lies on the white card whole; an upright one fills the card as a PDF page does. */
private val paper = object : ContentScale {
    override fun computeScaleFactor(srcSize: Size, dstSize: Size) =
        (if (srcSize.width > srcSize.height) ContentScale.FillWidth else ContentScale.Crop).computeScaleFactor(srcSize, dstSize)
}

@Composable
fun Picture(file: DocFile, thumbnails: Thumbnails, modifier: Modifier, iconSize: Dp = 24.dp, lift: Dp = 0.dp) {
    val picture by produceState(thumbnails.cached(file), file.path, file.modified) { value = thumbnails.load(file) }
    Box(modifier.background(Folio.surfaceStrong), contentAlignment = Alignment.Center) {
        val shown = picture
        if (shown != null) {
            val scale = if (file.format == Format.PDF) ContentScale.Crop else paper
            Image(shown.asImageBitmap(), null, Modifier.fillMaxSize().background(Color.White), Alignment.TopCenter, scale)
        } else {
            Icon(Icons.File, null, Modifier.offset(y = -lift).size(iconSize), Folio.textDim)
        }
    }
}

/** A card of the grid. [columns] picks the size: 3 is S, 2 is M, 1 is L. */
@Composable
fun FileCard(file: DocFile, record: FileRecord?, thumbnails: Thumbnails, columns: Int, actions: FileActions, modifier: Modifier = Modifier) {
    val small = columns == 3
    val shape = RoundedCornerShape(when (columns) { 3 -> 15.dp; 2 -> 18.dp; else -> 22.dp })
    Box(
        modifier.fillMaxWidth().height(when (columns) { 3 -> 170.dp; 2 -> 238.dp; else -> 300.dp }).clip(shape).border(1.dp, Folio.line, shape)
            .combinedClickable(onLongClick = { actions.menu(file) }) { actions.open(file) },
    ) {
        Picture(file, thumbnails, Modifier.fillMaxSize(), if (small) 36.dp else 52.dp, 24.dp)
        Row(
            Modifier.align(Alignment.BottomStart).fillMaxWidth().background(shade)
                .padding(start = if (small) 9.dp else 12.dp, end = 8.dp, top = if (small) 36.dp else 44.dp, bottom = if (small) 8.dp else 10.dp),
            verticalAlignment = Alignment.Bottom,
        ) {
            Column(Modifier.weight(1f)) {
                Text(
                    file.name, color = CardInk, maxLines = 2, overflow = TextOverflow.Ellipsis, style = Type.name,
                    fontSize = when (columns) { 3 -> 12.sp; 2 -> 13.sp; else -> 16.sp }, lineHeight = when (columns) { 3 -> 15.sp; 2 -> 17.sp; else -> 21.sp },
                )
                if (!small) Text(dateText(file.modified), color = Color(0xFFC9CED4), style = Type.small, maxLines = 1)
            }
            if (!small) {
                Box(Modifier.size(32.dp).clip(CircleShape).clickable { actions.menu(file) }, contentAlignment = Alignment.Center) {
                    Icon(Icons.More, stringResource(R.string.menu), Modifier.size(20.dp), CardInk)
                }
            }
        }
        Tag(file.name, Modifier.padding(10.dp))
        val starred = record?.favourite == true
        Box(Modifier.align(Alignment.TopEnd).size(48.dp).clickable(onClickLabel = stringResource(R.string.favourite)) { actions.star(file) }, contentAlignment = Alignment.Center) {
            val plate = RoundedCornerShape(11.dp)
            Box(Modifier.size(32.dp).clip(plate).background(Color(0xB80E1012)).border(1.dp, Color(0x2EFFFFFF), plate), contentAlignment = Alignment.Center) {
                Icon(if (starred) Icons.StarOn else Icons.Star, null, Modifier.size(20.dp), if (starred) Folio.star else CardInk)
            }
        }
    }
}

@Composable
fun ReadingCard(file: DocFile, record: FileRecord?, thumbnails: Thumbnails, actions: FileActions) {
    val shape = RoundedCornerShape(18.dp)
    Box(
        Modifier.size(248.dp, 148.dp).clip(shape).border(1.dp, Folio.line, shape).combinedClickable(onLongClick = { actions.menu(file) }) { actions.open(file) },
    ) {
        Picture(file, thumbnails, Modifier.fillMaxSize(), 40.dp, 20.dp)
        Column(Modifier.align(Alignment.BottomStart).fillMaxWidth().background(shade).padding(start = 12.dp, end = 12.dp, top = 40.dp, bottom = 12.dp)) {
            Text(file.name, color = CardInk, style = Type.name, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (record != null && record.pages > 1) {
                Row(Modifier.padding(top = 6.dp), Arrangement.spacedBy(10.dp), Alignment.CenterVertically) {
                    Box(Modifier.weight(1f).height(4.dp).clip(CircleShape).background(Color(0x47FFFFFF))) {
                        Box(Modifier.fillMaxWidth((record.page.toFloat() / record.pages).coerceIn(0f, 1f)).height(4.dp).clip(CircleShape).background(Folio.accent))
                    }
                    Text(stringResource(R.string.page_of, record.page, record.pages), color = Color(0xFFC9CED4), style = Type.small)
                }
            }
        }
        Tag(file.name, Modifier.padding(10.dp))
    }
}

@Composable
fun FileRow(file: DocFile, record: FileRecord?, thumbnails: Thumbnails, actions: FileActions, modifier: Modifier = Modifier) = Row(
    modifier.fillMaxWidth().heightIn(min = 72.dp).clip(RoundedCornerShape(16.dp))
        .combinedClickable(onLongClick = { actions.menu(file) }) { actions.open(file) }.padding(vertical = 8.dp),
    verticalAlignment = Alignment.CenterVertically,
) {
    val frame = RoundedCornerShape(9.dp)
    Picture(file, thumbnails, Modifier.size(44.dp, 56.dp).clip(frame).border(1.dp, Folio.lineSoft, frame))
    Column(Modifier.weight(1f).padding(start = 12.dp), Arrangement.spacedBy(4.dp)) {
        Text(file.name, color = Folio.text, style = Type.body, maxLines = 2, overflow = TextOverflow.Ellipsis)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            Tag(file.name)
            Text("${dateText(file.modified)} · ${sizeText(file.size)}", color = Folio.textDim, style = Type.small, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
    val starred = record?.favourite == true
    IconButton(if (starred) Icons.StarOn else Icons.Star, stringResource(R.string.favourite), Modifier, if (starred) Folio.accentText else Folio.textDim, true) { actions.star(file) }
    IconButton(Icons.More, stringResource(R.string.menu), Modifier.offset(x = 10.dp), Folio.textDim, true) { actions.menu(file) }
}

@Composable
fun Skeleton(grid: Boolean, columns: Int) {
    val glow by rememberInfiniteTransition().animateFloat(.45f, 1f, infiniteRepeatable(tween(700, easing = LinearEasing), RepeatMode.Reverse))
    val height = if (!grid) 60.dp else when (columns) { 3 -> 170.dp; 2 -> 238.dp; else -> 300.dp }
    Box(Modifier.padding(vertical = if (grid) 0.dp else 6.dp).fillMaxWidth().height(height).graphicsLayer { alpha = glow }.clip(RoundedCornerShape(18.dp)).background(Folio.surfaceStrong))
}

package app.folio.library

import android.text.format.DateUtils
import android.text.format.Formatter
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridScope
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.folio.R
import app.folio.data.Category
import app.folio.data.DocFile
import app.folio.data.FileRecord
import app.folio.data.Format
import app.folio.data.Sort
import app.folio.data.Thumbnails
import app.folio.ui.Backdrop
import app.folio.ui.Chip
import app.folio.ui.Field
import app.folio.ui.Folio
import app.folio.ui.IconButton
import app.folio.ui.Icons
import app.folio.ui.MainButton
import app.folio.ui.Message
import app.folio.ui.glass
import dev.chrisbanes.haze.hazeSource
import dev.chrisbanes.haze.rememberHazeState

private val CardShape = RoundedCornerShape(16.dp)
private val HeaderHeight = 124.dp

@Composable
fun LibraryScreen(state: LibraryState, model: LibraryModel, onAccess: () -> Unit, onOpen: (DocFile) -> Unit, onShare: (DocFile) -> Unit) {
    val haze = rememberHazeState()
    var sheet by remember { mutableStateOf<DocFile?>(null) }
    val choice = state.choice
    BackHandler(choice != Choice()) {
        model.choose {
            when {
                it.query.isNotEmpty() -> it.copy(query = "")
                it.folder != null -> it.copy(folder = null)
                else -> Choice()
            }
        }
    }
    Backdrop {
        val bars = WindowInsets.systemBars.asPaddingValues()
        val header = if (choice.tab == Tab.SETTINGS || !state.access) 0.dp else HeaderHeight
        val room = PaddingValues(12.dp, bars.calculateTopPadding() + header + 12.dp, 12.dp, bars.calculateBottomPadding() + 96.dp)
        Box(Modifier.fillMaxSize().hazeSource(haze)) {
            when {
                choice.tab == Tab.SETTINGS -> SettingsPage(state, model, room)
                !state.access -> Message(stringResource(R.string.access_title), stringResource(R.string.access_detail)) {
                    MainButton(stringResource(R.string.access_button), onClick = onAccess)
                }
                state.loading -> CircularProgressIndicator(Modifier.align(Alignment.Center), Folio.Accent)
                choice.tab == Tab.FOLDERS && choice.folder == null && choice.query.isBlank() ->
                    Folders(state.folders, room) { path -> model.choose { it.copy(folder = path) } }
                state.files.isEmpty() -> Message(
                    stringResource(R.string.empty_title),
                    stringResource(
                        if (choice.tab == Tab.FAVOURITES && choice.query.isBlank()) R.string.empty_favourites else R.string.empty_detail,
                    ),
                )
                else -> Files(state, model.thumbnails, room, onOpen) { sheet = it }
            }
        }
        if (header > 0.dp) {
            Header(state, model, Modifier.statusBarsPadding().padding(horizontal = 12.dp, vertical = 6.dp).glass(haze))
        }
        BottomBar(
            choice.tab, Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(12.dp).glass(haze),
        ) { tab -> model.choose { Choice(tab) } }
    }
    sheet?.let { file ->
        FileSheet(
            file, state.records[file.key]?.favourite == true, onDismiss = { sheet = null }, onOpen = { onOpen(file) },
            onShare = { onShare(file) }, onStar = { model.star(file) }, onDelete = { failed -> model.delete(file, failed) },
        )
    }
}

@Composable
private fun Header(state: LibraryState, model: LibraryModel, modifier: Modifier) = Column(modifier.fillMaxWidth().height(HeaderHeight - 12.dp)) {
    val choice = state.choice
    Row(Modifier.padding(start = 16.dp, end = 4.dp).height(56.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(Icons.Search, null, Modifier.size(20.dp), Folio.TextDim)
        val hint = choice.folder?.substringAfterLast('/') ?: stringResource(R.string.search_hint)
        Field(choice.query, hint, Modifier.weight(1f).padding(horizontal = 12.dp)) { q -> model.choose { it.copy(query = q) } }
        if (choice.query.isNotEmpty()) {
            IconButton(Icons.Close, stringResource(R.string.close), tint = Folio.TextDim) { model.choose { it.copy(query = "") } }
        }
        SortButton(state.settings.sort) { model.setSort(it) }
        val list = state.settings.columns == 0
        IconButton(if (list) Icons.Grid else Icons.List, stringResource(if (list) R.string.view_grid else R.string.view_list)) {
            model.setColumns(if (list) 2 else 0)
        }
    }
    Row(
        Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Chip(stringResource(R.string.filter_all), choice.category == null) { model.choose { it.copy(category = null) } }
        Category.entries.forEach { c ->
            Chip(categoryName(c), choice.category == c) { model.choose { it.copy(category = if (it.category == c) null else c) } }
        }
    }
}

@Composable
private fun categoryName(c: Category) = when (c) {
    Category.PDF -> "PDF"
    Category.WORD -> "Word"
    Category.SHEET -> "Excel"
    Category.SLIDES -> stringResource(R.string.filter_slides)
    Category.OTHER -> stringResource(R.string.filter_other)
}

@Composable
private fun SortButton(sort: Sort, onSort: (Sort) -> Unit) = Box {
    var open by remember { mutableStateOf(false) }
    IconButton(Icons.Sort, stringResource(R.string.sort)) { open = true }
    DropdownMenu(open, { open = false }) {
        val names = mapOf(Sort.DATE to R.string.sort_date, Sort.NAME to R.string.sort_name, Sort.SIZE to R.string.sort_size)
        names.forEach { (by, name) ->
            DropdownMenuItem(
                { Text(stringResource(name), color = if (by == sort) Folio.Accent else Folio.Text) },
                { onSort(by); open = false },
            )
        }
    }
}

@Composable
private fun BottomBar(tab: Tab, modifier: Modifier, onTab: (Tab) -> Unit) = Row(modifier.fillMaxWidth().padding(6.dp)) {
    listOf(
        Triple(Tab.FILES, Icons.Files, R.string.tab_files),
        Triple(Tab.FOLDERS, Icons.Folder, R.string.tab_folders),
        Triple(Tab.FAVOURITES, Icons.Star, R.string.tab_favourites),
        Triple(Tab.SETTINGS, Icons.Settings, R.string.tab_settings),
    ).forEach { (t, icon, name) ->
        val on = t == tab
        Column(
            Modifier.weight(1f).clip(RoundedCornerShape(14.dp)).background(if (on) Folio.ControlOn else Color.Transparent)
                .clickable { onTab(t) }.padding(vertical = 8.dp),
            horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(3.dp),
        ) {
            Icon(icon, null, Modifier.size(22.dp), if (on) Folio.Accent else Folio.TextDim)
            Text(stringResource(name), color = if (on) Folio.Text else Folio.TextDim, fontSize = 12.sp, maxLines = 1)
        }
    }
}

@Composable
private fun Files(state: LibraryState, thumbnails: Thumbnails, room: PaddingValues, onOpen: (DocFile) -> Unit, onMenu: (DocFile) -> Unit) {
    val list = state.settings.columns == 0
    LazyVerticalGrid(
        GridCells.Fixed(state.settings.columns.coerceAtLeast(1)), Modifier.fillMaxSize(), contentPadding = room,
        horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        if (state.reading.isNotEmpty()) reading(state, thumbnails, onOpen, onMenu)
        items(state.files, key = { it.path }, contentType = { list }) { file ->
            val record = state.records[file.key]
            if (list) FileRow(file, record, thumbnails, { onOpen(file) }) { onMenu(file) } else {
                FileCard(file, record, thumbnails, Modifier.fillMaxWidth().aspectRatio(.82f), { onOpen(file) }) { onMenu(file) }
            }
        }
    }
}

private fun LazyGridScope.reading(state: LibraryState, thumbnails: Thumbnails, onOpen: (DocFile) -> Unit, onMenu: (DocFile) -> Unit) =
    item(span = { GridItemSpan(maxLineSpan) }, contentType = "reading") {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(stringResource(R.string.continue_reading), Modifier.padding(start = 4.dp), Folio.Text, fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
            LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                items(state.reading, key = { it.path }) { file ->
                    FileCard(file, state.records[file.key], thumbnails, Modifier.size(210.dp, 130.dp), { onOpen(file) }) { onMenu(file) }
                }
            }
            Text(stringResource(R.string.tab_files), Modifier.padding(start = 4.dp, top = 6.dp), Folio.Text, fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
        }
    }

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun FileCard(file: DocFile, record: FileRecord?, thumbnails: Thumbnails, modifier: Modifier, onOpen: () -> Unit, onMenu: () -> Unit) = Box(
    modifier.clip(CardShape).border(1.dp, Folio.Outline, CardShape).combinedClickable(onLongClick = onMenu, onClick = onOpen),
) {
    Picture(file, thumbnails, Modifier.fillMaxSize())
    Box(Modifier.fillMaxSize().background(Brush.verticalGradient(.25f to Color.Transparent, .62f to Color(0xCC000000), 1f to Color(0xF2000000))))
    Badge(file.format, file.name, Modifier.padding(10.dp))
    if (record?.favourite == true) Icon(Icons.StarOn, null, Modifier.align(Alignment.TopEnd).padding(10.dp).size(18.dp), Color(0xFFFFC83D))
    Column(Modifier.align(Alignment.BottomStart).padding(start = 12.dp, end = 12.dp, bottom = 11.dp)) {
        Text(file.name, color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
        Text(subtitle(file, record), color = Color(0xFFC9CDD5), fontSize = 12.sp, maxLines = 1)
    }
    if (record != null && record.pages > 1) {
        Box(Modifier.align(Alignment.BottomStart).fillMaxWidth(record.page.toFloat() / record.pages).height(3.dp).background(Folio.Accent))
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun FileRow(file: DocFile, record: FileRecord?, thumbnails: Thumbnails, onOpen: () -> Unit, onMenu: () -> Unit) = Row(
    Modifier.fillMaxWidth().clip(CardShape).background(Folio.Control).combinedClickable(onLongClick = onMenu, onClick = onOpen).padding(8.dp),
    verticalAlignment = Alignment.CenterVertically,
) {
    Picture(file, thumbnails, Modifier.size(46.dp, 56.dp).clip(RoundedCornerShape(8.dp)))
    Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
        Text(file.name, color = Folio.Text, fontSize = 15.sp, fontWeight = FontWeight.Medium, maxLines = 2, overflow = TextOverflow.Ellipsis)
        Text(subtitle(file, record), color = Folio.TextDim, fontSize = 13.sp, maxLines = 1)
    }
    if (record?.favourite == true) Icon(Icons.StarOn, null, Modifier.size(16.dp), Color(0xFFFFC83D))
    IconButton(Icons.More, stringResource(R.string.menu), tint = Folio.TextDim, onClick = onMenu)
}

@Composable
private fun subtitle(file: DocFile, record: FileRecord?): String {
    val date = remember(file.modified) {
        DateUtils.getRelativeTimeSpanString(file.modified, System.currentTimeMillis(), DateUtils.DAY_IN_MILLIS).toString()
    }
    return if (record != null && record.pages > 1) "${stringResource(R.string.page_of, record.page, record.pages)} · $date" else date
}

@Composable
fun Picture(file: DocFile, thumbnails: Thumbnails, modifier: Modifier) {
    val picture by produceState(thumbnails.cached(file), file.path, file.modified) { value = thumbnails.load(file) }
    val tint = file.format.category.color
    Box(modifier.background(Brush.linearGradient(listOf(tint.copy(alpha = .55f), tint.copy(alpha = .16f)))), contentAlignment = Alignment.Center) {
        val shown = picture
        if (shown != null) {
            Image(shown.asImageBitmap(), null, Modifier.fillMaxSize().background(Color.White), Alignment.TopCenter, ContentScale.Crop)
        } else {
            Icon(Icons.Files, null, Modifier.size(28.dp), Color.White.copy(alpha = .55f))
        }
    }
}

@Composable
private fun Badge(format: Format, name: String, modifier: Modifier) = Text(
    Format.extensionOf(name).uppercase(),
    modifier.clip(RoundedCornerShape(7.dp)).background(Color(0xE6101215)).padding(horizontal = 7.dp, vertical = 3.dp),
    color = format.category.color, fontSize = 11.sp, fontWeight = FontWeight.Bold,
)

@Composable
private fun Folders(folders: List<FolderRow>, room: PaddingValues, onFolder: (String) -> Unit) =
    LazyVerticalGrid(GridCells.Fixed(1), Modifier.fillMaxSize(), contentPadding = room, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        items(folders, key = { it.path }) { folder ->
            Row(
                Modifier.fillMaxWidth().clip(CardShape).background(Folio.Control).clickable { onFolder(folder.path) }.padding(16.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(Icons.Folder, null, Modifier.size(24.dp), Folio.Accent)
                Column(Modifier.weight(1f).padding(horizontal = 14.dp)) {
                    Text(folder.path.substringAfterLast('/'), color = Folio.Text, fontSize = 15.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(shortPath(folder.path), color = Folio.TextDim, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.StartEllipsis)
                }
                Text(folder.count.toString(), color = Folio.TextDim, fontSize = 14.sp)
            }
        }
    }

fun shortPath(path: String) = path.removePrefix("/storage/emulated/0").ifEmpty { "/" }

@Composable
fun sizeText(bytes: Long): String = Formatter.formatShortFileSize(LocalContext.current, bytes)

@Composable
private fun SettingsPage(state: LibraryState, model: LibraryModel, room: PaddingValues) = Column(
    Modifier.padding(room).fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(12.dp),
) {
    Text(stringResource(R.string.tab_settings), Modifier.padding(4.dp), Folio.Text, fontSize = 26.sp, fontWeight = FontWeight.SemiBold)
    Setting(stringResource(R.string.settings_night), stringResource(R.string.settings_night_detail)) {
        Switch(state.settings.night, { model.setNight(it) })
    }
    Setting(stringResource(R.string.settings_cards), null) {
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            listOf(3 to "S", 2 to "M", 1 to "L").forEach { (n, name) -> Chip(name, state.settings.columns == n) { model.setColumns(n) } }
        }
    }
    Setting(stringResource(R.string.settings_licenses), stringResource(R.string.settings_licenses_detail)) {}
}

@Composable
private fun Setting(title: String, detail: String?, control: @Composable () -> Unit) = Row(
    Modifier.fillMaxWidth().clip(CardShape).background(Folio.Control).border(1.dp, Folio.Outline, CardShape).padding(16.dp),
    verticalAlignment = Alignment.CenterVertically,
) {
    Column(Modifier.weight(1f)) {
        Text(title, color = Folio.Text, fontSize = 15.sp, fontWeight = FontWeight.Medium)
        if (detail != null) Text(detail, color = Folio.TextDim, fontSize = 13.sp)
    }
    Spacer(Modifier.width(12.dp))
    control()
}

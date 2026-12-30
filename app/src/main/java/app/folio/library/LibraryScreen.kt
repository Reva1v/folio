package app.folio.library

import android.text.format.DateFormat
import android.text.format.DateUtils
import android.text.format.Formatter
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridItemSpanScope
import androidx.compose.foundation.lazy.grid.LazyGridScope
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.folio.R
import app.folio.data.Category
import app.folio.data.DocFile
import app.folio.data.Settings
import app.folio.data.Sort
import app.folio.edit.RecoveryOffer
import app.folio.edit.create.CreateButton
import app.folio.ui.Backdrop
import app.folio.ui.Chip
import app.folio.ui.Folio
import app.folio.ui.Icons
import app.folio.ui.MainButton
import app.folio.ui.Message
import app.folio.ui.Motion
import app.folio.ui.Segments
import app.folio.ui.TextSegments
import app.folio.ui.Type
import app.folio.ui.glass
import app.folio.update.UpdateCard
import app.folio.update.UpdateHost
import dev.chrisbanes.haze.hazeSource
import dev.chrisbanes.haze.rememberHazeState

/** What a file in any list can be asked to do. */
class FileActions(val open: (DocFile) -> Unit, val menu: (DocFile) -> Unit, val star: (DocFile) -> Unit)

@Composable
fun LibraryScreen(
    state: LibraryState, settings: Settings, model: LibraryModel,
    onAccess: () -> Unit, onOpen: (DocFile) -> Unit, onShare: (DocFile) -> Unit, onPrint: (DocFile) -> Unit,
) {
    val haze = rememberHazeState()
    var sheet by remember { mutableStateOf<DocFile?>(null) }
    val choice = state.choice
    val actions = remember(model) { FileActions({ model.remember(model.state.value.choice.query); onOpen(it) }, { sheet = it }, { model.star(it) }) }
    BackHandler(choice != Choice()) {
        model.choose { if (it.tab == Tab.SEARCH && it.query.isNotEmpty()) it.copy(query = "") else Choice() }
    }
    val bars = WindowInsets.systemBars.asPaddingValues()
    val room = PaddingValues(16.dp, bars.calculateTopPadding() + 12.dp, 16.dp, bars.calculateBottomPadding() + 168.dp)
    Backdrop {
        Box(Modifier.fillMaxSize().hazeSource(haze)) {
            // Each page keeps the state it was left with, so that the one going away does not show the next one's files
            val places = rememberSaveableStateHolder()
            AnimatedContent(
                state, contentKey = { it.choice.tab to it.access },
                transitionSpec = {
                    val side = if (targetState.choice.tab > initialState.choice.tab) 1 else -1
                    val come = slideInHorizontally(tween(280, easing = Motion.Decel)) { side * it / 8 } + fadeIn(tween(220))
                    val go = slideOutHorizontally(tween(200, easing = Motion.Standard)) { -side * it / 8 } + fadeOut(tween(120))
                    come togetherWith go using null
                },
            ) { page ->
                places.SaveableStateProvider(page.choice.tab.name + page.access) { when {
                    page.choice.tab == Tab.SETTINGS -> SettingsPage(settings, page.access, model, onAccess, room)
                    !page.access -> Welcome(onAccess, room)
                    page.choice.tab == Tab.FOLDERS -> FoldersPage(page, model, actions, room)
                    page.choice.tab == Tab.SEARCH -> SearchPage(page, settings, model, actions, room)
                    page.choice.tab == Tab.FAVOURITES -> FavouritesPage(page, model, actions, room)
                    else -> LibraryPage(page, settings, model, actions, room)
                } }
            }
        }
        Box(
            Modifier.fillMaxWidth().height(bars.calculateTopPadding() + 8.dp)
                .background(Brush.verticalGradient(listOf(Folio.bg, Folio.bg.copy(alpha = 0f)))),
        )
        val foot = Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(start = 14.dp, end = 14.dp, bottom = 12.dp)
        if (choice.tab == Tab.SEARCH && state.access) SearchBar(model.typed, model, haze, foot) else {
            Row(foot, Arrangement.spacedBy(8.dp)) {
                Dock(choice.tab, Modifier.weight(1f).glass(RoundedCornerShape(24.dp), haze)) { tab -> model.choose { Choice(tab) } }
                Box(
                    Modifier.size(66.dp).clip(RoundedCornerShape(24.dp)).background(Folio.accent).clickable { model.choose { Choice(Tab.SEARCH) } },
                    contentAlignment = Alignment.Center,
                ) { Icon(Icons.Search, stringResource(R.string.search), Modifier.size(24.dp), Folio.onAccent) }
            }
        }
        CreateButton(shown = choice.tab == Tab.LIBRARY && state.access)
    }
    sheet?.let { file ->
        FileSheet(
            file, state.records[file.key], model.thumbnails, onDismiss = { sheet = null }, onOpen = { onOpen(file) },
            onShare = { onShare(file) }, onStar = { model.star(file) }, onPrint = { onPrint(file) }, onFolder = { model.showFolder(file.folder) },
            onRename = { name, failed -> model.rename(file, name, failed) }, onDelete = { failed -> model.trash(file, failed) },
        )
    }
    RecoveryOffer()
    UpdateHost()
}

@Composable
private fun Dock(tab: Tab, modifier: Modifier, onTab: (Tab) -> Unit) = Row(modifier.height(66.dp).padding(horizontal = 4.dp)) {
    listOf(
        Triple(Tab.LIBRARY, Icons.Library, R.string.tab_library),
        Triple(Tab.FOLDERS, Icons.Folder, R.string.tab_folders),
        Triple(Tab.FAVOURITES, Icons.Star, R.string.tab_favourites),
        Triple(Tab.SETTINGS, Icons.Settings, R.string.tab_settings),
    ).forEach { (t, icon, name) ->
        val on = t == tab
        val ink by animateColorAsState(if (on) Folio.accentText else Folio.textDim, tween(200))
        Column(
            Modifier.weight(1f).height(66.dp).clickable(remember { MutableInteractionSource() }, null) { onTab(t) },
            Arrangement.spacedBy(3.dp, Alignment.CenterVertically), Alignment.CenterHorizontally,
        ) {
            Icon(icon, null, Modifier.size(24.dp), ink)
            Text(
                stringResource(name), color = ink, style = Type.small, fontSize = 11.sp, letterSpacing = (-.2).sp, maxLines = 1, softWrap = false,
                fontWeight = if (on) FontWeight.SemiBold else FontWeight.Medium,
            )
        }
    }
}

@Composable
fun PageTitle(text: String, modifier: Modifier = Modifier) = Box(modifier.heightIn(min = 48.dp), contentAlignment = Alignment.CenterStart) {
    Text(text, color = Folio.text, style = Type.title)
}

val fullWidth: LazyGridItemSpanScope.() -> GridItemSpan = { GridItemSpan(maxLineSpan) }

@Composable
private fun LibraryPage(state: LibraryState, settings: Settings, model: LibraryModel, actions: FileActions, room: PaddingValues) {
    val columns = if (settings.grid) settings.columns else 1
    val gap = if (columns == 3) 8.dp else 10.dp
    LazyVerticalGrid(
        GridCells.Fixed(columns), Modifier.fillMaxSize(), contentPadding = room,
        horizontalArrangement = Arrangement.spacedBy(gap), verticalArrangement = Arrangement.spacedBy(if (settings.grid) gap else 0.dp),
    ) {
        item(span = fullWidth, contentType = "head") {
            Column {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    PageTitle(stringResource(R.string.tab_library), Modifier.weight(1f))
                    Segments(listOf(true, false), settings.grid, Modifier.width(104.dp), { grid -> model.set { it.copy(grid = grid) } }) { grid, ink ->
                        Icon(if (grid) Icons.Grid else Icons.List, stringResource(if (grid) R.string.view_grid else R.string.view_list), Modifier.size(20.dp), ink)
                    }
                }
                Row(Modifier.padding(top = 8.dp).horizontalScroll(rememberScrollState()), Arrangement.spacedBy(8.dp)) {
                    Chip(stringResource(R.string.filter_all), state.choice.category == null) { model.choose { it.copy(category = null) } }
                    Category.entries.forEach { c -> Chip(categoryName(c), state.choice.category == c) { model.choose { it.copy(category = c) } } }
                }
                UpdateCard(Modifier.padding(top = 10.dp))
            }
        }
        if (state.reading.isNotEmpty()) {
            item(span = fullWidth, contentType = "reading") {
                Column(Modifier.padding(top = 2.dp), Arrangement.spacedBy(10.dp)) {
                    Text(stringResource(R.string.continue_reading), color = Folio.text, style = Type.medium)
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        items(state.reading, key = { it.path }) { ReadingCard(it, state.records[it.key], model.thumbnails, actions) }
                    }
                }
            }
        }
        item(span = fullWidth, contentType = "order") {
            Row(horizontalArrangement = Arrangement.SpaceBetween) {
                SortChip(settings.sort) { sort -> model.set { it.copy(sort = sort) } }
                if (settings.grid) {
                    TextSegments(cardSizes, settings.columns, Modifier.width(146.dp)) { n -> model.set { it.copy(columns = n) } }
                }
            }
        }
        when {
            state.loading -> items(6, contentType = { "skeleton" }) { Skeleton(settings.grid, columns) }
            state.files.isEmpty() -> nothing(R.string.empty_title, R.string.empty_detail)
            settings.grid -> items(state.files, key = { it.path }, contentType = { "card" }) { file ->
                FileCard(file, state.records[file.key], model.thumbnails, columns, actions, Modifier.animateItem())
            }
            else -> items(state.files, key = { it.path }, contentType = { "row" }) { file ->
                FileRow(file, state.records[file.key], model.thumbnails, actions, Modifier.animateItem())
            }
        }
    }
}

val cardSizes = listOf(3 to "S", 2 to "M", 1 to "L")

private fun LazyGridScope.nothing(title: Int, detail: Int) = item(span = fullWidth) {
    Message(Icons.File, stringResource(title), stringResource(detail), Modifier.height(360.dp))
}

@Composable
private fun FavouritesPage(state: LibraryState, model: LibraryModel, actions: FileActions, room: PaddingValues) =
    LazyVerticalGrid(GridCells.Fixed(1), Modifier.fillMaxSize(), contentPadding = room) {
        item { PageTitle(stringResource(R.string.tab_favourites), Modifier.padding(bottom = 8.dp)) }
        if (state.files.isEmpty()) {
            if (!state.loading) nothing(R.string.empty_favourites_title, R.string.empty_favourites)
        } else {
            val first = state.files.first()
            item(key = first.path) { FileCard(first, state.records[first.key], model.thumbnails, 1, actions, Modifier.padding(bottom = 12.dp)) }
            items(state.files.drop(1), key = { it.path }) { FileRow(it, state.records[it.key], model.thumbnails, actions, Modifier.animateItem()) }
        }
    }

@Composable
private fun Welcome(onAccess: () -> Unit, room: PaddingValues) = Column(
    Modifier.fillMaxSize().padding(room).padding(horizontal = 4.dp), Arrangement.Bottom,
) {
    Text(stringResource(R.string.access_title), color = Folio.text, style = Type.title)
    Text(stringResource(R.string.access_detail), Modifier.padding(top = 12.dp), Folio.textDim, style = Type.body, fontSize = 16.sp, lineHeight = 24.sp)
    Row(
        Modifier.padding(vertical = 18.dp).fillMaxWidth().glass(RoundedCornerShape(20.dp)).padding(16.dp),
        Arrangement.spacedBy(12.dp), Alignment.CenterVertically,
    ) {
        Icon(Icons.Lock, null, Modifier.size(24.dp), Folio.accentText)
        Text(stringResource(R.string.access_private), color = Folio.text, style = Type.body)
    }
    MainButton(stringResource(R.string.access_button), Modifier.fillMaxWidth(), onClick = onAccess)
}

@Composable
fun categoryName(c: Category) = when (c) {
    Category.PDF -> "PDF"
    Category.WORD -> "Word"
    Category.SHEET -> "Excel"
    Category.SLIDES -> stringResource(R.string.filter_slides)
    Category.OTHER -> stringResource(R.string.filter_other)
}

@Composable
private fun SortChip(sort: Sort, onSort: (Sort) -> Unit) = Box {
    var open by remember { mutableStateOf(false) }
    val names = mapOf(Sort.DATE to R.string.sort_date, Sort.NAME to R.string.sort_name, Sort.SIZE to R.string.sort_size, Sort.TYPE to R.string.sort_type)
    Chip(stringResource(names.getValue(sort)), false, Icons.Sort) { open = true }
    DropdownMenu(open, { open = false }, shape = RoundedCornerShape(20.dp), containerColor = Folio.sheet) {
        names.forEach { (by, name) ->
            DropdownMenuItem(
                { Text(stringResource(name), Modifier.width(150.dp), Folio.text, style = Type.body) }, { onSort(by); open = false },
                trailingIcon = { if (by == sort) Icon(Icons.Check, null, Modifier.size(20.dp), Folio.accentText) },
            )
        }
    }
}

@Composable
fun sizeText(bytes: Long): String = Formatter.formatShortFileSize(LocalContext.current, bytes)

/** «сегодня, 14:20», «вчера, 23:48», then the date. */
@Composable
fun dateText(time: Long): String {
    val context = LocalContext.current
    return remember(time) {
        val day = if (System.currentTimeMillis() - time < 7 * DateUtils.DAY_IN_MILLIS) {
            DateUtils.getRelativeTimeSpanString(time, System.currentTimeMillis(), DateUtils.DAY_IN_MILLIS).toString().lowercase()
        } else {
            DateUtils.formatDateTime(context, time, DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_ABBREV_MONTH)
        }
        if (DateUtils.isToday(time) || DateUtils.isToday(time + DateUtils.DAY_IN_MILLIS)) "$day, ${DateFormat.getTimeFormat(context).format(time)}" else day
    }
}

val CardInk = Color.White

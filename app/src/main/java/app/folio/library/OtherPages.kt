package app.folio.library

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.folio.R
import app.folio.data.Look
import app.folio.data.Settings
import app.folio.ui.Accent
import app.folio.ui.Field
import app.folio.ui.FieldBox
import app.folio.ui.Folio
import app.folio.ui.IconButton
import app.folio.ui.Icons
import app.folio.ui.Message
import app.folio.ui.Tag
import app.folio.ui.TextSegments
import app.folio.ui.Type
import app.folio.ui.glass
import app.folio.ui.panel
import app.folio.update.UpdateSettings
import dev.chrisbanes.haze.HazeState

@Composable
fun FoldersPage(state: LibraryState, model: LibraryModel, actions: FileActions, room: PaddingValues) = LazyColumn(Modifier.fillMaxSize(), contentPadding = room) {
    item {
        PageTitle(stringResource(R.string.tab_folders))
        val crumbs = withParents(state.choice.folder).sortedBy { it.length }
        Row(Modifier.padding(top = 4.dp).horizontalScroll(rememberScrollState()), verticalAlignment = Alignment.CenterVertically) {
            crumbs.forEachIndexed { i, path ->
                val last = i == crumbs.lastIndex
                if (i > 0) Icon(Icons.Right, null, Modifier.size(16.dp), Folio.textDim)
                Box(Modifier.height(48.dp).clickable { model.choose { it.copy(folder = path, open = withParents(path)) } }.padding(horizontal = 6.dp), contentAlignment = Alignment.Center) {
                    Text(if (path == ROOT) stringResource(R.string.storage) else path.substringAfterLast('/'), color = if (last) Folio.text else Folio.textDim, style = Type.body)
                }
            }
        }
        Row(Modifier.padding(top = 6.dp, bottom = 16.dp), Arrangement.spacedBy(8.dp)) {
            Place(Icons.Download, stringResource(R.string.place_downloads), Modifier.weight(1f)) { model.showFolder("$ROOT/Download") }
            Place(Icons.File, stringResource(R.string.place_documents), Modifier.weight(1f)) { model.showFolder("$ROOT/Documents") }
            state.telegram?.let { path -> Place(Icons.Telegram, "Telegram", Modifier.weight(1f)) { model.showFolder(path) } }
        }
    }
    items(state.tree, key = { it.path }, contentType = { it.file == null }) { row ->
        val indent = Modifier.padding(start = (row.depth * 22).dp).animateItem()
        val file = row.file
        if (file != null) {
            Row(
                indent.fillMaxWidth().heightIn(min = 56.dp).clip(RoundedCornerShape(16.dp)).clickable { actions.open(file) }.padding(start = 26.dp),
                Arrangement.spacedBy(10.dp), Alignment.CenterVertically,
            ) {
                Tag(file.name, Modifier.widthIn(min = 44.dp))
                Column(Modifier.weight(1f)) {
                    Text(file.name, color = Folio.text, style = Type.body, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text("${dateText(file.modified)} · ${sizeText(file.size)}", color = Folio.textDim, style = Type.small, maxLines = 1)
                }
                IconButton(Icons.More, stringResource(R.string.menu), tint = Folio.textDim, small = true) { actions.menu(file) }
            }
        } else {
            val open = row.path in state.choice.open
            val turn by animateFloatAsState(if (open) 90f else 0f)
            Row(
                indent.fillMaxWidth().height(52.dp).clip(RoundedCornerShape(16.dp))
                    .background(if (row.path == state.choice.folder) Folio.accentSoft else Color.Transparent)
                    .clickable {
                        model.choose {
                            if (open) it.copy(folder = row.path.substringBeforeLast('/'), open = it.open - row.path) else it.copy(folder = row.path, open = it.open + row.path)
                        }
                    }.padding(start = 6.dp, end = 12.dp),
                Arrangement.spacedBy(8.dp), Alignment.CenterVertically,
            ) {
                Icon(Icons.Right, null, Modifier.size(20.dp).rotate(turn), Folio.textDim)
                Icon(Icons.Folder, null, Modifier.size(24.dp), Folio.text)
                Text(row.name, Modifier.weight(1f), Folio.text, style = Type.body, fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(row.count.toString(), color = Folio.textDim, style = Type.small)
            }
        }
    }
}

@Composable
private fun Place(icon: ImageVector, name: String, modifier: Modifier, onClick: () -> Unit) = Column(
    modifier.height(92.dp).panel().clickable(onClick = onClick).padding(12.dp), Arrangement.SpaceBetween,
) {
    Icon(icon, null, Modifier.size(24.dp), Folio.text)
    Text(name, color = Folio.text, style = Type.body, maxLines = 1)
}

@Composable
fun SearchPage(state: LibraryState, settings: Settings, model: LibraryModel, actions: FileActions, room: PaddingValues) {
    val query = state.choice.query.trim()
    LazyColumn(Modifier.fillMaxSize(), contentPadding = room) {
        when {
            query.isEmpty() -> {
                item {
                    PageTitle(stringResource(R.string.search))
                    Text(stringResource(R.string.search_detail), Modifier.padding(top = 4.dp, bottom = 20.dp), Folio.textDim, style = Type.body)
                    if (settings.searches.isNotEmpty()) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(stringResource(R.string.search_recent), Modifier.weight(1f), Folio.text, style = Type.medium)
                            Box(Modifier.height(48.dp).clickable { model.set { it.copy(searches = emptyList()) } }.padding(horizontal = 4.dp), contentAlignment = Alignment.Center) {
                                Text(stringResource(R.string.search_clear), color = Folio.accentText, style = Type.body)
                            }
                        }
                    }
                }
                items(settings.searches) { past ->
                    Row(
                        Modifier.fillMaxWidth().height(52.dp).clip(RoundedCornerShape(16.dp)).clickable { model.choose { it.copy(query = past) } },
                        Arrangement.spacedBy(12.dp), Alignment.CenterVertically,
                    ) {
                        Icon(Icons.Clock, null, Modifier.size(20.dp), Folio.textDim)
                        Text(past, Modifier.weight(1f), Folio.text, style = Type.body, fontSize = 16.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        IconButton(Icons.Close, stringResource(R.string.search_forget), tint = Folio.textDim, small = true) { model.set { it.copy(searches = it.searches - past) } }
                    }
                }
            }
            state.files.isEmpty() -> item {
                Message(Icons.Search, stringResource(R.string.search_none, query), stringResource(R.string.search_none_detail), Modifier.height(420.dp))
            }
            else -> {
                item {
                    Box(Modifier.heightIn(min = 48.dp), contentAlignment = Alignment.CenterStart) {
                        Text(pluralStringResource(R.plurals.search_found, state.files.size, state.files.size), color = Folio.text, style = Type.large)
                    }
                }
                items(state.files, key = { it.path }) { FileRow(it, state.records[it.key], model.thumbnails, actions) }
            }
        }
    }
}

@Composable
fun SearchBar(query: String, model: LibraryModel, haze: HazeState, modifier: Modifier) {
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { focus.requestFocus() }
    Row(modifier.imePadding().fillMaxWidth().glass(RoundedCornerShape(26.dp), haze).padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
        FieldBox(Modifier.weight(1f)) {
            Icon(Icons.Search, null, Modifier.size(20.dp), Folio.textDim)
            Field(query, stringResource(R.string.search_hint), Modifier.weight(1f).focusRequester(focus), { model.remember(query) }) { q -> model.choose { it.copy(query = q) } }
        }
        IconButton(Icons.Close, stringResource(R.string.close)) { model.choose { if (it.query.isEmpty()) Choice() else it.copy(query = "") } }
    }
}

@Composable
fun SettingsPage(settings: Settings, access: Boolean, model: LibraryModel, onAccess: () -> Unit, room: PaddingValues) = Column(
    Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(room),
) {
    PageTitle(stringResource(R.string.tab_settings))
    Section(R.string.settings_look)
    Column(Modifier.fillMaxWidth().panel().padding(horizontal = 14.dp, vertical = 10.dp)) {
        val looks = listOf(Look.DARK to stringResource(R.string.look_dark), Look.LIGHT to stringResource(R.string.look_light), Look.SYSTEM to stringResource(R.string.look_system))
        TextSegments(looks, settings.look) { look -> model.set { it.copy(look = look) } }
        Row(Modifier.padding(top = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(stringResource(R.string.settings_accent), color = Folio.text, style = Type.body)
                Text(stringResource(settings.accent.title), color = Folio.textDim, style = Type.small)
            }
            Accent.entries.forEach { accent ->
                Box(Modifier.size(42.dp, 48.dp).clickable { model.set { it.copy(accent = accent) } }, contentAlignment = Alignment.Center) {
                    Box(Modifier.size(30.dp).clip(RoundedCornerShape(11.dp)).background(accent.color), contentAlignment = Alignment.Center) {
                        if (accent == settings.accent) Icon(Icons.Check, stringResource(accent.title), Modifier.size(20.dp), Folio.onAccent)
                    }
                }
            }
        }
    }
    Section(R.string.tab_library)
    Column(Modifier.fillMaxWidth().panel().padding(horizontal = 14.dp, vertical = 6.dp)) {
        Setting(stringResource(R.string.settings_view)) {
            TextSegments(listOf(true to stringResource(R.string.view_grid), false to stringResource(R.string.view_list)), settings.grid, Modifier.width(176.dp)) { grid -> model.set { it.copy(grid = grid) } }
        }
        Setting(stringResource(R.string.settings_cards)) {
            TextSegments(cardSizes, settings.columns, Modifier.width(176.dp)) { n -> model.set { it.copy(columns = n) } }
        }
    }
    Section(R.string.place_documents)
    Column(Modifier.fillMaxWidth().panel().padding(horizontal = 14.dp, vertical = 6.dp)) {
        Setting(stringResource(R.string.settings_night), stringResource(R.string.settings_night_detail)) {
            Toggle(settings.night) { on -> model.set { it.copy(night = on) } }
        }
    }
    Section(R.string.settings_engine)
    Column(Modifier.fillMaxWidth().panel().padding(horizontal = 14.dp, vertical = 12.dp), Arrangement.spacedBy(10.dp)) {
        TextSegments(listOf(false to stringResource(R.string.engine_fast), true to stringResource(R.string.engine_exact)), settings.exact) { on -> model.set { it.copy(exact = on) } }
        Text(stringResource(if (settings.exact) R.string.engine_exact_detail else R.string.engine_fast_detail), color = Folio.textDim, style = Type.small)
    }
    Section(R.string.tab_files)
    Column(Modifier.fillMaxWidth().panel().clickable(onClick = onAccess).padding(horizontal = 14.dp, vertical = 6.dp)) {
        Setting(stringResource(R.string.settings_access), stringResource(if (access) R.string.access_given else R.string.access_missing)) {
            Icon(Icons.Right, null, Modifier.size(20.dp), Folio.textDim)
        }
    }
    UpdateSettings()
    Section(R.string.settings_licenses)
    Text(stringResource(R.string.settings_licenses_detail), color = Folio.textDim, style = Type.small, fontSize = 13.sp, lineHeight = 18.sp)
}

@Composable
internal fun Section(title: Int) = Text(stringResource(title), Modifier.padding(top = 18.dp, bottom = 8.dp), Folio.text, style = Type.medium)

@Composable
internal fun Setting(title: String, detail: String? = null, control: @Composable () -> Unit) = Row(
    Modifier.fillMaxWidth().heightIn(min = 56.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically,
) {
    Column(Modifier.weight(1f)) {
        Text(title, color = Folio.text, style = Type.body)
        if (detail != null) Text(detail, color = Folio.textDim, style = Type.small)
    }
    control()
}

@Composable
internal fun Toggle(on: Boolean, onChange: (Boolean) -> Unit) = Switch(
    on, onChange,
    colors = SwitchDefaults.colors(
        checkedTrackColor = Folio.accent, checkedThumbColor = Folio.onAccent, uncheckedTrackColor = Folio.surfaceStrong,
        uncheckedThumbColor = Folio.textDim, uncheckedBorderColor = Folio.line,
    ),
)

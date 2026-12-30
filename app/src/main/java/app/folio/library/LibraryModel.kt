package app.folio.library

import android.app.Application
import android.os.Environment
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import app.folio.data.Category
import app.folio.data.DocFile
import app.folio.data.FileIndex
import app.folio.data.FileRecord
import app.folio.data.Settings
import app.folio.data.SettingsStore
import app.folio.data.Sort
import app.folio.data.Store
import app.folio.data.Thumbnails
import app.folio.data.recordKey
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

enum class Tab { LIBRARY, FOLDERS, FAVOURITES, SETTINGS, SEARCH }

/** [folder] is the one the path at the top names; [open] are the unfolded ones. */
data class Choice(
    val tab: Tab = Tab.LIBRARY, val query: String = "", val category: Category? = null,
    val folder: String = ROOT, val open: Set<String> = setOf(ROOT),
)

const val ROOT = "/storage/emulated/0"

/** One line of the folder tree: a folder, or a file in an unfolded folder. */
data class TreeRow(val path: String, val name: String, val depth: Int, val count: Int, val file: DocFile? = null)

data class LibraryState(
    val access: Boolean = true,
    val loading: Boolean = true,
    val choice: Choice = Choice(),
    val settings: Settings? = null,
    /** What the current tab shows. */
    val files: List<DocFile> = emptyList(),
    val tree: List<TreeRow> = emptyList(),
    val telegram: String? = null,
    val reading: List<DocFile> = emptyList(),
    val records: Map<String, FileRecord> = emptyMap(),
)

class LibraryModel(app: Application) : AndroidViewModel(app) {
    private val index = FileIndex(app)
    private val records = Store.get(app).records()
    private val settings = SettingsStore(app)
    val thumbnails = Thumbnails(app)

    private data class Found(val access: Boolean, val files: List<DocFile>?)

    private val found = MutableStateFlow(Found(Environment.isExternalStorageManager(), null))
    private val choice = MutableStateFlow(Choice())
    private var loading: Job? = null

    val state = combine(found, choice, settings.flow, records.all()) { found, choice, settings, records ->
        build(found, choice, settings, records.associateBy { it.key })
    }.flowOn(Dispatchers.Default).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), LibraryState(found.value.access))

    fun refresh() {
        val access = Environment.isExternalStorageManager()
        found.update { it.copy(access = access) }
        if (access && loading?.isActive != true) loading = viewModelScope.launch { found.value = Found(true, index.load()) }
    }

    /** The search field reads this: [state] comes back too late for fast typing and would lose letters. */
    var typed by mutableStateOf("")
        private set

    fun choose(change: (Choice) -> Choice) {
        choice.update(change)
        typed = choice.value.query
    }

    fun showFolder(path: String) = choose { Choice(Tab.FOLDERS, folder = path, open = withParents(path)) }

    fun set(change: (Settings) -> Settings) {
        val now = state.value.settings ?: return
        viewModelScope.launch { settings.save(change(now)) }
    }

    fun remember(query: String) {
        if (query.isNotBlank()) set { s -> s.copy(searches = (listOf(query.trim()) + s.searches).distinct().take(8)) }
    }

    fun star(file: DocFile) = viewModelScope.launch { records.update(file.key) { it.copy(favourite = !it.favourite) } }

    fun trash(file: DocFile, failed: () -> Unit) = viewModelScope.launch {
        if (index.trash(file)) found.update { f -> f.copy(files = f.files?.filter { it.path != file.path }) } else failed()
    }

    fun rename(file: DocFile, name: String, failed: () -> Unit) = viewModelScope.launch {
        if (!index.rename(file, name)) return@launch failed()
        records.get(file.key)?.let { records.put(it.copy(key = recordKey(name, file.size))) }
        found.value = Found(true, index.load())
    }

    private fun build(found: Found, choice: Choice, settings: Settings, records: Map<String, FileRecord>): LibraryState {
        val all = found.files.orEmpty()
        val query = choice.query.trim()
        val shown = when (choice.tab) {
            Tab.LIBRARY -> all.filter { choice.category == null || it.format.category == choice.category }
            Tab.FAVOURITES -> all.filter { records[it.key]?.favourite == true }
            Tab.SEARCH -> if (query.isEmpty()) emptyList() else all.filter { it.name.contains(query, ignoreCase = true) }
            else -> emptyList()
        }.sortedWith(order(settings.sort))
        return LibraryState(
            access = found.access,
            loading = found.files == null,
            choice = choice,
            settings = settings,
            files = shown,
            tree = if (choice.tab == Tab.FOLDERS) tree(all, choice.open, settings.sort) else emptyList(),
            telegram = all.map { it.folder }.firstOrNull { "Telegram" in it }?.let { it.substringBefore("Telegram") + "Telegram" },
            reading = if (choice.tab != Tab.LIBRARY || choice.category != null) emptyList() else {
                all.filter { (records[it.key]?.openedAt ?: 0) > 0 }.distinctBy { it.key }
                    .sortedByDescending { records.getValue(it.key).openedAt }.take(10)
            },
            records = records,
        )
    }

    private fun order(sort: Sort): Comparator<DocFile> = when (sort) {
        Sort.DATE -> compareByDescending { it.modified }
        Sort.NAME -> compareBy(String.CASE_INSENSITIVE_ORDER) { it.name }
        Sort.SIZE -> compareByDescending { it.size }
        Sort.TYPE -> compareBy<DocFile> { it.format.category }.thenByDescending { it.modified }
    }

    private fun tree(all: List<DocFile>, open: Set<String>, sort: Sort): List<TreeRow> {
        val counts = HashMap<String, Int>()
        val children = HashMap<String, MutableSet<String>>()
        for (file in all) {
            var path = file.folder
            while (path.startsWith(ROOT)) {
                counts.merge(path, 1, Int::plus)
                if (path == ROOT) break
                val parent = path.substringBeforeLast('/')
                children.getOrPut(parent) { sortedSetOf(String.CASE_INSENSITIVE_ORDER) }.add(path)
                path = parent
            }
        }
        val files = all.groupBy { it.folder }
        return buildList {
            fun walk(path: String, depth: Int) {
                for (child in children[path].orEmpty()) {
                    add(TreeRow(child, child.substringAfterLast('/'), depth, counts[child] ?: 0))
                    if (child in open) walk(child, depth + 1)
                }
                files[path].orEmpty().sortedWith(order(sort)).forEach { add(TreeRow(it.path, it.name, depth, 0, it)) }
            }
            walk(ROOT, 0)
        }
    }
}

/** The folder and everything above it, which must be unfolded for it to show. */
fun withParents(path: String): Set<String> =
    generateSequence(path) { it.substringBeforeLast('/', "").takeIf { p -> p.startsWith(ROOT) } }.toSet() + ROOT

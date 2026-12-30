package app.folio.library

import android.app.Application
import android.os.Environment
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
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

enum class Tab { FILES, FOLDERS, FAVOURITES, SETTINGS }

data class Choice(val tab: Tab = Tab.FILES, val query: String = "", val category: Category? = null, val folder: String? = null)

data class FolderRow(val path: String, val count: Int)

data class LibraryState(
    val access: Boolean = true,
    val loading: Boolean = true,
    val choice: Choice = Choice(),
    val settings: Settings = Settings(),
    val files: List<DocFile> = emptyList(),
    val folders: List<FolderRow> = emptyList(),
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
        if (!access || loading?.isActive == true) return
        loading = viewModelScope.launch {
            val files = index.load()
            found.value = Found(true, files)
        }
    }

    fun choose(change: (Choice) -> Choice) = choice.update(change)

    fun star(file: DocFile) = viewModelScope.launch { records.update(file.key) { it.copy(favourite = !it.favourite) } }

    fun setNight(on: Boolean) = viewModelScope.launch { settings.setNight(on) }
    fun setColumns(n: Int) = viewModelScope.launch { settings.setColumns(n) }
    fun setSort(by: Sort) = viewModelScope.launch { settings.setSort(by) }

    fun delete(file: DocFile, failed: () -> Unit) = viewModelScope.launch {
        if (index.delete(file)) found.update { f -> f.copy(files = f.files?.filter { it.path != file.path }) } else failed()
    }

    private fun build(found: Found, choice: Choice, settings: Settings, records: Map<String, FileRecord>): LibraryState {
        val all = found.files.orEmpty()
        val shown = all.filter { file ->
            (choice.query.isBlank() || file.name.contains(choice.query.trim(), ignoreCase = true)) &&
                (choice.category == null || file.format.category == choice.category) &&
                (choice.tab != Tab.FAVOURITES || records[file.key]?.favourite == true) &&
                (choice.tab != Tab.FOLDERS || choice.folder == null || file.folder == choice.folder)
        }.sortedWith(
            when (settings.sort) {
                Sort.DATE -> compareByDescending { it.modified }
                Sort.NAME -> compareBy(String.CASE_INSENSITIVE_ORDER) { it.name }
                Sort.SIZE -> compareByDescending { it.size }
            },
        )
        val plain = choice.tab == Tab.FILES && choice.query.isBlank() && choice.category == null
        return LibraryState(
            access = found.access,
            loading = found.files == null,
            choice = choice,
            settings = settings,
            files = shown,
            folders = if (choice.tab != Tab.FOLDERS) emptyList() else {
                all.groupingBy { it.folder }.eachCount().map { FolderRow(it.key, it.value) }.sortedByDescending { it.count }
            },
            reading = if (!plain) emptyList() else {
                all.filter { (records[it.key]?.openedAt ?: 0) > 0 }.distinctBy { it.key }
                    .sortedByDescending { records.getValue(it.key).openedAt }.take(10)
            },
            records = records,
        )
    }
}

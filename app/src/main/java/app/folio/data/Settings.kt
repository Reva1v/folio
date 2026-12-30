package app.folio.data

import android.content.Context
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import app.folio.ui.Accent
import kotlinx.coroutines.flow.map

private val Context.dataStore by preferencesDataStore("settings")

enum class Sort { DATE, NAME, SIZE, TYPE }
enum class Look { DARK, LIGHT, SYSTEM }

data class Settings(
    val look: Look = Look.DARK, val accent: Accent = Accent.AMBER, val night: Boolean = false,
    val grid: Boolean = true, val columns: Int = 2, val sort: Sort = Sort.DATE, val searches: List<String> = emptyList(),
    val exact: Boolean = false,
)

class SettingsStore(context: Context) {
    private val store = context.applicationContext.dataStore

    val flow = store.data.map { p ->
        Settings(
            p.pick(LOOK, Look.DARK), p.pick(ACCENT, Accent.AMBER), p[NIGHT] ?: false, p[GRID] ?: true, p[COLUMNS] ?: 2,
            p.pick(SORT, Sort.DATE), p[SEARCHES].orEmpty().split('\n').filter { it.isNotBlank() }, p[EXACT] ?: false,
        )
    }

    suspend fun save(settings: Settings) {
        store.edit {
            it[LOOK] = settings.look.name
            it[ACCENT] = settings.accent.name
            it[NIGHT] = settings.night
            it[GRID] = settings.grid
            it[COLUMNS] = settings.columns
            it[SORT] = settings.sort.name
            it[EXACT] = settings.exact
            it[SEARCHES] = settings.searches.joinToString("\n")
        }
    }

    suspend fun setNight(on: Boolean) { store.edit { it[NIGHT] = on } }

    private inline fun <reified T : Enum<T>> Preferences.pick(key: Preferences.Key<String>, default: T): T =
        enumValues<T>().find { it.name == this[key] } ?: default

    private companion object {
        val LOOK = stringPreferencesKey("look")
        val ACCENT = stringPreferencesKey("accent")
        val NIGHT = booleanPreferencesKey("night")
        val GRID = booleanPreferencesKey("grid")
        val COLUMNS = intPreferencesKey("columns")
        val SORT = stringPreferencesKey("sort")
        val EXACT = booleanPreferencesKey("exact")
        val SEARCHES = stringPreferencesKey("searches")
    }
}

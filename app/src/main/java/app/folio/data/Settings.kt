package app.folio.data

import android.content.Context
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.map

private val Context.dataStore by preferencesDataStore("settings")

enum class Sort { DATE, NAME, SIZE }

/** [columns] is the grid's column count; 0 shows a list. */
data class Settings(val night: Boolean = false, val columns: Int = 2, val sort: Sort = Sort.DATE)

class SettingsStore(context: Context) {
    private val store = context.applicationContext.dataStore
    private val night = booleanPreferencesKey("night")
    private val columns = intPreferencesKey("columns")
    private val sort = stringPreferencesKey("sort")

    val flow = store.data.map { p ->
        Settings(p[night] ?: false, p[columns] ?: 2, Sort.entries.find { it.name == p[sort] } ?: Sort.DATE)
    }

    suspend fun setNight(on: Boolean) { store.edit { it[night] = on } }
    suspend fun setColumns(n: Int) { store.edit { it[columns] = n } }
    suspend fun setSort(by: Sort) { store.edit { it[sort] = by.name } }
}

package dev.sagor.mika.fmradio

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

private val Context.fmRadioPresetDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "fm_radio_presets"
)

/**
 * Isolated storage interface for Hardware FM Radio presets.
 * Completely separate from internet radio station storage.
 */
interface FmPresetStorage {
    val presets: Flow<List<FmPreset>>
    suspend fun savePreset(preset: FmPreset)
    suspend fun deletePreset(id: String)
}

class DataStoreFmPresetStore(
    context: Context
) : FmPresetStorage {

    private val dataStore = context.applicationContext.fmRadioPresetDataStore
    private val json = Json { ignoreUnknownKeys = true }

    override val presets: Flow<List<FmPreset>> = dataStore.data.map { prefs ->
        val raw = prefs[KEY_PRESETS].orEmpty()
        if (raw.isBlank()) {
            emptyList()
        } else {
            runCatching { json.decodeFromString<List<FmPreset>>(raw) }
                .getOrDefault(emptyList())
                .sortedBy { it.frequencyKhz }
        }
    }

    override suspend fun savePreset(preset: FmPreset) {
        dataStore.edit { prefs ->
            val current = prefs[KEY_PRESETS]?.let { raw ->
                runCatching { json.decodeFromString<List<FmPreset>>(raw) }.getOrDefault(emptyList())
            }.orEmpty()
            val updated = (current.filterNot { it.id == preset.id || it.frequencyKhz == preset.frequencyKhz } + preset)
                .sortedBy { it.frequencyKhz }
            prefs[KEY_PRESETS] = json.encodeToString(updated)
        }
    }

    override suspend fun deletePreset(id: String) {
        dataStore.edit { prefs ->
            val current = prefs[KEY_PRESETS]?.let { raw ->
                runCatching { json.decodeFromString<List<FmPreset>>(raw) }.getOrDefault(emptyList())
            }.orEmpty()
            val updated = current.filterNot { it.id == id }
            prefs[KEY_PRESETS] = json.encodeToString(updated)
        }
    }

    private companion object {
        val KEY_PRESETS = stringPreferencesKey("saved_fm_presets_json")
    }
}

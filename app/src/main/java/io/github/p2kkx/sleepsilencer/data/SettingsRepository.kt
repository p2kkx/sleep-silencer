package io.github.p2kkx.sleepsilencer.data

import android.content.Context
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext

private val Context.dataStore by preferencesDataStore(name = "settings")

class SettingsRepository(private val context: Context) {
    companion object {
        const val DEFAULT_START_MIN = 10
        const val DEFAULT_STOP_MIN = 120
        const val DEFAULT_INTERVAL_MIN = 5
        const val DEFAULT_VOLUME_STEPS = 1

        private val KEY_START = intPreferencesKey("start_min")
        private val KEY_STOP = intPreferencesKey("stop_min")
        private val KEY_INTERVAL = intPreferencesKey("interval_min")
        private val KEY_STEPS = intPreferencesKey("volume_steps")
        private val KEY_BLACKOUT = booleanPreferencesKey("silent_blackout")
    }

    suspend fun getStartMinutes(): Int = withContext(Dispatchers.IO) {
        context.dataStore.data.map { it[KEY_START] ?: DEFAULT_START_MIN }.first()
    }

    suspend fun getStopMinutes(): Int = withContext(Dispatchers.IO) {
        context.dataStore.data.map { it[KEY_STOP] ?: DEFAULT_STOP_MIN }.first()
    }

    suspend fun getIntervalMinutes(): Int = withContext(Dispatchers.IO) {
        context.dataStore.data.map { it[KEY_INTERVAL] ?: DEFAULT_INTERVAL_MIN }.first()
    }

    suspend fun setStartMinutes(v: Int) = withContext(Dispatchers.IO) {
        context.dataStore.edit { it[KEY_START] = v.coerceAtLeast(1) }
    }

    suspend fun setStopMinutes(v: Int) = withContext(Dispatchers.IO) {
        context.dataStore.edit { it[KEY_STOP] = v.coerceAtLeast(1) }
    }

    suspend fun setIntervalMinutes(v: Int) = withContext(Dispatchers.IO) {
        context.dataStore.edit { it[KEY_INTERVAL] = v.coerceAtLeast(1) }
    }

    suspend fun getVolumeSteps(): Int = withContext(Dispatchers.IO) {
        context.dataStore.data.map { it[KEY_STEPS] ?: DEFAULT_VOLUME_STEPS }.first()
    }

    suspend fun setVolumeSteps(v: Int) = withContext(Dispatchers.IO) {
        context.dataStore.edit { it[KEY_STEPS] = v.coerceAtLeast(1) }
    }

    suspend fun getBlackout(): Boolean = withContext(Dispatchers.IO) {
        context.dataStore.data.map { it[KEY_BLACKOUT] ?: false }.first()
    }

    suspend fun setBlackout(v: Boolean) = withContext(Dispatchers.IO) {
        context.dataStore.edit { it[KEY_BLACKOUT] = v }
    }
}

package com.dinsplayer.app.data

import android.content.Context
import androidx.datastore.core.handlers.ReplaceFileCorruptionHandler
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import androidx.datastore.preferences.preferencesDataStore

val Context.settingsDataStore by preferencesDataStore(
    name = "player_settings",
    corruptionHandler = ReplaceFileCorruptionHandler { emptyPreferences() },
)

val KEY_HW_DECODING = booleanPreferencesKey("hw_decoding")
val KEY_BUFFER_SIZE = intPreferencesKey("buffer_size")
val KEY_AUDIO_SYNC = floatPreferencesKey("audio_sync")
val KEY_EPG_URLS   = stringSetPreferencesKey("epg_urls")
val KEY_WALLPAPER_MODE = stringPreferencesKey("wallpaper_mode")
val KEY_WALLPAPER_CUSTOM_URI = stringPreferencesKey("wallpaper_custom_uri")
val KEY_WALLPAPER_CUSTOM_REV = intPreferencesKey("wallpaper_custom_rev")
val KEY_WALLPAPER_SLOT = intPreferencesKey("wallpaper_slot")
val KEY_LIVETV_GRID = booleanPreferencesKey("livetv_grid_view")
val KEY_LOKAL_GRID = booleanPreferencesKey("lokal_grid_view")
val KEY_LOKAL_SORT = intPreferencesKey("lokal_sort_mode")
val KEY_THEME_PRESET = stringPreferencesKey("theme_preset")
val KEY_THEME_CUSTOM_ARGB = intPreferencesKey("theme_custom_argb")
val KEY_APP_LANGUAGE = stringPreferencesKey("app_language")
val KEY_INITIAL_SETUP_DONE = booleanPreferencesKey("initial_setup_done")
val KEY_SEEN_TUTORIAL_TABS = stringSetPreferencesKey("seen_tutorial_tabs")
val KEY_SLEEP_END_EPOCH_MS = longPreferencesKey("sleep_end_epoch_ms")
val KEY_SLEEP_OFF_ACTION = stringPreferencesKey("sleep_off_action")
val KEY_SCHEDULE_ON_RAW = stringPreferencesKey("schedule_on_config")
val KEY_SCHEDULE_OFF_RAW = stringPreferencesKey("schedule_off_config")
val KEY_PROTECTED_PLAYLIST_KEYS = stringSetPreferencesKey("protected_playlist_keys")

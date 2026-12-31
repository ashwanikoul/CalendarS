package com.shiftcal.app.data.local

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.shiftcal.app.domain.model.AppPreferences
import com.shiftcal.app.domain.model.ThemeMode
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import java.time.DayOfWeek

private val Context.shiftCalDataStore: DataStore<Preferences> by preferencesDataStore(name = "shiftcal_prefs")

class PreferencesRepository(private val context: Context) {

    private object Keys {
        val WEEK_START_DAY = intPreferencesKey("week_start_day")
        val VISIBLE_CALENDAR_IDS = stringSetPreferencesKey("visible_calendar_ids")
        val HAS_CUSTOM_VISIBLE_CALENDARS = booleanPreferencesKey("has_custom_visible_calendars")
        val TARGET_SYNC_CALENDAR_ID = longPreferencesKey("target_sync_calendar_id")
        val ONBOARDING_DISMISSED = booleanPreferencesKey("onboarding_dismissed")
        val AUTO_MATCH_CALENDAR_EVENTS = booleanPreferencesKey("auto_match_calendar_events")
        val USE_DYNAMIC_COLOR = booleanPreferencesKey("use_dynamic_color")
        val THEME_MODE = stringPreferencesKey("theme_mode")
        val NAS_SERVER_URL = stringPreferencesKey("nas_server_url")
        val NAS_TAILSCALE_URL = stringPreferencesKey("nas_tailscale_url")
        val NAS_LAST_ROUTE = stringPreferencesKey("nas_last_route")
        val NAS_SYNC_TOKEN = stringPreferencesKey("nas_sync_token")
        val NAS_SERVER_NAME = stringPreferencesKey("nas_server_name")
        val NAS_AUTO_SYNC = booleanPreferencesKey("nas_auto_sync")
        val NAS_LAST_SYNC_AT = longPreferencesKey("nas_last_sync_at")
        val GOOGLE_CALENDAR_SYNC_ENABLED = booleanPreferencesKey("google_calendar_sync_enabled")
        val SYNC_SHIFTS_TO_GOOGLE_CALENDAR = booleanPreferencesKey("sync_shifts_to_google_calendar")
    }

    val preferences: Flow<AppPreferences> = context.shiftCalDataStore.data.map { prefs ->
        val weekStartValue = prefs[Keys.WEEK_START_DAY] ?: DayOfWeek.MONDAY.value
        val weekStart = runCatching { DayOfWeek.of(weekStartValue) }.getOrDefault(DayOfWeek.MONDAY)
        val hasCustomVisible = prefs[Keys.HAS_CUSTOM_VISIBLE_CALENDARS] ?: false
        val visibleIds = if (hasCustomVisible) {
            prefs[Keys.VISIBLE_CALENDAR_IDS]?.mapNotNull { it.toLongOrNull() }?.toSet() ?: emptySet()
        } else {
            null
        }
        val themeMode = prefs[Keys.THEME_MODE]
            ?.let { raw -> runCatching { ThemeMode.valueOf(raw) }.getOrNull() }
            ?: ThemeMode.SYSTEM
        AppPreferences(
            weekStartDay = weekStart,
            visibleCalendarIds = visibleIds,
            targetSyncCalendarId = prefs[Keys.TARGET_SYNC_CALENDAR_ID],
            onboardingDismissed = prefs[Keys.ONBOARDING_DISMISSED] ?: false,
            autoMatchCalendarEvents = prefs[Keys.AUTO_MATCH_CALENDAR_EVENTS] ?: false,
            useDynamicColor = prefs[Keys.USE_DYNAMIC_COLOR] ?: false,
            themeMode = themeMode,
            nasServerUrl = prefs[Keys.NAS_SERVER_URL] ?: "",
            nasTailscaleUrl = prefs[Keys.NAS_TAILSCALE_URL] ?: "",
            nasLastRoute = prefs[Keys.NAS_LAST_ROUTE] ?: "",
            nasSyncToken = prefs[Keys.NAS_SYNC_TOKEN] ?: "",
            nasServerName = prefs[Keys.NAS_SERVER_NAME] ?: "",
            nasAutoSync = prefs[Keys.NAS_AUTO_SYNC] ?: true,
            nasLastSyncAt = prefs[Keys.NAS_LAST_SYNC_AT] ?: 0L,
            googleCalendarSyncEnabled = prefs[Keys.GOOGLE_CALENDAR_SYNC_ENABLED] ?: false,
            syncShiftsToGoogleCalendar = prefs[Keys.SYNC_SHIFTS_TO_GOOGLE_CALENDAR] ?: true,
        )
    }

    suspend fun currentPreferences(): AppPreferences = preferences.first()

    suspend fun setWeekStartDay(day: DayOfWeek) {
        context.shiftCalDataStore.edit { it[Keys.WEEK_START_DAY] = day.value }
    }

    suspend fun setVisibleCalendarIds(ids: Set<Long>) {
        context.shiftCalDataStore.edit {
            it[Keys.HAS_CUSTOM_VISIBLE_CALENDARS] = true
            it[Keys.VISIBLE_CALENDAR_IDS] = ids.map(Long::toString).toSet()
        }
    }

    suspend fun setTargetSyncCalendarId(calendarId: Long?) {
        context.shiftCalDataStore.edit {
            if (calendarId == null) {
                it.remove(Keys.TARGET_SYNC_CALENDAR_ID)
            } else {
                it[Keys.TARGET_SYNC_CALENDAR_ID] = calendarId
            }
        }
    }

    suspend fun setOnboardingDismissed(dismissed: Boolean) {
        context.shiftCalDataStore.edit { it[Keys.ONBOARDING_DISMISSED] = dismissed }
    }

    suspend fun setAutoMatchCalendarEvents(enabled: Boolean) {
        context.shiftCalDataStore.edit { it[Keys.AUTO_MATCH_CALENDAR_EVENTS] = enabled }
    }

    suspend fun setUseDynamicColor(enabled: Boolean) {
        context.shiftCalDataStore.edit { it[Keys.USE_DYNAMIC_COLOR] = enabled }
    }

    suspend fun setThemeMode(mode: ThemeMode) {
        context.shiftCalDataStore.edit { it[Keys.THEME_MODE] = mode.name }
    }

    suspend fun saveNasCredentials(
        lanUrl: String,
        tailscaleUrl: String,
        syncToken: String,
        serverName: String,
        route: String,
    ) {
        context.shiftCalDataStore.edit {
            it[Keys.NAS_SERVER_URL] = lanUrl
            it[Keys.NAS_TAILSCALE_URL] = tailscaleUrl
            it[Keys.NAS_LAST_ROUTE] = route
            it[Keys.NAS_SYNC_TOKEN] = syncToken
            it[Keys.NAS_SERVER_NAME] = serverName
            it[Keys.NAS_LAST_SYNC_AT] = 0L
        }
    }

    suspend fun updateNasUrls(lanUrl: String, tailscaleUrl: String) {
        context.shiftCalDataStore.edit {
            it[Keys.NAS_SERVER_URL] = lanUrl
            it[Keys.NAS_TAILSCALE_URL] = tailscaleUrl
        }
    }

    suspend fun setNasLastRoute(route: String) {
        context.shiftCalDataStore.edit { it[Keys.NAS_LAST_ROUTE] = route }
    }

    suspend fun clearNasCredentials() {
        context.shiftCalDataStore.edit {
            // Keep LAN & Tailscale URLs filled in for convenience when signing back in
            it.remove(Keys.NAS_SYNC_TOKEN)
            it.remove(Keys.NAS_SERVER_NAME)
            it.remove(Keys.NAS_LAST_SYNC_AT)
            it.remove(Keys.NAS_LAST_ROUTE)
        }
    }

    suspend fun setNasAutoSync(enabled: Boolean) {
        context.shiftCalDataStore.edit { it[Keys.NAS_AUTO_SYNC] = enabled }
    }

    suspend fun setNasLastSyncAt(timestampMillis: Long) {
        context.shiftCalDataStore.edit { it[Keys.NAS_LAST_SYNC_AT] = timestampMillis }
    }

    suspend fun setGoogleCalendarSyncEnabled(enabled: Boolean) {
        context.shiftCalDataStore.edit { it[Keys.GOOGLE_CALENDAR_SYNC_ENABLED] = enabled }
    }

    suspend fun setSyncShiftsToGoogleCalendar(enabled: Boolean) {
        context.shiftCalDataStore.edit { it[Keys.SYNC_SHIFTS_TO_GOOGLE_CALENDAR] = enabled }
    }
}

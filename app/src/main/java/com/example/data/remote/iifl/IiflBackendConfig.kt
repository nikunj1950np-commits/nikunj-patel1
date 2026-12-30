package com.example.data.remote.iifl

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.example.BuildConfig
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import java.io.IOException
import java.util.Locale

private val Context.iiflBackendDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "iifl_backend_config"
)

data class IiflBackendSettings(
    val backendBaseUrl: String = "",
    val useIiflFeedWhenConfigured: Boolean = false
)

sealed interface IiflBackendUrlValidation {
    data object Unconfigured : IiflBackendUrlValidation
    data class Valid(val normalizedBaseUrl: String) : IiflBackendUrlValidation
    data class Invalid(val reason: String) : IiflBackendUrlValidation
}

object IiflBackendUrlValidator {
    private val LOCAL_DEBUG_HOSTS = setOf("localhost", "127.0.0.1", "10.0.2.2")
    private val FORBIDDEN_DIRECT_IIFL_HOSTS = setOf(
        "api.iiflcapital.com",
        "ttblaze.iifl.com",
        "developers.iiflcapital.com"
    )

    fun validate(
        rawUrl: String,
        allowDebugLocalHttp: Boolean = BuildConfig.DEBUG
    ): IiflBackendUrlValidation {
        val trimmed = rawUrl.trim()
        if (trimmed.isEmpty() || trimmed.equals("UNSET", ignoreCase = true)) {
            return IiflBackendUrlValidation.Unconfigured
        }

        val parsed = trimmed.toHttpUrlOrNull()
            ?: return IiflBackendUrlValidation.Invalid(
                "Invalid URL format. Enter a valid HTTPS backend base URL (e.g. https://market-proxy.yourdomain.com)."
            )

        if (parsed.username.isNotEmpty() || parsed.password.isNotEmpty()) {
            return IiflBackendUrlValidation.Invalid(
                "Do not embed credentials inside the backend URL."
            )
        }

        if (parsed.encodedQuery != null || parsed.encodedFragment != null) {
            return IiflBackendUrlValidation.Invalid(
                "Backend base URL must not contain query parameters or fragments."
            )
        }

        val hostLower = parsed.host.lowercase(Locale.US)
        if (hostLower in FORBIDDEN_DIRECT_IIFL_HOSTS ||
            hostLower.endsWith(".iifl.com") ||
            hostLower.endsWith(".iiflcapital.com")
        ) {
            return IiflBackendUrlValidation.Invalid(
                "Do not call official IIFL endpoints directly from Android. Point this URL to your own private read-only backend server."
            )
        }

        val schemeLower = parsed.scheme.lowercase(Locale.US)
        val isAllowedScheme = when (schemeLower) {
            "https" -> true
            "http" -> allowDebugLocalHttp && hostLower in LOCAL_DEBUG_HOSTS
            else -> false
        }
        if (!isAllowedScheme) {
            return IiflBackendUrlValidation.Invalid(
                "HTTPS is required for backend connections (cleartext HTTP is blocked except local debug hosts)."
            )
        }

        val canonical = parsed.newBuilder()
            .build()
            .toString()
            .let { if (it.endsWith("/")) it else "$it/" }

        return IiflBackendUrlValidation.Valid(canonical)
    }
}

/**
 * Abstraction for persisting ONLY the non-secret IIFL read-only backend base URL
 * and read-only feed toggle.
 *
 * Security invariant: Never stores IIFL App Key, App Secret, Client Code,
 * checksums, or IIFL access/session tokens on device.
 */
interface IiflBackendSettingsStore {
    val settingsFlow: Flow<IiflBackendSettings>
    suspend fun currentSettings(): IiflBackendSettings
    suspend fun saveSettings(settings: IiflBackendSettings)
    suspend fun clearSettings()
}

class DataStoreIiflBackendSettingsStore(
    context: Context
) : IiflBackendSettingsStore {

    private val appContext = context.applicationContext

    override val settingsFlow: Flow<IiflBackendSettings> = appContext.iiflBackendDataStore.data
        .catch { error ->
            if (error is IOException) {
                emit(emptyPreferences())
            } else {
                throw error
            }
        }
        .map { prefs ->
            IiflBackendSettings(
                backendBaseUrl = prefs[KEY_BACKEND_BASE_URL].orEmpty(),
                useIiflFeedWhenConfigured = prefs[KEY_USE_IIFL_FEED] ?: false
            )
        }

    override suspend fun currentSettings(): IiflBackendSettings = settingsFlow.first()

    override suspend fun saveSettings(settings: IiflBackendSettings) {
        appContext.iiflBackendDataStore.edit { prefs ->
            prefs[KEY_BACKEND_BASE_URL] = settings.backendBaseUrl.trim()
            prefs[KEY_USE_IIFL_FEED] = settings.useIiflFeedWhenConfigured
        }
    }

    override suspend fun clearSettings() {
        appContext.iiflBackendDataStore.edit { prefs ->
            prefs.remove(KEY_BACKEND_BASE_URL)
            prefs.remove(KEY_USE_IIFL_FEED)
        }
    }

    private companion object {
        val KEY_BACKEND_BASE_URL = stringPreferencesKey("iifl_backend_base_url")
        val KEY_USE_IIFL_FEED = booleanPreferencesKey("use_iifl_read_only_feed")
    }
}

class InMemoryIiflBackendSettingsStore(
    initial: IiflBackendSettings = IiflBackendSettings()
) : IiflBackendSettingsStore {
    private val state = MutableStateFlow(initial)
    override val settingsFlow: Flow<IiflBackendSettings> = state
    override suspend fun currentSettings(): IiflBackendSettings = state.value
    override suspend fun saveSettings(settings: IiflBackendSettings) {
        state.value = settings
    }
    override suspend fun clearSettings() {
        state.value = IiflBackendSettings()
    }
}

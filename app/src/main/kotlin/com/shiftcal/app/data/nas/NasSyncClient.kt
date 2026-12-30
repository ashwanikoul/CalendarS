package com.shiftcal.app.data.nas

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

@Serializable
data class NasPairRequest(
    val passphrase: String,
)

@Serializable
data class NasPairResponse(
    val ok: Boolean = false,
    val token: String = "",
    val serverName: String = "CalendarS NAS",
    val version: String = "",
    val serverTime: Long = 0L,
    val error: String? = null,
)

@Serializable
data class NasPresetDto(
    val syncId: String,
    val name: String,
    val shortCode: String,
    val colorArgb: Long,
    val startMinute: Int,
    val endMinute: Int,
    val isAllDay: Boolean = false,
    val isOvernight: Boolean = false,
    val reminderEnabled: Boolean = false,
    val reminderMinutesBefore: Int = 60,
    val sortOrder: Int = 0,
    val updatedAt: Long,
    val deleted: Boolean = false,
)

@Serializable
data class NasSecondaryTagDto(
    val syncId: String,
    val name: String,
    val shortCode: String,
    val colorArgb: Long,
    val updatedAt: Long,
    val deleted: Boolean = false,
)

@Serializable
data class NasAssignmentDto(
    val dateEpochDay: Long,
    val presetSyncId: String? = null,
    val customName: String? = null,
    val customShortCode: String? = null,
    val customColorArgb: Long? = null,
    val customStartMinute: Int? = null,
    val customEndMinute: Int? = null,
    val customIsAllDay: Boolean = false,
    val customIsOvernight: Boolean = false,
    val secondaryTagName: String? = null,
    val secondaryTagCode: String? = null,
    val secondaryTagColorArgb: Long? = null,
    val notes: String = "",
    val reminderEnabled: Boolean? = null,
    val reminderMinutesBefore: Int? = null,
    val updatedAt: Long,
    val deleted: Boolean = false,
)

@Serializable
data class NasEventDto(
    val syncId: String,
    val title: String,
    val description: String = "",
    val location: String = "",
    val startMillis: Long,
    val endMillis: Long,
    val isAllDay: Boolean = false,
    val colorArgb: Long = 0xFF3B82F6L,
    val reminderMinutes: Int? = null,
    val recurrenceRule: String? = null,
    val recurrenceUntilMillis: Long? = null,
    val updatedAt: Long,
    val deleted: Boolean = false,
)

@Serializable
data class NasSyncRequest(
    val deviceId: String = "android",
    val lastSyncAt: Long = 0L,
    val presets: List<NasPresetDto> = emptyList(),
    val secondaryTags: List<NasSecondaryTagDto> = emptyList(),
    val assignments: List<NasAssignmentDto> = emptyList(),
    val events: List<NasEventDto> = emptyList(),
)

@Serializable
data class NasSyncResponse(
    val serverTime: Long = 0L,
    val serverName: String = "CalendarS NAS",
    val presets: List<NasPresetDto> = emptyList(),
    val secondaryTags: List<NasSecondaryTagDto> = emptyList(),
    val assignments: List<NasAssignmentDto> = emptyList(),
    val events: List<NasEventDto> = emptyList(),
    val error: String? = null,
)

class NasAuthException(message: String) : Exception(message)
class NasOfflineException(message: String, cause: Throwable? = null) : Exception(message, cause)

class NasSyncClient {
    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    fun normalizeUrl(raw: String): String {
        val trimmed = raw.trim().trimEnd('/')
        if (trimmed.isEmpty()) return ""
        return if (trimmed.startsWith("http://", ignoreCase = true) ||
            trimmed.startsWith("https://", ignoreCase = true)
        ) {
            trimmed
        } else {
            "http://$trimmed"
        }
    }

    suspend fun pair(rawServerUrl: String, passphrase: String): Result<Pair<String, NasPairResponse>> =
        withContext(Dispatchers.IO) {
            val baseUrl = normalizeUrl(rawServerUrl)
            if (baseUrl.isEmpty()) {
                return@withContext Result.failure(IllegalArgumentException("Enter your NAS server URL"))
            }
            val payload = json.encodeToString(NasPairRequest(passphrase = passphrase.trim()))
            try {
                val (code, body) = postJson("$baseUrl/api/auth/pair", payload, bearerToken = null)
                val parsed = runCatching { json.decodeFromString<NasPairResponse>(body) }.getOrNull()
                when (code) {
                    in 200..299 -> {
                        if (parsed != null && parsed.ok && parsed.token.isNotBlank()) {
                            Result.success(baseUrl to parsed)
                        } else {
                            Result.failure(IOException(parsed?.error ?: "Unexpected NAS response"))
                        }
                    }
                    401 -> Result.failure(NasAuthException(parsed?.error ?: "Incorrect passphrase"))
                    else -> Result.failure(IOException(parsed?.error ?: "NAS error (HTTP $code)"))
                }
            } catch (e: Exception) {
                Result.failure(NasOfflineException("Could not reach NAS at $baseUrl", e))
            }
        }

    suspend fun sync(
        rawServerUrl: String,
        token: String,
        request: NasSyncRequest,
    ): Result<NasSyncResponse> = withContext(Dispatchers.IO) {
        val baseUrl = normalizeUrl(rawServerUrl)
        if (baseUrl.isEmpty() || token.isBlank()) {
            return@withContext Result.failure(NasOfflineException("NAS not configured"))
        }
        val payload = json.encodeToString(request)
        try {
            val (code, body) = postJson("$baseUrl/api/sync", payload, bearerToken = token)
            val parsed = runCatching { json.decodeFromString<NasSyncResponse>(body) }.getOrNull()
            when (code) {
                in 200..299 -> {
                    if (parsed != null) {
                        Result.success(parsed)
                    } else {
                        Result.failure(IOException("Invalid sync response"))
                    }
                }
                401 -> Result.failure(NasAuthException(parsed?.error ?: "Sync token rejected — re-pair in Settings"))
                else -> Result.failure(NasOfflineException(parsed?.error ?: "NAS returned HTTP $code"))
            }
        } catch (e: Exception) {
            Result.failure(NasOfflineException("NAS unreachable (offline mode)", e))
        }
    }

    private fun postJson(
        endpoint: String,
        jsonBody: String,
        bearerToken: String?,
    ): Pair<Int, String> {
        val conn = (URL(endpoint).openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            connectTimeout = 4_500
            readTimeout = 8_000
            doOutput = true
            setRequestProperty("Content-Type", "application/json; charset=utf-8")
            setRequestProperty("Accept", "application/json")
            if (!bearerToken.isNullOrBlank()) {
                setRequestProperty("Authorization", "Bearer $bearerToken")
            }
        }
        return try {
            conn.outputStream.use { os ->
                os.write(jsonBody.toByteArray(Charsets.UTF_8))
            }
            val code = conn.responseCode
            val stream = if (code in 200..299) conn.inputStream else conn.errorStream
            val body = stream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }.orEmpty()
            code to body
        } finally {
            conn.disconnect()
        }
    }
}

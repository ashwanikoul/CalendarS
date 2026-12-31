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

data class NasPairOutcome(
    val normalizedLanUrl: String,
    val normalizedTailscaleUrl: String,
    val route: String,
    val response: NasPairResponse,
)

data class NasSyncOutcome(
    val route: String,
    val response: NasSyncResponse,
)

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

    suspend fun pairWithFallback(
        rawLanUrl: String,
        rawTailscaleUrl: String,
        passphrase: String,
    ): Result<NasPairOutcome> = withContext(Dispatchers.IO) {
        val lanUrl = normalizeUrl(rawLanUrl)
        val tsUrl = normalizeUrl(rawTailscaleUrl)
        val candidates = buildList {
            if (lanUrl.isNotEmpty()) add("LAN" to lanUrl)
            if (tsUrl.isNotEmpty() && !tsUrl.equals(lanUrl, ignoreCase = true)) add("Tailscale" to tsUrl)
        }
        if (candidates.isEmpty()) {
            return@withContext Result.failure(IllegalArgumentException("Enter a LAN or Tailscale NAS URL"))
        }

        val payload = json.encodeToString(NasPairRequest(passphrase = passphrase.trim()))
        var lastErr: Throwable? = null
        candidates.forEachIndexed { idx, (route, baseUrl) ->
            val timeoutMs = if (candidates.size > 1 && idx == 0) 2_500 else 4_500
            try {
                val (code, body) = postJson("$baseUrl/api/auth/pair", payload, bearerToken = null, connectTimeoutMs = timeoutMs)
                val parsed = runCatching { json.decodeFromString<NasPairResponse>(body) }.getOrNull()
                when (code) {
                    in 200..299 -> {
                        if (parsed != null && parsed.ok && parsed.token.isNotBlank()) {
                            return@withContext Result.success(
                                NasPairOutcome(
                                    normalizedLanUrl = lanUrl,
                                    normalizedTailscaleUrl = tsUrl,
                                    route = route,
                                    response = parsed,
                                ),
                            )
                        } else {
                            lastErr = IOException(parsed?.error ?: "Unexpected NAS response ($route)")
                        }
                    }
                    401 -> return@withContext Result.failure(NasAuthException(parsed?.error ?: "Incorrect passphrase"))
                    else -> lastErr = IOException(parsed?.error ?: "NAS error HTTP $code ($route)")
                }
            } catch (e: Exception) {
                lastErr = NasOfflineException("Could not reach NAS via $route ($baseUrl)", e)
            }
        }
        Result.failure(lastErr ?: NasOfflineException("Could not reach NAS"))
    }

    suspend fun syncWithFallback(
        rawLanUrl: String,
        rawTailscaleUrl: String,
        preferredRoute: String,
        token: String,
        request: NasSyncRequest,
    ): Result<NasSyncOutcome> = withContext(Dispatchers.IO) {
        val lanUrl = normalizeUrl(rawLanUrl)
        val tsUrl = normalizeUrl(rawTailscaleUrl)
        if ((lanUrl.isEmpty() && tsUrl.isEmpty()) || token.isBlank()) {
            return@withContext Result.failure(NasOfflineException("NAS not configured"))
        }
        // Always prefer LAN first (fastest when at home), falling back seamlessly to Tailscale
        val candidates = buildList {
            if (lanUrl.isNotEmpty()) add("LAN" to lanUrl)
            if (tsUrl.isNotEmpty() && !tsUrl.equals(lanUrl, ignoreCase = true)) add("Tailscale" to tsUrl)
        }.let { list ->
            // If Tailscale worked last time and both exist, still try LAN quickly (2s) so returning home switches back to LAN
            list
        }

        val payload = json.encodeToString(request)
        var lastErr: Throwable? = null
        candidates.forEachIndexed { idx, (route, baseUrl) ->
            val timeoutMs = if (candidates.size > 1 && idx == 0) 2_200 else 4_500
            try {
                val (code, body) = postJson("$baseUrl/api/sync", payload, bearerToken = token, connectTimeoutMs = timeoutMs)
                val parsed = runCatching { json.decodeFromString<NasSyncResponse>(body) }.getOrNull()
                when (code) {
                    in 200..299 -> {
                        if (parsed != null) {
                            return@withContext Result.success(NasSyncOutcome(route = route, response = parsed))
                        } else {
                            lastErr = IOException("Invalid sync response ($route)")
                        }
                    }
                    401 -> return@withContext Result.failure(
                        NasAuthException(parsed?.error ?: "Sync token rejected — sign in again"),
                    )
                    else -> lastErr = NasOfflineException(parsed?.error ?: "NAS returned HTTP $code ($route)")
                }
            } catch (e: Exception) {
                lastErr = NasOfflineException("NAS unreachable via $route", e)
            }
        }
        Result.failure(lastErr ?: NasOfflineException("NAS unreachable (offline mode)"))
    }

    private fun postJson(
        endpoint: String,
        jsonBody: String,
        bearerToken: String?,
        connectTimeoutMs: Int = 4_500,
    ): Pair<Int, String> {
        val conn = (URL(endpoint).openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            connectTimeout = connectTimeoutMs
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

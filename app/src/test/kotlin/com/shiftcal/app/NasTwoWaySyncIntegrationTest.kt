package com.shiftcal.app

import com.shiftcal.app.data.nas.NasAssignmentDto
import com.shiftcal.app.data.nas.NasEventDto
import com.shiftcal.app.data.nas.NasPresetDto
import com.shiftcal.app.data.nas.NasSecondaryTagDto
import com.shiftcal.app.data.nas.NasSyncClient
import com.shiftcal.app.data.nas.NasSyncRequest
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.File
import java.net.HttpURLConnection
import java.net.ServerSocket
import java.net.URL
import java.nio.file.Files
import java.time.LocalDate

/**
 * Live end-to-end integration test exercising the real Android [NasSyncClient]
 * against the real Python NAS server (`server/app.py` + SQLite) and simulated
 * Web App requests across LAN/Tailscale failover, creates, edits, recurring events,
 * and delete tombstones in both directions.
 */
class NasTwoWaySyncIntegrationTest {

    private lateinit var tempDataDir: File
    private var serverProcess: Process? = null
    private var port: Int = 0
    private lateinit var baseUrl: String
    private val passphrase = "test-sync-passphrase"
    private val client = NasSyncClient()

    @Before
    fun startLiveNasServer() {
        tempDataDir = Files.createTempDirectory("calendars_live_sync_test_").toFile()
        port = ServerSocket(0).use { it.localPort }
        baseUrl = "http://127.0.0.1:$port"

        val repoRoot = locateRepoRoot()
        val appPy = File(repoRoot, "server/app.py")
        assertTrue("server/app.py not found at ${appPy.absolutePath}", appPy.exists())

        val pythonBin = listOf(
            "/Library/Frameworks/Python.framework/Versions/Current/bin/python3",
            "/opt/homebrew/bin/python3",
            "/usr/local/bin/python3",
            "python3",
        ).firstOrNull { path -> path == "python3" || File(path).canExecute() } ?: "python3"

        val pb = ProcessBuilder(pythonBin, appPy.absolutePath).apply {
            environment()["CALENDARS_HOST"] = "127.0.0.1"
            environment()["CALENDARS_PORT"] = port.toString()
            environment()["CALENDARS_DATA_DIR"] = tempDataDir.absolutePath
            environment()["CALENDARS_PASSPHRASE"] = passphrase
            environment()["CALENDARS_SERVER_NAME"] = "Test Synology NAS"
            redirectErrorStream(true)
        }
        serverProcess = pb.start()

        // Wait up to 5 seconds for /api/health to return HTTP 200
        var ready = false
        val deadline = System.currentTimeMillis() + 5_000L
        while (System.currentTimeMillis() < deadline) {
            if (serverProcess?.isAlive == false) break
            try {
                val conn = URL("$baseUrl/api/health").openConnection() as HttpURLConnection
                conn.connectTimeout = 500
                conn.readTimeout = 500
                if (conn.responseCode == 200) {
                    ready = true
                    conn.disconnect()
                    break
                }
                conn.disconnect()
            } catch (_: Exception) {
                Thread.sleep(100)
            }
        }
        if (!ready) {
            val logs = runCatching {
                serverProcess?.inputStream?.bufferedReader()?.readText().orEmpty()
            }.getOrDefault("")
            assertTrue("Live NAS server failed to become healthy on $baseUrl (bin=$pythonBin). Logs:\n$logs", false)
        }
    }

    @After
    fun stopLiveNasServer() {
        serverProcess?.destroyForcibly()
        serverProcess?.waitFor()
        tempDataDir.deleteRecursively()
    }

    @Test
    fun fullTwoWaySyncBetweenAndroidAndWebAppWithLanTailscaleFailover() = runBlocking {
        // 1. LAN -> Tailscale automatic failover when LAN is unreachable
        val deadPort = ServerSocket(0).use { it.localPort }
        val deadLanUrl = "http://127.0.0.1:$deadPort"
        val pairOutcome = client.pairWithFallback(
            rawLanUrl = deadLanUrl,
            rawTailscaleUrl = baseUrl,
            passphrase = passphrase,
        ).getOrThrow()
        assertEquals("Tailscale", pairOutcome.route)
        assertTrue(pairOutcome.response.token.isNotBlank())
        val token = pairOutcome.response.token

        // When LAN is reachable, client automatically prefers LAN
        val lanOutcome = client.syncWithFallback(
            rawLanUrl = baseUrl,
            rawTailscaleUrl = deadLanUrl,
            preferredRoute = "Tailscale",
            token = token,
            request = NasSyncRequest(deviceId = "android", lastSyncAt = 0L),
        ).getOrThrow()
        assertEquals("LAN", lanOutcome.route)

        // 2. ANDROID -> NAS -> WEB APP
        val day1 = LocalDate.of(2026, 12, 31).toEpochDay()
        val day2 = LocalDate.of(2027, 1, 1).toEpochDay()
        val t1 = System.currentTimeMillis()
        val untilMillis = 1830297599000L

        val androidPush = client.syncWithFallback(
            rawLanUrl = baseUrl,
            rawTailscaleUrl = "",
            preferredRoute = "LAN",
            token = token,
            request = NasSyncRequest(
                deviceId = "android",
                lastSyncAt = 0L,
                presets = listOf(
                    NasPresetDto(
                        syncId = "preset-day1",
                        name = "Day Shift",
                        shortCode = "DAY1",
                        colorArgb = 0xFFF59E0BL,
                        startMinute = 420,
                        endMinute = 1140,
                        updatedAt = t1,
                    ),
                ),
                secondaryTags = listOf(
                    NasSecondaryTagDto(
                        syncId = "tag-ot",
                        name = "Overtime",
                        shortCode = "OT",
                        colorArgb = 0xFFEC4899L,
                        updatedAt = t1,
                    ),
                ),
                assignments = listOf(
                    NasAssignmentDto(
                        dateEpochDay = day1,
                        presetSyncId = "preset-day1",
                        secondaryTagName = "Overtime",
                        secondaryTagCode = "OT",
                        secondaryTagColorArgb = 0xFFEC4899L,
                        notes = "From Android",
                        updatedAt = t1,
                    ),
                ),
                events = listOf(
                    NasEventDto(
                        syncId = "ev-gym-weekly",
                        title = "Gym",
                        startMillis = 1798707600000L,
                        endMillis = 1798711200000L,
                        isAllDay = false,
                        colorArgb = 0xFF10B981L,
                        recurrenceRule = "WEEKLY",
                        recurrenceUntilMillis = untilMillis,
                        updatedAt = t1,
                    ),
                    NasEventDto(
                        syncId = "ev-dentist",
                        title = "Dentist",
                        startMillis = 1798722000000L,
                        endMillis = 1798725600000L,
                        isAllDay = false,
                        colorArgb = 0xFF3B82F6L,
                        updatedAt = t1,
                    ),
                ),
            ),
        ).getOrThrow().response

        // Web App pulls full snapshot (lastSyncAt = 0, just like index.html)
        val webPull1 = client.syncWithFallback(
            rawLanUrl = baseUrl,
            rawTailscaleUrl = "",
            preferredRoute = "LAN",
            token = token,
            request = NasSyncRequest(deviceId = "web-ui", lastSyncAt = 0L),
        ).getOrThrow().response

        assertEquals(1, webPull1.presets.count { !it.deleted && it.syncId == "preset-day1" })
        assertEquals(1, webPull1.secondaryTags.count { !it.deleted && it.syncId == "tag-ot" })
        val webAssign1 = webPull1.assignments.firstOrNull { it.dateEpochDay == day1 }
        assertNotNull(webAssign1)
        assertEquals("preset-day1", webAssign1?.presetSyncId)
        assertEquals("OT", webAssign1?.secondaryTagCode)
        assertEquals("From Android", webAssign1?.notes)
        val webGym = webPull1.events.firstOrNull { it.syncId == "ev-gym-weekly" }
        assertNotNull(webGym)
        assertEquals("WEEKLY", webGym?.recurrenceRule)
        assertEquals(untilMillis, webGym?.recurrenceUntilMillis)

        // 3. WEB APP -> NAS -> ANDROID (create preset, assign shift, edit Android event & note,
        //    create MONTHLY recurring event, delete Android tag)
        val t2 = maxOf(System.currentTimeMillis(), webPull1.serverTime + 10L, t1 + 10L)
        val webPush = client.syncWithFallback(
            rawLanUrl = baseUrl,
            rawTailscaleUrl = "",
            preferredRoute = "LAN",
            token = token,
            request = NasSyncRequest(
                deviceId = "web-ui",
                lastSyncAt = 0L,
                presets = listOf(
                    NasPresetDto(
                        syncId = "preset-nig",
                        name = "Night Shift",
                        shortCode = "NIG",
                        colorArgb = 0xFF8B5CF6L,
                        startMinute = 1140,
                        endMinute = 420,
                        isOvernight = true,
                        updatedAt = t2,
                    ),
                ),
                secondaryTags = listOf(
                    NasSecondaryTagDto(
                        syncId = "tag-ot",
                        name = "Overtime",
                        shortCode = "OT",
                        colorArgb = 0xFFEC4899L,
                        updatedAt = t2,
                        deleted = true,
                    ),
                ),
                assignments = listOf(
                    NasAssignmentDto(
                        dateEpochDay = day1,
                        presetSyncId = "preset-day1",
                        notes = "Edited on Web App",
                        updatedAt = t2,
                    ),
                    NasAssignmentDto(
                        dateEpochDay = day2,
                        presetSyncId = "preset-nig",
                        notes = "Assigned on Web App",
                        updatedAt = t2,
                    ),
                ),
                events = listOf(
                    NasEventDto(
                        syncId = "ev-gym-weekly",
                        title = "Gym + Cardio",
                        startMillis = 1798707600000L,
                        endMillis = 1798711200000L,
                        isAllDay = false,
                        colorArgb = 0xFF10B981L,
                        recurrenceRule = "WEEKLY",
                        recurrenceUntilMillis = untilMillis,
                        updatedAt = t2,
                    ),
                    NasEventDto(
                        syncId = "ev-rent-monthly",
                        title = "Pay Rent",
                        startMillis = 1798761600000L,
                        endMillis = 1798848000000L,
                        isAllDay = true,
                        colorArgb = 0xFFEF4444L,
                        recurrenceRule = "MONTHLY",
                        updatedAt = t2,
                    ),
                ),
            ),
        ).getOrThrow().response
        assertTrue(webPush.events.any { it.syncId == "ev-rent-monthly" && it.recurrenceRule == "MONTHLY" })

        // Android pulls incremental delta since androidPush.serverTime
        val androidPull = client.syncWithFallback(
            rawLanUrl = baseUrl,
            rawTailscaleUrl = "",
            preferredRoute = "LAN",
            token = token,
            request = NasSyncRequest(
                deviceId = "android",
                lastSyncAt = androidPush.serverTime,
            ),
        ).getOrThrow().response

        assertTrue("Android received Web preset NIG", androidPull.presets.any { it.syncId == "preset-nig" && it.isOvernight })
        assertTrue("Android received tag-ot deletion", androidPull.secondaryTags.any { it.syncId == "tag-ot" && it.deleted })
        assertEquals("Edited on Web App", androidPull.assignments.first { it.dateEpochDay == day1 }.notes)
        assertEquals("preset-nig", androidPull.assignments.first { it.dateEpochDay == day2 }.presetSyncId)
        val androidGym = androidPull.events.first { it.syncId == "ev-gym-weekly" }
        assertEquals("Gym + Cardio", androidGym.title)
        assertEquals("WEEKLY", androidGym.recurrenceRule)
        val androidRent = androidPull.events.first { it.syncId == "ev-rent-monthly" }
        assertEquals("Pay Rent", androidRent.title)
        assertEquals("MONTHLY", androidRent.recurrenceRule)

        // 4. REVERSE DELETIONS BOTH WAYS (Android deletes Pay Rent; Web App clears day2 shift)
        val t3 = maxOf(System.currentTimeMillis(), androidPull.serverTime + 10L, t2 + 10L)
        client.syncWithFallback(
            rawLanUrl = baseUrl,
            rawTailscaleUrl = "",
            preferredRoute = "LAN",
            token = token,
            request = NasSyncRequest(
                deviceId = "android",
                lastSyncAt = androidPull.serverTime,
                events = listOf(androidRent.copy(deleted = true, updatedAt = t3)),
            ),
        ).getOrThrow()

        val webAfterAndroidDelete = client.syncWithFallback(
            rawLanUrl = baseUrl,
            rawTailscaleUrl = "",
            preferredRoute = "LAN",
            token = token,
            request = NasSyncRequest(
                deviceId = "web-ui",
                lastSyncAt = 0L,
                assignments = listOf(
                    NasAssignmentDto(
                        dateEpochDay = day2,
                        presetSyncId = null,
                        notes = "",
                        updatedAt = t3 + 10L,
                        deleted = true,
                    ),
                ),
            ),
        ).getOrThrow().response

        assertTrue("Web App sees Pay Rent deleted by Android", webAfterAndroidDelete.events.first { it.syncId == "ev-rent-monthly" }.deleted)

        val androidFinal = client.syncWithFallback(
            rawLanUrl = baseUrl,
            rawTailscaleUrl = "",
            preferredRoute = "LAN",
            token = token,
            request = NasSyncRequest(deviceId = "android", lastSyncAt = 0L),
        ).getOrThrow().response
        assertTrue("Android sees day2 shift deleted by Web App", androidFinal.assignments.first { it.dateEpochDay == day2 }.deleted)
        assertFalse("Gym + Cardio still active", androidFinal.events.first { it.syncId == "ev-gym-weekly" }.deleted)

        // 5. Verify .ics export reflects final cross-device state
        val icsConn = URL("$baseUrl/api/calendar.ics?token=$token").openConnection() as HttpURLConnection
        val icsBody = icsConn.inputStream.bufferedReader().use { it.readText() }
        icsConn.disconnect()
        assertTrue(icsBody.contains("SUMMARY:Gym + Cardio"))
        assertTrue(icsBody.contains("RRULE:FREQ=WEEKLY"))
        assertFalse("Deleted recurring event excluded from ICS", icsBody.contains("SUMMARY:Pay Rent"))
        assertFalse("Deleted shift excluded from ICS", icsBody.contains("Night Shift"))
    }

    private fun locateRepoRoot(): File {
        var dir: File? = File(System.getProperty("user.dir") ?: ".")
        while (dir != null) {
            if (File(dir, "server/app.py").exists()) return dir
            dir = dir.parentFile
        }
        return File(".")
    }
}

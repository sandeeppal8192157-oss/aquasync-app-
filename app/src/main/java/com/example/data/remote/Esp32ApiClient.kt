package com.example.data.remote

import com.example.data.model.MotorMode
import com.example.data.model.PumpScheduleEntity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.RequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.ResponseBody
import org.json.JSONArray
import org.json.JSONObject
import retrofit2.Response
import retrofit2.Retrofit
import retrofit2.http.Body
import retrofit2.http.GET
import retrofit2.http.HeaderMap
import retrofit2.http.POST
import retrofit2.http.Url
import java.io.IOException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.util.concurrent.TimeUnit
import javax.net.ssl.SSLException

interface Esp32RetrofitService {
    @GET
    suspend fun getStatus(
        @Url url: String,
        @HeaderMap headers: Map<String, String>
    ): Response<ResponseBody>

    @POST
    suspend fun postCommand(
        @Url url: String,
        @HeaderMap headers: Map<String, String>,
        @Body body: RequestBody
    ): Response<ResponseBody>
}

class Esp32ApiClient {

    private val jsonMediaType = "application/json; charset=utf-8".toMediaType()

    private val okHttpClient: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(6, TimeUnit.SECONDS)
        .readTimeout(8, TimeUnit.SECONDS)
        .writeTimeout(8, TimeUnit.SECONDS)
        .followSslRedirects(false)
        .retryOnConnectionFailure(false)
        .build()

    private val service: Esp32RetrofitService = Retrofit.Builder()
        .baseUrl("https://localhost/")
        .client(okHttpClient)
        .build()
        .create(Esp32RetrofitService::class.java)

    fun validateEndpointUrl(rawUrl: String): String? {
        val trimmed = rawUrl.trim()
        if (trimmed.isEmpty()) return "Enter your ESP32 or cloud relay URL."
        val parsed = trimmed.toHttpUrlOrNull()
            ?: return "Invalid URL. Include https:// or http:// (e.g. https://my-esp32.trycloudflare.com)."
        if (parsed.scheme != "https" && parsed.scheme != "http") {
            return "Only https:// and http:// endpoints are supported."
        }
        if (parsed.host.isBlank()) {
            return "URL must contain a valid hostname or IP address."
        }
        return null
    }

    private fun buildEndpointUrl(baseUrl: String, vararg segments: String): HttpUrl? {
        val parsed = baseUrl.trim().toHttpUrlOrNull() ?: return null
        if (parsed.scheme != "https" && parsed.scheme != "http") return null
        val builder = parsed.newBuilder()
        // Avoid duplicating path segments if user already pasted /api/status
        val existingPath = parsed.encodedPath.trimEnd('/')
        if (existingPath.endsWith("/api/status")) {
            val baseWithoutStatus = existingPath.removeSuffix("/api/status")
            builder.encodedPath(if (baseWithoutStatus.isEmpty()) "/" else "$baseWithoutStatus/")
        }
        for (segment in segments) {
            builder.addPathSegment(segment)
        }
        return builder.build()
    }

    private fun buildHeaders(config: Esp32ConnectionConfig): Map<String, String> {
        val headers = mutableMapOf(
            "Accept" to "application/json",
            "X-Client" to "AquaSync-Android"
        )
        val deviceId = config.deviceId.trim()
        if (deviceId.isNotEmpty()) {
            headers["X-Device-Id"] = deviceId
        }
        val token = config.authToken.trim()
        if (token.isNotEmpty()) {
            headers["Authorization"] = "Bearer $token"
            headers["X-API-Key"] = token
        }
        return headers
    }

    suspend fun fetchStatus(config: Esp32ConnectionConfig): Esp32CallResult<Esp32NodeTelemetry> {
        val url = buildEndpointUrl(config.endpointUrl, "api", "status")
            ?: return Esp32CallResult.Failure("Invalid ESP32 endpoint URL.")

        return executeCall {
            service.getStatus(url.toString(), buildHeaders(config))
        }
    }

    suspend fun sendMotorCommand(
        config: Esp32ConnectionConfig,
        tankId: String,
        running: Boolean
    ): Esp32CallResult<Esp32NodeTelemetry?> {
        val url = buildEndpointUrl(config.endpointUrl, "api", "motor")
            ?: return Esp32CallResult.Failure("Invalid ESP32 endpoint URL.")
        val payload = JSONObject().apply {
            put("device_id", config.deviceId.trim())
            put("tank_id", tankId)
            put("running", running)
            put("motor", running)
        }
        return executeOptionalTelemetryPost(url, config, payload)
    }

    suspend fun sendModeCommand(
        config: Esp32ConnectionConfig,
        tankId: String,
        mode: MotorMode
    ): Esp32CallResult<Esp32NodeTelemetry?> {
        val url = buildEndpointUrl(config.endpointUrl, "api", "mode")
            ?: return Esp32CallResult.Failure("Invalid ESP32 endpoint URL.")
        val payload = JSONObject().apply {
            put("device_id", config.deviceId.trim())
            put("tank_id", tankId)
            put("mode", mode.name.lowercase())
        }
        return executeOptionalTelemetryPost(url, config, payload)
    }

    suspend fun sendCutoffConfig(
        config: Esp32ConnectionConfig,
        tankId: String,
        enabled: Boolean,
        lowPercent: Int,
        highPercent: Int,
        dryRunGuard: Boolean
    ): Esp32CallResult<Esp32NodeTelemetry?> {
        val url = buildEndpointUrl(config.endpointUrl, "api", "cutoffs")
            ?: return Esp32CallResult.Failure("Invalid ESP32 endpoint URL.")
        val payload = JSONObject().apply {
            put("device_id", config.deviceId.trim())
            put("tank_id", tankId)
            put("enabled", enabled)
            put("low_cutoff", lowPercent.coerceIn(5, 50))
            put("high_cutoff", highPercent.coerceIn(50, 98))
            put("dry_run_guard", dryRunGuard)
        }
        return executeOptionalTelemetryPost(url, config, payload)
    }

    suspend fun sendScheduleUpdate(
        config: Esp32ConnectionConfig,
        schedule: PumpScheduleEntity
    ): Esp32CallResult<Esp32NodeTelemetry?> {
        val url = buildEndpointUrl(config.endpointUrl, "api", "schedules")
            ?: return Esp32CallResult.Failure("Invalid ESP32 endpoint URL.")
        val payload = JSONObject().apply {
            put("device_id", config.deviceId.trim())
            put("schedule_id", schedule.id)
            put("tank_id", schedule.tankId)
            put("title", schedule.title.take(64))
            put("time", schedule.timeLabel)
            put("frequency", schedule.frequencyLabel)
            put("duration_min", schedule.durationMinutes)
            put("stop_at_percent", schedule.stopAtPercent)
            put("enabled", schedule.isEnabled)
        }
        return executeOptionalTelemetryPost(url, config, payload)
    }

    private suspend fun executeCall(
        block: suspend () -> Response<ResponseBody>
    ): Esp32CallResult<Esp32NodeTelemetry> = withContext(Dispatchers.IO) {
        val startMs = System.currentTimeMillis()
        try {
            val response = block()
            val latency = (System.currentTimeMillis() - startMs).coerceAtLeast(1L)
            if (!response.isSuccessful) {
                return@withContext Esp32CallResult.Failure(
                    message = mapHttpError(response.code()),
                    httpCode = response.code()
                )
            }
            val rawBody = response.body()?.string()?.trim().orEmpty()
            val parsed = parseTelemetryPayload(rawBody, latency)
            Esp32CallResult.Success(parsed, latency)
        } catch (e: Exception) {
            Esp32CallResult.Failure(mapNetworkException(e))
        }
    }

    private suspend fun executeOptionalTelemetryPost(
        url: HttpUrl,
        config: Esp32ConnectionConfig,
        payload: JSONObject
    ): Esp32CallResult<Esp32NodeTelemetry?> = withContext(Dispatchers.IO) {
        val startMs = System.currentTimeMillis()
        try {
            val body = payload.toString().toRequestBody(jsonMediaType)
            val response = service.postCommand(url.toString(), buildHeaders(config), body)
            val latency = (System.currentTimeMillis() - startMs).coerceAtLeast(1L)
            if (!response.isSuccessful) {
                return@withContext Esp32CallResult.Failure(
                    message = mapHttpError(response.code()),
                    httpCode = response.code()
                )
            }
            val rawBody = response.body()?.string()?.trim().orEmpty()
            val telemetry = if (rawBody.startsWith("{")) {
                runCatching { parseTelemetryPayload(rawBody, latency) }.getOrNull()
            } else null
            Esp32CallResult.Success(telemetry, latency)
        } catch (e: Exception) {
            Esp32CallResult.Failure(mapNetworkException(e))
        }
    }

    private fun parseTelemetryPayload(rawJson: String, latencyMs: Long): Esp32NodeTelemetry {
        if (rawJson.isEmpty() || !rawJson.startsWith("{")) {
            return Esp32NodeTelemetry(latencyMs = latencyMs)
        }
        val root = JSONObject(rawJson)
        val rssi = root.optIntOrNull("rssi", "wifi_rssi")?.coerceIn(-120, 0)
        val uptime = root.optLongOrNull("uptime_sec", "uptime")?.coerceAtLeast(0L)
        val firmware = root.optStringOrNull("firmware", "fw_version")?.take(32)
        val voltage = root.optFloatOrNull("voltage", "supply_v")?.coerceIn(0f, 50f)

        val tanks = mutableListOf<Esp32TankTelemetry>()
        val tanksArray: JSONArray? = root.optJSONArray("tanks")
        if (tanksArray != null) {
            for (i in 0 until tanksArray.length().coerceAtMost(12)) {
                val obj = tanksArray.optJSONObject(i) ?: continue
                tanks.add(parseTankObject(obj))
            }
        } else {
            val single = parseTankObject(root)
            if (single.percent != null || single.isRunning != null || single.flowRateLpm != null || single.mode != null) {
                tanks.add(single)
            }
        }

        return Esp32NodeTelemetry(
            latencyMs = latencyMs,
            wifiRssiDbm = rssi,
            uptimeSeconds = uptime,
            firmwareVersion = firmware,
            supplyVoltage = voltage,
            tanks = tanks,
            syncedAtMillis = System.currentTimeMillis()
        )
    }

    private fun parseTankObject(obj: JSONObject): Esp32TankTelemetry {
        val rawPercent = obj.optFloatOrNull("percent", "level", "water_level")
        val rawRunning = obj.optBoolOrNull("running", "motor", "pump", "motor_on")
        val rawModeStr = obj.optStringOrNull("mode", "control_mode")
        val rawFlow = obj.optIntOrNull("flow_lpm", "flow_rate", "flow")
        val rawCap = obj.optIntOrNull("capacity", "capacity_l")
        val rawDryRun = obj.optBoolOrNull("dry_run_guard", "dry_run")
        val rawAutoCutoff = obj.optBoolOrNull("auto_cutoff", "auto_cutoffs")
        val rawLow = obj.optIntOrNull("low_cutoff", "min_percent")
        val rawHigh = obj.optIntOrNull("high_cutoff", "max_percent")
        val rawDistance = obj.optFloatOrNull("distance_cm", "ultrasonic_cm")

        return Esp32TankTelemetry(
            id = obj.optStringOrNull("id", "tank_id")?.take(64),
            name = obj.optStringOrNull("name")?.take(48),
            percent = rawPercent?.coerceIn(0f, 100f),
            capacityLiters = rawCap?.coerceIn(100, 100_000),
            isRunning = rawRunning,
            mode = rawModeStr?.let { MotorMode.fromString(it) },
            flowRateLpm = rawFlow?.coerceIn(0, 500),
            dryRunGuardEnabled = rawDryRun,
            autoCutoffEnabled = rawAutoCutoff,
            lowCutoffPercent = rawLow?.coerceIn(5, 50),
            highCutoffPercent = rawHigh?.coerceIn(50, 98),
            distanceCm = rawDistance?.coerceIn(0f, 1000f)
        )
    }

    private fun JSONObject.optStringOrNull(vararg keys: String): String? {
        for (key in keys) {
            if (has(key) && !isNull(key)) {
                val value = optString(key).trim()
                if (value.isNotEmpty()) return value
            }
        }
        return null
    }

    private fun JSONObject.optIntOrNull(vararg keys: String): Int? {
        for (key in keys) {
            if (has(key) && !isNull(key)) {
                val value = opt(key)
                if (value is Number) return value.toInt()
                if (value is String) value.toIntOrNull()?.let { return it }
            }
        }
        return null
    }

    private fun JSONObject.optLongOrNull(vararg keys: String): Long? {
        for (key in keys) {
            if (has(key) && !isNull(key)) {
                val value = opt(key)
                if (value is Number) return value.toLong()
                if (value is String) value.toLongOrNull()?.let { return it }
            }
        }
        return null
    }

    private fun JSONObject.optFloatOrNull(vararg keys: String): Float? {
        for (key in keys) {
            if (has(key) && !isNull(key)) {
                val value = opt(key)
                if (value is Number) return value.toFloat()
                if (value is String) value.toFloatOrNull()?.let { return it }
            }
        }
        return null
    }

    private fun JSONObject.optBoolOrNull(vararg keys: String): Boolean? {
        for (key in keys) {
            if (has(key) && !isNull(key)) {
                val value = opt(key)
                when (value) {
                    is Boolean -> return value
                    is Number -> return value.toInt() != 0
                    is String -> {
                        if (value.equals("true", true) || value.equals("on", true) || value == "1") return true
                        if (value.equals("false", true) || value.equals("off", true) || value == "0") return false
                    }
                }
            }
        }
        return null
    }

    private fun mapHttpError(code: Int): String = when (code) {
        401, 403 -> "Authentication rejected (HTTP $code). Verify your Auth Token."
        404 -> "Endpoint /api/status not found (HTTP 404). Check your ESP32 route."
        in 500..599 -> "ESP32 or relay server error (HTTP $code)."
        else -> "ESP32 returned HTTP $code."
    }

    private fun mapNetworkException(error: Exception): String = when (error) {
        is UnknownHostException -> "Host not found. Check your Internet connection and URL."
        is SocketTimeoutException -> "ESP32 timed out. Confirm the node is online and reachable."
        is SSLException -> "TLS/HTTPS handshake failed. Check the server SSL certificate."
        is IOException -> "Unable to reach ESP32 (${error.message ?: "network error"})."
        else -> "Unexpected ESP32 response (${error.message ?: "parse error"})."
    }
}

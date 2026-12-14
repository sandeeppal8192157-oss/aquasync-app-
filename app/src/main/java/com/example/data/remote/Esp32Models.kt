package com.example.data.remote

import com.example.data.model.MotorMode

enum class Esp32ConnectionStatus {
    NOT_CONFIGURED,
    CONNECTING,
    CONNECTED,
    ERROR
}

data class Esp32ConnectionConfig(
    val endpointUrl: String = "",
    val deviceId: String = "esp32-tank-01",
    val authToken: String = "",
    val pollIntervalSeconds: Int = 5,
    val enabled: Boolean = false
) {
    val isHttps: Boolean
        get() = endpointUrl.trim().startsWith("https://", ignoreCase = true)

    val hostDisplay: String
        get() = endpointUrl.trim()
            .removePrefix("https://")
            .removePrefix("http://")
            .substringBefore("/")
}

data class Esp32TankTelemetry(
    val id: String?,
    val name: String?,
    val percent: Float?,
    val capacityLiters: Int?,
    val isRunning: Boolean?,
    val mode: MotorMode?,
    val flowRateLpm: Int?,
    val dryRunGuardEnabled: Boolean?,
    val autoCutoffEnabled: Boolean?,
    val lowCutoffPercent: Int?,
    val highCutoffPercent: Int?,
    val distanceCm: Float?
)

data class Esp32NodeTelemetry(
    val latencyMs: Long,
    val wifiRssiDbm: Int? = null,
    val uptimeSeconds: Long? = null,
    val firmwareVersion: String? = null,
    val supplyVoltage: Float? = null,
    val tanks: List<Esp32TankTelemetry> = emptyList(),
    val syncedAtMillis: Long = System.currentTimeMillis()
)

sealed interface Esp32CallResult<out T> {
    data class Success<T>(val data: T, val latencyMs: Long) : Esp32CallResult<T>
    data class Failure(val message: String, val httpCode: Int? = null) : Esp32CallResult<Nothing>
}

object Esp32FirmwareReference {
    const val ARDUINO_SKETCH_SNIPPET: String = """// AquaSync ESP32 HTTP JSON Bridge (WiFi + Ultrasonic + Relay)
#include <WiFi.h>
#include <WebServer.h>
#include <ArduinoJson.h>

const char* WIFI_SSID = "YOUR_WIFI";
const char* WIFI_PASS = "YOUR_PASS";
const char* API_TOKEN = "YOUR_SECRET_TOKEN"; // Optional

const int RELAY_PIN = 26;
WebServer server(80);

bool motorRunning = false;
String controlMode = "auto";
bool autoCutoff = true;
bool dryRunGuard = true;
int lowCutoff = 25, highCutoff = 90;
float waterPercent = 68.0;

bool checkAuth() {
  if (strlen(API_TOKEN) == 0) return true;
  return server.header("Authorization") == String("Bearer ") + API_TOKEN;
}

void handleStatus() {
  if (!checkAuth()) { server.send(401, "application/json", "{\"error\":\"unauthorized\"}"); return; }
  StaticJsonDocument<384> doc;
  doc["id"] = "roof-tank-1";
  doc["percent"] = waterPercent;
  doc["running"] = motorRunning;
  doc["mode"] = controlMode;
  doc["flow_lpm"] = motorRunning ? 24 : 0;
  doc["dry_run_guard"] = dryRunGuard;
  doc["auto_cutoff"] = autoCutoff;
  doc["low_cutoff"] = lowCutoff;
  doc["high_cutoff"] = highCutoff;
  doc["rssi"] = WiFi.RSSI();
  doc["uptime_sec"] = millis() / 1000;
  doc["firmware"] = "v2.4.1";
  String out; serializeJson(doc, out);
  server.send(200, "application/json", out);
}

void handleMotor() {
  if (!checkAuth()) { server.send(401, "application/json", "{\"error\":\"unauthorized\"}"); return; }
  StaticJsonDocument<128> doc;
  deserializeJson(doc, server.arg("plain"));
  motorRunning = doc["running"] | false;
  digitalWrite(RELAY_PIN, motorRunning ? HIGH : LOW);
  handleStatus();
}

void handleMode() {
  if (!checkAuth()) { server.send(401, "application/json", "{\"error\":\"unauthorized\"}"); return; }
  StaticJsonDocument<128> doc;
  deserializeJson(doc, server.arg("plain"));
  controlMode = doc["mode"] | "auto";
  handleStatus();
}

void handleCutoffs() {
  if (!checkAuth()) { server.send(401, "application/json", "{\"error\":\"unauthorized\"}"); return; }
  StaticJsonDocument<192> doc;
  deserializeJson(doc, server.arg("plain"));
  autoCutoff = doc["enabled"] | autoCutoff;
  lowCutoff = doc["low_cutoff"] | lowCutoff;
  highCutoff = doc["high_cutoff"] | highCutoff;
  dryRunGuard = doc["dry_run_guard"] | dryRunGuard;
  handleStatus();
}

void setup() {
  pinMode(RELAY_PIN, OUTPUT);
  WiFi.begin(WIFI_SSID, WIFI_PASS);
  while (WiFi.status() != WL_CONNECTED) delay(300);
  server.on("/api/status", HTTP_GET, handleStatus);
  server.on("/api/motor", HTTP_POST, handleMotor);
  server.on("/api/mode", HTTP_POST, handleMode);
  server.on("/api/cutoffs", HTTP_POST, handleCutoffs);
  server.begin();
}

void loop() { server.handleClient(); }
// Expose over Internet via Cloudflare Tunnel, ngrok, or HTTPS reverse proxy."""
}

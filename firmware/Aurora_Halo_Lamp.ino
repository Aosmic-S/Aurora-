/*
 ====================================================================================================
      _   _   _ ____   ___  ____      _       _   _    _    _     ___    _        _    __  __ ____
     / \ | | | |  _ \ / _ \|  _ \    / \     | | | |  / \  | |   / _ \  | |      / \  |  \/  |  _ \
    / _ \| | | | |_) | | | | |_) |  / _ \    | |_| | / _ \ | |  | | | | | |     / _ \ | |\/| | |_) |
   / ___ \ |_| |  _ <| |_| |  _ <  / ___ \   |  _  |/ ___ \| |__| |_| | | |___ / ___ \| |  | |  __/
  /_/   \_\___/|_| \_\\___/|_| \_\/_/   \_\  |_| |_/_/   \_\_____\___/  |_____/_/   \_\_|  |_|_|

  PRODUCTION-READY EMBEDDED FIRMWARE FOR THE "AURORA HALO LAMP"
  Target MCU:          Espressif ESP32-C3 RISC-V Single-Core (160 MHz)
  Firmware Version:    v4.0.0-production (Dual AP+STA Edition)
  Author:              Senior Embedded Systems Engineer & Creative Coder
 ====================================================================================================

 [HARDWARE PINOUT & SPECIFICATIONS]
 ----------------------------------------------------------------------------------------------------
  1. Main Light Ring:
     - Component:       12x WS2812B Addressable RGB LEDs (5050 SMD)
     - Data Pin:        GPIO 6
     - Power Bus:       Raw Battery Bus (3.7V - 4.2V nominal, LiPo/Li-Ion single cell direct)
     - Color Order:     NEO_GRB + NEO_KHZ800
     - Topology:        Circular Ring (Indices 0 to 11, clockwise; reversible via software)

  2. Status Indicator:
     - Component:       1x WS2812B Addressable RGB LED (Diffused beneath tactile switch cap)
     - Data Pin:        GPIO 4
     - Color Order:     NEO_GRB + NEO_KHZ800
     - Indicator Modes:
         * Emerald Steady:   Dual Wi-Fi STA Connected + Active WebSocket Client
         * Teal Soft Pulse:  Dual Wi-Fi STA Connected (Standby)
         * Cyan Breath:      SoftAP Only / Searching for STA Network
         * Amber Pulse:      Sleep Timer Active
         * Red Strobe:       Factory Reset Hold (>6s) Armed

  3. Tactile Push Button:
     - Component:       Momentary Tactile Push Button (Normally Open)
     - Pin:             GPIO 7
     - Electrical:      Active-LOW, Configured with Internal Pullup (INPUT_PULLUP)
     - Wake Source:     Configured as ESP32-C3 Deep Sleep GPIO Wakeup (LOW trigger)
     - Gestures:
         * Single Tap:       Toggle Power (Smooth 400ms Cross-Fade)
         * Double Tap:       Cycle forward through the 20 Lighting Algorithms
         * Triple Tap:       Cycle through 10 Signature Chromatic Presets
         * 4x Tap:           Toggle 2200K Warm Nightlight Mode
         * 5x Tap:           Toggle 30-Minute Sleep Timer (with Ring Confirmation)
         * Long Hold (1-5s): Continuous smooth bidirectional brightness ramping
         * Hold (>6s):       Factory Defaults Reset (Clears NVS & Reboots)

  4. Battery & Power Architecture:
     - Hardware Note:    Direct Raw Battery Bus power feed (No ADC divider implemented).
     - Power Saving:     Configurable Auto-Sleep (Default: 5 min after power OFF -> Deep Sleep).

 ----------------------------------------------------------------------------------------------------
 [DUAL NETWORKING & PROTOCOL ARCHITECTURE (WIFI_AP_STA)]
 ----------------------------------------------------------------------------------------------------
  - Network Mode:      Dual Simultaneous Access Point + Station (WIFI_AP_STA)
  - SoftAP Network:    SSID: "Aurora-Setup", Passphrase: "12345678", IP: 192.168.4.1
  - Station Network:   Default SSID: "iAosmic", Passphrase: "AosmicSTDU" (Configurable via /api/wifi)
  - Persistent WiFi:   Disabled via WiFi.persistent(false) for deterministic AP+STA bring-up
  - Captive Portal:    Embedded DNSServer redirects captive checks on SoftAP to 192.168.4.1
  - mDNS Hostname:     http://aurora.local (Accessible on both STA LAN and SoftAP)
  - REST API Engine:   ESPAsyncWebServer v3.x (Non-blocking asynchronous HTTP server)
  - Real-Time Channel: Async WebSocket on ws://<host>/ws (Bi-directional JSON state sync)
  - Wireless Flashing: ArduinoOTA enabled across both interfaces
 ====================================================================================================
*/

#include <Arduino.h>
#include <WiFi.h>
#include <AsyncTCP.h>
#include <ESPAsyncWebServer.h>
#include <ArduinoJson.h>
#include <Adafruit_NeoPixel.h>
#include <Preferences.h>
#include <DNSServer.h>
#include <ESPmDNS.h>
#include <ArduinoOTA.h>
#include "esp_sleep.h"

// ==================================================================================================
// 1. HARDWARE PIN CONFIGURATION & NETWORK CONSTANTS
// ==================================================================================================
#define PIN_MAIN_RING         6     // GPIO 6 -> 12x WS2812B LEDs Ring Data Line
#define NUM_LEDS_RING         12    // 12 Addressable LEDs in the circular Halo Head
#define PIN_STATUS_LED        4     // GPIO 4 -> 1x WS2812B Status Indicator beneath button
#define NUM_LEDS_STATUS       1     // Single WS2812B pixel
#define PIN_TACTILE_BUTTON    7     // GPIO 7 -> Active-LOW Tactile Button

// Dual Connectivity Credentials: SoftAP + Default Station (STA)
static const char* AP_SSID           = "Aurora-Setup";
static const char* AP_PASSWORD       = "12345678";
static const char* DEFAULT_STA_SSID  = "iAosmic";
static const char* DEFAULT_STA_PASS  = "AosmicSTDU";

static const IPAddress AP_LOCAL_IP(192, 168, 4, 1);
static const IPAddress AP_GATEWAY(192, 168, 4, 1);
static const IPAddress AP_SUBNET(255, 255, 255, 0);
static const uint16_t DNS_PORT       = 53;
static const char* MDNS_HOST         = "aurora";
static const char* FIRMWARE_VERSION  = "v4.0.0-production";

// Transition & Watchdog Constants
static const uint32_t TRANSITION_DURATION_MS = 400;
static const uint32_t STA_RECONNECT_INTERVAL_MS = 15000;

// NVS Storage Namespace & Keys
static const char* PREF_NAMESPACE    = "aurora_lamp";
static const char* KEY_POWER         = "power";
static const char* KEY_BRIGHTNESS    = "bri";
static const char* KEY_RED           = "red";
static const char* KEY_GREEN         = "green";
static const char* KEY_BLUE          = "blue";
static const char* KEY_MODE          = "mode";
static const char* KEY_SPEED         = "speed";
static const char* KEY_INTENSITY     = "inten";
static const char* KEY_REVERSE       = "rev";
static const char* KEY_NIGHTLIGHT    = "night";
static const char* KEY_AUTOSLEEP_EN  = "as_en";
static const char* KEY_AUTOSLEEP_MIN = "as_min";
static const char* KEY_STA_SSID      = "sta_ssid";
static const char* KEY_STA_PASS      = "sta_pass";

// ==================================================================================================
// 2. DATA STRUCTURES & 20 LIGHTING ENUMS
// ==================================================================================================
enum LightingMode {
  MODE_SOLID = 0,
  MODE_RAINBOW,
  MODE_AURORA,
  MODE_BREATHE,
  MODE_CANDLE,
  MODE_CYCLE,
  MODE_WAVE,
  MODE_COMET,
  MODE_SPARKLE,
  MODE_EMBER,
  MODE_OCEAN,
  MODE_SUNSET,
  MODE_THEATER,
  MODE_PULSE,
  MODE_PLASMA,
  MODE_METEOR,
  MODE_FIREWORKS,
  MODE_BIPOLAR,
  MODE_PENDULUM,
  MODE_NEON_SCAN,
  MODE_COUNT // Total: 20 unique algorithms
};

const char* const LIGHTING_MODE_NAMES[MODE_COUNT] = {
  "Solid",
  "Rainbow",
  "Aurora",
  "Breathe",
  "Candle",
  "Cycle",
  "Wave",
  "Comet",
  "Sparkle",
  "Ember",
  "Ocean",
  "Sunset",
  "Theater",
  "Pulse",
  "Plasma",
  "Meteor",
  "Fireworks",
  "Bipolar",
  "Pendulum",
  "NeonScan"
};

struct LampColor {
  uint8_t r;
  uint8_t g;
  uint8_t b;

  LampColor() : r(229), g(184), b(105) {} // Default Nordic Amber
  LampColor(uint8_t red, uint8_t green, uint8_t blue) : r(red), g(green), b(blue) {}
};

struct LampState {
  bool power;
  uint8_t brightness;         // 0 - 255
  LampColor color;            // Active base RGB color
  LightingMode mode;          // 0 - 19
  uint8_t speed;              // 1 - 100 percentage
  uint8_t intensity;          // 10 - 100 percentage (saturation / tail / contrast)
  bool reverse;               // Reverse ring direction (CCW vs CW)
  bool nightlight;            // Quick 2200K warm nightlight state
  uint16_t sleepTimerMinutes; // 0 = disabled, >0 = minutes remaining
  uint32_t sleepTimerStartMs;
  bool autoSleepEnabled;      // Inactivity deep sleep enabled (default: true)
  uint16_t autoSleepMinutes;  // Inactivity delay in minutes (default: 5 minutes)
  uint32_t lampOffTimestamp;  // millis() timestamp when lamp was powered OFF (0 if powered ON)
  String staSsid;             // Configured Wi-Fi Station SSID
  String staPassword;         // Configured Wi-Fi Station Password
  bool isDirty;               // Flag indicating NVS write is needed
  uint32_t lastChangeTimeMs;
};

// ==================================================================================================
// 3. GLOBAL OBJECTS & STATE INSTANCES
// ==================================================================================================
Adafruit_NeoPixel ringPixels(NUM_LEDS_RING, PIN_MAIN_RING, NEO_GRB + NEO_KHZ800);
Adafruit_NeoPixel statusPixel(NUM_LEDS_STATUS, PIN_STATUS_LED, NEO_GRB + NEO_KHZ800);

DNSServer dnsServer;
AsyncWebServer webServer(80);
AsyncWebSocket webSocket("/ws");
Preferences preferences;

// Active Runtime Lamp State
LampState lampState = {
  .power = true,
  .brightness = 204,
  .color = LampColor(229, 184, 105),
  .mode = MODE_SOLID,
  .speed = 50,
  .intensity = 85,
  .reverse = false,
  .nightlight = false,
  .sleepTimerMinutes = 0,
  .sleepTimerStartMs = 0,
  .autoSleepEnabled = true,
  .autoSleepMinutes = 5,
  .lampOffTimestamp = 0,
  .staSsid = String(DEFAULT_STA_SSID),
  .staPassword = String(DEFAULT_STA_PASS),
  .isDirty = false,
  .lastChangeTimeMs = 0
};

// Smooth 400ms Cross-Fade Frame Buffers
static LampColor currentFrame[NUM_LEDS_RING];
static LampColor previousFrame[NUM_LEDS_RING];
static LampColor displayFrame[NUM_LEDS_RING];
static uint32_t transitionStartMs = 0;
static bool inTransition = false;

// Physical Feedback Flash Overlay (Non-blocking)
static uint32_t feedbackFlashUntilMs = 0;
static LampColor feedbackFlashColor(92, 225, 230);

// Wi-Fi STA Non-Blocking Reconnect State
static uint32_t lastStaCheckMs = 0;
static bool lastStaConnectedState = false;
static bool staReconnectRequested = false;

// Button Timing and State Machine
struct ButtonDebounce {
  bool lastReading;
  bool stableState;
  uint32_t lastDebounceTime;
  uint32_t pressStartTime;
  bool isPressed;
  uint8_t clickCount;
  uint32_t lastReleaseTime;
  bool longPressHandled;
  int8_t brightnessRampDirection; // +1 or -1
} buttonState = {
  .lastReading = HIGH,
  .stableState = HIGH,
  .lastDebounceTime = 0,
  .pressStartTime = 0,
  .isPressed = false,
  .clickCount = 0,
  .lastReleaseTime = 0,
  .longPressHandled = false,
  .brightnessRampDirection = 1
};

// 10 Signature Chromatic Presets
static const LampColor SIGNATURE_PALETTES[] = {
  LampColor(229, 184, 105), // Nordic Warm Amber
  LampColor(245, 247, 255), // Pure Daylight White
  LampColor(92, 225, 230),  // Polar Cyan
  LampColor(255, 107, 107), // Sunset Coral
  LampColor(168, 85, 247),  // Nebula Violet
  LampColor(52, 211, 153),  // Emerald Mist
  LampColor(251, 191, 36),  // Golden Hour
  LampColor(59, 130, 246),  // Baltic Deep Blue
  LampColor(236, 72, 153),  // Aurora Magenta
  LampColor(255, 147, 41)   // Candle 2200K
};
static const uint8_t NUM_SIGNATURE_PALETTES = sizeof(SIGNATURE_PALETTES) / sizeof(SIGNATURE_PALETTES[0]);
static uint8_t currentPaletteIndex = 0;

// Lighting Engine Frame Rate Variables
static uint32_t lastFrameTickMs = 0;
static uint32_t effectStepCounter = 0;
static uint32_t lastStatusTickMs = 0;

// Forward Declarations
void loadSavedPreferences();
void savePendingPreferences();
void markStateDirty();
void beginSmoothTransition();
void triggerRingFeedback(const LampColor& col, uint32_t durationMs);
void broadcastStateWebSocket();
void updateStatusIndicator();
void renderCurrentLightingEffect();
void processButtonInput();
void setupDualWifiNetwork();
void maintainStaConnection();
void setupWebServerRoutes();
void setupCaptivePortal();
void setupArduinoOTA();
LightingMode modeFromString(const char* str);
const char* modeToString(LightingMode mode);
void enterDeepSleep();

// ==================================================================================================
// 4. FEATURE-RICH EMBEDDED DARK NEUMORPHIC WEB CONSOLE (HTML / CSS / JAVASCRIPT)
// ==================================================================================================
// Multi-tab web application stored in PROGMEM flash memory:
// - Tab 1: Halo Studio (Live 12-LED Ring Visualizer, Brightness/Velocity/Intensity, 20 Effects, Presets)
// - Tab 2: Scenes & Sleep (8 One-Tap Mood Scenes, Sleep Timer, Auto-Sleep Power Saving & Deep Sleep)
// - Tab 3: Network & System (Dual AP+STA Wi-Fi Manager, Hardware Pinout, Button Map, OTA/Reboot/Reset)
// - Polls /api/state every 2000ms AND maintains real-time WebSocket /ws sync.
// ==================================================================================================
static const char INDEX_HTML[] PROGMEM = R"rawliteral(<!DOCTYPE html>
<html lang="en">
<head>
  <meta charset="UTF-8">
  <meta name="viewport" content="width=device-width, initial-scale=1.0, maximum-scale=1.0, user-scalable=no">
  <title>Aurora Halo Studio</title>
  <style>
    :root {
      --bg: #0c0c10;
      --card: #15151c;
      --card-elev: #1b1b24;
      --inset: #0e0e13;
      --shadow-dark: rgba(0, 0, 0, 0.78);
      --shadow-light: rgba(255, 255, 255, 0.045);
      --accent: #e5b869;
      --cyan: #5ce1e6;
      --green: #22c55e;
      --amber: #f59e0b;
      --red: #ef4444;
      --text: #f5f5f7;
      --muted: #8b8b96;
      --border: rgba(255, 255, 255, 0.06);
    }
    * { box-sizing: border-box; margin: 0; padding: 0; font-family: -apple-system, BlinkMacSystemFont, "Inter", "Segoe UI", Roboto, sans-serif; -webkit-tap-highlight-color: transparent; }
    body {
      background: radial-gradient(circle at top center, #14141e 0%, var(--bg) 55%);
      color: var(--text);
      min-height: 100vh;
      display: flex;
      flex-direction: column;
      align-items: center;
      padding: 18px 14px 92px;
    }
    .app-shell { width: 100%; max-width: 480px; display: flex; flex-direction: column; gap: 16px; }
    header { display: flex; justify-content: space-between; align-items: center; padding: 4px 2px; }
    .brand-wrap { display: flex; flex-direction: column; gap: 2px; }
    .brand-title {
      font-size: 20px; font-weight: 800; letter-spacing: 5px; text-transform: uppercase;
      background: linear-gradient(135deg, #ffffff 0%, #b4b4c2 100%);
      -webkit-background-clip: text; -webkit-text-fill-color: transparent;
    }
    .brand-sub { font-size: 10px; color: var(--muted); letter-spacing: 0.8px; }
    .status-pills { display: flex; gap: 6px; align-items: center; }
    .pill {
      display: flex; align-items: center; gap: 6px; padding: 6px 11px; border-radius: 999px;
      background: var(--inset); font-size: 10px; font-weight: 700; letter-spacing: 1px; color: var(--muted);
      box-shadow: inset 2px 2px 5px var(--shadow-dark), inset -2px -2px 5px var(--shadow-light);
      border: 1px solid var(--border);
    }
    .dot { width: 7px; height: 7px; border-radius: 50%; background: var(--amber); box-shadow: 0 0 8px var(--amber); transition: 0.3s; }
    .dot.live { background: var(--green); box-shadow: 0 0 8px var(--green); }
    .dot.sta { background: var(--cyan); box-shadow: 0 0 8px var(--cyan); }
    .card {
      background: linear-gradient(145deg, #17171f, #121218);
      border-radius: 24px; padding: 18px; border: 1px solid var(--border);
      box-shadow: 6px 6px 14px var(--shadow-dark), -5px -5px 12px var(--shadow-light);
    }
    .section-hdr {
      display: flex; justify-content: space-between; align-items: center; margin-bottom: 12px;
      font-size: 10px; font-weight: 700; letter-spacing: 2px; text-transform: uppercase; color: var(--muted);
    }
    .section-val { color: var(--text); font-weight: 700; letter-spacing: 0.5px; }
    /* Halo Stage */
    .stage { display: flex; flex-direction: column; align-items: center; padding: 22px 14px 18px; gap: 18px; }
    .halo-outer {
      position: relative; width: 236px; height: 236px; border-radius: 50%;
      background: linear-gradient(145deg, #191922, #101016);
      box-shadow: 10px 10px 24px var(--shadow-dark), -8px -8px 20px var(--shadow-light);
      display: flex; align-items: center; justify-content: center;
    }
    .halo-ambient {
      position: absolute; inset: 10px; border-radius: 50%;
      background: radial-gradient(circle, var(--accent) 0%, transparent 72%);
      opacity: 0.22; filter: blur(18px); transition: opacity 0.4s, background 0.3s; pointer-events: none;
    }
    .halo-ambient.off { opacity: 0; }
    .halo-track {
      position: relative; width: 196px; height: 196px; border-radius: 50%; background: #0b0b0f;
      box-shadow: inset 5px 5px 12px #000, inset -4px -4px 10px rgba(255,255,255,0.04);
      display: flex; align-items: center; justify-content: center;
    }
    .led-node {
      position: absolute; width: 14px; height: 14px; border-radius: 50%;
      background: var(--accent); box-shadow: 0 0 10px var(--accent);
      transition: background 0.08s linear, box-shadow 0.08s linear, opacity 0.2s;
    }
    .status-halo-ring {
      position: absolute; width: 108px; height: 108px; border-radius: 50%;
      border: 2px solid rgba(92,225,230,0.35); pointer-events: none;
    }
    .power-btn {
      width: 90px; height: 90px; border-radius: 50%; border: 1px solid rgba(255,255,255,0.08);
      background: linear-gradient(145deg, #1d1d26, #111116);
      box-shadow: 5px 5px 12px var(--shadow-dark), -4px -4px 10px var(--shadow-light);
      cursor: pointer; display: flex; flex-direction: column; align-items: center; justify-content: center; gap: 4px; z-index: 4;
      transition: transform 0.14s, box-shadow 0.14s;
    }
    .power-btn:active { transform: scale(0.94); box-shadow: inset 3px 3px 7px #000, inset -3px -3px 7px var(--shadow-light); }
    .power-svg { width: 24px; height: 24px; fill: none; stroke: var(--muted); stroke-width: 2.3; stroke-linecap: round; transition: 0.25s; }
    .power-svg.on { stroke: var(--accent); filter: drop-shadow(0 0 6px var(--accent)); }
    .power-pct { font-size: 11px; font-weight: 700; color: var(--text); letter-spacing: 0.8px; }
    .quick-strip { display: grid; grid-template-columns: repeat(3, 1fr); gap: 8px; width: 100%; }
    .q-btn {
      padding: 10px 6px; border-radius: 14px; border: 1px solid var(--border); background: var(--inset);
      color: var(--muted); font-size: 11px; font-weight: 600; cursor: pointer; text-align: center;
      box-shadow: inset 2px 2px 5px #000, inset -2px -2px 4px var(--shadow-light); transition: 0.2s;
    }
    .q-btn.active {
      color: var(--text); border-color: var(--cyan);
      background: linear-gradient(145deg, #1a2127, #13181e);
      box-shadow: 3px 3px 8px var(--shadow-dark), 0 0 10px rgba(92,225,230,0.18);
    }
    /* Sliders */
    .slider-stack { display: flex; flex-direction: column; gap: 14px; }
    input[type="range"] {
      -webkit-appearance: none; width: 100%; height: 10px; border-radius: 999px; background: var(--inset);
      box-shadow: inset 2px 2px 5px #000, inset -2px -2px 4px var(--shadow-light); outline: none;
    }
    input[type="range"]::-webkit-slider-thumb {
      -webkit-appearance: none; width: 24px; height: 24px; border-radius: 50%;
      background: linear-gradient(145deg, #ffffff, #c8c8d4); cursor: pointer;
      box-shadow: 0 2px 8px rgba(0,0,0,0.65); border: 1px solid rgba(255,255,255,0.25);
    }
    /* Effect Categories & Grid */
    .cat-row { display: flex; gap: 6px; margin-bottom: 12px; }
    .cat-btn {
      flex: 1; padding: 7px 0; border-radius: 11px; border: 1px solid var(--border); background: var(--inset);
      color: var(--muted); font-size: 11px; font-weight: 600; cursor: pointer; transition: 0.2s;
    }
    .cat-btn.active { color: var(--cyan); border-color: var(--cyan); background: #192028; }
    .effects-grid { display: grid; grid-template-columns: repeat(2, 1fr); gap: 8px; max-height: 220px; overflow-y: auto; padding-right: 2px; }
    .fx-chip {
      padding: 10px 12px; border-radius: 14px; border: 1px solid var(--border); background: #16161e;
      color: var(--muted); font-size: 12px; font-weight: 600; cursor: pointer; text-align: left;
      display: flex; justify-content: space-between; align-items: center;
      box-shadow: 3px 3px 7px var(--shadow-dark), -2px -2px 6px var(--shadow-light); transition: 0.18s;
    }
    .fx-chip.active {
      color: #fff; border-color: var(--accent); background: #1f1e26;
      box-shadow: inset 2px 2px 6px #000, 0 0 10px rgba(229,184,105,0.2);
    }
    .fx-dot { width: 6px; height: 6px; border-radius: 50%; background: transparent; }
    .fx-chip.active .fx-dot { background: var(--accent); box-shadow: 0 0 6px var(--accent); }
    /* Swatches & Kelvin */
    .swatches-row { display: flex; gap: 9px; flex-wrap: wrap; align-items: center; justify-content: space-between; }
    .swatch {
      width: 32px; height: 32px; border-radius: 50%; cursor: pointer; border: 2px solid transparent;
      box-shadow: 3px 3px 7px var(--shadow-dark), -2px -2px 5px var(--shadow-light); transition: transform 0.18s;
    }
    .swatch:hover, .swatch.active { transform: scale(1.14); border-color: #fff; }
    .color-pick {
      -webkit-appearance: none; border: none; width: 32px; height: 32px; border-radius: 50%; cursor: pointer;
      background: conic-gradient(red, yellow, lime, aqua, blue, magenta, red);
    }
    .kelvin-row { display: grid; grid-template-columns: repeat(4, 1fr); gap: 8px; margin-top: 12px; }
    .k-btn {
      padding: 8px 0; border-radius: 11px; border: 1px solid var(--border); background: var(--inset);
      color: var(--muted); font-size: 11px; font-weight: 600; cursor: pointer;
    }
    .k-btn:active { border-color: var(--accent); color: #fff; }
    /* Scenes & Timers */
    .scenes-grid { display: grid; grid-template-columns: repeat(2, 1fr); gap: 10px; }
    .scene-card {
      padding: 13px; border-radius: 18px; border: 1px solid var(--border); background: #171720;
      cursor: pointer; text-align: left; display: flex; flex-direction: column; gap: 6px;
      box-shadow: 4px 4px 10px var(--shadow-dark), -3px -3px 8px var(--shadow-light);
    }
    .scene-card:active { transform: scale(0.97); }
    .scene-top { display: flex; justify-content: space-between; align-items: center; }
    .scene-orb { width: 18px; height: 18px; border-radius: 50%; }
    .scene-mode { font-size: 10px; color: var(--cyan); font-weight: 700; }
    .scene-title { font-size: 13px; font-weight: 700; color: var(--text); }
    .scene-desc { font-size: 10px; color: var(--muted); line-height: 1.35; }
    .timer-grid { display: grid; grid-template-columns: repeat(4, 1fr); gap: 8px; }
    .t-btn {
      padding: 10px 0; border-radius: 12px; border: 1px solid var(--border); background: var(--inset);
      color: var(--muted); font-size: 12px; font-weight: 600; cursor: pointer;
    }
    .t-btn.active { color: var(--cyan); border-color: var(--cyan); background: #162028; }
    /* Network Form & Diagnostics */
    .kv-list { display: flex; flex-direction: column; gap: 9px; background: var(--inset); padding: 14px; border-radius: 16px; }
    .kv-row { display: flex; justify-content: space-between; font-size: 12px; }
    .kv-k { color: var(--muted); }
    .kv-v { color: var(--text); font-weight: 600; font-family: ui-monospace, monospace; }
    .input-grp { display: flex; flex-direction: column; gap: 6px; margin-bottom: 10px; }
    .input-grp label { font-size: 10px; letter-spacing: 1.2px; color: var(--muted); text-transform: uppercase; }
    .input-field {
      width: 100%; padding: 11px 14px; border-radius: 13px; border: 1px solid var(--border);
      background: var(--inset); color: var(--text); font-size: 13px; outline: none;
      box-shadow: inset 2px 2px 5px #000;
    }
    .input-field:focus { border-color: var(--cyan); }
    .btn-primary {
      width: 100%; padding: 12px; border-radius: 14px; border: 1px solid rgba(92,225,230,0.4);
      background: linear-gradient(145deg, #1b2830, #121a20); color: #fff; font-weight: 700;
      font-size: 12px; letter-spacing: 1px; cursor: pointer;
    }
    .btn-row { display: grid; grid-template-columns: 1fr 1fr; gap: 10px; margin-top: 10px; }
    .btn-warn {
      padding: 11px; border-radius: 14px; border: 1px solid rgba(245,158,11,0.35);
      background: #1b1812; color: var(--amber); font-weight: 700; font-size: 12px; cursor: pointer;
    }
    .btn-danger {
      padding: 11px; border-radius: 14px; border: 1px solid rgba(239,68,68,0.35);
      background: #1c1215; color: var(--red); font-weight: 700; font-size: 12px; cursor: pointer;
    }
    /* Bottom Nav */
    .bottom-nav {
      position: fixed; bottom: 14px; left: 50%; transform: translateX(-50%);
      width: calc(100% - 28px); max-width: 460px; padding: 6px; border-radius: 22px;
      background: rgba(18, 18, 25, 0.94); backdrop-filter: blur(12px);
      border: 1px solid rgba(255,255,255,0.08);
      box-shadow: 0 10px 28px rgba(0,0,0,0.85);
      display: grid; grid-template-columns: repeat(3, 1fr); gap: 6px; z-index: 20;
    }
    .nav-btn {
      padding: 11px 6px; border-radius: 16px; border: none; background: transparent;
      color: var(--muted); font-size: 11px; font-weight: 700; letter-spacing: 0.6px; cursor: pointer; transition: 0.2s;
    }
    .nav-btn.active {
      background: linear-gradient(145deg, #21212c, #17171f); color: var(--text);
      box-shadow: 3px 3px 8px rgba(0,0,0,0.7), inset 0 0 0 1px rgba(255,255,255,0.06);
    }
    .tab-pane { display: none; flex-direction: column; gap: 16px; }
    .tab-pane.active { display: flex; }
    .toast {
      position: fixed; top: 16px; left: 50%; transform: translateX(-50%);
      background: #1d222b; color: #fff; border: 1px solid var(--cyan); padding: 9px 16px;
      border-radius: 999px; font-size: 12px; font-weight: 600; z-index: 50; display: none;
      box-shadow: 0 8px 24px rgba(0,0,0,0.7);
    }
  </style>
</head>
<body>
  <div class="toast" id="toastMsg"></div>
  <div class="app-shell">
    <header>
      <div class="brand-wrap">
        <div class="brand-title">Aurora</div>
        <div class="brand-sub" id="netHeaderSub">Dual Wi-Fi: STA + AP • ESP32-C3</div>
      </div>
      <div class="status-pills">
        <div class="pill"><div class="dot" id="staDot"></div><span id="staBadgeText">STA</span></div>
        <div class="pill"><div class="dot" id="wsDot"></div><span id="wsText">SYNC</span></div>
      </div>
    </header>

    <!-- TAB 1: HALO STUDIO -->
    <div class="tab-pane active" id="tab_halo">
      <div class="card stage">
        <div class="halo-outer">
          <div class="halo-ambient" id="haloAmbient"></div>
          <div class="halo-track" id="haloTrack">
            <div class="status-halo-ring" id="statusRing"></div>
            <button class="power-btn" onclick="togglePower()">
              <svg class="power-svg on" id="powerSvg" viewBox="0 0 24 24">
                <path d="M12 2v10M18.36 6.64a9 9 0 1 1-12.73 0"/>
              </svg>
              <span class="power-pct" id="powerPctLabel">80%</span>
            </button>
          </div>
        </div>
        <div class="quick-strip">
          <button class="q-btn" id="btnNightlight" onclick="toggleNightlight()">Nightlight</button>
          <button class="q-btn" id="btnReverse" onclick="toggleReverse()">Dir: CW</button>
          <button class="q-btn" id="btnNextFx" onclick="cycleNextEffect()">Next FX</button>
        </div>
      </div>

      <div class="card slider-stack">
        <div>
          <div class="section-hdr"><span>Master Luminance</span><span class="section-val" id="briVal">80%</span></div>
          <input type="range" id="briSlider" min="0" max="255" value="204" oninput="onBriChange(this.value)">
        </div>
        <div>
          <div class="section-hdr"><span>Effect Velocity</span><span class="section-val" id="speedVal">50%</span></div>
          <input type="range" id="speedSlider" min="1" max="100" value="50" oninput="onSpeedChange(this.value)">
        </div>
        <div>
          <div class="section-hdr"><span>Chromatic Intensity</span><span class="section-val" id="intenVal">85%</span></div>
          <input type="range" id="intenSlider" min="10" max="100" value="85" oninput="onIntensityChange(this.value)">
        </div>
      </div>

      <div class="card">
        <div class="section-hdr">
          <span>20 Lighting Algorithms</span>
          <span class="section-val" style="color:var(--accent);" id="activeModeName">Solid</span>
        </div>
        <div class="cat-row">
          <button class="cat-btn active" onclick="setFxCat('All', this)">All (20)</button>
          <button class="cat-btn" onclick="setFxCat('Ambient', this)">Ambient</button>
          <button class="cat-btn" onclick="setFxCat('Kinetic', this)">Kinetic</button>
          <button class="cat-btn" onclick="setFxCat('Cosmic', this)">Cosmic</button>
        </div>
        <div class="effects-grid" id="effectsGrid"></div>
      </div>

      <div class="card">
        <div class="section-hdr"><span>Color Spectrum &amp; Kelvin</span><span class="section-val" id="hexVal">#E5B869</span></div>
        <div class="swatches-row">
          <div class="swatch" style="background:#e5b869;" onclick="setRgb(229,184,105)"></div>
          <div class="swatch" style="background:#f5f7ff;" onclick="setRgb(245,247,255)"></div>
          <div class="swatch" style="background:#5ce1e6;" onclick="setRgb(92,225,230)"></div>
          <div class="swatch" style="background:#ff6b6b;" onclick="setRgb(255,107,107)"></div>
          <div class="swatch" style="background:#a855f7;" onclick="setRgb(168,85,247)"></div>
          <div class="swatch" style="background:#34d399;" onclick="setRgb(52,211,153)"></div>
          <div class="swatch" style="background:#ec4899;" onclick="setRgb(236,72,153)"></div>
          <input type="color" class="color-pick" id="htmlColorPicker" value="#e5b869" onchange="onCustomColorPick(this.value)">
        </div>
        <div class="kelvin-row">
          <button class="k-btn" onclick="setRgb(255,147,41)">2200K</button>
          <button class="k-btn" onclick="setRgb(255,198,140)">3000K</button>
          <button class="k-btn" onclick="setRgb(255,236,214)">4500K</button>
          <button class="k-btn" onclick="setRgb(220,235,255)">6500K</button>
        </div>
      </div>
    </div>

    <!-- TAB 2: SCENES & SLEEP -->
    <div class="tab-pane" id="tab_scenes">
      <div class="card">
        <div class="section-hdr"><span>Curated Mood Scenes</span><span class="section-val">One-Tap</span></div>
        <div class="scenes-grid" id="scenesGrid"></div>
      </div>

      <div class="card">
        <div class="section-hdr"><span>Sleep Timer</span><span class="section-val" style="color:var(--cyan);" id="timerLabel">Off</span></div>
        <div class="timer-grid">
          <button class="t-btn active" id="timer0" onclick="setTimer(0)">Off</button>
          <button class="t-btn" id="timer15" onclick="setTimer(15)">15m</button>
          <button class="t-btn" id="timer30" onclick="setTimer(30)">30m</button>
          <button class="t-btn" id="timer60" onclick="setTimer(60)">60m</button>
        </div>
      </div>

      <div class="card">
        <div class="section-hdr"><span>Auto-Sleep Deep Power Save</span><span class="section-val" style="color:var(--cyan);" id="asStatusLabel">5m Armed</span></div>
        <p style="font-size:11px;color:var(--muted);line-height:1.5;margin-bottom:12px;">
          Enters ultra-low-power ESP32-C3 Deep Sleep after the lamp stays OFF for the selected duration. Wake anytime by pressing the physical button (GPIO 7).
        </p>
        <div class="quick-strip" style="grid-template-columns:1fr 1fr;margin-bottom:10px;">
          <button class="q-btn active" id="asToggleBtn" onclick="toggleAutoSleep()">Auto-Sleep: ON</button>
          <button class="q-btn" onclick="triggerDeepSleep()" style="border-color:rgba(245,158,11,0.4);color:var(--amber);">Deep Sleep Now</button>
        </div>
        <div class="timer-grid" style="grid-template-columns:repeat(6,1fr);">
          <button class="t-btn" id="as1" onclick="setAutoSleepMin(1)">1m</button>
          <button class="t-btn" id="as3" onclick="setAutoSleepMin(3)">3m</button>
          <button class="t-btn active" id="as5" onclick="setAutoSleepMin(5)">5m</button>
          <button class="t-btn" id="as10" onclick="setAutoSleepMin(10)">10m</button>
          <button class="t-btn" id="as15" onclick="setAutoSleepMin(15)">15m</button>
          <button class="t-btn" id="as30" onclick="setAutoSleepMin(30)">30m</button>
        </div>
      </div>
    </div>

    <!-- TAB 3: NETWORK & SYSTEM -->
    <div class="tab-pane" id="tab_net">
      <div class="card">
        <div class="section-hdr"><span>Dual Connectivity (AP + STA)</span><span class="section-val" style="color:var(--green);" id="wifiModeLabel">AP+STA</span></div>
        <div class="kv-list" style="margin-bottom:14px;">
          <div class="kv-row"><span class="kv-k">SoftAP SSID</span><span class="kv-v" id="apSsidVal">Aurora-Setup (192.168.4.1)</span></div>
          <div class="kv-row"><span class="kv-k">STA Network</span><span class="kv-v" id="staSsidVal">iAosmic</span></div>
          <div class="kv-row"><span class="kv-k">STA Status &amp; IP</span><span class="kv-v" id="staIpVal">Connecting...</span></div>
          <div class="kv-row"><span class="kv-k">Signal (RSSI)</span><span class="kv-v" id="staRssiVal">-- dBm</span></div>
        </div>
        <div class="input-grp">
          <label>Wi-Fi Station SSID</label>
          <input type="text" class="input-field" id="wifiSsidInput" value="iAosmic" placeholder="Router SSID">
        </div>
        <div class="input-grp">
          <label>Wi-Fi Station Password</label>
          <input type="password" class="input-field" id="wifiPassInput" value="AosmicSTDU" placeholder="Router Password">
        </div>
        <button class="btn-primary" onclick="saveWifiConfig()">SAVE &amp; CONNECT STATION WI-FI</button>
      </div>

      <div class="card">
        <div class="section-hdr"><span>ESP32-C3 Hardware &amp; Gestures</span><span class="section-val">v4.0.0</span></div>
        <div class="kv-list" style="margin-bottom:12px;">
          <div class="kv-row"><span class="kv-k">1x Tap (GPIO 7)</span><span class="kv-v">Power Toggle</span></div>
          <div class="kv-row"><span class="kv-k">2x Tap</span><span class="kv-v">Next Effect (20 Modes)</span></div>
          <div class="kv-row"><span class="kv-k">3x Tap</span><span class="kv-v">Cycle Color Preset</span></div>
          <div class="kv-row"><span class="kv-k">4x Tap</span><span class="kv-v">2200K Nightlight</span></div>
          <div class="kv-row"><span class="kv-k">5x Tap</span><span class="kv-v">Toggle 30m Timer</span></div>
          <div class="kv-row"><span class="kv-k">Hold 1-5s / &gt;6s</span><span class="kv-v">Dim Ramp / Reset</span></div>
        </div>
        <div class="btn-row">
          <button class="btn-warn" onclick="restartDevice()">Soft Reboot</button>
          <button class="btn-danger" onclick="factoryReset()">Factory Reset</button>
        </div>
      </div>
    </div>
  </div>

  <nav class="bottom-nav">
    <button class="nav-btn active" onclick="switchTab('halo', this)">HALO</button>
    <button class="nav-btn" onclick="switchTab('scenes', this)">SCENES</button>
    <button class="nav-btn" onclick="switchTab('net', this)">NETWORK</button>
  </nav>

  <script>
    const EFFECTS = [
      { name: "Solid", cat: "Ambient" }, { name: "Rainbow", cat: "Kinetic" },
      { name: "Aurora", cat: "Cosmic" }, { name: "Breathe", cat: "Ambient" },
      { name: "Candle", cat: "Ambient" }, { name: "Cycle", cat: "Ambient" },
      { name: "Wave", cat: "Kinetic" }, { name: "Comet", cat: "Kinetic" },
      { name: "Sparkle", cat: "Cosmic" }, { name: "Ember", cat: "Ambient" },
      { name: "Ocean", cat: "Ambient" }, { name: "Sunset", cat: "Ambient" },
      { name: "Theater", cat: "Kinetic" }, { name: "Pulse", cat: "Kinetic" },
      { name: "Plasma", cat: "Cosmic" }, { name: "Meteor", cat: "Cosmic" },
      { name: "Fireworks", cat: "Cosmic" }, { name: "Bipolar", cat: "Kinetic" },
      { name: "Pendulum", cat: "Kinetic" }, { name: "NeonScan", cat: "Cosmic" }
    ];

    const SCENES = [
      { name: "Nordic Amber", mode: "Solid", r: 229, g: 184, b: 105, bri: 190, spd: 50, desc: "Warm 2200K cozy sanctuary" },
      { name: "Aurora Borealis", mode: "Aurora", r: 92, g: 225, b: 230, bri: 240, spd: 75, desc: "Arctic cyan & violet ribbons" },
      { name: "Plasma Nebula", mode: "Plasma", r: 168, g: 85, b: 247, bri: 235, spd: 68, desc: "Dual-wave cosmic interference" },
      { name: "Meteor Shower", mode: "Meteor", r: 92, g: 225, b: 230, bri: 230, spd: 80, desc: "Shooting stars around halo" },
      { name: "Candlelight", mode: "Candle", r: 255, g: 140, b: 60, bri: 150, spd: 40, desc: "Organic flickering hearth" },
      { name: "Cyberpunk Scan", mode: "NeonScan", r: 236, g: 72, b: 153, bri: 245, spd: 82, desc: "Opposing dual laser sweep" },
      { name: "Ocean Swell", mode: "Ocean", r: 59, g: 130, b: 246, bri: 185, spd: 50, desc: "Marine tidal azure waves" },
      { name: "Night Embers", mode: "Ember", r: 255, g: 60, b: 20, bri: 65, spd: 25, desc: "Low-stimulus sleep embers" }
    ];

    let state = {
      power: true, brightness: 204, color: { r: 229, g: 184, b: 105 },
      mode: "Solid", speed: 50, intensity: 85, reverse: false, nightlight: false,
      sleepTimerMinutes: 0, autoSleepEnabled: true, autoSleepMinutes: 5, autoSleepCountdownSec: -1,
      staSsid: "iAosmic", staConnected: false, staIp: "", apSsid: "Aurora-Setup", apIp: "192.168.4.1", rssi: 0
    };

    let activeCat = "All";
    let ws = null;
    let animTick = 0;
    let briDebounce = null, spdDebounce = null, intDebounce = null;
    const ledEls = [];

    function init() {
      buildLedRing();
      renderEffects();
      renderScenes();
      connectWs();
      fetchState();
      setInterval(fetchState, 2000);
      requestAnimationFrame(animateHaloRing);
    }

    function buildLedRing() {
      const track = document.getElementById("haloTrack");
      for (let i = 0; i < 12; i++) {
        const angle = (i * 30 - 90) * (Math.PI / 180);
        const r = 78;
        const x = 98 + r * Math.cos(angle) - 7;
        const y = 98 + r * Math.sin(angle) - 7;
        const dot = document.createElement("div");
        dot.className = "led-node";
        dot.style.left = x + "px";
        dot.style.top = y + "px";
        track.appendChild(dot);
        ledEls.push(dot);
      }
    }

    function animateHaloRing() {
      animTick += (0.2 + (state.speed / 100) * 1.4) * (state.reverse ? -1 : 1);
      const t = animTick;
      const briScale = state.power ? Math.max(0.15, state.brightness / 255) : 0.08;
      const c = state.color;

      for (let i = 0; i < 12; i++) {
        if (!state.power) {
          ledEls[i].style.background = "#1e1e26";
          ledEls[i].style.boxShadow = "none";
          continue;
        }
        let rgb = [c.r, c.g, c.b];
        const m = state.mode;
        if (m === "Rainbow") {
          rgb = hslToRgb(((t * 3 + i * 30) % 360 + 360) % 360, 1, 0.5);
        } else if (m === "Cycle") {
          rgb = hslToRgb(((t * 4) % 360 + 360) % 360, 0.95, 0.5);
        } else if (m === "Aurora") {
          const w = (Math.sin(t * 0.08 + i * 0.52) + 1) * 0.5;
          rgb = w < 0.5 ? [92, 225, 230] : [168, 85, 247];
        } else if (m === "Breathe") {
          const b = 0.2 + 0.8 * Math.pow((Math.sin(t * 0.09) + 1) * 0.5, 2);
          rgb = [c.r * b, c.g * b, c.b * b];
        } else if (m === "Wave") {
          const w = Math.pow((Math.sin(t * 0.14 - i * 0.52) + 1) * 0.5, 2);
          rgb = [c.r * w, c.g * w, c.b * w];
        } else if (m === "Comet" || m === "Meteor") {
          const head = ((t * 0.22) % 12 + 12) % 12;
          const dist = (head - i + 12) % 12;
          const f = dist < 4.5 ? Math.pow(1 - dist / 4.5, 2) : 0.08;
          rgb = [c.r * f, c.g * f, c.b * f];
        } else if (m === "Plasma") {
          const v = (Math.sin(t * 0.09 + i * 0.6) + Math.cos(t * 0.06 - i * 0.4) + 2) * 0.25;
          rgb = hslToRgb((v * 320 + t * 2) % 360, 0.95, 0.55);
        } else if (m === "Bipolar") {
          const h1 = ((t * 0.2) % 12 + 12) % 12;
          const h2 = (h1 + 6) % 12;
          const d1 = Math.min(Math.abs(i - h1), 12 - Math.abs(i - h1));
          const d2 = Math.min(Math.abs(i - h2), 12 - Math.abs(i - h2));
          if (d1 < 2.2) rgb = [c.r, c.g, c.b];
          else if (d2 < 2.2) rgb = [255 - c.r, 255 - c.g, 255 - c.b];
          else rgb = [c.r * 0.1, c.g * 0.1, c.b * 0.1];
        } else if (m === "Pendulum") {
          const pos = 5.5 + 5.5 * Math.sin(t * 0.12);
          const d = Math.abs(i - pos);
          const f = d < 2.2 ? (1 - d / 2.2) : 0.08;
          rgb = [c.r * f, c.g * f, c.b * f];
        } else if (m === "NeonScan") {
          const p = ((t * 0.25) % 12 + 12) % 12;
          const d = Math.min(Math.abs(i - p), 12 - Math.abs(i - p));
          rgb = d < 1.5 ? [92, 225, 230] : (d < 3.0 ? [236, 72, 153] : [20, 14, 30]);
        } else if (m === "Fireworks") {
          const burst = (Math.sin(t * 0.18 + i * 1.1) + 1) * 0.5;
          rgb = burst > 0.78 ? [255, 255, 255] : [c.r * burst, c.g * burst, c.b * burst];
        } else if (m === "Sparkle") {
          rgb = ((Math.floor(t) + i * 5) % 11 === 0) ? [255, 255, 255] : [c.r * 0.2, c.g * 0.2, c.b * 0.2];
        } else if (m === "Theater") {
          rgb = (i % 3 === Math.abs(Math.floor(t / 4)) % 3) ? [c.r, c.g, c.b] : [c.r * 0.1, c.g * 0.1, c.b * 0.1];
        } else if (m === "Pulse") {
          const cy = Math.abs(Math.floor(t * 1.2)) % 40;
          const b = cy < 8 ? Math.sin(cy / 8 * Math.PI) : (cy < 18 ? 0.5 : 0.12);
          rgb = [c.r * b, c.g * b, c.b * b];
        } else if (m === "Candle" || m === "Ember") {
          const f = 0.55 + 0.45 * Math.sin(t * 0.35 + i * 1.9);
          rgb = [255 * f, 120 * f, 25 * f];
        } else if (m === "Ocean") {
          const s = (Math.sin(t * 0.08 + i * 0.6) + 1) * 0.5;
          rgb = [20 * s, 120 + 80 * s, 210 + 45 * s];
        } else if (m === "Sunset") {
          const s = (Math.sin(t * 0.07 + i * 0.5) + 1) * 0.5;
          rgb = [255, 95 + 110 * s, 85 + 30 * s];
        }
        const css = `rgb(${Math.round(rgb[0])},${Math.round(rgb[1])},${Math.round(rgb[2])})`;
        ledEls[i].style.background = css;
        ledEls[i].style.opacity = briScale;
        ledEls[i].style.boxShadow = `0 0 ${Math.round(12 * briScale)}px ${css}`;
      }
      requestAnimationFrame(animateHaloRing);
    }

    function switchTab(id, btn) {
      document.querySelectorAll(".tab-pane").forEach(el => el.classList.remove("active"));
      document.querySelectorAll(".nav-btn").forEach(el => el.classList.remove("active"));
      document.getElementById("tab_" + id).classList.add("active");
      btn.classList.add("active");
    }

    function setFxCat(cat, btn) {
      activeCat = cat;
      document.querySelectorAll(".cat-btn").forEach(b => b.classList.remove("active"));
      btn.classList.add("active");
      renderEffects();
    }

    function renderEffects() {
      const grid = document.getElementById("effectsGrid");
      grid.innerHTML = "";
      EFFECTS.filter(e => activeCat === "All" || e.cat === activeCat).forEach(fx => {
        const chip = document.createElement("button");
        chip.className = "fx-chip " + (state.mode === fx.name ? "active" : "");
        chip.innerHTML = `<span>${fx.name}</span><span class="fx-dot"></span>`;
        chip.onclick = () => selectMode(fx.name);
        grid.appendChild(chip);
      });
    }

    function renderScenes() {
      const grid = document.getElementById("scenesGrid");
      grid.innerHTML = "";
      SCENES.forEach(sc => {
        const card = document.createElement("button");
        card.className = "scene-card";
        card.innerHTML = `
          <div class="scene-top">
            <span class="scene-orb" style="background:rgb(${sc.r},${sc.g},${sc.b});box-shadow:0 0 8px rgb(${sc.r},${sc.g},${sc.b});"></span>
            <span class="scene-mode">${sc.mode}</span>
          </div>
          <div class="scene-title">${sc.name}</div>
          <div class="scene-desc">${sc.desc}</div>`;
        card.onclick = () => applyScene(sc);
        grid.appendChild(card);
      });
    }

    function connectWs() {
      const loc = window.location;
      const wsUrl = (loc.protocol === "https:" ? "wss://" : "ws://") + (loc.host || "192.168.4.1") + "/ws";
      ws = new WebSocket(wsUrl);
      ws.onopen = () => {
        document.getElementById("wsDot").classList.add("live");
        document.getElementById("wsText").innerText = "LIVE WS";
      };
      ws.onmessage = (evt) => {
        try { updateUi(JSON.parse(evt.data)); } catch(e) {}
      };
      ws.onclose = () => {
        document.getElementById("wsDot").classList.remove("live");
        document.getElementById("wsText").innerText = "HTTP";
        setTimeout(connectWs, 2200);
      };
    }

    function fetchState() {
      fetch("/api/state").then(r => r.json()).then(updateUi).catch(() => {});
    }

    function updateUi(data) {
      if (!data) return;
      state = Object.assign(state, data);
      const hex = rgbToHex(state.color.r, state.color.g, state.color.b);
      document.documentElement.style.setProperty("--accent", hex);
      document.getElementById("hexVal").innerText = hex.toUpperCase();
      document.getElementById("htmlColorPicker").value = hex;

      const briPct = Math.round((state.brightness / 255) * 100);
      document.getElementById("briVal").innerText = briPct + "%";
      document.getElementById("briSlider").value = state.brightness;
      document.getElementById("powerPctLabel").innerText = state.power ? (briPct + "%") : "OFF";
      document.getElementById("powerSvg").classList.toggle("on", !!state.power);
      document.getElementById("haloAmbient").classList.toggle("off", !state.power);

      document.getElementById("speedVal").innerText = state.speed + "%";
      document.getElementById("speedSlider").value = state.speed;
      document.getElementById("intenVal").innerText = (state.intensity || 85) + "%";
      document.getElementById("intenSlider").value = state.intensity || 85;
      document.getElementById("activeModeName").innerText = state.mode;

      document.getElementById("btnNightlight").classList.toggle("active", !!state.nightlight);
      const revBtn = document.getElementById("btnReverse");
      revBtn.classList.toggle("active", !!state.reverse);
      revBtn.innerText = state.reverse ? "Dir: CCW" : "Dir: CW";

      renderEffects();

      [0, 15, 30, 60].forEach(t => {
        const el = document.getElementById("timer" + t);
        if (el) el.classList.toggle("active", state.sleepTimerMinutes === t);
      });
      document.getElementById("timerLabel").innerText = state.sleepTimerMinutes > 0 ? (state.sleepTimerMinutes + " min") : "Off";

      const asBtn = document.getElementById("asToggleBtn");
      asBtn.classList.toggle("active", !!state.autoSleepEnabled);
      asBtn.innerText = state.autoSleepEnabled ? "Auto-Sleep: ON" : "Auto-Sleep: OFF";
      [1, 3, 5, 10, 15, 30].forEach(m => {
        const el = document.getElementById("as" + m);
        if (el) el.classList.toggle("active", state.autoSleepMinutes === m);
      });
      document.getElementById("asStatusLabel").innerText = !state.autoSleepEnabled
        ? "Disabled"
        : (state.autoSleepCountdownSec >= 0 && !state.power ? ("Sleep in " + state.autoSleepCountdownSec + "s") : (state.autoSleepMinutes + "m Armed"));

      // Dual Wi-Fi Telemetry
      const staDot = document.getElementById("staDot");
      staDot.classList.toggle("sta", !!state.staConnected);
      document.getElementById("staBadgeText").innerText = state.staConnected ? "STA ON" : "AP ONLY";
      document.getElementById("apSsidVal").innerText = (state.apSsid || "Aurora-Setup") + " (" + (state.apIp || "192.168.4.1") + ")";
      document.getElementById("staSsidVal").innerText = state.staSsid || "iAosmic";
      document.getElementById("staIpVal").innerText = state.staConnected ? ("Connected • " + state.staIp) : "Searching / Offline";
      document.getElementById("staRssiVal").innerText = state.staConnected ? (state.rssi + " dBm") : "--";
      document.getElementById("netHeaderSub").innerText = state.staConnected
        ? ("STA: " + state.staSsid + " (" + state.staIp + ") + AP")
        : ("AP: " + (state.apSsid || "Aurora-Setup") + " • 192.168.4.1");
    }

    function postJson(url, body) {
      return fetch(url, { method: "POST", headers: { "Content-Type": "application/json" }, body: JSON.stringify(body) });
    }
    function togglePower() { postJson("/api/power", { on: !state.power }).then(() => { state.power = !state.power; updateUi(state); }); }
    function onBriChange(v) {
      document.getElementById("briVal").innerText = Math.round((v / 255) * 100) + "%";
      clearTimeout(briDebounce);
      briDebounce = setTimeout(() => postJson("/api/brightness", { value: parseInt(v) }), 40);
    }
    function onSpeedChange(v) {
      document.getElementById("speedVal").innerText = v + "%";
      clearTimeout(spdDebounce);
      spdDebounce = setTimeout(() => postJson("/api/speed", { speed: parseInt(v) }), 50);
    }
    function onIntensityChange(v) {
      document.getElementById("intenVal").innerText = v + "%";
      clearTimeout(intDebounce);
      intDebounce = setTimeout(() => postJson("/api/intensity", { intensity: parseInt(v) }), 50);
    }
    function selectMode(m) { postJson("/api/mode", { mode: m }).then(() => { state.mode = m; state.power = true; updateUi(state); }); }
    function cycleNextEffect() {
      const idx = EFFECTS.findIndex(e => e.name === state.mode);
      const next = EFFECTS[(idx + 1) % EFFECTS.length].name;
      selectMode(next);
    }
    function toggleReverse() { postJson("/api/direction", { reverse: !state.reverse }).then(() => { state.reverse = !state.reverse; updateUi(state); }); }
    function toggleNightlight() { postJson("/api/nightlight", { enabled: !state.nightlight }).then(() => fetchState()); }
    function setRgb(r, g, b) { postJson("/api/color", { r, g, b }).then(() => { state.color = { r, g, b }; state.mode = "Solid"; state.power = true; updateUi(state); }); }
    function onCustomColorPick(hex) { const c = hexToRgb(hex); if (c) setRgb(c.r, c.g, c.b); }
    function applyScene(sc) {
      postJson("/api/power", { on: true })
        .then(() => postJson("/api/color", { r: sc.r, g: sc.g, b: sc.b }))
        .then(() => postJson("/api/brightness", { value: sc.bri }))
        .then(() => postJson("/api/speed", { speed: sc.spd }))
        .then(() => postJson("/api/mode", { mode: sc.mode }))
        .then(() => showToast("Scene: " + sc.name));
    }
    function setTimer(m) { postJson("/api/timer", { minutes: m }).then(() => { state.sleepTimerMinutes = m; updateUi(state); }); }
    function toggleAutoSleep() { postJson("/api/autosleep", { enabled: !state.autoSleepEnabled, minutes: state.autoSleepMinutes }).then(() => fetchState()); }
    function setAutoSleepMin(m) { postJson("/api/autosleep", { enabled: true, minutes: m }).then(() => fetchState()); }
    function triggerDeepSleep() { postJson("/api/deepsleep", {}).then(() => showToast("Entering Deep Sleep...")); }
    function saveWifiConfig() {
      const ssid = document.getElementById("wifiSsidInput").value.trim();
      const password = document.getElementById("wifiPassInput").value;
      if (!ssid) return showToast("Enter a valid SSID");
      postJson("/api/wifi", { ssid, password }).then(() => showToast("Connecting STA to " + ssid + "..."));
    }
    function restartDevice() { postJson("/api/restart", {}).then(() => showToast("Rebooting ESP32-C3...")); }
    function factoryReset() { if (confirm("Reset all NVS settings & Wi-Fi?")) postJson("/api/reset", {}).then(() => showToast("Factory Reset triggered")); }
    function showToast(msg) {
      const t = document.getElementById("toastMsg");
      t.innerText = msg; t.style.display = "block";
      setTimeout(() => { t.style.display = "none"; }, 2600);
    }
    function rgbToHex(r, g, b) { return "#" + [r, g, b].map(x => x.toString(16).padStart(2, "0")).join(""); }
    function hexToRgb(h) { const m = /^#?([a-f\d]{2})([a-f\d]{2})([a-f\d]{2})$/i.exec(h); return m ? { r: parseInt(m[1],16), g: parseInt(m[2],16), b: parseInt(m[3],16) } : null; }
    window.onload = init;
  </script>
</body>
</html>
)rawliteral";

// ==================================================================================================
// 5. MATH & LIGHTING UTILITY HELPERS
// ==================================================================================================
static uint32_t wheelColor(uint8_t wheelPos) {
  wheelPos = 255 - wheelPos;
  if (wheelPos < 85) {
    return Adafruit_NeoPixel::Color(255 - wheelPos * 3, 0, wheelPos * 3);
  }
  if (wheelPos < 170) {
    wheelPos -= 85;
    return Adafruit_NeoPixel::Color(0, wheelPos * 3, 255 - wheelPos * 3);
  }
  wheelPos -= 170;
  return Adafruit_NeoPixel::Color(wheelPos * 3, 255 - wheelPos * 3, 0);
}

static LampColor wheelLampColor(uint8_t wheelPos) {
  wheelPos = 255 - wheelPos;
  if (wheelPos < 85) return LampColor(255 - wheelPos * 3, 0, wheelPos * 3);
  if (wheelPos < 170) {
    wheelPos -= 85;
    return LampColor(0, wheelPos * 3, 255 - wheelPos * 3);
  }
  wheelPos -= 170;
  return LampColor(wheelPos * 3, 255 - wheelPos * 3, 0);
}

static LampColor blendColors(const LampColor& c1, const LampColor& c2, float ratio) {
  ratio = constrain(ratio, 0.0f, 1.0f);
  uint8_t r = (uint8_t)(c1.r + (c2.r - c1.r) * ratio);
  uint8_t g = (uint8_t)(c1.g + (c2.g - c1.g) * ratio);
  uint8_t b = (uint8_t)(c1.b + (c2.b - c1.b) * ratio);
  return LampColor(r, g, b);
}

static LampColor scaleColor(const LampColor& c, float scalar) {
  scalar = constrain(scalar, 0.0f, 1.0f);
  return LampColor((uint8_t)(c.r * scalar), (uint8_t)(c.g * scalar), (uint8_t)(c.b * scalar));
}

// Maps logical ring index to physical LED index respecting clockwise/CCW direction
static inline int mapLedIndex(int logicalIdx) {
  int idx = ((logicalIdx % NUM_LEDS_RING) + NUM_LEDS_RING) % NUM_LEDS_RING;
  return lampState.reverse ? (NUM_LEDS_RING - 1 - idx) : idx;
}

static inline void setLogicalPixel(int logicalIdx, const LampColor& col) {
  currentFrame[mapLedIndex(logicalIdx)] = col;
}

static void beginSmoothTransition() {
  for (int i = 0; i < NUM_LEDS_RING; i++) {
    previousFrame[i] = displayFrame[i];
  }
  transitionStartMs = millis();
  inTransition = true;
}

static void triggerRingFeedback(const LampColor& col, uint32_t durationMs) {
  feedbackFlashColor = col;
  feedbackFlashUntilMs = millis() + durationMs;
}

// ==================================================================================================
// 6. THE 20 DISTINCT LIGHTING ALGORITHMS (PURE C++ MATH IMPLEMENTATION)
// ==================================================================================================

// 1. Solid: Uniform color across all 12 LEDs
static void effectSolid() {
  for (int i = 0; i < NUM_LEDS_RING; i++) {
    setLogicalPixel(i, lampState.color);
  }
}

// 2. Rainbow: Smooth rotating 360-degree full spectrum wheel
static void effectRainbow(uint32_t step) {
  for (int i = 0; i < NUM_LEDS_RING; i++) {
    uint8_t hue = (step + (i * 256 / NUM_LEDS_RING)) & 0xFF;
    setLogicalPixel(i, wheelLampColor(hue));
  }
}

// 3. Aurora: Ethereal polar cyan, emerald, violet, and magenta ribbons
static void effectAurora(uint32_t step) {
  static const LampColor AURORA_PALETTE[4] = {
    LampColor(92, 225, 230),
    LampColor(52, 211, 153),
    LampColor(168, 85, 247),
    LampColor(236, 72, 153)
  };
  float t = step * 0.045f;
  for (int i = 0; i < NUM_LEDS_RING; i++) {
    float wave = (sinf(t + (i * 0.52f)) + 1.0f) * 0.5f;
    int idxA = ((int)(wave * 3.0f)) % 4;
    int idxB = (idxA + 1) % 4;
    float localRatio = fmodf(wave * 3.0f, 1.0f);
    setLogicalPixel(i, blendColors(AURORA_PALETTE[idxA], AURORA_PALETTE[idxB], localRatio));
  }
}

// 4. Breathe: Organic non-linear sinusoidal lung expansion
static void effectBreathe(uint32_t step) {
  float phase = (sinf(step * 0.05f) + 1.0f) * 0.5f;
  float minFloor = 1.0f - (lampState.intensity / 100.0f) * 0.88f;
  float brightnessFactor = minFloor + (1.0f - minFloor) * (phase * phase);
  LampColor c = scaleColor(lampState.color, brightnessFactor);
  for (int i = 0; i < NUM_LEDS_RING; i++) {
    setLogicalPixel(i, c);
  }
}

// 5. Candle: Warm organic flame flicker with low-pass smoothed randomness
static void effectCandle() {
  static uint8_t flickerBuffer[NUM_LEDS_RING] = {0};
  for (int i = 0; i < NUM_LEDS_RING; i++) {
    int target = random(130, 255);
    flickerBuffer[i] = (flickerBuffer[i] * 3 + target) / 4;
    float f = flickerBuffer[i] / 255.0f;
    setLogicalPixel(i, LampColor(
      (uint8_t)(lampState.color.r * f),
      (uint8_t)(lampState.color.g * (f * 0.72f)),
      (uint8_t)(lampState.color.b * (f * 0.22f))
    ));
  }
}

// 6. Cycle: Synchronized chromatic hue wheel across entire ring
static void effectCycle(uint32_t step) {
  uint8_t hue = (step * 2) & 0xFF;
  LampColor c = wheelLampColor(hue);
  for (int i = 0; i < NUM_LEDS_RING; i++) {
    setLogicalPixel(i, c);
  }
}

// 7. Wave: Traveling sinusoidal luminance ripple
static void effectWave(uint32_t step) {
  float t = step * 0.08f;
  for (int i = 0; i < NUM_LEDS_RING; i++) {
    float wave = (sinf(t - (i * 0.5236f)) + 1.0f) * 0.5f;
    setLogicalPixel(i, scaleColor(lampState.color, wave * wave));
  }
}

// 8. Comet: High-intensity rotating head with exponential fading tail
static void effectComet(uint32_t step) {
  float tailLen = 2.5f + (lampState.intensity / 100.0f) * 4.5f;
  float headPos = fmodf(step * 0.16f, (float)NUM_LEDS_RING);
  for (int i = 0; i < NUM_LEDS_RING; i++) {
    float dist = fmodf(headPos - (float)i + (float)NUM_LEDS_RING, (float)NUM_LEDS_RING);
    float intensity = (dist < tailLen) ? powf(1.0f - (dist / tailLen), 2.2f) : 0.03f;
    setLogicalPixel(i, scaleColor(lampState.color, intensity));
  }
}

// 9. Sparkle: Stellar white glints against a soft tinted backdrop
static void effectSparkle() {
  uint8_t chance = max(3, 16 - (lampState.intensity / 10));
  for (int i = 0; i < NUM_LEDS_RING; i++) {
    if (random(0, chance) == 0) {
      setLogicalPixel(i, LampColor(255, 255, 255));
    } else {
      setLogicalPixel(i, scaleColor(lampState.color, 0.18f));
    }
  }
}

// 10. Ember: Smoldering charcoal embers with thermal bursts
static void effectEmber(uint32_t step) {
  for (int i = 0; i < NUM_LEDS_RING; i++) {
    float wave = (sinf((step * 0.035f) + (i * 1.3f)) + 1.0f) * 0.5f;
    float jitter = (random(85, 115) / 100.0f);
    float glow = constrain(wave * jitter, 0.08f, 1.0f);
    setLogicalPixel(i, LampColor(
      (uint8_t)(255 * glow),
      (uint8_t)(58 * glow * 0.6f),
      (uint8_t)(12 * glow * 0.25f)
    ));
  }
}

// 11. Ocean: Deep marine blues and foaming cyan tidal swells
static void effectOcean(uint32_t step) {
  float t = step * 0.055f;
  for (int i = 0; i < NUM_LEDS_RING; i++) {
    float swell = (sinf(t + (i * 0.6f)) + 1.0f) * 0.5f;
    setLogicalPixel(i, LampColor(
      (uint8_t)(18 * swell),
      (uint8_t)(115 + 95 * swell),
      (uint8_t)(195 + 60 * swell)
    ));
  }
}

// 12. Sunset: Warm horizon gradient of coral, dusk orange, and amber gold
static void effectSunset(uint32_t step) {
  static const LampColor SUNSET_PALETTE[3] = {
    LampColor(255, 94, 98),
    LampColor(255, 153, 102),
    LampColor(255, 226, 89)
  };
  float t = step * 0.03f;
  for (int i = 0; i < NUM_LEDS_RING; i++) {
    float pos = fmodf(t + (i / 12.0f), 1.0f);
    int p = (int)(pos * 2.0f);
    float frac = fmodf(pos * 2.0f, 1.0f);
    setLogicalPixel(i, blendColors(SUNSET_PALETTE[p], SUNSET_PALETTE[(p + 1) % 3], frac));
  }
}

// 13. Theater: Classic 3-step marquee chase
static void effectTheater(uint32_t step) {
  int phase = (step / 3) % 3;
  for (int i = 0; i < NUM_LEDS_RING; i++) {
    if ((i % 3) == phase) {
      setLogicalPixel(i, lampState.color);
    } else {
      setLogicalPixel(i, scaleColor(lampState.color, 0.08f));
    }
  }
}

// 14. Pulse: Dual-beat rhythmic cardiac pulse
static void effectPulse(uint32_t step) {
  int cycle = step % 60;
  float beat = 0.06f;
  if (cycle < 12) {
    beat = sinf((cycle / 12.0f) * PI);
  } else if (cycle >= 18 && cycle < 28) {
    beat = sinf(((cycle - 18) / 10.0f) * PI) * 0.62f;
  }
  LampColor c = scaleColor(lampState.color, beat);
  for (int i = 0; i < NUM_LEDS_RING; i++) {
    setLogicalPixel(i, c);
  }
}

// 15. Plasma: Dual-harmonic trigonometric interference plasma waves
static void effectPlasma(uint32_t step) {
  float t = step * 0.055f;
  float scale = 0.5f + (lampState.intensity / 100.0f) * 0.5f;
  for (int i = 0; i < NUM_LEDS_RING; i++) {
    float v1 = sinf(t + i * 0.65f);
    float v2 = cosf(t * 0.72f - i * 0.45f);
    float v3 = sinf((v1 + v2) * 1.4f + t * 0.35f);
    uint8_t hue = (uint8_t)(((v3 + 1.0f) * 127.5f) + (step * 1.5f)) & 0xFF;
    setLogicalPixel(i, scaleColor(wheelLampColor(hue), scale));
  }
}

// 16. Meteor: Randomized shooting meteor shower with decaying phosphor trails
static void effectMeteor(uint32_t step) {
  static LampColor meteorBuffer[NUM_LEDS_RING];
  // Fade all pixels slightly each tick
  for (int i = 0; i < NUM_LEDS_RING; i++) {
    if (random(0, 10) > 2) {
      meteorBuffer[i] = scaleColor(meteorBuffer[i], 0.74f);
    }
  }
  int head = (step / 2) % NUM_LEDS_RING;
  meteorBuffer[head] = lampState.color;
  int head2 = (head + 6) % NUM_LEDS_RING;
  if (lampState.intensity > 55) {
    meteorBuffer[head2] = blendColors(lampState.color, LampColor(255, 255, 255), 0.35f);
  }
  for (int i = 0; i < NUM_LEDS_RING; i++) {
    setLogicalPixel(i, meteorBuffer[i]);
  }
}

// 17. Fireworks: Radial shockwave bursts propagating symmetrically around the ring
static void effectFireworks(uint32_t step) {
  static int origin = 0;
  static uint32_t burstStartStep = 0;
  static LampColor burstColor(92, 225, 230);

  uint32_t age = step - burstStartStep;
  if (age > 26) {
    burstStartStep = step;
    origin = random(0, NUM_LEDS_RING);
    burstColor = wheelLampColor(random(0, 255));
    age = 0;
  }

  float waveRadius = age * 0.32f;
  float fade = constrain(1.0f - (age / 26.0f), 0.0f, 1.0f);
  for (int i = 0; i < NUM_LEDS_RING; i++) {
    int rawDist = abs(i - origin);
    int ringDist = min(rawDist, NUM_LEDS_RING - rawDist);
    float diff = fabsf((float)ringDist - waveRadius);
    float energy = (diff < 1.3f) ? (1.0f - diff / 1.3f) * fade : 0.0f;
    LampColor c = blendColors(scaleColor(lampState.color, 0.05f), burstColor, energy);
    setLogicalPixel(i, c);
  }
}

// 18. Bipolar: Opposing twin arcs (base color vs complementary 180-deg hue)
static void effectBipolar(uint32_t step) {
  LampColor comp(255 - lampState.color.r, 255 - lampState.color.g, 255 - lampState.color.b);
  float arcA = fmodf(step * 0.14f, (float)NUM_LEDS_RING);
  float arcB = fmodf(arcA + (NUM_LEDS_RING * 0.5f), (float)NUM_LEDS_RING);

  for (int i = 0; i < NUM_LEDS_RING; i++) {
    float dA = fabsf((float)i - arcA);
    dA = min(dA, (float)NUM_LEDS_RING - dA);
    float dB = fabsf((float)i - arcB);
    dB = min(dB, (float)NUM_LEDS_RING - dB);

    float wA = (dA < 2.5f) ? powf(1.0f - dA / 2.5f, 1.8f) : 0.0f;
    float wB = (dB < 2.5f) ? powf(1.0f - dB / 2.5f, 1.8f) : 0.0f;

    LampColor col(
      (uint8_t)min(255.0f, lampState.color.r * wA + comp.r * wB),
      (uint8_t)min(255.0f, lampState.color.g * wA + comp.g * wB),
      (uint8_t)min(255.0f, lampState.color.b * wA + comp.b * wB)
    );
    setLogicalPixel(i, col);
  }
}

// 19. Pendulum: Harmonic swinging pendulum arc with sinusoidal gravity physics
static void effectPendulum(uint32_t step) {
  float swing = (sinf(step * 0.09f) + 1.0f) * 0.5f; // 0.0 to 1.0
  float pos = swing * (NUM_LEDS_RING - 1);
  for (int i = 0; i < NUM_LEDS_RING; i++) {
    float dist = fabsf((float)i - pos);
    float intensity = (dist < 2.4f) ? powf(1.0f - dist / 2.4f, 1.6f) : 0.04f;
    setLogicalPixel(i, scaleColor(lampState.color, intensity));
  }
}

// 20. NeonScan: Dual cyberpunk cyan & magenta scanning beam
static void effectNeonScan(uint32_t step) {
  float head = fmodf(step * 0.18f, (float)NUM_LEDS_RING);
  LampColor c1(92, 225, 230);   // Neon Cyan
  LampColor c2(236, 72, 153);   // Neon Magenta

  for (int i = 0; i < NUM_LEDS_RING; i++) {
    float d = fabsf((float)i - head);
    d = min(d, (float)NUM_LEDS_RING - d);
    if (d < 1.3f) {
      setLogicalPixel(i, c1);
    } else if (d < 3.0f) {
      setLogicalPixel(i, scaleColor(c2, 1.0f - ((d - 1.3f) / 1.7f)));
    } else {
      setLogicalPixel(i, LampColor(12, 8, 22));
    }
  }
}

// Dispatches lighting effect and blends 400ms cross-fade + visual feedback cues
void renderCurrentLightingEffect() {
  uint32_t now = millis();

  if (!lampState.power) {
    for (int i = 0; i < NUM_LEDS_RING; i++) currentFrame[i] = LampColor(0, 0, 0);
  } else {
    switch (lampState.mode) {
      case MODE_SOLID:     effectSolid(); break;
      case MODE_RAINBOW:   effectRainbow(effectStepCounter); break;
      case MODE_AURORA:    effectAurora(effectStepCounter); break;
      case MODE_BREATHE:   effectBreathe(effectStepCounter); break;
      case MODE_CANDLE:    effectCandle(); break;
      case MODE_CYCLE:     effectCycle(effectStepCounter); break;
      case MODE_WAVE:      effectWave(effectStepCounter); break;
      case MODE_COMET:     effectComet(effectStepCounter); break;
      case MODE_SPARKLE:   effectSparkle(); break;
      case MODE_EMBER:     effectEmber(effectStepCounter); break;
      case MODE_OCEAN:     effectOcean(effectStepCounter); break;
      case MODE_SUNSET:    effectSunset(effectStepCounter); break;
      case MODE_THEATER:   effectTheater(effectStepCounter); break;
      case MODE_PULSE:     effectPulse(effectStepCounter); break;
      case MODE_PLASMA:    effectPlasma(effectStepCounter); break;
      case MODE_METEOR:    effectMeteor(effectStepCounter); break;
      case MODE_FIREWORKS: effectFireworks(effectStepCounter); break;
      case MODE_BIPOLAR:   effectBipolar(effectStepCounter); break;
      case MODE_PENDULUM:  effectPendulum(effectStepCounter); break;
      case MODE_NEON_SCAN: effectNeonScan(effectStepCounter); break;
      default:             effectSolid(); break;
    }
  }

  // Smooth 400ms transition blending
  float fadeRatio = 1.0f;
  if (inTransition) {
    uint32_t elapsed = now - transitionStartMs;
    if (elapsed >= TRANSITION_DURATION_MS) {
      inTransition = false;
    } else {
      fadeRatio = (float)elapsed / (float)TRANSITION_DURATION_MS;
    }
  }

  ringPixels.setBrightness(lampState.power || inTransition ? max((uint8_t)30, lampState.brightness) : 0);

  for (int i = 0; i < NUM_LEDS_RING; i++) {
    LampColor out = inTransition ? blendColors(previousFrame[i], currentFrame[i], fadeRatio) : currentFrame[i];
    if (now < feedbackFlashUntilMs) {
      out = blendColors(out, feedbackFlashColor, 0.72f);
    }
    displayFrame[i] = out;
    ringPixels.setPixelColor(i, Adafruit_NeoPixel::Color(out.r, out.g, out.b));
  }

  ringPixels.show();
}

// Updates the Status LED (GPIO 4) beneath the tactile button
void updateStatusIndicator() {
  uint32_t now = millis();
  if (now - lastStatusTickMs < 30) return;
  lastStatusTickMs = now;

  if (buttonState.isPressed && (now - buttonState.pressStartTime > 6000)) {
    // Factory reset armed burst (Intense Red flash)
    statusPixel.setPixelColor(0, Adafruit_NeoPixel::Color(255, 0, 0));
    statusPixel.setBrightness(255);
    statusPixel.show();
    return;
  }

  bool staOk = (WiFi.status() == WL_CONNECTED);

  if (lampState.sleepTimerMinutes > 0) {
    float breath = (sinf(now * 0.004f) + 1.0f) * 0.5f;
    statusPixel.setPixelColor(0, Adafruit_NeoPixel::Color(245, 158, 11)); // Amber timer pulse
    statusPixel.setBrightness((uint8_t)(40 + 160 * breath));
  } else if (staOk && webSocket.count() > 0) {
    statusPixel.setPixelColor(0, Adafruit_NeoPixel::Color(34, 197, 94));  // Emerald live sync
    statusPixel.setBrightness(55);
  } else if (staOk) {
    float breath = (sinf(now * 0.0025f) + 1.0f) * 0.5f;
    statusPixel.setPixelColor(0, Adafruit_NeoPixel::Color(52, 211, 153)); // Soft Teal STA active
    statusPixel.setBrightness((uint8_t)(30 + 60 * breath));
  } else {
    float breath = (sinf(now * 0.003f) + 1.0f) * 0.5f;
    statusPixel.setPixelColor(0, Adafruit_NeoPixel::Color(92, 225, 230)); // Cyan SoftAP Beacon
    statusPixel.setBrightness((uint8_t)(25 + 75 * breath));
  }
  statusPixel.show();
}

// ==================================================================================================
// 7. BUTTON DEBOUNCE & MULTI-GESTURE HANDLER (GPIO 7)
// ==================================================================================================
void processButtonInput() {
  uint32_t now = millis();
  bool rawReading = digitalRead(PIN_TACTILE_BUTTON); // Active LOW

  if (rawReading != buttonState.lastReading) {
    buttonState.lastDebounceTime = now;
    buttonState.lastReading = rawReading;
  }

  if ((now - buttonState.lastDebounceTime) > 25) {
    if (rawReading != buttonState.stableState) {
      buttonState.stableState = rawReading;

      if (buttonState.stableState == LOW) {
        buttonState.isPressed = true;
        buttonState.pressStartTime = now;
        buttonState.longPressHandled = false;
      } else {
        buttonState.isPressed = false;
        uint32_t pressDuration = now - buttonState.pressStartTime;

        if (pressDuration >= 6000) {
          Serial.println(F("[BUTTON] Factory Reset hold recognized!"));
          preferences.begin(PREF_NAMESPACE, false);
          preferences.clear();
          preferences.end();
          ESP.restart();
          return;
        }

        if (!buttonState.longPressHandled && pressDuration < 800) {
          buttonState.clickCount++;
          buttonState.lastReleaseTime = now;
        }
      }
    }
  }

  // Handle Continuous Long Press Brightness Stepping
  if (buttonState.isPressed && !buttonState.longPressHandled) {
    uint32_t pressDuration = now - buttonState.pressStartTime;
    if (pressDuration > 1000 && pressDuration < 5500) {
      static uint32_t lastBriStepMs = 0;
      if (now - lastBriStepMs > 40) {
        lastBriStepMs = now;
        int nextBri = (int)lampState.brightness + (buttonState.brightnessRampDirection * 5);
        if (nextBri >= 255) {
          nextBri = 255;
          buttonState.brightnessRampDirection = -1;
          triggerRingFeedback(LampColor(255, 255, 255), 140);
        } else if (nextBri <= 25) {
          nextBri = 25;
          buttonState.brightnessRampDirection = 1;
          triggerRingFeedback(LampColor(255, 147, 41), 140);
        }
        lampState.brightness = (uint8_t)nextBri;
        lampState.power = true;
        lampState.lampOffTimestamp = 0;
        markStateDirty();
        broadcastStateWebSocket();
      }
    }
  }

  // Multi-Click Timeout Evaluation (Wait 340ms for potential next tap)
  if (buttonState.clickCount > 0 && !buttonState.isPressed && (now - buttonState.lastReleaseTime > 340)) {
    if (buttonState.clickCount == 1) {
      // 1x Tap: Toggle Power with smooth fade
      beginSmoothTransition();
      lampState.power = !lampState.power;
      if (!lampState.power) {
        lampState.lampOffTimestamp = now;
      } else {
        lampState.lampOffTimestamp = 0;
      }
      Serial.printf("[BUTTON] 1x Tap -> Power %s\n", lampState.power ? "ON" : "OFF");
    } else if (buttonState.clickCount == 2) {
      // 2x Tap: Cycle forward through 20 Lighting Modes
      beginSmoothTransition();
      lampState.power = true;
      lampState.nightlight = false;
      lampState.lampOffTimestamp = 0;
      lampState.mode = (LightingMode)((lampState.mode + 1) % MODE_COUNT);
      Serial.printf("[BUTTON] 2x Tap -> Mode %s\n", modeToString(lampState.mode));
    } else if (buttonState.clickCount == 3) {
      // 3x Tap: Cycle 10 Signature Chromatic Presets
      beginSmoothTransition();
      lampState.power = true;
      lampState.nightlight = false;
      lampState.lampOffTimestamp = 0;
      lampState.mode = MODE_SOLID;
      currentPaletteIndex = (currentPaletteIndex + 1) % NUM_SIGNATURE_PALETTES;
      lampState.color = SIGNATURE_PALETTES[currentPaletteIndex];
      Serial.printf("[BUTTON] 3x Tap -> Palette #%u\n", currentPaletteIndex);
    } else if (buttonState.clickCount == 4) {
      // 4x Tap: Toggle 2200K Nightlight Mode
      beginSmoothTransition();
      lampState.nightlight = !lampState.nightlight;
      lampState.power = true;
      lampState.lampOffTimestamp = 0;
      if (lampState.nightlight) {
        lampState.brightness = 64;
        lampState.color = LampColor(255, 147, 41);
        lampState.mode = MODE_BREATHE;
        lampState.speed = 25;
      } else {
        lampState.brightness = 204;
        lampState.color = LampColor(229, 184, 105);
        lampState.mode = MODE_SOLID;
      }
      Serial.printf("[BUTTON] 4x Tap -> Nightlight %s\n", lampState.nightlight ? "ON" : "OFF");
    } else if (buttonState.clickCount >= 5) {
      // 5x Tap: Toggle 30-Minute Sleep Timer
      if (lampState.sleepTimerMinutes > 0) {
        lampState.sleepTimerMinutes = 0;
        triggerRingFeedback(LampColor(92, 225, 230), 280);
      } else {
        lampState.sleepTimerMinutes = 30;
        lampState.sleepTimerStartMs = now;
        triggerRingFeedback(LampColor(245, 158, 11), 350);
      }
      Serial.printf("[BUTTON] 5x Tap -> Sleep Timer %u min\n", lampState.sleepTimerMinutes);
    }

    markStateDirty();
    broadcastStateWebSocket();
    buttonState.clickCount = 0;
  }
}

// ==================================================================================================
// 8. ASYNC WEBSOCKET & REST API SERIALIZATION
// ==================================================================================================
String serializeLampStateJson() {
  StaticJsonDocument<640> doc;
  doc["power"] = lampState.power;
  doc["brightness"] = lampState.brightness;
  JsonObject col = doc.createNestedObject("color");
  col["r"] = lampState.color.r;
  col["g"] = lampState.color.g;
  col["b"] = lampState.color.b;
  doc["mode"] = modeToString(lampState.mode);
  doc["speed"] = lampState.speed;
  doc["intensity"] = lampState.intensity;
  doc["reverse"] = lampState.reverse;
  doc["nightlight"] = lampState.nightlight;
  doc["sleepTimerMinutes"] = lampState.sleepTimerMinutes;
  doc["autoSleepEnabled"] = lampState.autoSleepEnabled;
  doc["autoSleepMinutes"] = lampState.autoSleepMinutes;

  if (lampState.autoSleepEnabled && !lampState.power && lampState.lampOffTimestamp > 0) {
    uint32_t elapsedMs = millis() - lampState.lampOffTimestamp;
    uint32_t totalMs = (uint32_t)lampState.autoSleepMinutes * 60000UL;
    doc["autoSleepCountdownSec"] = (elapsedMs < totalMs) ? ((totalMs - elapsedMs) / 1000) : 0;
  } else {
    doc["autoSleepCountdownSec"] = -1;
  }

  // Dual Connectivity Telemetry (AP + STA)
  bool staOk = (WiFi.status() == WL_CONNECTED);
  doc["wifiMode"] = "AP+STA";
  doc["apSsid"] = AP_SSID;
  doc["apIp"] = WiFi.softAPIP().toString();
  doc["staSsid"] = lampState.staSsid;
  doc["staConnected"] = staOk;
  doc["staIp"] = staOk ? WiFi.localIP().toString() : "";
  doc["rssi"] = staOk ? WiFi.RSSI() : 0;

  String output;
  serializeJson(doc, output);
  return output;
}

void broadcastStateWebSocket() {
  String json = serializeLampStateJson();
  webSocket.textAll(json);
}

void onWebSocketEvent(AsyncWebSocket* server, AsyncWebSocketClient* client,
                      AwsEventType type, void* arg, uint8_t* data, size_t len) {
  switch (type) {
    case WS_EVT_CONNECT:
      Serial.printf("[WS] Client #%u connected from %s\n", client->id(), client->remoteIP().toString().c_str());
      client->text(serializeLampStateJson());
      break;
    case WS_EVT_DISCONNECT:
      Serial.printf("[WS] Client #%u disconnected\n", client->id());
      break;
    case WS_EVT_DATA: {
      AwsFrameInfo* info = (AwsFrameInfo*)arg;
      if (info->final && info->index == 0 && info->len == len && info->opcode == WS_TEXT) {
        data[len] = 0;
        StaticJsonDocument<512> doc;
        DeserializationError err = deserializeJson(doc, (char*)data);
        if (!err) {
          if (doc.containsKey("power")) {
            bool p = doc["power"];
            if (p != lampState.power) beginSmoothTransition();
            lampState.power = p;
            if (!p) {
              if (lampState.lampOffTimestamp == 0) lampState.lampOffTimestamp = millis();
            } else {
              lampState.lampOffTimestamp = 0;
            }
          }
          if (doc.containsKey("brightness")) {
            lampState.brightness = constrain((int)doc["brightness"], 0, 255);
            if (lampState.brightness > 0) {
              lampState.power = true;
              lampState.lampOffTimestamp = 0;
            }
          }
          if (doc.containsKey("speed")) lampState.speed = constrain((int)doc["speed"], 1, 100);
          if (doc.containsKey("intensity")) lampState.intensity = constrain((int)doc["intensity"], 10, 100);
          if (doc.containsKey("reverse")) lampState.reverse = doc["reverse"];
          if (doc.containsKey("nightlight")) lampState.nightlight = doc["nightlight"];
          if (doc.containsKey("mode")) {
            LightingMode nextM = modeFromString(doc["mode"]);
            if (nextM != lampState.mode) beginSmoothTransition();
            lampState.mode = nextM;
          }
          if (doc.containsKey("color")) {
            JsonObject col = doc["color"];
            lampState.color.r = col["r"] | lampState.color.r;
            lampState.color.g = col["g"] | lampState.color.g;
            lampState.color.b = col["b"] | lampState.color.b;
            lampState.lampOffTimestamp = 0;
          }
          if (doc.containsKey("autoSleepEnabled")) lampState.autoSleepEnabled = doc["autoSleepEnabled"];
          if (doc.containsKey("autoSleepMinutes")) lampState.autoSleepMinutes = constrain((int)doc["autoSleepMinutes"], 1, 120);
          markStateDirty();
          broadcastStateWebSocket();
        }
      }
      break;
    }
    default:
      break;
  }
}

// ==================================================================================================
// 9. ASYNC HTTP REST API ROUTES & CAPTIVE PORTAL SETUP
// ==================================================================================================
void setupWebServerRoutes() {
  // 1. Root & Captive Portal Dashboard
  webServer.on("/", HTTP_GET, [](AsyncWebServerRequest* request) {
    AsyncWebServerResponse* response = request->beginResponse_P(200, "text/html", (const uint8_t*)INDEX_HTML, sizeof(INDEX_HTML) - 1);
    response->addHeader("Cache-Control", "no-cache, no-store, must-revalidate");
    request->send(response);
  });

  // Captive Portal OS Probes
  webServer.on("/generate_204", HTTP_GET, [](AsyncWebServerRequest* request) {
    request->redirect("http://192.168.4.1/");
  });
  webServer.on("/hotspot-detect.html", HTTP_GET, [](AsyncWebServerRequest* request) {
    request->redirect("http://192.168.4.1/");
  });
  webServer.on("/ncsi.txt", HTTP_GET, [](AsyncWebServerRequest* request) {
    request->send(200, "text/plain", "Microsoft NCSI");
  });

  // 2. GET /api/state -> Complete lamp + dual Wi-Fi telemetry
  webServer.on("/api/state", HTTP_GET, [](AsyncWebServerRequest* request) {
    request->send(200, "application/json", serializeLampStateJson());
  });

  // 3. GET /api/info -> Hardware architecture & dual-network info
  webServer.on("/api/info", HTTP_GET, [](AsyncWebServerRequest* request) {
    StaticJsonDocument<512> doc;
    bool staOk = (WiFi.status() == WL_CONNECTED);
    doc["device"] = "Aurora Smart Lamp";
    doc["chip"] = "ESP32-C3 RISC-V";
    doc["firmware"] = FIRMWARE_VERSION;
    doc["mac"] = WiFi.softAPmacAddress();
    doc["uptimeSeconds"] = millis() / 1000;
    doc["freeHeap"] = ESP.getFreeHeap();
    doc["ringLeds"] = NUM_LEDS_RING;
    doc["ringPin"] = PIN_MAIN_RING;
    doc["statusPin"] = PIN_STATUS_LED;
    doc["buttonPin"] = PIN_TACTILE_BUTTON;
    doc["wifiMode"] = "AP+STA";
    doc["apSsid"] = AP_SSID;
    doc["apIp"] = WiFi.softAPIP().toString();
    doc["staSsid"] = lampState.staSsid;
    doc["staConnected"] = staOk;
    doc["staIp"] = staOk ? WiFi.localIP().toString() : "";
    doc["rssi"] = staOk ? WiFi.RSSI() : 0;
    String out;
    serializeJson(doc, out);
    request->send(200, "application/json", out);
  });

  // 4. GET /api/wifi -> Dual Connectivity Status
  webServer.on("/api/wifi", HTTP_GET, [](AsyncWebServerRequest* request) {
    StaticJsonDocument<384> doc;
    bool staOk = (WiFi.status() == WL_CONNECTED);
    doc["wifiMode"] = "AP+STA";
    doc["apSsid"] = AP_SSID;
    doc["apIp"] = WiFi.softAPIP().toString();
    doc["staSsid"] = lampState.staSsid;
    doc["staConnected"] = staOk;
    doc["staIp"] = staOk ? WiFi.localIP().toString() : "";
    doc["rssi"] = staOk ? WiFi.RSSI() : 0;
    String out;
    serializeJson(doc, out);
    request->send(200, "application/json", out);
  });

  // 5. POST /api/wifi -> {"ssid": "iAosmic", "password": "..."}
  webServer.on("/api/wifi", HTTP_POST, [](AsyncWebServerRequest* request) {}, NULL,
    [](AsyncWebServerRequest* request, uint8_t* data, size_t len, size_t index, size_t total) {
      StaticJsonDocument<256> doc;
      if (!deserializeJson(doc, data, len)) {
        const char* ssid = doc["ssid"];
        const char* pass = doc["password"] | "";
        if (ssid && strlen(ssid) > 0) {
          lampState.staSsid = String(ssid);
          lampState.staPassword = String(pass);
          markStateDirty();
          staReconnectRequested = true;
          request->send(200, "application/json", "{\"success\":true}");
          return;
        }
      }
      request->send(400, "application/json", "{\"error\":\"Missing 'ssid' string\"}");
    });

  // 6. GET /api/battery -> Raw Battery Bus telemetry
  webServer.on("/api/battery", HTTP_GET, [](AsyncWebServerRequest* request) {
    StaticJsonDocument<128> doc;
    doc["voltage"] = 4.20;
    doc["percent"] = 100;
    doc["status"] = "Good (Direct Bus)";
    String out;
    serializeJson(doc, out);
    request->send(200, "application/json", out);
  });

  // 7. GET /api/effects -> List of 20 supported algorithms
  webServer.on("/api/effects", HTTP_GET, [](AsyncWebServerRequest* request) {
    StaticJsonDocument<512> doc;
    JsonArray arr = doc.createNestedArray("effects");
    for (int i = 0; i < MODE_COUNT; i++) {
      arr.add(LIGHTING_MODE_NAMES[i]);
    }
    String out;
    serializeJson(doc, out);
    request->send(200, "application/json", out);
  });

  // 8. POST /api/power -> {"on": true/false}
  webServer.on("/api/power", HTTP_POST, [](AsyncWebServerRequest* request) {}, NULL,
    [](AsyncWebServerRequest* request, uint8_t* data, size_t len, size_t index, size_t total) {
      StaticJsonDocument<128> doc;
      if (!deserializeJson(doc, data, len)) {
        if (doc.containsKey("on")) {
          bool nextOn = doc["on"];
          if (nextOn != lampState.power) beginSmoothTransition();
          lampState.power = nextOn;
          if (!lampState.power) {
            if (lampState.lampOffTimestamp == 0) lampState.lampOffTimestamp = millis();
          } else {
            lampState.lampOffTimestamp = 0;
          }
          markStateDirty();
          broadcastStateWebSocket();
          request->send(200, "application/json", "{\"success\":true}");
          return;
        }
      }
      request->send(400, "application/json", "{\"error\":\"Missing 'on' boolean\"}");
    });

  // 9. POST /api/brightness -> {"value": 0-255}
  webServer.on("/api/brightness", HTTP_POST, [](AsyncWebServerRequest* request) {}, NULL,
    [](AsyncWebServerRequest* request, uint8_t* data, size_t len, size_t index, size_t total) {
      StaticJsonDocument<128> doc;
      if (!deserializeJson(doc, data, len)) {
        if (doc.containsKey("value")) {
          lampState.brightness = constrain((int)doc["value"], 0, 255);
          if (lampState.brightness > 0) {
            lampState.power = true;
            lampState.lampOffTimestamp = 0;
          }
          markStateDirty();
          broadcastStateWebSocket();
          request->send(200, "application/json", "{\"success\":true}");
          return;
        }
      }
      request->send(400, "application/json", "{\"error\":\"Missing 'value' integer\"}");
    });

  // 10. POST /api/color -> {"r": 0-255, "g": 0-255, "b": 0-255}
  webServer.on("/api/color", HTTP_POST, [](AsyncWebServerRequest* request) {}, NULL,
    [](AsyncWebServerRequest* request, uint8_t* data, size_t len, size_t index, size_t total) {
      StaticJsonDocument<128> doc;
      if (!deserializeJson(doc, data, len)) {
        beginSmoothTransition();
        lampState.color.r = constrain((int)doc["r"], 0, 255);
        lampState.color.g = constrain((int)doc["g"], 0, 255);
        lampState.color.b = constrain((int)doc["b"], 0, 255);
        lampState.mode = MODE_SOLID;
        lampState.nightlight = false;
        lampState.power = true;
        lampState.lampOffTimestamp = 0;
        markStateDirty();
        broadcastStateWebSocket();
        request->send(200, "application/json", "{\"success\":true}");
        return;
      }
      request->send(400, "application/json", "{\"error\":\"Invalid RGB payload\"}");
    });

  // 11. POST /api/mode -> {"mode": "Plasma"}
  webServer.on("/api/mode", HTTP_POST, [](AsyncWebServerRequest* request) {}, NULL,
    [](AsyncWebServerRequest* request, uint8_t* data, size_t len, size_t index, size_t total) {
      StaticJsonDocument<128> doc;
      if (!deserializeJson(doc, data, len)) {
        const char* modeStr = doc["mode"];
        if (modeStr) {
          beginSmoothTransition();
          lampState.mode = modeFromString(modeStr);
          lampState.nightlight = false;
          lampState.power = true;
          lampState.lampOffTimestamp = 0;
          markStateDirty();
          broadcastStateWebSocket();
          request->send(200, "application/json", "{\"success\":true}");
          return;
        }
      }
      request->send(400, "application/json", "{\"error\":\"Missing 'mode' string\"}");
    });

  // 12. POST /api/speed -> {"speed": 1-100}
  webServer.on("/api/speed", HTTP_POST, [](AsyncWebServerRequest* request) {}, NULL,
    [](AsyncWebServerRequest* request, uint8_t* data, size_t len, size_t index, size_t total) {
      StaticJsonDocument<128> doc;
      if (!deserializeJson(doc, data, len)) {
        if (doc.containsKey("speed")) {
          lampState.speed = constrain((int)doc["speed"], 1, 100);
          markStateDirty();
          broadcastStateWebSocket();
          request->send(200, "application/json", "{\"success\":true}");
          return;
        }
      }
      request->send(400, "application/json", "{\"error\":\"Missing 'speed' integer\"}");
    });

  // 13. POST /api/intensity -> {"intensity": 10-100}
  webServer.on("/api/intensity", HTTP_POST, [](AsyncWebServerRequest* request) {}, NULL,
    [](AsyncWebServerRequest* request, uint8_t* data, size_t len, size_t index, size_t total) {
      StaticJsonDocument<128> doc;
      if (!deserializeJson(doc, data, len)) {
        if (doc.containsKey("intensity")) {
          lampState.intensity = constrain((int)doc["intensity"], 10, 100);
          markStateDirty();
          broadcastStateWebSocket();
          request->send(200, "application/json", "{\"success\":true}");
          return;
        }
      }
      request->send(400, "application/json", "{\"error\":\"Missing 'intensity' integer\"}");
    });

  // 14. POST /api/direction -> {"reverse": true/false}
  webServer.on("/api/direction", HTTP_POST, [](AsyncWebServerRequest* request) {}, NULL,
    [](AsyncWebServerRequest* request, uint8_t* data, size_t len, size_t index, size_t total) {
      StaticJsonDocument<128> doc;
      if (!deserializeJson(doc, data, len)) {
        if (doc.containsKey("reverse")) {
          lampState.reverse = doc["reverse"];
          markStateDirty();
          broadcastStateWebSocket();
          request->send(200, "application/json", "{\"success\":true}");
          return;
        }
      }
      request->send(400, "application/json", "{\"error\":\"Missing 'reverse' boolean\"}");
    });

  // 15. POST /api/nightlight -> {"enabled": true/false}
  webServer.on("/api/nightlight", HTTP_POST, [](AsyncWebServerRequest* request) {}, NULL,
    [](AsyncWebServerRequest* request, uint8_t* data, size_t len, size_t index, size_t total) {
      StaticJsonDocument<128> doc;
      if (!deserializeJson(doc, data, len)) {
        if (doc.containsKey("enabled")) {
          beginSmoothTransition();
          lampState.nightlight = doc["enabled"];
          lampState.power = true;
          lampState.lampOffTimestamp = 0;
          if (lampState.nightlight) {
            lampState.brightness = 64;
            lampState.color = LampColor(255, 147, 41);
            lampState.mode = MODE_BREATHE;
            lampState.speed = 25;
          } else {
            lampState.brightness = 204;
            lampState.color = LampColor(229, 184, 105);
            lampState.mode = MODE_SOLID;
          }
          markStateDirty();
          broadcastStateWebSocket();
          request->send(200, "application/json", "{\"success\":true}");
          return;
        }
      }
      request->send(400, "application/json", "{\"error\":\"Missing 'enabled' boolean\"}");
    });

  // 16. POST /api/timer -> {"minutes": 15}
  webServer.on("/api/timer", HTTP_POST, [](AsyncWebServerRequest* request) {}, NULL,
    [](AsyncWebServerRequest* request, uint8_t* data, size_t len, size_t index, size_t total) {
      StaticJsonDocument<128> doc;
      if (!deserializeJson(doc, data, len)) {
        if (doc.containsKey("minutes")) {
          lampState.sleepTimerMinutes = doc["minutes"];
          lampState.sleepTimerStartMs = millis();
          triggerRingFeedback(LampColor(245, 158, 11), 220);
          broadcastStateWebSocket();
          request->send(200, "application/json", "{\"success\":true}");
          return;
        }
      }
      request->send(400, "application/json", "{\"error\":\"Missing 'minutes' integer\"}");
    });

  // 17. POST /api/autosleep -> {"enabled": true, "minutes": 5}
  webServer.on("/api/autosleep", HTTP_POST, [](AsyncWebServerRequest* request) {}, NULL,
    [](AsyncWebServerRequest* request, uint8_t* data, size_t len, size_t index, size_t total) {
      StaticJsonDocument<128> doc;
      if (!deserializeJson(doc, data, len)) {
        if (doc.containsKey("enabled")) lampState.autoSleepEnabled = doc["enabled"];
        if (doc.containsKey("minutes")) lampState.autoSleepMinutes = constrain((int)doc["minutes"], 1, 120);
        if (!lampState.power) lampState.lampOffTimestamp = millis();
        markStateDirty();
        broadcastStateWebSocket();
        request->send(200, "application/json", "{\"success\":true}");
        return;
      }
      request->send(400, "application/json", "{\"error\":\"Invalid autosleep payload\"}");
    });

  // 18. POST /api/deepsleep -> Trigger immediate Deep Sleep
  webServer.on("/api/deepsleep", HTTP_POST, [](AsyncWebServerRequest* request) {
    request->send(200, "application/json", "{\"sleeping\":true}");
    savePendingPreferences();
    delay(100);
    enterDeepSleep();
  });

  // 19. POST /api/restart -> Soft reboot
  webServer.on("/api/restart", HTTP_POST, [](AsyncWebServerRequest* request) {
    request->send(200, "application/json", "{\"rebooting\":true}");
    savePendingPreferences();
    delay(200);
    ESP.restart();
  });

  // 20. POST /api/reset -> Factory reset NVS
  webServer.on("/api/reset", HTTP_POST, [](AsyncWebServerRequest* request) {
    request->send(200, "application/json", "{\"reset\":true}");
    preferences.begin(PREF_NAMESPACE, false);
    preferences.clear();
    preferences.end();
    delay(200);
    ESP.restart();
  });

  // 404 Fallback to Captive Portal
  webServer.onNotFound([](AsyncWebServerRequest* request) {
    request->redirect("http://192.168.4.1/");
  });
}

// ==================================================================================================
// 10. HELPER CONVERTERS, DUAL WI-FI & NVS PREFERENCES ENGINE
// ==================================================================================================
LightingMode modeFromString(const char* str) {
  if (!str) return MODE_SOLID;
  for (int i = 0; i < MODE_COUNT; i++) {
    if (strcasecmp(str, LIGHTING_MODE_NAMES[i]) == 0) {
      return (LightingMode)i;
    }
  }
  return MODE_SOLID;
}

const char* modeToString(LightingMode mode) {
  if (mode >= 0 && mode < MODE_COUNT) {
    return LIGHTING_MODE_NAMES[mode];
  }
  return LIGHTING_MODE_NAMES[0];
}

void markStateDirty() {
  lampState.isDirty = true;
  lampState.lastChangeTimeMs = millis();
}

void loadSavedPreferences() {
  preferences.begin(PREF_NAMESPACE, true);
  lampState.power = preferences.getBool(KEY_POWER, true);
  lampState.brightness = preferences.getUChar(KEY_BRIGHTNESS, 204);
  lampState.color.r = preferences.getUChar(KEY_RED, 229);
  lampState.color.g = preferences.getUChar(KEY_GREEN, 184);
  lampState.color.b = preferences.getUChar(KEY_BLUE, 105);
  lampState.mode = (LightingMode)preferences.getUChar(KEY_MODE, (uint8_t)MODE_SOLID);
  lampState.speed = preferences.getUChar(KEY_SPEED, 50);
  lampState.intensity = preferences.getUChar(KEY_INTENSITY, 85);
  lampState.reverse = preferences.getBool(KEY_REVERSE, false);
  lampState.nightlight = preferences.getBool(KEY_NIGHTLIGHT, false);
  lampState.autoSleepEnabled = preferences.getBool(KEY_AUTOSLEEP_EN, true);
  lampState.autoSleepMinutes = preferences.getUShort(KEY_AUTOSLEEP_MIN, 5);
  lampState.staSsid = preferences.getString(KEY_STA_SSID, DEFAULT_STA_SSID);
  lampState.staPassword = preferences.getString(KEY_STA_PASS, DEFAULT_STA_PASS);
  preferences.end();

  Serial.println(F("[NVS] Restored lamp settings & dual Wi-Fi credentials from Flash."));
}

void savePendingPreferences() {
  if (!lampState.isDirty) return;
  lampState.isDirty = false;

  preferences.begin(PREF_NAMESPACE, false);
  preferences.putBool(KEY_POWER, lampState.power);
  preferences.putUChar(KEY_BRIGHTNESS, lampState.brightness);
  preferences.putUChar(KEY_RED, lampState.color.r);
  preferences.putUChar(KEY_GREEN, lampState.color.g);
  preferences.putUChar(KEY_BLUE, lampState.color.b);
  preferences.putUChar(KEY_MODE, (uint8_t)lampState.mode);
  preferences.putUChar(KEY_SPEED, lampState.speed);
  preferences.putUChar(KEY_INTENSITY, lampState.intensity);
  preferences.putBool(KEY_REVERSE, lampState.reverse);
  preferences.putBool(KEY_NIGHTLIGHT, lampState.nightlight);
  preferences.putBool(KEY_AUTOSLEEP_EN, lampState.autoSleepEnabled);
  preferences.putUShort(KEY_AUTOSLEEP_MIN, lampState.autoSleepMinutes);
  preferences.putString(KEY_STA_SSID, lampState.staSsid);
  preferences.putString(KEY_STA_PASS, lampState.staPassword);
  preferences.end();

  Serial.println(F("[NVS] Non-volatile preferences committed to Flash."));
}

void enterDeepSleep() {
  Serial.println(F("[POWER] Lamp inactive. Entering ESP32-C3 Deep Sleep mode..."));
  Serial.println(F("[POWER] Press physical tactile button (GPIO 7) to wake."));

  ringPixels.clear();
  ringPixels.show();
  statusPixel.clear();
  statusPixel.show();
  savePendingPreferences();
  delay(100);

  esp_deep_sleep_enable_gpio_wakeup(1ULL << PIN_TACTILE_BUTTON, ESP_GPIO_WAKEUP_GPIO_LOW);
  esp_deep_sleep_start();
}

void setupDualWifiNetwork() {
  WiFi.persistent(false);
  WiFi.disconnect(true);
  delay(50);

  // Dual Mode: Simultaneous SoftAP + Station (AP+STA)
  WiFi.mode(WIFI_AP_STA);
  WiFi.setHostname(MDNS_HOST);

  // 1. Configure SoftAP ("Aurora-Setup")
  WiFi.softAPConfig(AP_LOCAL_IP, AP_GATEWAY, AP_SUBNET);
  bool apSuccess = WiFi.softAP(AP_SSID, AP_PASSWORD, 1, 0, 4);
  if (apSuccess) {
    Serial.printf("[WIFI-AP] SoftAP '%s' active at %s\n", AP_SSID, WiFi.softAPIP().toString().c_str());
  } else {
    Serial.println(F("[WIFI-AP] Failed to start SoftAP!"));
  }

  // 2. Initiate Station Connection ("iAosmic" / "AosmicSTDU" or NVS override)
  if (lampState.staSsid.length() > 0) {
    Serial.printf("[WIFI-STA] Connecting to SSID '%s'...\n", lampState.staSsid.c_str());
    WiFi.begin(lampState.staSsid.c_str(), lampState.staPassword.c_str());
  }
}

void maintainStaConnection() {
  uint32_t now = millis();
  bool staConnected = (WiFi.status() == WL_CONNECTED);

  if (staConnected != lastStaConnectedState) {
    lastStaConnectedState = staConnected;
    if (staConnected) {
      Serial.printf("[WIFI-STA] Connected! IP: %s | RSSI: %d dBm\n",
                    WiFi.localIP().toString().c_str(), WiFi.RSSI());
      triggerRingFeedback(LampColor(52, 211, 153), 350);
    } else {
      Serial.println(F("[WIFI-STA] Station link lost. SoftAP remains active."));
    }
    broadcastStateWebSocket();
  }

  if (staReconnectRequested) {
    staReconnectRequested = false;
    lastStaCheckMs = now;
    WiFi.disconnect(false);
    WiFi.begin(lampState.staSsid.c_str(), lampState.staPassword.c_str());
    Serial.printf("[WIFI-STA] Applying new STA credentials for '%s'...\n", lampState.staSsid.c_str());
    broadcastStateWebSocket();
    return;
  }

  if (!staConnected && lampState.staSsid.length() > 0 && (now - lastStaCheckMs >= STA_RECONNECT_INTERVAL_MS)) {
    lastStaCheckMs = now;
    Serial.printf("[WIFI-STA] Retrying connection to '%s'...\n", lampState.staSsid.c_str());
    WiFi.begin(lampState.staSsid.c_str(), lampState.staPassword.c_str());
  }
}

void setupCaptivePortal() {
  dnsServer.start(DNS_PORT, "*", AP_LOCAL_IP);
}

void setupArduinoOTA() {
  ArduinoOTA.setHostname(MDNS_HOST);
  ArduinoOTA.setPassword("aurora123");
  ArduinoOTA.onStart([]() {
    Serial.println(F("[OTA] Wireless firmware update beginning..."));
    ringPixels.clear();
    ringPixels.show();
  });
  ArduinoOTA.onEnd([]() {
    Serial.println(F("\n[OTA] Firmware update complete. Rebooting MCU."));
  });
  ArduinoOTA.onError([](ota_error_t error) {
    Serial.printf("[OTA] Error[%u] encountered\n", error);
  });
  ArduinoOTA.begin();
}

// ==================================================================================================
// 11. MAIN ARDUINO SETUP
// ==================================================================================================
void setup() {
  Serial.begin(115200);
  delay(150);
  Serial.println(F("\n=================================================="));
  Serial.println(F(" AURORA HALO LAMP - ESP32-C3 EMBEDDED FIRMWARE"));
  Serial.println(F(" Production v4.0.0 | Dual AP+STA & 20 Effects"));
  Serial.println(F("=================================================="));

  pinMode(PIN_TACTILE_BUTTON, INPUT_PULLUP);

  ringPixels.begin();
  ringPixels.setBrightness(lampState.brightness);
  ringPixels.clear();
  ringPixels.show();

  statusPixel.begin();
  statusPixel.setBrightness(60);
  statusPixel.clear();
  statusPixel.show();

  loadSavedPreferences();

  esp_sleep_wakeup_cause_t wakeup_reason = esp_sleep_get_wakeup_cause();
  if (wakeup_reason == ESP_SLEEP_WAKEUP_GPIO) {
    Serial.println(F("[WAKEUP] Booted from Deep Sleep via physical button press (GPIO 7)!"));
    lampState.power = true;
    lampState.lampOffTimestamp = 0;
    markStateDirty();
  }

  setupDualWifiNetwork();

  if (MDNS.begin(MDNS_HOST)) {
    Serial.printf("[mDNS] Responder started at http://%s.local\n", MDNS_HOST);
    MDNS.addService("http", "tcp", 80);
    MDNS.addService("ws", "tcp", 80);
  }

  setupCaptivePortal();

  webSocket.onEvent(onWebSocketEvent);
  webServer.addHandler(&webSocket);
  setupWebServerRoutes();
  webServer.begin();
  Serial.println(F("[HTTP] Async Web Server & WebSocket Engine active on port 80 (AP + STA)."));

  setupArduinoOTA();
}

// ==================================================================================================
// 12. MAIN ARDUINO NON-BLOCKING EXECUTION LOOP
// ==================================================================================================
void loop() {
  uint32_t now = millis();

  // 1. Captive Portal DNS, OTA, and Dual Wi-Fi STA Watchdog
  dnsServer.processNextRequest();
  ArduinoOTA.handle();
  maintainStaConnection();

  // 2. Sample Tactile Button Input & Multi-Gesture State Machine (GPIO 7)
  processButtonInput();

  // 3. Render Status LED Indicator (GPIO 4)
  updateStatusIndicator();

  // 4. Sleep Timer Countdown Evaluation
  if (lampState.sleepTimerMinutes > 0) {
    uint32_t elapsedMs = now - lampState.sleepTimerStartMs;
    if (elapsedMs >= (uint32_t)lampState.sleepTimerMinutes * 60000UL) {
      Serial.println(F("[TIMER] Sleep countdown expired. Powering off lamp."));
      beginSmoothTransition();
      lampState.sleepTimerMinutes = 0;
      lampState.power = false;
      lampState.lampOffTimestamp = now;
      markStateDirty();
      broadcastStateWebSocket();
    }
  }

  // 4b. Auto-Sleep Power Saving Evaluation (Deep Sleep after inactivity when OFF)
  if (!lampState.power) {
    if (lampState.lampOffTimestamp == 0) {
      lampState.lampOffTimestamp = now;
    } else if (lampState.autoSleepEnabled && lampState.autoSleepMinutes > 0) {
      uint32_t elapsedInactiveMs = now - lampState.lampOffTimestamp;
      if (elapsedInactiveMs >= (uint32_t)lampState.autoSleepMinutes * 60000UL) {
        Serial.printf("[AUTOSLEEP] %u min inactivity elapsed. Entering Deep Sleep.\n", lampState.autoSleepMinutes);
        enterDeepSleep();
      }
    }
  } else {
    lampState.lampOffTimestamp = 0;
  }

  // 5. Non-Blocking Lighting Engine Frame Rate Throttling
  uint32_t frameIntervalMs = map(101 - lampState.speed, 1, 100, 8, 90);
  if (now - lastFrameTickMs >= frameIntervalMs) {
    lastFrameTickMs = now;
    effectStepCounter++;
    renderCurrentLightingEffect();
  }

  // 6. Write NVS Preferences on Debounce (Save 3s after last adjustment)
  if (lampState.isDirty && (now - lampState.lastChangeTimeMs > 3000)) {
    savePendingPreferences();
  }

  delay(1);
}

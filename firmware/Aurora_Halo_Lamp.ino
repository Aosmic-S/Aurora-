/*
 ====================================================================================================
      _   _   _ ____   ___  ____      _       _   _    _    _     ___    _        _    __  __ ____  
     / \ | | | |  _ \ / _ \|  _ \    / \     | | | |  / \  | |   / _ \  | |      / \  |  \/  |  _ \ 
    / _ \| | | | |_) | | | | |_) |  / _ \    | |_| | / _ \ | |  | | | | | |     / _ \ | |\/| | |_) |
   / ___ \ |_| |  _ <| |_| |  _ <  / ___ \   |  _  |/ ___ \| |__| |_| | | |___ / ___ \| |  | |  __/ 
  /_/   \_\___/|_| \_\\___/|_| \_\/_/   \_\  |_| |_/_/   \_\_____\___/  |_____/_/   \_\_|  |_|_|    
                                                                                                    
  PRODUCTION-READY EMBEDDED FIRMWARE FOR THE "AURORA HALO LAMP"
  Target MCU:          Espressif ESP32-C3 RISC-V Single-Core (160 MHz)
  Firmware Version:    v3.0.0-production (Arduino IDE 2.x Compatible)
  Author:              Senior Embedded Systems Engineer & Creative Coder
 ====================================================================================================
 
 [HARDWARE PINOUT & SPECIFICATIONS]
 ----------------------------------------------------------------------------------------------------
  1. Main Light Ring:
     - Component:       12x WS2812B Addressable RGB LEDs (5050 SMD)
     - Data Pin:        GPIO 6
     - Power Bus:       Raw Battery Bus (3.7V - 4.2V nominal, LiPo/Li-Ion single cell direct)
     - Color Order:     NEO_GRB + NEO_KHZ800
     - Topology:        Circular Ring (Indices 0 to 11, clockwise)

  2. Status Indicator:
     - Component:       1x WS2812B Addressable RGB LED (Diffused beneath tactile switch cap)
     - Data Pin:        GPIO 4
     - Color Order:     NEO_GRB + NEO_KHZ800
     - Indicator Modes: Breathing Standby, Solid Connected, Pulse Warning, Factory Reset Burst

  3. Tactile Push Button:
     - Component:       Momentary Tactile Push Button (Normally Open)
     - Pin:             GPIO 7
     - Electrical:      Active-LOW, Configured with Internal Pullup (INPUT_PULLUP)
     - Gestures:
         * Single Tap:       Toggle Power (On / Standby)
         * Double Tap:       Cycle forward through the 14 Lighting Algorithm Modes
         * Triple Tap:       Cycle through signature chromatic presets
         * Long Press (>1s): Continuous smooth brightness stepping (ramp up then down)
         * Hold (>6s):       Factory Defaults Reset (Clears NVS Preferences & Reboots)

  4. Battery Architecture:
     - Hardware Note:    Direct Raw Battery Bus power feed.
     - ADC Telemetry:    No battery ADC divider pin implemented on PCB.
     - API Behavior:     Returns clean 4.20V nominal / 100% bus health telemetry.

 ----------------------------------------------------------------------------------------------------
 [NETWORKING & PROTOCOL ARCHITECTURE]
 ----------------------------------------------------------------------------------------------------
  - Network Mode:      Access Point (AP-Only). SSID: "Aurora-Setup", Passphrase: "12345678"
  - Persistent WiFi:   Disabled via WiFi.persistent(false) for deterministic beacon broadcasting
  - Local Gateway IP:  192.168.4.1 (Subnet: 255.255.255.0)
  - Captive Portal:    Embedded DNSServer redirects all queries on UDP 53 to 192.168.4.1
  - mDNS Hostname:     http://aurora.local (Resolves to 192.168.4.1 on modern iOS/Android/macOS/Linux)
  - REST API Engine:   ESPAsyncWebServer v3.x (Non-blocking asynchronous HTTP server)
  - Real-Time Channel: Async WebSocket on ws://192.168.4.1/ws (Dual-way real-time state synchronization)
  - Wireless Flashing: ArduinoOTA enabled on AP interface for over-the-air firmware updates
  - NVS Persistence:   ESP32 Preferences library writes state non-volatiles only upon debounce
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
// 1. HARDWARE PIN CONFIGURATION & CONSTANTS
// ==================================================================================================
#define PIN_MAIN_RING         6     // GPIO 6 -> 12x WS2812B LEDs Ring Data Line
#define NUM_LEDS_RING         12    // 12 Addressable LEDs in the circular Halo Head
#define PIN_STATUS_LED        4     // GPIO 4 -> 1x WS2812B Status Indicator beneath button
#define NUM_LEDS_STATUS       1     // Single WS2812B pixel
#define PIN_TACTILE_BUTTON    7     // GPIO 7 -> Active-LOW Tactile Button

// SoftAP Wireless Network Credentials
static const char* AP_SSID           = "Aurora-Setup";
static const char* AP_PASSWORD       = "12345678";
static const IPAddress AP_LOCAL_IP(192, 168, 4, 1);
static const IPAddress AP_GATEWAY(192, 168, 4, 1);
static const IPAddress AP_SUBNET(255, 255, 255, 0);
static const uint16_t DNS_PORT       = 53;
static const char* MDNS_HOST         = "aurora";

// NVS Storage Namespace & Keys
static const char* PREF_NAMESPACE    = "aurora_lamp";
static const char* KEY_POWER         = "power";
static const char* KEY_BRIGHTNESS    = "bri";
static const char* KEY_RED           = "red";
static const char* KEY_GREEN         = "green";
static const char* KEY_BLUE          = "blue";
static const char* KEY_MODE          = "mode";
static const char* KEY_SPEED         = "speed";
static const char* KEY_AUTOSLEEP_EN  = "as_en";
static const char* KEY_AUTOSLEEP_MIN = "as_min";

// ==================================================================================================
// 2. DATA STRUCTURES & LIGHTING ENUMS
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
  MODE_COUNT // Total: 14 unique algorithms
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
  "Pulse"
};

struct LampColor {
  uint8_t r;
  uint8_t g;
  uint8_t b;

  LampColor() : r(229), g(184), b(105) {} // Default Nordic Amber (warm luxury)
  LampColor(uint8_t red, uint8_t green, uint8_t blue) : r(red), g(green), b(blue) {}
};

struct LampState {
  bool power;
  uint8_t brightness;       // 0 - 255
  LampColor color;          // Active base RGB color
  LightingMode mode;        // 0 - 13
  uint8_t speed;            // 1 - 100 percentage
  uint16_t sleepTimerMinutes;// 0 = disabled, >0 = minutes remaining
  uint32_t sleepTimerStartMs;
  bool autoSleepEnabled;    // Inactivity deep sleep enabled (default: true)
  uint16_t autoSleepMinutes;// Inactivity delay in minutes (default: 5 minutes)
  uint32_t lampOffTimestamp;// millis() timestamp when lamp was powered OFF (0 if powered ON)
  bool isDirty;             // Flag indicating NVS write is needed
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

// Volatile & Active Runtime Lamp State
LampState lampState = {
  .power = true,
  .brightness = 204, // ~80%
  .color = LampColor(229, 184, 105),
  .mode = MODE_SOLID,
  .speed = 50,
  .sleepTimerMinutes = 0,
  .sleepTimerStartMs = 0,
  .autoSleepEnabled = true,
  .autoSleepMinutes = 5,
  .lampOffTimestamp = 0,
  .isDirty = false,
  .lastChangeTimeMs = 0
};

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

// Pre-defined Signature Color Swatches
static const LampColor SIGNATURE_PALETTES[] = {
  LampColor(229, 184, 105), // Nordic Warm Amber
  LampColor(245, 247, 255), // Pure Daylight White
  LampColor(92, 225, 230),  // Polar Cyan
  LampColor(255, 107, 107), // Sunset Coral
  LampColor(168, 85, 247),  // Nebula Violet
  LampColor(52, 211, 153),  // Emerald Mist
  LampColor(251, 191, 36),  // Golden Hour
  LampColor(59, 130, 246)   // Baltic Deep Blue
};
static const uint8_t NUM_SIGNATURE_PALETTES = sizeof(SIGNATURE_PALETTES) / sizeof(SIGNATURE_PALETTES[0]);
static uint8_t currentPaletteIndex = 0;

// Lighting Engine Frame Rate Variables
static uint32_t lastFrameTickMs = 0;
static uint32_t effectStepCounter = 0;
static uint32_t lastStatusTickMs = 0;

// Forward Function Declarations
void loadSavedPreferences();
void savePendingPreferences();
void markStateDirty();
void broadcastStateWebSocket();
void updateStatusIndicator();
void renderCurrentLightingEffect();
void processButtonInput();
void setupWebServerRoutes();
void setupCaptivePortal();
void setupArduinoOTA();
LightingMode modeFromString(const char* str);
const char* modeToString(LightingMode mode);
void enterDeepSleep();

// ==================================================================================================
// 4. EMBEDDED NEUMORPHIC DARK WEB DASHBOARD (HTML / CSS / JAVASCRIPT)
// ==================================================================================================
// This full-featured, responsive, mobile-first web application is stored in PROGMEM flash memory.
// It features live 3D-style orb rendering, power switch, brightness slider, velocity speed slider,
// 14 horizontal effect chips, 8 palette swatches, HTML5 color input, and sleep timer presets.
// ==================================================================================================
static const char INDEX_HTML[] PROGMEM = R"rawliteral(<!DOCTYPE html>
<html lang="en">
<head>
  <meta charset="UTF-8">
  <meta name="viewport" content="width=device-width, initial-scale=1.0, maximum-scale=1.0, user-scalable=no">
  <title>Aurora Halo Lamp</title>
  <style>
    :root {
      --bg: #0d0d11;
      --card-bg: #15151c;
      --card-raised-1: #1c1c24;
      --card-raised-2: #0f0f14;
      --shadow-dark: rgba(0, 0, 0, 0.7);
      --shadow-light: rgba(255, 255, 255, 0.05);
      --accent: #e5b869;
      --cyan: #5ce1e6;
      --text-main: #f5f5f7;
      --text-muted: #8e8e93;
      --border-soft: rgba(255, 255, 255, 0.06);
    }
    * {
      box-sizing: border-box;
      margin: 0;
      padding: 0;
      font-family: -apple-system, BlinkMacSystemFont, "Segoe UI", Roboto, Helvetica, Arial, sans-serif;
      -webkit-tap-highlight-color: transparent;
    }
    body {
      background-color: var(--bg);
      color: var(--text-main);
      min-height: 100vh;
      display: flex;
      flex-direction: column;
      align-items: center;
      padding: 20px 16px 40px;
    }
    .container {
      width: 100%;
      max-width: 440px;
      display: flex;
      flex-direction: column;
      gap: 20px;
    }
    header {
      display: flex;
      justify-content: space-between;
      align-items: center;
      padding: 6px 4px;
    }
    .brand-title {
      font-size: 20px;
      font-weight: 800;
      letter-spacing: 4px;
      text-transform: uppercase;
      background: linear-gradient(135deg, #ffffff 0%, #b0b0b8 100%);
      -webkit-background-clip: text;
      -webkit-text-fill-color: transparent;
    }
    .ws-badge {
      display: flex;
      align-items: center;
      gap: 6px;
      padding: 6px 12px;
      border-radius: 20px;
      background: var(--card-bg);
      box-shadow: inset 2px 2px 4px var(--shadow-dark), inset -2px -2px 4px var(--shadow-light);
      font-size: 10px;
      font-weight: 700;
      letter-spacing: 1px;
      color: var(--text-muted);
    }
    .ws-dot {
      width: 8px;
      height: 8px;
      border-radius: 50%;
      background: #eab308;
      box-shadow: 0 0 8px #eab308;
      transition: background 0.3s, box-shadow 0.3s;
    }
    .ws-dot.live {
      background: #22c55e;
      box-shadow: 0 0 8px #22c55e;
    }
    .card {
      background: var(--card-bg);
      border-radius: 26px;
      padding: 22px;
      border: 1px solid var(--border-soft);
      box-shadow: 6px 6px 14px var(--shadow-dark), -6px -6px 14px var(--shadow-light);
    }
    .stage {
      display: flex;
      flex-direction: column;
      align-items: center;
      padding: 26px 16px;
      position: relative;
    }
    .halo-wrapper {
      position: relative;
      width: 220px;
      height: 220px;
      display: flex;
      align-items: center;
      justify-content: center;
      border-radius: 50%;
      background: var(--card-bg);
      box-shadow: 8px 8px 20px var(--shadow-dark), -8px -8px 20px var(--shadow-light);
    }
    .halo-chassis {
      width: 170px;
      height: 170px;
      border-radius: 50%;
      background: #111116;
      box-shadow: inset 4px 4px 10px #000, inset -4px -4px 10px rgba(255, 255, 255, 0.05);
      position: relative;
      display: flex;
      align-items: center;
      justify-content: center;
    }
    .ring-glow {
      position: absolute;
      width: 154px;
      height: 154px;
      border-radius: 50%;
      border: 10px solid var(--accent);
      filter: drop-shadow(0 0 16px var(--accent));
      transition: border-color 0.4s ease, opacity 0.4s ease, filter 0.4s ease;
      opacity: 0.9;
    }
    .ring-glow.off {
      opacity: 0.15;
      border-color: #33333d;
      filter: none;
    }
    .center-power-btn {
      width: 80px;
      height: 80px;
      border-radius: 50%;
      border: none;
      outline: none;
      cursor: pointer;
      display: flex;
      flex-direction: column;
      align-items: center;
      justify-content: center;
      background: linear-gradient(145deg, #1c1c24, #121217);
      box-shadow: 4px 4px 10px var(--shadow-dark), -4px -4px 10px var(--shadow-light);
      position: relative;
      z-index: 5;
      transition: transform 0.15s, box-shadow 0.15s;
    }
    .center-power-btn:active {
      transform: scale(0.94);
      box-shadow: inset 3px 3px 6px var(--shadow-dark), inset -3px -3px 6px var(--shadow-light);
    }
    .power-icon {
      width: 26px;
      height: 26px;
      fill: none;
      stroke: var(--text-muted);
      stroke-width: 2.2;
      stroke-linecap: round;
      transition: stroke 0.3s;
    }
    .power-icon.active {
      stroke: var(--accent);
      filter: drop-shadow(0 0 6px var(--accent));
    }
    .section-label {
      font-size: 11px;
      font-weight: 700;
      letter-spacing: 2px;
      text-transform: uppercase;
      color: var(--text-muted);
      margin-bottom: 12px;
      display: flex;
      justify-content: space-between;
      align-items: center;
    }
    .slider-box {
      display: flex;
      flex-direction: column;
      gap: 8px;
    }
    input[type="range"] {
      -webkit-appearance: none;
      width: 100%;
      height: 12px;
      border-radius: 8px;
      background: #0f0f14;
      box-shadow: inset 2px 2px 5px var(--shadow-dark), inset -2px -2px 5px var(--shadow-light);
      outline: none;
    }
    input[type="range"]::-webkit-slider-thumb {
      -webkit-appearance: none;
      width: 28px;
      height: 28px;
      border-radius: 50%;
      background: linear-gradient(145deg, #ffffff, #cfcfd4);
      cursor: pointer;
      box-shadow: 0 2px 8px rgba(0, 0, 0, 0.5);
      border: 1px solid rgba(255, 255, 255, 0.2);
    }
    .chips-scroller {
      display: flex;
      overflow-x: auto;
      gap: 10px;
      padding-bottom: 4px;
      scrollbar-width: none;
    }
    .chips-scroller::-webkit-scrollbar {
      display: none;
    }
    .mode-chip {
      flex: 0 0 auto;
      padding: 10px 18px;
      border-radius: 14px;
      background: var(--card-bg);
      border: 1px solid var(--border-soft);
      box-shadow: 3px 3px 7px var(--shadow-dark), -3px -3px 7px var(--shadow-light);
      color: var(--text-muted);
      font-size: 13px;
      font-weight: 600;
      cursor: pointer;
      transition: all 0.2s;
    }
    .mode-chip.active {
      color: #fff;
      background: #1e1e27;
      border-color: var(--accent);
      box-shadow: inset 2px 2px 5px var(--shadow-dark), inset -2px -2px 5px var(--shadow-light);
    }
    .swatches-row {
      display: flex;
      gap: 10px;
      justify-content: space-between;
      align-items: center;
      flex-wrap: wrap;
    }
    .swatch {
      width: 36px;
      height: 36px;
      border-radius: 50%;
      cursor: pointer;
      border: 2px solid transparent;
      box-shadow: 3px 3px 6px var(--shadow-dark), -3px -3px 6px var(--shadow-light);
      transition: transform 0.2s, border-color 0.2s;
    }
    .swatch:hover, .swatch.active {
      transform: scale(1.15);
      border-color: #fff;
    }
    .custom-color-picker {
      -webkit-appearance: none;
      border: none;
      width: 36px;
      height: 36px;
      border-radius: 50%;
      cursor: pointer;
      background: conic-gradient(red, yellow, lime, aqua, blue, magenta, red);
      box-shadow: 3px 3px 6px var(--shadow-dark), -3px -3px 6px var(--shadow-light);
    }
    .timer-row {
      display: grid;
      grid-template-columns: repeat(4, 1fr);
      gap: 8px;
    }
    .timer-btn {
      padding: 10px 0;
      border-radius: 12px;
      border: 1px solid var(--border-soft);
      background: var(--card-bg);
      box-shadow: 3px 3px 6px var(--shadow-dark), -3px -3px 6px var(--shadow-light);
      color: var(--text-muted);
      font-size: 13px;
      font-weight: 600;
      cursor: pointer;
      transition: all 0.2s;
    }
    .timer-btn.active {
      color: var(--cyan);
      border-color: var(--cyan);
      box-shadow: inset 2px 2px 4px var(--shadow-dark);
    }
    footer {
      text-align: center;
      font-size: 11px;
      color: var(--text-muted);
      margin-top: 8px;
      letter-spacing: 1px;
    }
  </style>
</head>
<body>
  <div class="container">
    <header>
      <div class="brand-title">Aurora</div>
      <div class="ws-badge">
        <div class="ws-dot" id="wsIndicator"></div>
        <span id="wsStatusText">CONNECTING</span>
      </div>
    </header>

    <div class="card stage">
      <div class="halo-wrapper">
        <div class="halo-chassis">
          <div class="ring-glow" id="ringGlow"></div>
          <button class="center-power-btn" id="powerBtn" onclick="togglePower()">
            <svg class="power-icon active" id="powerSvg" viewBox="0 0 24 24">
              <path d="M12 2v10M18.36 6.64a9 9 0 1 1-12.73 0"/>
            </svg>
          </button>
        </div>
      </div>
    </div>

    <div class="card slider-box">
      <div class="section-label">
        <span>Brightness</span>
        <span id="briVal">80%</span>
      </div>
      <input type="range" id="briSlider" min="0" max="255" value="204" oninput="onBriChange(this.value)">
    </div>

    <div class="card slider-box">
      <div class="section-label">
        <span>Effect Velocity</span>
        <span id="speedVal">50%</span>
      </div>
      <input type="range" id="speedSlider" min="1" max="100" value="50" oninput="onSpeedChange(this.value)">
    </div>

    <div class="card">
      <div class="section-label">
        <span>Lighting Algorithm</span>
        <span id="activeModeName" style="color:var(--accent);">Solid</span>
      </div>
      <div class="chips-scroller" id="chipsList"></div>
    </div>

    <div class="card">
      <div class="section-label">
        <span>Color Presets</span>
        <span id="hexValue">#E5B869</span>
      </div>
      <div class="swatches-row">
        <div class="swatch" style="background:#e5b869;" onclick="setRgb(229,184,105)"></div>
        <div class="swatch" style="background:#f5f7ff;" onclick="setRgb(245,247,255)"></div>
        <div class="swatch" style="background:#5ce1e6;" onclick="setRgb(92,225,230)"></div>
        <div class="swatch" style="background:#ff6b6b;" onclick="setRgb(255,107,107)"></div>
        <div class="swatch" style="background:#a855f7;" onclick="setRgb(168,85,247)"></div>
        <div class="swatch" style="background:#34d399;" onclick="setRgb(52,211,153)"></div>
        <div class="swatch" style="background:#fbbf24;" onclick="setRgb(251,191,36)"></div>
        <input type="color" class="custom-color-picker" id="htmlColorPicker" value="#e5b869" onchange="onCustomColorPick(this.value)">
      </div>
    </div>

    <div class="card">
      <div class="section-label">
        <span>Sleep Timer</span>
        <span id="timerLabel" style="color:var(--cyan);">Off</span>
      </div>
      <div class="timer-row">
        <button class="timer-btn active" id="timer0" onclick="setTimer(0)">Off</button>
        <button class="timer-btn" id="timer15" onclick="setTimer(15)">15m</button>
        <button class="timer-btn" id="timer30" onclick="setTimer(30)">30m</button>
        <button class="timer-btn" id="timer60" onclick="setTimer(60)">60m</button>
      </div>
    </div>

    <footer>
      ESP32-C3 Firmware v3.0.0 • AP: Aurora-Setup • 192.168.4.1
    </footer>
  </div>

  <script>
    const MODES = [
      "Solid", "Rainbow", "Aurora", "Breathe", "Candle",
      "Cycle", "Wave", "Comet", "Sparkle", "Ember",
      "Ocean", "Sunset", "Theater", "Pulse"
    ];

    let state = {
      power: true,
      brightness: 204,
      color: { r: 229, g: 184, b: 105 },
      mode: "Solid",
      speed: 50,
      sleepTimerMinutes: 0
    };

    let ws = null;
    let briDebounce = null;
    let speedDebounce = null;

    function init() {
      renderModeChips();
      connectWebSocket();
      fetchState();
      setInterval(fetchState, 2500);
    }

    function renderModeChips() {
      const list = document.getElementById("chipsList");
      list.innerHTML = "";
      MODES.forEach(m => {
        const chip = document.createElement("button");
        chip.className = "mode-chip " + (state.mode === m ? "active" : "");
        chip.id = "chip_" + m;
        chip.innerText = m;
        chip.onclick = () => selectMode(m);
        list.appendChild(chip);
      });
    }

    function connectWebSocket() {
      const loc = window.location;
      const wsUrl = (loc.protocol === "https:" ? "wss://" : "ws://") + (loc.host || "192.168.4.1") + "/ws";
      ws = new WebSocket(wsUrl);

      ws.onopen = () => {
        document.getElementById("wsIndicator").classList.add("live");
        document.getElementById("wsStatusText").innerText = "LIVE WS";
      };

      ws.onmessage = (evt) => {
        try {
          const data = JSON.parse(evt.data);
          updateUi(data);
        } catch(e) {}
      };

      ws.onclose = () => {
        document.getElementById("wsIndicator").classList.remove("live");
        document.getElementById("wsStatusText").innerText = "RECONNECTING";
        setTimeout(connectWebSocket, 2000);
      };
    }

    function fetchState() {
      fetch("/api/state")
        .then(r => r.json())
        .then(data => updateUi(data))
        .catch(() => {});
    }

    function updateUi(data) {
      if (!data) return;
      state = Object.assign(state, data);

      const colorHex = rgbToHex(state.color.r, state.color.g, state.color.b);
      document.documentElement.style.setProperty('--accent', colorHex);
      document.getElementById("hexValue").innerText = colorHex.toUpperCase();
      document.getElementById("htmlColorPicker").value = colorHex;

      const ring = document.getElementById("ringGlow");
      const pSvg = document.getElementById("powerSvg");
      if (state.power) {
        ring.classList.remove("off");
        pSvg.classList.add("active");
      } else {
        ring.classList.add("off");
        pSvg.classList.remove("active");
      }

      const briPct = Math.round((state.brightness / 255) * 100);
      document.getElementById("briVal").innerText = briPct + "%";
      document.getElementById("briSlider").value = state.brightness;

      document.getElementById("speedVal").innerText = state.speed + "%";
      document.getElementById("speedSlider").value = state.speed;

      document.getElementById("activeModeName").innerText = state.mode;
      MODES.forEach(m => {
        const el = document.getElementById("chip_" + m);
        if (el) el.className = "mode-chip " + (state.mode === m ? "active" : "");
      });

      [0, 15, 30, 60].forEach(t => {
        const btn = document.getElementById("timer" + t);
        if (btn) btn.className = "timer-btn " + (state.sleepTimerMinutes === t ? "active" : "");
      });
      document.getElementById("timerLabel").innerText = state.sleepTimerMinutes > 0 ? (state.sleepTimerMinutes + " min") : "Off";
    }

    function togglePower() {
      const nextPower = !state.power;
      fetch("/api/power", {
        method: "POST",
        headers: { "Content-Type": "application/json" },
        body: JSON.stringify({ on: nextPower })
      }).then(() => {
        state.power = nextPower;
        updateUi(state);
      });
    }

    function onBriChange(val) {
      document.getElementById("briVal").innerText = Math.round((val / 255) * 100) + "%";
      clearTimeout(briDebounce);
      briDebounce = setTimeout(() => {
        fetch("/api/brightness", {
          method: "POST",
          headers: { "Content-Type": "application/json" },
          body: JSON.stringify({ value: parseInt(val) })
        });
      }, 40);
    }

    function onSpeedChange(val) {
      document.getElementById("speedVal").innerText = val + "%";
      clearTimeout(speedDebounce);
      speedDebounce = setTimeout(() => {
        fetch("/api/speed", {
          method: "POST",
          headers: { "Content-Type": "application/json" },
          body: JSON.stringify({ speed: parseInt(val) })
        });
      }, 60);
    }

    function selectMode(m) {
      fetch("/api/mode", {
        method: "POST",
        headers: { "Content-Type": "application/json" },
        body: JSON.stringify({ mode: m })
      }).then(() => {
        state.mode = m;
        state.power = true;
        updateUi(state);
      });
    }

    function setRgb(r, g, b) {
      fetch("/api/color", {
        method: "POST",
        headers: { "Content-Type": "application/json" },
        body: JSON.stringify({ r, g, b })
      }).then(() => {
        state.color = { r, g, b };
        state.mode = "Solid";
        state.power = true;
        updateUi(state);
      });
    }

    function onCustomColorPick(hex) {
      const rgb = hexToRgb(hex);
      if (rgb) setRgb(rgb.r, rgb.g, rgb.b);
    }

    function setTimer(minutes) {
      fetch("/api/timer", {
        method: "POST",
        headers: { "Content-Type": "application/json" },
        body: JSON.stringify({ minutes })
      }).then(() => {
        state.sleepTimerMinutes = minutes;
        updateUi(state);
      });
    }

    function rgbToHex(r, g, b) {
      return "#" + [r, g, b].map(x => x.toString(16).padStart(2, '0')).join('');
    }

    function hexToRgb(hex) {
      const match = /^#?([a-f\d]{2})([a-f\d]{2})([a-f\d]{2})$/i.exec(hex);
      return match ? {
        r: parseInt(match[1], 16),
        g: parseInt(match[2], 16),
        b: parseInt(match[3], 16)
      } : null;
    }

    window.onload = init;
  </script>
</body>
</html>
)rawliteral";

// ==================================================================================================
// 5. MATH & LIGHTING UTILITY HELPERS
// ==================================================================================================
// Converts 8-bit Hue (0-255) to 32-bit packed NeoPixel RGB color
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

// Blend two RGB colors with a ratio factor (0.0f to 1.0f)
static LampColor blendColors(const LampColor& c1, const LampColor& c2, float ratio) {
  ratio = constrain(ratio, 0.0f, 1.0f);
  uint8_t r = (uint8_t)(c1.r + (c2.r - c1.r) * ratio);
  uint8_t g = (uint8_t)(c1.g + (c2.g - c1.g) * ratio);
  uint8_t b = (uint8_t)(c1.b + (c2.b - c1.b) * ratio);
  return LampColor(r, g, b);
}

// Scale an RGB color by a scalar (0.0f to 1.0f)
static LampColor scaleColor(const LampColor& c, float scalar) {
  scalar = constrain(scalar, 0.0f, 1.0f);
  return LampColor((uint8_t)(c.r * scalar), (uint8_t)(c.g * scalar), (uint8_t)(c.b * scalar));
}

// ==================================================================================================
// 6. THE 14 DISTINCT LIGHTING ALGORITHMS (PURE C++ MATH IMPLEMENTATION)
// ==================================================================================================

// 1. Solid: All 12 LEDs illuminate with the user's selected base color
static void effectSolid() {
  uint32_t col = Adafruit_NeoPixel::Color(lampState.color.r, lampState.color.g, lampState.color.b);
  for (int i = 0; i < NUM_LEDS_RING; i++) {
    ringPixels.setPixelColor(i, col);
  }
}

// 2. Rainbow: Continuously rotating full 360-degree rainbow hue wheel
static void effectRainbow(uint32_t step) {
  for (int i = 0; i < NUM_LEDS_RING; i++) {
    uint8_t hue = (step + (i * 256 / NUM_LEDS_RING)) & 0xFF;
    ringPixels.setPixelColor(i, wheelColor(hue));
  }
}

// 3. Aurora: Flowing ethereal turquoise, emerald, violet, and magenta waves
static void effectAurora(uint32_t step) {
  static const LampColor AURORA_PALETTE[4] = {
    LampColor(92, 225, 230),  // Polar Cyan
    LampColor(52, 211, 153),  // Emerald Green
    LampColor(168, 85, 247),  // Nebula Violet
    LampColor(236, 72, 153)   // Magenta Dawn
  };
  float t = step * 0.04f;
  for (int i = 0; i < NUM_LEDS_RING; i++) {
    float wave = (sinf(t + (i * 0.52f)) + 1.0f) * 0.5f; // 0.0 - 1.0
    int idxA = ((int)(wave * 3.0f)) % 4;
    int idxB = (idxA + 1) % 4;
    float localRatio = fmodf(wave * 3.0f, 1.0f);
    LampColor mixed = blendColors(AURORA_PALETTE[idxA], AURORA_PALETTE[idxB], localRatio);
    ringPixels.setPixelColor(i, Adafruit_NeoPixel::Color(mixed.r, mixed.g, mixed.b));
  }
}

// 4. Breathe: Organic sinusoidal brightness lung expanding and contracting
static void effectBreathe(uint32_t step) {
  float phase = (sinf(step * 0.05f) + 1.0f) * 0.5f; // 0.0 - 1.0
  float brightnessFactor = 0.15f + 0.85f * (phase * phase); // Non-linear breathing curve
  LampColor c = scaleColor(lampState.color, brightnessFactor);
  uint32_t col = Adafruit_NeoPixel::Color(c.r, c.g, c.b);
  for (int i = 0; i < NUM_LEDS_RING; i++) {
    ringPixels.setPixelColor(i, col);
  }
}

// 5. Candle: Warm organic amber flicker simulating an open flame
static void effectCandle(uint32_t step) {
  static uint8_t flickerBuffer[NUM_LEDS_RING] = {0};
  for (int i = 0; i < NUM_LEDS_RING; i++) {
    int target = random(140, 255);
    flickerBuffer[i] = (flickerBuffer[i] * 3 + target) / 4; // Smooth low-pass filter
    float f = flickerBuffer[i] / 255.0f;
    LampColor flame(
      (uint8_t)(lampState.color.r * f),
      (uint8_t)(lampState.color.g * (f * 0.75f)),
      (uint8_t)(lampState.color.b * (f * 0.25f))
    );
    ringPixels.setPixelColor(i, Adafruit_NeoPixel::Color(flame.r, flame.g, flame.b));
  }
}

// 6. Cycle: Whole-ring synchronized chromatic spectrum rotation
static void effectCycle(uint32_t step) {
  uint8_t hue = (step * 2) & 0xFF;
  uint32_t col = wheelColor(hue);
  for (int i = 0; i < NUM_LEDS_RING; i++) {
    ringPixels.setPixelColor(i, col);
  }
}

// 7. Wave: Traveling sinusoidal brightness ripple circulating clockwise
static void effectWave(uint32_t step) {
  float t = step * 0.08f;
  for (int i = 0; i < NUM_LEDS_RING; i++) {
    float wave = (sinf(t - (i * 0.5236f)) + 1.0f) * 0.5f;
    LampColor c = scaleColor(lampState.color, wave * wave);
    ringPixels.setPixelColor(i, Adafruit_NeoPixel::Color(c.r, c.g, c.b));
  }
}

// 8. Comet: High-intensity rotating head leaving an exponential fading tail
static void effectComet(uint32_t step) {
  float headPos = fmodf(step * 0.15f, (float)NUM_LEDS_RING);
  for (int i = 0; i < NUM_LEDS_RING; i++) {
    float dist = fmodf(headPos - (float)i + (float)NUM_LEDS_RING, (float)NUM_LEDS_RING);
    float intensity = (dist < 4.0f) ? powf(1.0f - (dist / 4.0f), 2.2f) : 0.02f;
    LampColor c = scaleColor(lampState.color, intensity);
    ringPixels.setPixelColor(i, Adafruit_NeoPixel::Color(c.r, c.g, c.b));
  }
}

// 9. Sparkle: Glistening stellar sparkles randomly bursting against a dim backdrop
static void effectSparkle() {
  for (int i = 0; i < NUM_LEDS_RING; i++) {
    if (random(0, 10) == 0) {
      ringPixels.setPixelColor(i, Adafruit_NeoPixel::Color(255, 255, 255)); // Super-bright burst
    } else {
      LampColor bg = scaleColor(lampState.color, 0.18f);
      ringPixels.setPixelColor(i, Adafruit_NeoPixel::Color(bg.r, bg.g, bg.b));
    }
  }
}

// 10. Ember: Burning charcoal with random gentle thermal bursts
static void effectEmber(uint32_t step) {
  for (int i = 0; i < NUM_LEDS_RING; i++) {
    float wave = (sinf((step * 0.03f) + (i * 1.3f)) + 1.0f) * 0.5f;
    float jitter = (random(85, 115) / 100.0f);
    float glow = constrain(wave * jitter, 0.08f, 1.0f);
    LampColor ember(
      (uint8_t)(255 * glow),
      (uint8_t)(60 * glow * 0.6f),
      (uint8_t)(10 * glow * 0.2f)
    );
    ringPixels.setPixelColor(i, Adafruit_NeoPixel::Color(ember.r, ember.g, ember.b));
  }
}

// 11. Ocean: Deep sea blues and gentle foaming cyan tidal swells
static void effectOcean(uint32_t step) {
  float t = step * 0.05f;
  for (int i = 0; i < NUM_LEDS_RING; i++) {
    float swell = (sinf(t + (i * 0.6f)) + 1.0f) * 0.5f;
    LampColor ocean(
      (uint8_t)(20 * swell),
      (uint8_t)(120 + 80 * swell),
      (uint8_t)(200 + 55 * swell)
    );
    ringPixels.setPixelColor(i, Adafruit_NeoPixel::Color(ocean.r, ocean.g, ocean.b));
  }
}

// 12. Sunset: Warm gradient of dusk pink, coral orange, and golden amber
static void effectSunset(uint32_t step) {
  static const LampColor SUNSET_PALETTE[3] = {
    LampColor(255, 94, 98),   // Sunset Coral
    LampColor(255, 153, 102),  // Dusk Orange
    LampColor(255, 226, 89)   // Golden Horizon
  };
  float t = step * 0.03f;
  for (int i = 0; i < NUM_LEDS_RING; i++) {
    float pos = fmodf(t + (i / 12.0f), 1.0f);
    int p = (int)(pos * 2.0f);
    float frac = fmodf(pos * 2.0f, 1.0f);
    LampColor c = blendColors(SUNSET_PALETTE[p], SUNSET_PALETTE[(p + 1) % 3], frac);
    ringPixels.setPixelColor(i, Adafruit_NeoPixel::Color(c.r, c.g, c.b));
  }
}

// 13. Theater: Classic marquee chase (3-step stepping light pattern)
static void effectTheater(uint32_t step) {
  int phase = (step / 3) % 3;
  for (int i = 0; i < NUM_LEDS_RING; i++) {
    if ((i % 3) == phase) {
      ringPixels.setPixelColor(i, Adafruit_NeoPixel::Color(lampState.color.r, lampState.color.g, lampState.color.b));
    } else {
      LampColor off = scaleColor(lampState.color, 0.08f);
      ringPixels.setPixelColor(i, Adafruit_NeoPixel::Color(off.r, off.g, off.b));
    }
  }
}

// 14. Pulse: Sharp rhythmic cardiac heartbeat pulse
static void effectPulse(uint32_t step) {
  int cycle = step % 60; // Period of heartbeat
  float beat = 0.05f;
  if (cycle < 12) {
    beat = sinf((cycle / 12.0f) * PI); // Primary systole
  } else if (cycle >= 18 && cycle < 28) {
    beat = sinf(((cycle - 18) / 10.0f) * PI) * 0.6f; // Secondary diastole
  }
  LampColor c = scaleColor(lampState.color, beat);
  uint32_t col = Adafruit_NeoPixel::Color(c.r, c.g, c.b);
  for (int i = 0; i < NUM_LEDS_RING; i++) {
    ringPixels.setPixelColor(i, col);
  }
}

// Dispatches the appropriate lighting algorithm
void renderCurrentLightingEffect() {
  if (!lampState.power) {
    ringPixels.clear();
    ringPixels.show();
    return;
  }

  ringPixels.setBrightness(lampState.brightness);

  switch (lampState.mode) {
    case MODE_SOLID:    effectSolid(); break;
    case MODE_RAINBOW:  effectRainbow(effectStepCounter); break;
    case MODE_AURORA:   effectAurora(effectStepCounter); break;
    case MODE_BREATHE:  effectBreathe(effectStepCounter); break;
    case MODE_CANDLE:   effectCandle(effectStepCounter); break;
    case MODE_CYCLE:    effectCycle(effectStepCounter); break;
    case MODE_WAVE:     effectWave(effectStepCounter); break;
    case MODE_COMET:    effectComet(effectStepCounter); break;
    case MODE_SPARKLE:  effectSparkle(); break;
    case MODE_EMBER:    effectEmber(effectStepCounter); break;
    case MODE_OCEAN:    effectOcean(effectStepCounter); break;
    case MODE_SUNSET:   effectSunset(effectStepCounter); break;
    case MODE_THEATER:  effectTheater(effectStepCounter); break;
    case MODE_PULSE:    effectPulse(effectStepCounter); break;
    default:            effectSolid(); break;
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

  if (lampState.sleepTimerMinutes > 0) {
    // Sleep timer active: Amber pulse
    float breath = (sinf(now * 0.004f) + 1.0f) * 0.5f;
    statusPixel.setPixelColor(0, Adafruit_NeoPixel::Color(245, 158, 11));
    statusPixel.setBrightness((uint8_t)(40 + 160 * breath));
  } else if (webSocket.count() > 0) {
    // Client connected over WebSocket: Subtle Green indicator
    statusPixel.setPixelColor(0, Adafruit_NeoPixel::Color(34, 197, 94));
    statusPixel.setBrightness(45);
  } else {
    // Standby SoftAP Beacon: Gentle Cyan breath
    float breath = (sinf(now * 0.003f) + 1.0f) * 0.5f;
    statusPixel.setPixelColor(0, Adafruit_NeoPixel::Color(92, 225, 230));
    statusPixel.setBrightness((uint8_t)(25 + 75 * breath));
  }
  statusPixel.show();
}

// ==================================================================================================
// 7. BUTTON DEBOUNCE & MULTI-GESTURE HANDLER (GPIO 7)
// ==================================================================================================
void processButtonInput() {
  uint32_t now = millis();
  bool rawReading = digitalRead(PIN_TACTILE_BUTTON); // Active LOW: LOW = pressed, HIGH = released

  // Debounce timing filter (25 ms)
  if (rawReading != buttonState.lastReading) {
    buttonState.lastDebounceTime = now;
    buttonState.lastReading = rawReading;
  }

  if ((now - buttonState.lastDebounceTime) > 25) {
    if (rawReading != buttonState.stableState) {
      buttonState.stableState = rawReading;

      if (buttonState.stableState == LOW) {
        // Button Pressed Down Event
        buttonState.isPressed = true;
        buttonState.pressStartTime = now;
        buttonState.longPressHandled = false;
      } else {
        // Button Released Event
        buttonState.isPressed = false;
        uint32_t pressDuration = now - buttonState.pressStartTime;

        if (pressDuration >= 6000) {
          // Long Hold (>6s) triggered Factory Reset
          Serial.println(F("[BUTTON] Factory Reset hold recognized!"));
          preferences.begin(PREF_NAMESPACE, false);
          preferences.clear();
          preferences.end();
          ESP.restart();
          return;
        }

        if (!buttonState.longPressHandled && pressDuration < 800) {
          // Register click count for multi-tap gesture detection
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
      // Step brightness up or down
      static uint32_t lastBriStepMs = 0;
      if (now - lastBriStepMs > 40) {
        lastBriStepMs = now;
        int nextBri = (int)lampState.brightness + (buttonState.brightnessRampDirection * 5);
        if (nextBri >= 255) {
          nextBri = 255;
          buttonState.brightnessRampDirection = -1; // Reverse ramp
        } else if (nextBri <= 25) {
          nextBri = 25;
          buttonState.brightnessRampDirection = 1;  // Reverse ramp
        }
        lampState.brightness = (uint8_t)nextBri;
        lampState.power = true;
        markStateDirty();
        broadcastStateWebSocket();
      }
    }
  }

  // Multi-Click Timeout Evaluation (Wait 320ms for potential next tap)
  if (buttonState.clickCount > 0 && !buttonState.isPressed && (now - buttonState.lastReleaseTime > 320)) {
    if (buttonState.clickCount == 1) {
      // Single Click: Toggle Power
      lampState.power = !lampState.power;
      Serial.printf("[BUTTON] Power Toggled -> %s\n", lampState.power ? "ON" : "OFF");
      markStateDirty();
      broadcastStateWebSocket();
    } else if (buttonState.clickCount == 2) {
      // Double Click: Cycle through the 14 Lighting Modes
      lampState.power = true;
      lampState.mode = (LightingMode)((lampState.mode + 1) % MODE_COUNT);
      Serial.printf("[BUTTON] Mode Cycled -> %s\n", modeToString(lampState.mode));
      markStateDirty();
      broadcastStateWebSocket();
    } else if (buttonState.clickCount >= 3) {
      // Triple Click: Cycle Signature Palette Colors
      lampState.power = true;
      lampState.mode = MODE_SOLID;
      currentPaletteIndex = (currentPaletteIndex + 1) % NUM_SIGNATURE_PALETTES;
      lampState.color = SIGNATURE_PALETTES[currentPaletteIndex];
      Serial.printf("[BUTTON] Palette Cycled -> (%d, %d, %d)\n", lampState.color.r, lampState.color.g, lampState.color.b);
      markStateDirty();
      broadcastStateWebSocket();
    }
    buttonState.clickCount = 0;
  }
}

// ==================================================================================================
// 8. ASYNC WEBSOCKET & REST API SERIALIZATION
// ==================================================================================================
String serializeLampStateJson() {
  StaticJsonDocument<384> doc;
  doc["power"] = lampState.power;
  doc["brightness"] = lampState.brightness;
  JsonObject col = doc.createNestedObject("color");
  col["r"] = lampState.color.r;
  col["g"] = lampState.color.g;
  col["b"] = lampState.color.b;
  doc["mode"] = modeToString(lampState.mode);
  doc["speed"] = lampState.speed;
  doc["sleepTimerMinutes"] = lampState.sleepTimerMinutes;
  doc["autoSleepEnabled"] = lampState.autoSleepEnabled;
  doc["autoSleepMinutes"] = lampState.autoSleepMinutes;

  if (lampState.autoSleepEnabled && !lampState.power && lampState.lampOffTimestamp > 0) {
    uint32_t elapsedMs = millis() - lampState.lampOffTimestamp;
    uint32_t totalMs = (uint32_t)lampState.autoSleepMinutes * 60000UL;
    if (elapsedMs < totalMs) {
      doc["autoSleepCountdownSec"] = (totalMs - elapsedMs) / 1000;
    } else {
      doc["autoSleepCountdownSec"] = 0;
    }
  } else {
    doc["autoSleepCountdownSec"] = -1;
  }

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
        StaticJsonDocument<384> doc;
        DeserializationError err = deserializeJson(doc, (char*)data);
        if (!err) {
          if (doc.containsKey("power")) {
            bool p = doc["power"];
            if (!p) {
              if (lampState.lampOffTimestamp == 0) lampState.lampOffTimestamp = millis();
            } else {
              lampState.lampOffTimestamp = 0;
            }
            lampState.power = p;
          }
          if (doc.containsKey("brightness")) {
            lampState.brightness = doc["brightness"];
            if (lampState.brightness > 0) {
              lampState.power = true;
              lampState.lampOffTimestamp = 0;
            }
          }
          if (doc.containsKey("speed")) lampState.speed = constrain((int)doc["speed"], 1, 100);
          if (doc.containsKey("mode")) lampState.mode = modeFromString(doc["mode"]);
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

  // Windows / Apple / Android Captive Portal Redirects
  webServer.on("/generate_204", HTTP_GET, [](AsyncWebServerRequest* request) {
    request->redirect("http://192.168.4.1/");
  });
  webServer.on("/hotspot-detect.html", HTTP_GET, [](AsyncWebServerRequest* request) {
    request->redirect("http://192.168.4.1/");
  });
  webServer.on("/ncsi.txt", HTTP_GET, [](AsyncWebServerRequest* request) {
    request->send(200, "text/plain", "Microsoft NCSI");
  });

  // 2. GET /api/state -> Current lamp telemetry
  webServer.on("/api/state", HTTP_GET, [](AsyncWebServerRequest* request) {
    request->send(200, "application/json", serializeLampStateJson());
  });

  // 3. GET /api/info -> Hardware architecture & ESP32-C3 diagnostic info
  webServer.on("/api/info", HTTP_GET, [](AsyncWebServerRequest* request) {
    StaticJsonDocument<384> doc;
    doc["device"] = "Aurora Smart Lamp";
    doc["chip"] = "ESP32-C3 RISC-V";
    doc["firmware"] = "v3.0.0-production";
    doc["mac"] = WiFi.softAPmacAddress();
    doc["uptimeSeconds"] = millis() / 1000;
    doc["freeHeap"] = ESP.getFreeHeap();
    doc["ringLeds"] = NUM_LEDS_RING;
    doc["ringPin"] = PIN_MAIN_RING;
    doc["statusPin"] = PIN_STATUS_LED;
    doc["buttonPin"] = PIN_TACTILE_BUTTON;
    String out;
    serializeJson(doc, out);
    request->send(200, "application/json", out);
  });

  // 4. GET /api/battery -> Raw Battery Bus telemetry (No ADC, direct rail)
  webServer.on("/api/battery", HTTP_GET, [](AsyncWebServerRequest* request) {
    StaticJsonDocument<128> doc;
    doc["voltage"] = 4.20;
    doc["percent"] = 100;
    doc["status"] = "Good (Direct Bus)";
    String out;
    serializeJson(doc, out);
    request->send(200, "application/json", out);
  });

  // 5. GET /api/effects -> List of 14 supported algorithms
  webServer.on("/api/effects", HTTP_GET, [](AsyncWebServerRequest* request) {
    StaticJsonDocument<384> doc;
    JsonArray arr = doc.createNestedArray("effects");
    for (int i = 0; i < MODE_COUNT; i++) {
      arr.add(LIGHTING_MODE_NAMES[i]);
    }
    String out;
    serializeJson(doc, out);
    request->send(200, "application/json", out);
  });

  // 6. POST /api/power -> {"on": true/false}
  webServer.on("/api/power", HTTP_POST, [](AsyncWebServerRequest* request) {}, NULL,
    [](AsyncWebServerRequest* request, uint8_t* data, size_t len, size_t index, size_t total) {
      StaticJsonDocument<128> doc;
      if (!deserializeJson(doc, data, len)) {
        if (doc.containsKey("on")) {
          lampState.power = doc["on"];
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

  // 7. POST /api/brightness -> {"value": 0-255}
  webServer.on("/api/brightness", HTTP_POST, [](AsyncWebServerRequest* request) {}, NULL,
    [](AsyncWebServerRequest* request, uint8_t* data, size_t len, size_t index, size_t total) {
      StaticJsonDocument<128> doc;
      if (!deserializeJson(doc, data, len)) {
        if (doc.containsKey("value")) {
          int bri = doc["value"];
          lampState.brightness = constrain(bri, 0, 255);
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

  // 8. POST /api/color -> {"r": 0-255, "g": 0-255, "b": 0-255}
  webServer.on("/api/color", HTTP_POST, [](AsyncWebServerRequest* request) {}, NULL,
    [](AsyncWebServerRequest* request, uint8_t* data, size_t len, size_t index, size_t total) {
      StaticJsonDocument<128> doc;
      if (!deserializeJson(doc, data, len)) {
        lampState.color.r = constrain((int)doc["r"], 0, 255);
        lampState.color.g = constrain((int)doc["g"], 0, 255);
        lampState.color.b = constrain((int)doc["b"], 0, 255);
        lampState.mode = MODE_SOLID;
        lampState.power = true;
        lampState.lampOffTimestamp = 0;
        markStateDirty();
        broadcastStateWebSocket();
        request->send(200, "application/json", "{\"success\":true}");
        return;
      }
      request->send(400, "application/json", "{\"error\":\"Invalid RGB payload\"}");
    });

  // 9. POST /api/mode -> {"mode": "Rainbow"}
  webServer.on("/api/mode", HTTP_POST, [](AsyncWebServerRequest* request) {}, NULL,
    [](AsyncWebServerRequest* request, uint8_t* data, size_t len, size_t index, size_t total) {
      StaticJsonDocument<128> doc;
      if (!deserializeJson(doc, data, len)) {
        const char* modeStr = doc["mode"];
        if (modeStr) {
          lampState.mode = modeFromString(modeStr);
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

  // 10. POST /api/speed -> {"speed": 1-100}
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

  // 11. POST /api/timer -> {"minutes": 15}
  webServer.on("/api/timer", HTTP_POST, [](AsyncWebServerRequest* request) {}, NULL,
    [](AsyncWebServerRequest* request, uint8_t* data, size_t len, size_t index, size_t total) {
      StaticJsonDocument<128> doc;
      if (!deserializeJson(doc, data, len)) {
        if (doc.containsKey("minutes")) {
          lampState.sleepTimerMinutes = doc["minutes"];
          lampState.sleepTimerStartMs = millis();
          broadcastStateWebSocket();
          request->send(200, "application/json", "{\"success\":true}");
          return;
        }
      }
      request->send(400, "application/json", "{\"error\":\"Missing 'minutes' integer\"}");
    });

  // 12. POST /api/autosleep -> {"enabled": true, "minutes": 5}
  webServer.on("/api/autosleep", HTTP_POST, [](AsyncWebServerRequest* request) {}, NULL,
    [](AsyncWebServerRequest* request, uint8_t* data, size_t len, size_t index, size_t total) {
      StaticJsonDocument<128> doc;
      if (!deserializeJson(doc, data, len)) {
        if (doc.containsKey("enabled")) {
          lampState.autoSleepEnabled = doc["enabled"];
        }
        if (doc.containsKey("minutes")) {
          lampState.autoSleepMinutes = constrain((int)doc["minutes"], 1, 120);
        }
        if (!lampState.power) {
          lampState.lampOffTimestamp = millis();
        }
        markStateDirty();
        broadcastStateWebSocket();
        request->send(200, "application/json", "{\"success\":true}");
        return;
      }
      request->send(400, "application/json", "{\"error\":\"Invalid autosleep payload\"}");
    });

  // 13. POST /api/deepsleep -> Trigger immediate Deep Sleep
  webServer.on("/api/deepsleep", HTTP_POST, [](AsyncWebServerRequest* request) {
    request->send(200, "application/json", "{\"sleeping\":true}");
    savePendingPreferences();
    delay(100);
    enterDeepSleep();
  });

  // 12. POST /api/restart -> Soft reboot
  webServer.on("/api/restart", HTTP_POST, [](AsyncWebServerRequest* request) {
    request->send(200, "application/json", "{\"rebooting\":true}");
    savePendingPreferences();
    delay(200);
    ESP.restart();
  });

  // 13. POST /api/reset -> Factory reset NVS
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
// 10. HELPER CONVERTERS & NVS PREFERENCES ENGINE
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
  preferences.begin(PREF_NAMESPACE, true); // Read-only mode
  lampState.power = preferences.getBool(KEY_POWER, true);
  lampState.brightness = preferences.getUChar(KEY_BRIGHTNESS, 204);
  lampState.color.r = preferences.getUChar(KEY_RED, 229);
  lampState.color.g = preferences.getUChar(KEY_GREEN, 184);
  lampState.color.b = preferences.getUChar(KEY_BLUE, 105);
  lampState.mode = (LightingMode)preferences.getUChar(KEY_MODE, (uint8_t)MODE_SOLID);
  lampState.speed = preferences.getUChar(KEY_SPEED, 50);
  lampState.autoSleepEnabled = preferences.getBool(KEY_AUTOSLEEP_EN, true);
  lampState.autoSleepMinutes = preferences.getUShort(KEY_AUTOSLEEP_MIN, 5);
  preferences.end();

  Serial.println(F("[NVS] Restored lamp settings and auto-sleep configs from Flash Preferences."));
}

void savePendingPreferences() {
  if (!lampState.isDirty) return;
  lampState.isDirty = false;

  preferences.begin(PREF_NAMESPACE, false); // Read-write mode
  preferences.putBool(KEY_POWER, lampState.power);
  preferences.putUChar(KEY_BRIGHTNESS, lampState.brightness);
  preferences.putUChar(KEY_RED, lampState.color.r);
  preferences.putUChar(KEY_GREEN, lampState.color.g);
  preferences.putUChar(KEY_BLUE, lampState.color.b);
  preferences.putUChar(KEY_MODE, (uint8_t)lampState.mode);
  preferences.putUChar(KEY_SPEED, lampState.speed);
  preferences.putBool(KEY_AUTOSLEEP_EN, lampState.autoSleepEnabled);
  preferences.putUShort(KEY_AUTOSLEEP_MIN, lampState.autoSleepMinutes);
  preferences.end();

  Serial.println(F("[NVS] Non-volatile preferences committed to Flash."));
}

void enterDeepSleep() {
  Serial.println(F("[POWER] Lamp off for inactivity period. Entering Deep Sleep mode..."));
  Serial.println(F("[POWER] Wake-up configured on GPIO 7. Press physical button to wake."));
  
  ringPixels.clear();
  ringPixels.show();
  statusPixel.clear();
  statusPixel.show();
  savePendingPreferences();
  delay(100);

  // Configure GPIO 7 as wakeup source (active LOW, since button is INPUT_PULLUP)
  esp_deep_sleep_enable_gpio_wakeup(1ULL << PIN_TACTILE_BUTTON, ESP_GPIO_WAKEUP_GPIO_LOW);
  esp_deep_sleep_start();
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
  Serial.println(F(" Production v3.0.0 | High-End IoT Smart Luminance"));
  Serial.println(F("=================================================="));

  // Initialize Hardware Pins
  pinMode(PIN_TACTILE_BUTTON, INPUT_PULLUP);

  // Initialize WS2812B LED Strips
  ringPixels.begin();
  ringPixels.setBrightness(lampState.brightness);
  ringPixels.clear();
  ringPixels.show();

  statusPixel.begin();
  statusPixel.setBrightness(60);
  statusPixel.clear();
  statusPixel.show();

  // Load Persisted User Preferences from NVS
  loadSavedPreferences();

  // Check wake-up reason from Deep Sleep
  esp_sleep_wakeup_cause_t wakeup_reason = esp_sleep_get_wakeup_cause();
  if (wakeup_reason == ESP_SLEEP_WAKEUP_GPIO) {
    Serial.println(F("[WAKEUP] Booted from Deep Sleep via physical button press (GPIO 7)! Turning lamp ON."));
    lampState.power = true;
    lampState.lampOffTimestamp = 0;
    markStateDirty();
  }

  // Configure AP-Only WiFi Network
  WiFi.persistent(false);
  WiFi.disconnect(true);
  delay(50);
  WiFi.mode(WIFI_AP);
  WiFi.softAPConfig(AP_LOCAL_IP, AP_GATEWAY, AP_SUBNET);
  bool apSuccess = WiFi.softAP(AP_SSID, AP_PASSWORD, 1, 0, 4);

  if (apSuccess) {
    Serial.printf("[WIFI] Access Point '%s' initialized!\n", AP_SSID);
    Serial.printf("[WIFI] Gateway IP: %s\n", WiFi.softAPIP().toString().c_str());
  } else {
    Serial.println(F("[WIFI] Failed to start SoftAP!"));
  }

  // Initialize mDNS responder
  if (MDNS.begin(MDNS_HOST)) {
    Serial.printf("[mDNS] Responder started at http://%s.local\n", MDNS_HOST);
    MDNS.addService("http", "tcp", 80);
    MDNS.addService("ws", "tcp", 80);
  }

  // Configure Captive Portal DNS
  setupCaptivePortal();

  // Configure WebSocket Channel & Web Server Routes
  webSocket.onEvent(onWebSocketEvent);
  webServer.addHandler(&webSocket);
  setupWebServerRoutes();
  webServer.begin();
  Serial.println(F("[HTTP] Asynchronous Web Server & WebSocket Engine started on port 80."));

  // Configure Wireless ArduinoOTA
  setupArduinoOTA();
}

// ==================================================================================================
// 12. MAIN ARDUINO NON-BLOCKING EXECUTION LOOP
// ==================================================================================================
void loop() {
  uint32_t now = millis();

  // 1. Process Captive Portal DNS Queries & Over-the-Air Update Tasks
  dnsServer.processNextRequest();
  ArduinoOTA.handle();

  // 2. Sample Tactile Button Input & Gesture State Machine (GPIO 7)
  processButtonInput();

  // 3. Render Status LED Indicator (GPIO 4)
  updateStatusIndicator();

  // 4. Execute Sleep Timer Countdown Evaluation
  if (lampState.sleepTimerMinutes > 0) {
    uint32_t elapsedMs = now - lampState.sleepTimerStartMs;
    if (elapsedMs >= (uint32_t)lampState.sleepTimerMinutes * 60000UL) {
      Serial.println(F("[TIMER] Sleep countdown expired. Powering off lamp."));
      lampState.sleepTimerMinutes = 0;
      lampState.power = false;
      lampState.lampOffTimestamp = now;
      markStateDirty();
      broadcastStateWebSocket();
    }
  }

  // 4b. Execute Auto-Sleep Power Saving Check (Deep sleep after 5 mins of lamp being off)
  if (!lampState.power) {
    if (lampState.lampOffTimestamp == 0) {
      lampState.lampOffTimestamp = now;
    } else if (lampState.autoSleepEnabled && lampState.autoSleepMinutes > 0) {
      uint32_t elapsedInactiveMs = now - lampState.lampOffTimestamp;
      if (elapsedInactiveMs >= (uint32_t)lampState.autoSleepMinutes * 60000UL) {
        Serial.printf("[AUTOSLEEP] %u minutes of lamp inactivity elapsed. Entering Deep Sleep mode.\n", lampState.autoSleepMinutes);
        enterDeepSleep();
      }
    }
  } else {
    lampState.lampOffTimestamp = 0;
  }

  // 5. Non-Blocking Lighting Engine Frame Rate Throttling
  // Velocity speed (1 - 100%) maps to frame delay (8ms at 100% to 90ms at 1%)
  uint32_t frameIntervalMs = map(101 - lampState.speed, 1, 100, 8, 90);
  if (now - lastFrameTickMs >= frameIntervalMs) {
    lastFrameTickMs = now;
    effectStepCounter++;
    renderCurrentLightingEffect();
  }

  // 6. Write NVS Preferences on Debounce (Save 3 seconds after last user adjustment)
  if (lampState.isDirty && (now - lampState.lastChangeTimeMs > 3000)) {
    savePendingPreferences();
  }

  // Yield execution to FreeRTOS scheduler
  delay(1);
}

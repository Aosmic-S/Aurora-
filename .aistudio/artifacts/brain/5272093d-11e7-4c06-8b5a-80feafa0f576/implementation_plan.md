# ESP32-C3 Auto-Sleep Power Saving & Inactivity Deep Sleep

Implement an automatic power-saving deep sleep mode on the ESP32-C3 microcontroller after 5 minutes of inactivity (when the lamp is turned off), accompanied by customizable settings and inactivity monitoring within the Android companion application and embedded web dashboard.

### User Review & Critical Decisions

> [!IMPORTANT]
> The following design and architecture decisions have been confirmed:
> - **Deep Sleep Mode**: The ESP32-C3 will enter true deep sleep (<5µA quiescent draw) with `esp_deep_sleep_enable_gpio_wakeup` on GPIO 7 (tactile momentary button), shutting down the Wi-Fi radio and LED power bus. Pressing the physical button instantly wakes the lamp.
> - **Customizable Settings in Android App**: The Settings tab will feature an adjustable auto-sleep card with an on/off toggle and preset duration chips (1m, 5m [Default], 10m, 15m, 30m).
> - **Real-Time Synchronized Firmware Server**: Both the single-file ESP32-C3 `.ino` firmware and the built-in `LocalEsp32FirmwareServer` will implement `/api/autosleep` GET and POST endpoints with NVS flash persistence.

---

### 1. Overview & Core Concept

When a user turns off the Aurora Halo Lamp (via tactile push button, the Android app, or sleep timer expiration), the ESP32-C3 will begin tracking inactivity. If the lamp remains off for the configured duration (default: 5 minutes) without new interactions:
1. All WS2812B pixel rings and status LEDs are blanked.
2. Any unsaved user settings are committed to NVS flash storage.
3. The Wi-Fi radio and server engines are shut down to conserve battery.
4. The MCU invokes `esp_deep_sleep_start()` with a low-level trigger on GPIO 7.
5. Pressing the button wakes the MCU and restores operation immediately.

---

### 2. User Experience & Visual Design

#### Key User Flows
- **Default 5-Minute Inactivity Flow**: User turns off lamp -> countdown timer starts -> after 5 minutes of remaining off, ESP enters deep sleep -> user presses button to wake up.
- **Configuring Auto-Sleep in App**: User navigates to **Settings** -> finds **Auto-Sleep Power Saving** card -> toggles feature on/off or taps duration chips (1m, 5m, 10m, 15m, 30m) -> app updates local preferences and dispatches `POST /api/autosleep` to ESP32-C3 -> feedback toast confirms "Auto-sleep set to 5 min".
- **Live Countdown Indication**: When the lamp is turned off, a subtle badge appears showing "Auto-Sleep in 4m 58s" so the user is aware the device will power down completely.

#### Visual Identity & Styling
- **Card Design**: Neumorphic dark obsidian card (`#0B0B0E`) with soft dual-drop shadows and teal/cyan accent glow when active.
- **Duration Chips**: Raised pill buttons with tactile pressed states when selected, matching the sleep timer design language.
- **Status Indicator**: Dynamic badge showing `DEEP SLEEP READY` with a green pulse dot when enabled.

---

### 3. Key Product Decisions & Trade-Offs

- **Deep Sleep vs. Light Sleep**:
  - *Chosen Approach*: Deep sleep via ESP32-C3 hardware RTC/GPIO wakeup.
  - *Why*: Deep sleep drops current from ~80mA (idle Wi-Fi AP) down to ~5µA, vastly extending battery life on 3.7V Li-ion cells.
  - *Trade-off*: When deep sleep triggers, the Wi-Fi AP drops. The user wakes the lamp by tapping the hardware button, at which point the AP starts and the app reconnects.
- **Inactivity Timer Trigger**:
  - Inactivity begins strictly when `power == false`. If the lamp is turned on and illuminating a room, it stays awake indefinitely. Any network API call or button tap resets the inactivity clock.

---

### 4. Technical Architecture & Data Strategy

```
┌────────────────────────────────────────────────────────┐
│                   Android Companion App                │
│                                                        │
│  ┌────────────────────────┐  ┌──────────────────────┐  │
│  │   SettingsScreen       │  │  HaloDashboardScreen │  │
│  │  - Auto-Sleep Toggle   │  │  - Power State       │  │
│  │  - Duration Chips (5m) │  │  - Sleep Countdown   │  │
│  └───────────┬────────────┘  └──────────┬───────────┘  │
│              │                          │              │
│              ▼                          ▼              │
│  ┌──────────────────────────────────────────────────┐  │
│  │                 AuroraViewModel                  │  │
│  │   - autoSleepConfig StateFlow                    │  │
│  │   - setAutoSleep(enabled, minutes)               │  │
│  └───────────┬──────────────────────────────────────┘  │
│              │                                         │
│              ▼                                         │
│  ┌────────────────────────┐  ┌──────────────────────┐  │
│  │   AuroraApiService     │  │ AuroraPreferences    │  │
│  │  - GET /api/autosleep  │  │  - Local DataStore   │  │
│  │  - POST /api/autosleep │  │    persistence       │  │
│  └───────────┬────────────┘  └──────────────────────┘  │
└──────────────┼─────────────────────────────────────────┘
               │ HTTP REST
               ▼
┌────────────────────────────────────────────────────────┐
│         ESP32-C3 Firmware / LocalEsp32Server           │
│                                                        │
│  - Off-timer state tracker (offStartTimeMs)            │
│  - Inactivity check in non-blocking loop()             │
│  - esp_deep_sleep_enable_gpio_wakeup(GPIO 7, LOW)      │
│  - esp_deep_sleep_start() when elapsed >= 5 minutes    │
│  - GET/POST /api/autosleep endpoints                   │
└────────────────────────────────────────────────────────┘
```

#### Proposed Changes
1. **Firmware (`firmware/Aurora_Halo_Lamp.ino`)**:
   - Add `autoSleepEnabled` (default `true`) and `autoSleepMinutes` (default `5`).
   - Add NVS keys `KEY_AUTOSLEEP_EN` and `KEY_AUTOSLEEP_MIN` to persist settings.
   - Track `offStartTimeMs` upon power down.
   - In `loop()`, evaluate `(!lampState.power && autoSleepEnabled)` timeout against `millis()`.
   - On timeout: turn off LEDs, commit preferences, configure GPIO 7 wakeup, and enter deep sleep.
   - Add `/api/autosleep` GET and POST routes in `setupWebServerRoutes()`.
2. **Android Data Layer (`AuroraModels.kt`, `AuroraApiService.kt`, `AuroraPreferencesRepository.kt`)**:
   - Add `AutoSleepConfig` and `AutoSleepPayload` data models.
   - Add API methods `getAutoSleepConfig()` and `setAutoSleepConfig(enabled, minutes)`.
   - Add DataStore preferences keys for auto-sleep retention.
3. **Local Firmware Server (`LocalEsp32FirmwareServer.kt`)**:
   - Implement simulated `/api/autosleep` endpoints and deep sleep state tracking.
4. **ViewModel (`AuroraViewModel.kt`)**:
   - Expose auto-sleep state in `AuroraUiState`.
   - Expose actions `toggleAutoSleep(enabled)` and `setAutoSleepMinutes(minutes)`.
5. **UI Layer (`SettingsScreen.kt` & `HaloDashboardScreen.kt`)**:
   - Implement the neumorphic "AUTO-SLEEP POWER SAVING" card in `SettingsScreen`.
   - Display auto-sleep countdown when the lamp is off.

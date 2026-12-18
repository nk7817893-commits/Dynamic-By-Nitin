# Realme Live Alerts (Dynamic Bar) for POCO M4 5G • HyperOS 1.0

Standalone Android Kotlin application replicating **Realme UI 6.0 / 7.0 Live Alerts** calibrated for the **POCO M4 5G** (`1080×2408`, 90Hz Waterdrop notch display) running **Xiaomi HyperOS 1.0**.

## Key Architecture Highlights

1. **Zero-Minimize & Zero-Lag HyperOS 1.0 Engine**
   - `MainActivity` is marked `android:excludeFromRecents="true"` and serves purely as a setup, calibration, and live test UI.
   - The entire Dynamic Bar overlay engine (`WindowManager` with `TYPE_ACCESSIBILITY_OVERLAY`, `MediaSessionManager`, `TelephonyCallback` / `PhoneStateListener`, and power/charging receiver) runs inside `LiveAlertsAccessibilityService` paired with `LiveAlertsNotificationListener` and `BootCompletedReceiver`.
   - `canRetrieveWindowContent="false"` ensures zero accessibility tree traversal overhead on 90Hz scrolling.
   - `View.LAYER_TYPE_HARDWARE` is enabled during `SpringAnimation` morphs and released immediately when settled to keep RAM lightweight (< 60 MB).

2. **3-Stage Interactive Morphing & Smart Filtering**
   - **Idle State**: `View.GONE` (100% hidden). Regular chats, WhatsApp messages, SMS, and emails are strictly blocked by `SmartNotificationFilter`.
   - **Stage 1 (Mini Capsule Pill)**: Tailored for the waterdrop notch (`LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES`, `FLAG_LAYOUT_NO_LIMITS`), displaying album art + 90Hz `AudioWaveView`, live call timer, navigation ETA, active timer, or charging badge.
   - **Stage 2 (Compact Rectangular Bar)**: First tap morphs via `SpringAnimation` (`DAMPING_RATIO_LOW_BOUNCY`, `STIFFNESS_MEDIUM`) into quick controls (Music Prev/Play-Pause/Next + marquee title; Call Speaker + Red End Call; Navigation/Timer Open + Stop).
   - **Stage 3 (Full Expanded Card)**: Second tap expands into a detailed card with interactive `SeekBar` (music), call/navigation/charging details, and app launch. Tap outside or swipe up to collapse back to Stage 1.

3. **Live Test Panel, Calibration & Adaptive Colors**
   - **3 Live Test Buttons**: Test Music, Test Call, and Test Nav (each simulates an interactive 10-second live alert).
   - **Real-Time Sliders**: Live Width, Height, X/Y Offset, and Corner Radius adjustments via `OnSharedPreferenceChangeListener`.
   - **Adaptive & Custom Colors**: Automatic album-art accent extraction via `androidx.palette:palette-ktx` plus 5 presets (`Pure OLED Black`, `Charcoal`, `Neon Green`, `Cyber Blue`, `White Border`).
   - **HyperOS Setup Dashboard**: One-tap intents for Accessibility Service, Notification Access, Xiaomi Autostart (`miui.intent.action.OP_AUTO_START`), Battery Unrestricted (`No restrictions`), and Call Permissions.

## Building

Open `C:\Users\ashok\.gemini\antigravity\scratch\RealmeLiveAlerts` in **Android Studio** (Jellyfish / Koala or newer, JDK 17, Android SDK 34) and run:

```bash
./gradlew assembleDebug
```
